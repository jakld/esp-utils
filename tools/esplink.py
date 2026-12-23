"""Talks to an EspUtils device over this computer's Bluetooth (BlueZ), and reads what it types over USB.

With several devices around, KIND picks one: "atom" (default) or "t-embed", and USB its serial number at the USB port.

Needs python3-dbus and python3-gi, and membership in the group "input"."""
import fcntl, glob, json, os, select, struct, time

import dbus, dbus.mainloop.glib, dbus.service
from gi.repository import GLib

SERVICE = "7e5a0001-9b1f-4c56-a3d2-6d1c4f2b8e10"
WRITE = "7e5a0002-9b1f-4c56-a3d2-6d1c4f2b8e10"
NOTIFY = "7e5a0003-9b1f-4c56-a3d2-6d1c4f2b8e10"
KIND = {"atom": 1, "t-embed": 2}[os.environ.get("KIND", "atom")]
USB = os.environ.get("USB", "")
PROPS = "org.freedesktop.DBus.Properties"

dbus.mainloop.glib.DBusGMainLoop(set_as_default=True)


def pump(done, timeout):
    """Handles D-Bus events until done() or the time is up. No thread for this: dbus-python crashes with one."""
    context = GLib.MainContext.default()
    end = time.time() + timeout
    while not done():
        if time.time() > end: return False
        if not context.iteration(False): time.sleep(0.01)
    return True


def wait_for(method, timeout):
    """Calls a D-Bus method that may ask the agent something meanwhile. Returns None or the error."""
    result = []
    method(reply_handler=lambda *_: result.append(None), error_handler=result.append, timeout=timeout)
    if not pump(lambda: result, timeout + 1): return "timeout"
    return None if result[0] is None else f"{result[0].get_dbus_name().split('.')[-1]}: {result[0]}"


class Agent(dbus.service.Object):
    """Says yes to pairings that this script starts itself."""

    @dbus.service.method("org.bluez.Agent1", in_signature="o", out_signature="")
    def RequestAuthorization(self, device): pass

    @dbus.service.method("org.bluez.Agent1", in_signature="ou", out_signature="")
    def RequestConfirmation(self, device, passkey): pass

    @dbus.service.method("org.bluez.Agent1", in_signature="", out_signature="")
    def Release(self): pass

    @dbus.service.method("org.bluez.Agent1", in_signature="", out_signature="")
    def Cancel(self): pass


class Device:
    def __init__(self):
        self.bus = dbus.SystemBus()
        self.root = dbus.Interface(self.bus.get_object("org.bluez", "/"), "org.freedesktop.DBus.ObjectManager")
        self.adapter_path = next(p for p, i in self.root.GetManagedObjects().items() if "org.bluez.Adapter1" in i)
        self.adapter = dbus.Interface(self.bus.get_object("org.bluez", self.adapter_path), "org.bluez.Adapter1")
        self.agent = Agent(self.bus, "/esputils/agent")
        manager = dbus.Interface(self.bus.get_object("org.bluez", "/org/bluez"), "org.bluez.AgentManager1")
        manager.RegisterAgent("/esputils/agent", "NoInputNoOutput")
        self.path = None
        self.tx = self.rx = None
        self.buffer = b""
        self.lines = []
        self.next_id = 1

    # Bluetooth

    def known(self):
        """Path of the device if BlueZ has it in its list."""
        for path, interfaces in self.root.GetManagedObjects().items():
            info = interfaces.get("org.bluez.Device1")
            data = info and info.get("ManufacturerData", {}).get(0xFFFF)
            if data and self.is_wanted(bytes(data)):
                self.path = path
                return info
        return None

    @staticmethod
    def is_wanted(data):
        """The third byte is the kind of device, firmware 2.0 for the AtomS3 Lite does not send it."""
        return data[:1] == b"\xe5" and (data[2] if len(data) > 2 else 1) == KIND

    def scan(self, timeout=12, want=lambda info: True):
        """Waits until the device advertises. Returns its flags: 1 pairing open, 2 knows a phone."""
        self.adapter.SetDiscoveryFilter({"Transport": "le", "DuplicateData": dbus.Boolean(True)})
        seen = {}

        def changed(interface, values, _, path=None):
            data = values.get("ManufacturerData")
            if data and 0xFFFF in data and self.is_wanted(bytes(data[0xFFFF])):
                seen["flags"], self.path = bytes(data[0xFFFF])[1], path

        def added(path, interfaces):
            changed("", interfaces.get("org.bluez.Device1", {}), None, path)

        a = self.bus.add_signal_receiver(changed, "PropertiesChanged", PROPS, "org.bluez", path_keyword="path")
        b = self.bus.add_signal_receiver(added, "InterfacesAdded", "org.freedesktop.DBus.ObjectManager", "org.bluez")
        self.adapter.StartDiscovery()
        try:
            found = pump(lambda: "flags" in seen and want(seen["flags"]), timeout)
            return seen["flags"] if found else None
        finally:
            a.remove(), b.remove()
            try: self.adapter.StopDiscovery()
            except dbus.DBusException: pass

    def _device(self): return dbus.Interface(self.bus.get_object("org.bluez", self.path), "org.bluez.Device1")

    def prop(self, name):
        try: return dbus.Interface(self.bus.get_object("org.bluez", self.path), PROPS).Get("org.bluez.Device1", name)
        except dbus.DBusException: return None

    def pair(self, timeout=20):
        """Returns None or the reason why not."""
        return wait_for(self._device().Pair, timeout)

    def forget(self):
        if self.known():
            self.adapter.RemoveDevice(self.path)
        self.tx = self.rx = None

    def connect(self, timeout=15):
        end = time.time() + timeout
        while time.time() < end:
            try:
                if not self.prop("Connected"):
                    self.error = wait_for(self._device().Connect, 8)
                pump(lambda: self.prop("ServicesResolved"), min(4, max(0, end - time.time())))
                self._open()
                return True
            except dbus.DBusException as e:
                self.error = str(e)
                pump(lambda: False, 0.3)
        return False

    def _open(self):
        chars = {}
        for path, interfaces in self.root.GetManagedObjects().items():
            info = interfaces.get("org.bluez.GattCharacteristic1")
            if info and path.startswith(self.path): chars[str(info["UUID"])] = path
        if WRITE not in chars: raise dbus.DBusException("no service")
        self.write_char = dbus.Interface(self.bus.get_object("org.bluez", chars[WRITE]), "org.bluez.GattCharacteristic1")
        notify = dbus.Interface(self.bus.get_object("org.bluez", chars[NOTIFY]), "org.bluez.GattCharacteristic1")
        fd, _ = notify.AcquireNotify({})
        self.rx = fd.take()
        fd, mtu = self.write_char.AcquireWrite({})
        self.tx, self.packet = fd.take(), mtu - 3
        self.buffer = b""
        self.lines = []

    def close(self):
        for fd in (self.tx, self.rx):
            if fd is not None:
                try: os.close(fd)
                except OSError: pass
        self.tx = self.rx = None

    def screenshot(self, path):
        """What the T-Embed shows right now."""
        import base64
        from PIL import Image
        rows = 10
        data = b"".join(base64.b64decode(self.call("test.screen", 5, y=y, rows=rows)[0]["data"]) for y in range(0, 170, rows))
        pixels = [(v >> 11 << 3, (v >> 5 & 63) << 2, (v & 31) << 3) for (v,) in struct.iter_unpack(">H", data)]
        image = Image.new("RGB", (320, 170))
        image.putdata(pixels)
        image.save(path)

    def disconnect(self):
        self.close()
        try: self._device().Disconnect()
        except dbus.DBusException: pass

    # Lines

    def send_raw(self, data):
        for i in range(0, len(data), self.packet):
            while True:
                try:
                    os.write(self.tx, data[i:i + self.packet])
                    break
                except BlockingIOError:
                    select.select([], [self.tx], [], 1)

    def send(self, type, **fields):
        if type in ("hid.keys", "hid.mouse", "hid.media", "hid.type") and usb_role() != "serial" and not Input.grabbed():
            raise RuntimeError(f"{type} would reach the desktop: open Input() first")
        self.send_raw((json.dumps({"t": type, **fields}, separators=(",", ":")) + "\n").encode())

    def read(self, wait=0.2):
        """All messages that arrive within `wait`, stops early after the first batch."""
        out = []
        end = time.time() + wait
        while True:
            ready, _, _ = select.select([self.rx], [], [], max(0, end - time.time()))
            if ready:
                try: data = os.read(self.rx, 600)
                except OSError: data = b""
                if not data: raise ConnectionError("link closed")
                self.buffer += data
                *lines, self.buffer = self.buffer.split(b"\n")
                for line in lines:
                    if line.strip():
                        try: out.append(json.loads(line))
                        except ValueError: out.append({"t": "?", "line": line})
            if out or time.time() >= end: return out

    def call(self, type, wait=2.0, **fields):
        """Sends a request. Returns its reply (or None) and what else arrived before it."""
        id = self.next_id
        self.next_id += 1
        self.send(type, id=id, **fields)
        others = []
        end = time.time() + wait
        while time.time() < end:
            for message in self.read(end - time.time()):
                if message.get("id") == id: return message, others
                others.append(message)
        return None, others

    def until(self, type, wait=3.0):
        end = time.time() + wait
        while time.time() < end:
            for message in self.read(end - time.time()):
                if message["t"] == type: return message
        return None


class Input:
    """The device's keyboard and mouse, taken away from the desktop so that tests type nowhere else."""
    EVIOCGRAB = 0x40044590
    EVENT = struct.Struct("llHHi")
    active = []  # Paths this script holds.

    @classmethod
    def grabbed(cls):
        """True if every input device of the ESP that exists right now belongs to this script."""
        now = {f"/dev/input/{os.path.basename(d)}" for d in glob.glob("/sys/class/input/event*") if cls._is_ours(d)}
        return bool(now) and now <= set(cls.active)

    def __init__(self, timeout=8):
        self.fds = []
        end = time.time() + timeout
        found = []
        while time.time() < end:
            now = [f"/dev/input/{os.path.basename(d)}" for d in glob.glob("/sys/class/input/event*") if self._is_ours(d)]
            if now and now == found and all(os.access(p, os.R_OK) for p in now): break
            found = now
            time.sleep(0.25)
        for path in found:
            fd = os.open(path, os.O_RDONLY | os.O_NONBLOCK)
            fcntl.ioctl(fd, self.EVIOCGRAB, 1)
            self.fds.append(fd)
        Input.active = found
        if not self.fds: raise RuntimeError("no input device appeared")

    @staticmethod
    def _is_ours(directory):
        try: return [open(f"{directory}/device/id/{n}").read().strip() for n in ("vendor", "product")] == ["303a", "0002"]
        except OSError: return False

    def events(self, wait=0.3):
        """(type, code, value) of everything until nothing came for `wait`."""
        out = []
        while True:
            ready, _, _ = select.select(self.fds, [], [], wait)
            if not ready: return out
            for fd in ready:
                try: data = os.read(fd, 24 * 64)
                except OSError: return out
                out += [e[2:] for e in self.EVENT.iter_unpack(data) if e[2] != 0]

    def close(self):
        Input.active = []
        for fd in self.fds: os.close(fd)
        self.fds = []


def usb_role():
    """"serial", "input" or None, as seen by this computer."""
    for d in glob.glob("/sys/bus/usb/devices/*"):
        try:
            if open(f"{d}/idVendor").read().strip() == "303a":
                if USB.replace(":", "") not in open(f"{d}/serial").read().replace(":", ""): continue  # As input device without colons.
                if open(f"{d}/idProduct").read().strip() == "0002" and "EspUtils" not in open(f"{d}/product").read(): continue
                return {"1001": "serial", "0002": "input"}.get(open(f"{d}/idProduct").read().strip())
        except OSError: pass
    return None


def wait_role(role, timeout=8):
    end = time.time() + timeout
    while time.time() < end:
        if usb_role() == role: return True
        time.sleep(0.05)
    return False


def open_pairing():
    """Test firmware only."""
    import serial
    port = glob.glob(f"/dev/serial/by-id/usb-Espressif_USB_JTAG_serial_debug_unit_{USB}*-if00")[0]
    s = serial.Serial()
    s.port, s.timeout, s.write_timeout, s.dtr, s.rts = port, 0.1, 2, False, False
    s.open()  # Linux restarts the chip with this.
    seen, end = b"", time.time() + 6
    time.sleep(0.8)
    while time.time() < end and b"pairing open" not in seen:
        s.write(b"p")
        seen += s.read(200)
    s.close()
    return b"pairing open" in seen
