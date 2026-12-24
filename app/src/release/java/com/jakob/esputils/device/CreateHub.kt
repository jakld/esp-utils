package com.jakob.esputils.device

import android.content.Context

fun createHub(context: Context): DeviceHub = BleHub(context)
