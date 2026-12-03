// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.pairing

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.mexadev.kinlo.domain.pairing.Device
import com.mexadev.kinlo.domain.pairing.Platform
import com.mexadev.kinlo.domain.pairing.ThisDeviceProvider

// El nombre que el dueño le puso al celular (p. ej. «Pixel de Ana»); si no hay, el modelo.
class AndroidThisDeviceProvider(private val context: Context) : ThisDeviceProvider {
    override fun current(): Device {
        val chosen = Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
        val name = chosen?.takeIf { it.isNotBlank() } ?: Build.MODEL
        return Device(name = name, platform = Platform.ANDROID)
    }
}
