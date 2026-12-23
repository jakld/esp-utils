package com.jakob.esputils.device

import android.content.Context

fun createTransport(context: Context): DeviceTransport = BleTransport(context)
