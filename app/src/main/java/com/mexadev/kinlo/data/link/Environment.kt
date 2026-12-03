// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.link

import com.mexadev.kinlo.data.link.protocol.BatteryBody
import com.mexadev.kinlo.domain.link.BeaconState
import com.mexadev.kinlo.domain.link.WifiNetwork
import kotlinx.coroutines.flow.StateFlow
import java.net.DatagramSocket
import java.net.InetAddress

// El Wi-Fi actual tal como lo necesita el servidor: su dirección y cómo abrir un socket UDP atado
// a esa red (y no a los datos móviles).
class WifiLink(
    val network: WifiNetwork,
    val address: InetAddress,
    val openUdp: () -> DatagramSocket,
)

interface WifiSource {
    val current: StateFlow<WifiLink?>

    // Volver a leer la red (por ejemplo, tras conceder el permiso de ubicación).
    fun refresh()
}

interface BatterySource {
    val state: StateFlow<BatteryBody?>

    // Escuchar la batería solo mientras hay alguna PC conectada.
    fun setActive(active: Boolean)
}

// La señal BLE de presencia.
interface PresenceBeacon {
    val state: StateFlow<BeaconState>

    fun start(key: ByteArray)

    fun stop()

    // Renueva el token si cambió la ventana de 30 s. Se llama cuando el celular ya está despierto.
    fun refresh()
}

// Recibir difusión UDP gasta batería: solo se pide por ratos.
interface MulticastGuard {
    fun acquire()

    fun release()
}
