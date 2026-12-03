// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.domain.link

import com.mexadev.kinlo.domain.pairing.Platform
import kotlinx.coroutines.flow.StateFlow

// El Wi-Fi al que está conectado el celular. El nombre y el punto de acceso son nulos si Android
// no deja leerlos (sin permiso de ubicación o con la ubicación apagada).
data class WifiNetwork(val ssid: String?, val bssid: String?)

// Una red donde una PC puede conectarse sola. Con puntos de acceso fijados, solo cuentan esos.
data class AllowedNetwork(val ssid: String, val bssids: Set<String> = emptySet())

// Una PC vinculada y sus ajustes. Todo ajuste es de la PC: nunca hay ajustes globales.
data class PairedPc(
    val fingerprint: String,
    val name: String,
    val platform: Platform,
    // Si es falso, cada sesión exige volver a escanear el código de la PC.
    val autoReconnect: Boolean = true,
    val allowedNetworks: List<AllowedNetwork> = emptyList(),
)

object NetworkPolicy {
    // La PC puede conectarse sola en esta red.
    fun allows(pc: PairedPc, network: WifiNetwork?): Boolean {
        val ssid = network?.ssid ?: return false
        return pc.allowedNetworks.any { allowed ->
            allowed.ssid == ssid && (allowed.bssids.isEmpty() || network.bssid in allowed.bssids)
        }
    }

    // Agrega la red actual a las permitidas de la PC, si se puede leer y aún no está.
    fun withNetwork(pc: PairedPc, network: WifiNetwork?): PairedPc {
        val ssid = network?.ssid ?: return pc
        if (pc.allowedNetworks.any { it.ssid == ssid }) return pc
        return pc.copy(allowedNetworks = pc.allowedNetworks + AllowedNetwork(ssid))
    }
}

// Cómo está la conexión con una PC desde el celular.
enum class PcConnection {
    CONNECTED,

    // Puede conectarse sola aquí; esperando a que lo haga.
    WAITING,

    // Pide escanear su código para cada sesión.
    NEEDS_QR,

    // Esta red no está entre las permitidas de la PC.
    NETWORK_NOT_ALLOWED,
}

data class PcLink(val pc: PairedPc, val connection: PcConnection)

// El servidor del celular: abierto solo en un Wi-Fi permitido para alguna PC.
sealed interface ServerState {
    data object NoWifi : ServerState

    data object NoPcs : ServerState

    // Hay Wi-Fi, pero ninguna PC lo tiene permitido.
    data object NoAllowedNetwork : ServerState

    data class Listening(val address: String) : ServerState

    // No se pudo abrir el puerto.
    data object Failed : ServerState
}

// La señal de Bluetooth que dice «estoy cerca».
enum class BeaconState {
    ADVERTISING,

    // Apagada porque no hace falta (servidor cerrado o sin PCs).
    IDLE,
    NO_PERMISSION,
    BLUETOOTH_OFF,
    UNSUPPORTED,
}

data class LinkOverview(
    val server: ServerState = ServerState.NoPcs,
    val network: WifiNetwork? = null,
    val pcs: List<PcLink> = emptyList(),
    val beacon: BeaconState = BeaconState.IDLE,
)

interface LinkRepository {
    val overview: StateFlow<LinkOverview>

    fun setAutoReconnect(fingerprint: String, enabled: Boolean)

    // Permite a la PC conectarse sola en el Wi-Fi actual.
    fun allowCurrentNetwork(fingerprint: String)

    fun removeNetwork(fingerprint: String, ssid: String)

    // Fija la red al punto de acceso actual (o la libera).
    fun pinAccessPoint(fingerprint: String, ssid: String, pinned: Boolean)

    // Olvida la PC y le avisa si está conectada.
    fun forget(fingerprint: String)

    // Los permisos o el Bluetooth cambiaron: volver a leer el entorno.
    fun refreshEnvironment()
}
