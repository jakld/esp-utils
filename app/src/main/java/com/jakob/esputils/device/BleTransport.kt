package com.jakob.esputils.device

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelUuid
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.UUID

/** What an app must be allowed to do before it may look for Bluetooth devices. */
val bluetoothPermissions: Array<String> =
    if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

/**
 * Finds the device, pairs with it and keeps the connection. Everything runs on one worker thread, including
 * the callbacks of the system. Android handles one GATT operation at a time, so each step starts the next one.
 */
@SuppressLint("MissingPermission")  // allowed() is checked before anything starts, and everything ends when it is lost.
class BleTransport(private val context: Context) : DeviceTransport {
    override val state = MutableStateFlow(LinkState.SEARCHING)
    override val lines = MutableSharedFlow<String>(extraBufferCapacity = 256, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    private val adapter: BluetoothAdapter? = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
    private val worker = Handler(HandlerThread("bluetooth").apply { start() }.looper)

    // Worker thread only.
    private var visible = false
    private var scan: ScanCallback? = null
    private val scanStarts = ArrayDeque<Long>()
    private var link: Link? = null
    private var refusals = 0

    /** First connections that never came about. */
    private var misses = 0

    /** Set after a failure that needs the user, until [retry]. */
    private var stuck: LinkState? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != BluetoothDevice.ACTION_BOND_STATE_CHANGED) {
                worker.post(::update)
                return
            }
            val device = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
            val bond = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
            worker.post { onBond(device, bond) }
        }
    }

    override fun start() {
        val filter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            addAction(LocationManager.PROVIDERS_CHANGED_ACTION)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        worker.post(::update)
    }

    override fun setVisible(visible: Boolean) {
        worker.post {
            this.visible = visible
            if (visible) {
                // Coming back, maybe from the settings, is a new chance.
                stuck = null
                refusals = 0
                misses = 0
            }
            update()
        }
    }

    override fun retry() {
        worker.post {
            stuck = null
            refusals = 0
            misses = 0
            update()
        }
    }

    override fun reconnect() {
        worker.post { close() }
    }

    override fun send(line: String) {
        val bytes = (line + "\n").toByteArray()
        worker.post { link?.takeIf { it.open }?.send(bytes) }
    }

    // Searching

    private fun allowed() = bluetoothPermissions.first().let { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

    private fun locationMissing() = Build.VERSION.SDK_INT < 31 &&
        (context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager)?.let { !LocationManagerCompat.isLocationEnabled(it) } == true

    /** Brings everything in line with what is possible right now. Safe to call at any time. */
    private fun update() {
        val obstacle = when {
            !allowed() -> LinkState.NEEDS_PERMISSION
            adapter?.isEnabled != true -> LinkState.BLUETOOTH_OFF
            link != null -> return
            locationMissing() -> LinkState.LOCATION_OFF
            else -> stuck
        }
        if (obstacle != null) {
            stopScan()
            link?.close()
            link = null
            state.value = obstacle
            return
        }
        if (!visible) return stopScan()
        if (scan == null) startScan()
    }

    private val restartScan = Runnable { update() }

    /** Android may ignore a search without telling. A fresh one from time to time gets out of that. */
    private val renewScan = Runnable {
        if (scan != null) {
            stopScan()
            update()
        }
    }
    private val outOfSight = Runnable {
        if (state.value == LinkState.PRESS_BUTTON || state.value == LinkState.HOLD_BUTTON) state.value = LinkState.SEARCHING
    }

    private fun startScan() {
        if (state.value != LinkState.PRESS_BUTTON && state.value != LinkState.HOLD_BUTTON) state.value = LinkState.SEARCHING
        // Android silently ignores an app that starts more than five searches in 30 seconds.
        val now = SystemClock.elapsedRealtime()
        while (scanStarts.isNotEmpty() && now - scanStarts.first() > SCAN_WINDOW_MS) scanStarts.removeFirst()
        worker.removeCallbacks(restartScan)
        if (scanStarts.size >= MAX_SCANS) {
            worker.postDelayed(restartScan, scanStarts.first() + SCAN_WINDOW_MS - now + 100)
            return
        }
        val scanner = adapter?.bluetoothLeScanner ?: return
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                worker.post { if (scan === this) onFound(result) }
            }

            override fun onScanFailed(errorCode: Int) {
                Log.w(TAG, "search failed: $errorCode")
                worker.post { if (scan === this) scan = null }
                worker.postDelayed(restartScan, RETRY_MS)
            }
        }
        try {
            scanner.startScan(
                listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(SERVICE)).build()),
                ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback,
            )
            scanStarts.addLast(now)
            scan = callback
            worker.postDelayed(renewScan, RENEW_SCAN_MS)
        } catch (e: RuntimeException) {  // Bluetooth or the permission went away just now.
            Log.w(TAG, "search did not start", e)
            worker.postDelayed(restartScan, RETRY_MS)
        }
    }

    private fun stopScan() {
        worker.removeCallbacks(restartScan)
        worker.removeCallbacks(renewScan)
        val running = scan ?: return
        scan = null
        runCatching { adapter?.bluetoothLeScanner?.stopScan(running) }
    }

    private fun onFound(result: ScanResult) {
        if (link != null) return
        val flags = result.scanRecord?.getManufacturerSpecificData(COMPANY)?.takeIf { it.size >= 2 && it[0] == MARKER }?.get(1)?.toInt() ?: return
        val paired = result.device.bondState == BluetoothDevice.BOND_BONDED
        if (paired || flags and PAIRING_OPEN != 0) return connect(result.device)
        // Not ours. That is only worth telling someone who has no device yet, it may belong to a neighbour.
        if (adapter?.bondedDevices.orEmpty().none { it.name?.startsWith(NAME_PREFIX) == true }) {
            state.value = if (flags and KNOWS_A_PHONE != 0) LinkState.HOLD_BUTTON else LinkState.PRESS_BUTTON
            worker.removeCallbacks(outOfSight)
            worker.postDelayed(outOfSight, OUT_OF_SIGHT_MS)
        }
    }

    // Connecting

    private fun connect(device: BluetoothDevice) {
        stopScan()
        val paired = device.bondState == BluetoothDevice.BOND_BONDED
        state.value = if (paired) LinkState.CONNECTING else LinkState.PAIRING
        val next = Link(device, paired)
        link = next
        if (!next.start()) close()
    }

    private fun onBond(device: BluetoothDevice, bond: Int) {
        val current = link
        if (current == null || current.device.address != device.address) {
            // Removed in the system settings, so it can be paired again.
            if (bond == BluetoothDevice.BOND_NONE && stuck == LinkState.FORGOTTEN) retry()
            return
        }
        when (bond) {
            BluetoothDevice.BOND_BONDED -> current.onPaired()
            BluetoothDevice.BOND_NONE -> close(if (current.paired) null else LinkState.PAIRING_FAILED)
        }
    }

    /** Ends the connection and goes on searching, unless it [needsUser]. */
    private fun close(needsUser: LinkState? = null) {
        link?.close()
        link = null
        stuck = needsUser
        if (needsUser == null) state.value = LinkState.SEARCHING
        update()
    }

    private inner class Link(val device: BluetoothDevice, var paired: Boolean) : BluetoothGattCallback() {
        var open = false
            private set
        private var gatt: BluetoothGatt? = null
        private var connected = false
        private var ready = false
        private var output: BluetoothGattCharacteristic? = null
        private var packetSize = 20
        private val queue = ArrayDeque<Packet>()
        private var writing = false
        private val input = LineBuffer(MAX_LINE) { lines.tryEmit(it) }
        private val timeout = Runnable {
            Log.w(TAG, "connecting took too long")
            fail(if (paired) null else LinkState.PAIRING_FAILED)
        }

        private val writeTimeout = Runnable {
            Log.w(TAG, "a write got no answer")
            fail()
        }

        fun start(): Boolean {
            worker.postDelayed(timeout, if (paired) CONNECT_TIMEOUT_MS else PAIRING_TIMEOUT_MS)
            gatt = device.connectGatt(context, false, this, BluetoothDevice.TRANSPORT_LE, BluetoothDevice.PHY_LE_1M_MASK, worker)
            return gatt != null
        }

        fun close() {
            worker.removeCallbacks(timeout)
            worker.removeCallbacks(writeTimeout)
            open = false
            queue.clear()
            gatt?.disconnect()
            gatt?.close()
            gatt = null
        }

        private fun fail(needsUser: LinkState? = null) {
            if (link === this) this@BleTransport.close(needsUser)
        }

        fun onPaired() {
            paired = true
            if (connected && !ready) prepare() else if (!connected) fail()  // Lost meanwhile. Now it is found as a known one.
        }

        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (link !== this) return
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                connected = true
                // The device asks for security itself. Asking from here too makes the system show its dialog right away.
                if (paired) prepare() else if (device.bondState == BluetoothDevice.BOND_NONE) device.createBond()
                return
            }
            Log.i(TAG, "disconnected: $status")
            val wasConnected = connected
            connected = false
            // During pairing the result comes from onBond(), some phones reconnect in between.
            if (!paired && device.bondState == BluetoothDevice.BOND_BONDING) return
            // Radio trouble at the very start says nothing about pairing.
            if (!paired && !wasConnected && ++misses < MAX_MISSES) return fail()
            if (!paired) return fail(LinkState.PAIRING_FAILED)
            if (status in REFUSED && ++refusals >= MAX_REFUSALS) return fail(LinkState.FORGOTTEN)
            fail()
        }

        private fun prepare() {
            ready = true
            gatt?.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
            if (gatt?.requestMtu(MAX_MTU) != true && gatt?.discoverServices() != true) fail()
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            if (link !== this) return
            if (status == BluetoothGatt.GATT_SUCCESS) packetSize = (mtu - 3).coerceIn(20, MAX_VALUE)
            if (output == null && !gatt.discoverServices()) fail()
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (link !== this || output != null) return
            val service = gatt.getService(SERVICE)
            val notify = service?.getCharacteristic(NOTIFY)
            output = service?.getCharacteristic(WRITE)
            val switch = notify?.getDescriptor(NOTIFY_SWITCH)
            if (output == null || switch == null || !gatt.setCharacteristicNotification(notify, true)) return fail()
            val on = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            val started = if (Build.VERSION.SDK_INT >= 33) gatt.writeDescriptor(switch, on) == BluetoothStatusCodes.SUCCESS
            else @Suppress("DEPRECATION") run {
                switch.value = on
                gatt.writeDescriptor(switch)
            }
            if (!started) fail()
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (link !== this) return
            if (status != BluetoothGatt.GATT_SUCCESS) return fail()
            worker.removeCallbacks(timeout)
            open = true
            state.value = LinkState.OPEN
        }

        fun send(bytes: ByteArray) {
            for (from in bytes.indices step packetSize) {
                val to = minOf(from + packetSize, bytes.size)
                // Fast without a response. The last part of a longer line waits for one, so that lines cannot pile up.
                queue.addLast(Packet(bytes.copyOfRange(from, to), confirmed = to == bytes.size && bytes.size > packetSize))
            }
            if (!writing) writeNext()
        }

        private fun writeNext() {
            val gatt = gatt ?: return
            val target = output ?: return
            val packet = queue.removeFirstOrNull() ?: return
            val type = if (packet.confirmed) BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            writing = if (Build.VERSION.SDK_INT >= 33) gatt.writeCharacteristic(target, packet.bytes, type) == BluetoothStatusCodes.SUCCESS
            else @Suppress("DEPRECATION") run {
                target.writeType = type
                target.value = packet.bytes
                gatt.writeCharacteristic(target)
            }
            if (writing) worker.postDelayed(writeTimeout, WRITE_TIMEOUT_MS)
            else {
                queue.addFirst(packet)
                worker.postDelayed({ if (link === this && !writing) writeNext() }, WRITE_RETRY_MS)
            }
        }

        override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            if (link !== this) return
            if (status != BluetoothGatt.GATT_SUCCESS) Log.w(TAG, "write failed: $status")
            worker.removeCallbacks(writeTimeout)
            writing = false
            writeNext()
        }

        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            if (link !== this) return
            refusals = 0
            input.add(value)
        }

        @Deprecated("Up to Android 12")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT < 33) onCharacteristicChanged(gatt, characteristic, characteristic.value ?: return)
        }
    }

    private class Packet(val bytes: ByteArray, val confirmed: Boolean)

    private companion object {
        const val TAG = "BleTransport"
        val SERVICE: UUID = UUID.fromString("7e5a0001-9b1f-4c56-a3d2-6d1c4f2b8e10")
        val WRITE: UUID = UUID.fromString("7e5a0002-9b1f-4c56-a3d2-6d1c4f2b8e10")
        val NOTIFY: UUID = UUID.fromString("7e5a0003-9b1f-4c56-a3d2-6d1c4f2b8e10")
        val NOTIFY_SWITCH: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        const val COMPANY = 0xFFFF
        const val MARKER = 0xE5.toByte()
        const val PAIRING_OPEN = 1
        const val KNOWS_A_PHONE = 2
        const val NAME_PREFIX = "EspUtils "

        /** Reasons for a disconnect that mean the keys do not match: refused, key missing, ended by this side, bad code. */
        val REFUSED = setOf(0x05, 0x06, 0x16, 0x3D)
        const val MAX_REFUSALS = 3
        const val MAX_MISSES = 3

        const val MAX_MTU = 517
        const val MAX_VALUE = 512
        const val MAX_LINE = 64 * 1024
        const val MAX_SCANS = 4
        const val SCAN_WINDOW_MS = 30_000L
        const val RETRY_MS = 1_500L
        const val OUT_OF_SIGHT_MS = 6_000L
        const val RENEW_SCAN_MS = 45_000L
        const val WRITE_RETRY_MS = 10L
        const val WRITE_TIMEOUT_MS = 5_000L
        const val CONNECT_TIMEOUT_MS = 12_000L
        const val PAIRING_TIMEOUT_MS = 45_000L
    }
}
