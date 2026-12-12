// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.domain.link

import com.mexadev.kinlo.domain.pairing.Platform
import kotlinx.coroutines.flow.StateFlow

// El Wi-Fi al que está conectado el celular. El nombre y el punto de acceso son nulos si Android
// no deja leerlos (sin permiso de ubicación o con la ubicación apagada).
data class WifiNetwork(val ssid: String?, val bssid: String?)

// Una PC vinculada y sus ajustes. Todo ajuste es de la PC: nunca hay ajustes globales.
data class PairedPc(
    val fingerprint: String,
    val name: String,
    val platform: Platform,
    // Si es falso, cada sesión exige volver a escanear el código de la PC.
    val autoReconnect: Boolean = true,
    // Redes (por nombre) donde esta PC no se conecta sola. Cualquier otra sirve.
    val blockedNetworks: Set<String> = emptySet(),
)

object NetworkPolicy {
    // La PC puede conectarse sola en esta red: cualquier Wi-Fi que no haya bloqueado. Si no se
    // puede leer el nombre, solo pasa una PC sin redes bloqueadas: no se sabría si es una de ellas.
    fun allows(pc: PairedPc, network: WifiNetwork?): Boolean {
        if (network == null) return false
        val ssid = network.ssid ?: return pc.blockedNetworks.isEmpty()
        return ssid !in pc.blockedNetworks
    }

    // Bloquea la red actual para la PC, si se puede leer su nombre.
    fun blocking(pc: PairedPc, network: WifiNetwork?): PairedPc {
        val ssid = network?.ssid ?: return pc
        if (ssid in pc.blockedNetworks) return pc
        return pc.copy(blockedNetworks = pc.blockedNetworks + ssid)
    }

    fun unblocking(pc: PairedPc, ssid: String): PairedPc {
        if (ssid !in pc.blockedNetworks) return pc
        return pc.copy(blockedNetworks = pc.blockedNetworks - ssid)
    }
}

// Cómo está la conexión con una PC desde el celular.
enum class PcConnection {
    CONNECTED,

    // Puede conectarse sola aquí; esperando a que lo haga.
    WAITING,

    // Pide escanear su código para cada sesión.
    NEEDS_QR,

    // Esta red está bloqueada para la PC (o no se puede leer y la PC tiene redes bloqueadas).
    NETWORK_BLOCKED,
}

data class PcLink(val pc: PairedPc, val connection: PcConnection)

// El servidor del celular: abierto en cualquier Wi-Fi que alguna PC no tenga bloqueado.
sealed interface ServerState {
    data object NoWifi : ServerState

    data object NoPcs : ServerState

    // Hay Wi-Fi, pero todas las PCs lo tienen bloqueado.
    data object NetworkBlocked : ServerState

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

    // La PC deja de conectarse sola en el Wi-Fi actual.
    fun blockCurrentNetwork(fingerprint: String)

    fun unblockNetwork(fingerprint: String, ssid: String)

    // Olvida la PC y le avisa si está conectada.
    fun forget(fingerprint: String)

    // Los permisos o el Bluetooth cambiaron: volver a leer el entorno.
    fun refreshEnvironment()
}
