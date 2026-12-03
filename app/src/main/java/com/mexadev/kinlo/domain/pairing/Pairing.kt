// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.domain.pairing

import kotlinx.coroutines.flow.StateFlow

// Sistema de un equipo; el texto visible lo decide la UI.
enum class Platform { LINUX, WINDOWS, ANDROID }

// Un equipo tal como se muestra al vincular: el nombre que eligió su dueño y su sistema.
data class Device(val name: String, val platform: Platform)

// Por qué el escaneo no terminó en vínculo.
enum class MissReason {
    // El código no es de Kinlo.
    INVALID_CODE,

    // Se leyó el código, pero la PC no apareció a tiempo.
    NOT_FOUND,

    // La PC no probó conocer el código.
    BAD_PROOF,
}

// Momento de la vinculación con una PC.
sealed interface PairingState {
    // La cámara busca el código de la PC.
    data object Scanning : PairingState

    // Se leyó el código y los dos equipos se están presentando. La PC se conoce al saludar.
    data class Linking(val pc: Device?) : PairingState

    // Vinculados: la PC ya puede hablar con este celular mientras esté cerca.
    data class Linked(val pc: Device) : PairingState

    // No se logró; la cámara sigue buscando.
    data class Missed(val reason: MissReason) : PairingState
}

interface PairingRepository {
    val state: StateFlow<PairingState>

    // Escaneó el código de una PC: vincular o abrir su sesión.
    suspend fun pair(code: String)

    // Volver a buscar un código.
    fun reset()
}

// Datos de este celular.
interface ThisDeviceProvider {
    fun current(): Device
}

fun platformOf(os: String): Platform = when (os.lowercase()) {
    "windows" -> Platform.WINDOWS
    "android" -> Platform.ANDROID
    else -> Platform.LINUX
}
