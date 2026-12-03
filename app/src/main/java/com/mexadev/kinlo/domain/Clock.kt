// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.domain

// Reloj inyectable: producción usa el del sistema y las pruebas, uno fijo.
fun interface Clock {
    fun nowMillis(): Long
}
