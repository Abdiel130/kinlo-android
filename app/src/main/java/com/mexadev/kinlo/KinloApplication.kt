// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo

import android.app.Application

class KinloApplication : Application() {
    val container: AppContainer by lazy { AppContainer(this) }
}
