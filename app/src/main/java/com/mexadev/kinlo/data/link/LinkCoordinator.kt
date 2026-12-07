// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.link

import com.mexadev.kinlo.data.hub.Relay
import com.mexadev.kinlo.data.hub.failure
import com.mexadev.kinlo.data.link.protocol.BatteryBody
import com.mexadev.kinlo.data.link.protocol.Envelope
import com.mexadev.kinlo.data.link.protocol.Errors
import com.mexadev.kinlo.data.link.protocol.Hello
import com.mexadev.kinlo.data.link.protocol.PresenceInfo
import com.mexadev.kinlo.data.link.protocol.Protocol
import com.mexadev.kinlo.data.link.protocol.Reasons
import com.mexadev.kinlo.data.link.protocol.Types
import com.mexadev.kinlo.data.link.protocol.bodyOf
import com.mexadev.kinlo.data.link.server.Admission
import com.mexadev.kinlo.data.link.server.DiscoveryResponder
import com.mexadev.kinlo.data.link.server.LinkLog
import com.mexadev.kinlo.data.link.server.LinkServer
import com.mexadev.kinlo.data.link.server.Outgoing
import com.mexadev.kinlo.data.link.server.PhoneHost
import com.mexadev.kinlo.data.link.store.LinkStore
import com.mexadev.kinlo.data.link.tls.TlsIdentity
import com.mexadev.kinlo.domain.Clock
import com.mexadev.kinlo.domain.link.BeaconState
import com.mexadev.kinlo.domain.link.Fingerprints
import com.mexadev.kinlo.domain.link.LinkOverview
import com.mexadev.kinlo.domain.link.LinkRepository
import com.mexadev.kinlo.domain.link.NetworkPolicy
import com.mexadev.kinlo.domain.link.PairedPc
import com.mexadev.kinlo.domain.link.PairingCode
import com.mexadev.kinlo.domain.link.PcConnection
import com.mexadev.kinlo.domain.link.PcLink
import com.mexadev.kinlo.domain.link.ServerState
import com.mexadev.kinlo.domain.pairing.Device
import com.mexadev.kinlo.domain.pairing.MissReason
import com.mexadev.kinlo.domain.pairing.PairingRepository
import com.mexadev.kinlo.domain.pairing.PairingState
import com.mexadev.kinlo.domain.pairing.platformOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import java.io.IOException
import java.util.Base64

// Lo que el celular cuenta de sí al saludar.
data class PhoneProfile(val name: String, val appVersion: String)

// Un QR escaneado que espera a que su PC aparezca.
private class Pending(val pcFingerprint: String, val secret: ByteArray, val expiresAt: Long)

// Orquesta el enlace con las PCs: abre el servidor solo cuando tiene sentido, admite a cada PC
// según sus propios ajustes, guarda los vínculos y publica el estado para la UI.
@OptIn(FlowPreview::class)
class LinkCoordinator(
    private val identity: TlsIdentity,
    private val store: LinkStore,
    private val wifi: WifiSource,
    private val battery: BatterySource,
    private val beacon: PresenceBeacon,
    private val multicast: MulticastGuard,
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val profile: PhoneProfile,
    private val log: LinkLog,
    // Lo que se comparte además del enlace (notificaciones, mensajes).
    private val relays: List<Relay> = emptyList(),
) : LinkRepository, PairingRepository, PhoneHost {

    private val phoneFingerprint = identity.fingerprint
    private val pcs = MutableStateFlow(loadPcs())
    private val pending = MutableStateFlow<Pending?>(null)
    private val connected = MutableStateFlow<Set<String>>(emptySet())
    private val server = MutableStateFlow<ServerState>(ServerState.NoPcs)
    private val pairing = MutableStateFlow<PairingState>(PairingState.Scanning)
    private val saveLock = Any()

    // PCs cuya sesión se abrió escaneando su QR: no dependen de la red permitida.
    private val qrSessions = MutableStateFlow<Set<String>>(emptySet())

    @Volatile
    private var presenceKey: ByteArray = store.presenceKey()

    @Volatile
    private var running: LinkServer? = null
    private var responder: DiscoveryResponder? = null
    private var boundTo: WifiLink? = null
    private var expiry: Job? = null
    private var multicastRelease: Job? = null
    private var started = false

    override val state: StateFlow<PairingState> = pairing.asStateFlow()

    override val overview: StateFlow<LinkOverview> = combine(
        server,
        wifi.current,
        pcs,
        connected,
        beacon.state,
    ) { server, link, pcs, connected, beacon ->
        LinkOverview(
            server = server,
            network = link?.network,
            pcs = pcs.map { PcLink(it, connectionOf(it, connected, link)) },
            beacon = beacon,
        )
    }.stateIn(scope, SharingStarted.Eagerly, LinkOverview(pcs = pcs.value.map(::waiting)))

    override val phoneName: String get() = profile.name
    override val appVersion: String get() = profile.appVersion

    // Idempotente: lo llaman el servicio y la app al abrir.
    fun start() {
        synchronized(this) {
            if (started) return
            started = true
        }
        scope.launch {
            combine(wifi.current, pcs, pending, connected) { link, pcs, pending, connected ->
                Inputs(link, pcs, pending, connected)
            }.collect(::reconcile)
        }
        scope.launch {
            // Batería: solo cuando cambia de verdad, y agrupando ráfagas.
            battery.state.filterNotNull().distinctUntilChanged()
                .debounce(Protocol.COALESCE_MILLIS)
                .collect { running?.broadcast(Types.BATTERY_STATE, bodyOf(it)) }
        }
        relays.forEach { relay ->
            relay.start(scope) { build -> running?.broadcastEach(build) }
        }
        scope.launch {
            beacon.state.drop(1).distinctUntilChanged().collect { state ->
                val info = PresenceInfo(state == BeaconState.ADVERTISING)
                running?.broadcast(Types.PRESENCE_STATE, bodyOf(info))
            }
        }
    }

    private class Inputs(
        val link: WifiLink?,
        val pcs: List<PairedPc>,
        val pending: Pending?,
        val connected: Set<String>,
    )

    // Abre, mueve o cierra el servidor según la red, las PCs y el QR en curso.
    private fun reconcile(inputs: Inputs) {
        val link = inputs.link
        val anyAllowed = inputs.pcs.any {
            it.autoReconnect && NetworkPolicy.allows(it, link?.network)
        }
        val wanted = anyAllowed || inputs.pending != null || inputs.connected.isNotEmpty()
        when {
            link == null -> stopServer(ServerState.NoWifi)
            inputs.pcs.isEmpty() && inputs.pending == null -> stopServer(ServerState.NoPcs)
            !wanted -> stopServer(ServerState.NoAllowedNetwork)
            boundTo?.address != link.address || running == null -> restartServer(link)
        }
        boundTo = if (running != null) link else null
        closeDisallowed(inputs)
        updateBeacon(inputs.pcs)
    }

    // Una PC que ya no tiene permitida esta red (o que se olvidó) no sigue conectada.
    private fun closeDisallowed(inputs: Inputs) {
        val server = running ?: return
        val network = inputs.link?.network
        inputs.connected.forEach { fingerprint ->
            val pc = inputs.pcs.firstOrNull { it.fingerprint == fingerprint }
            when {
                pc == null -> server.close(fingerprint, Reasons.UNPAIRED)
                fingerprint in qrSessions.value -> Unit
                !NetworkPolicy.allows(pc, network) ->
                    server.close(fingerprint, Reasons.NETWORK_NOT_ALLOWED)
            }
        }
    }

    private fun restartServer(link: WifiLink) {
        stopServer(null)
        val server = LinkServer(identity, this, scope, log)
        val port = try {
            server.start(link.address)
        } catch (error: IOException) {
            log.log("no se pudo abrir el servidor: ${error.message}")
            this.server.value = ServerState.Failed
            return
        }
        running = server
        this.server.value = ServerState.Listening("${link.address.hostAddress}:$port")
        startResponder(link)
        holdMulticast(JOIN_MULTICAST_MILLIS)
    }

    private fun startResponder(link: WifiLink) {
        val responder = DiscoveryResponder(
            phoneShortId = Fingerprints.shortId(phoneFingerprint),
            pendingPc = { pending.value?.pcFingerprint?.let(Fingerprints::shortId) },
            tcpPort = { running?.port ?: 0 },
            scope = scope,
            log = log,
        )
        try {
            responder.start(link.openUdp())
            this.responder = responder
        } catch (error: IOException) {
            // Sin sondeo UDP la PC aún llega por la última IP o el barrido.
            log.log("descubrimiento UDP no disponible: ${error.message}")
        }
    }

    private fun stopServer(state: ServerState?) {
        running?.stop(Reasons.LEFT_NETWORK)
        running = null
        responder?.stop()
        responder = null
        multicastRelease?.cancel()
        multicast.release()
        state?.let { server.value = it }
    }

    private fun updateBeacon(pcs: List<PairedPc>) {
        if (running != null && pcs.isNotEmpty()) beacon.start(presenceKey) else beacon.stop()
    }

    // Escuchar difusión solo por un rato: al unirse a la red y mientras hay un QR en curso.
    private fun holdMulticast(millis: Long) {
        multicast.acquire()
        multicastRelease?.cancel()
        multicastRelease = scope.launch {
            delay(millis)
            // Si hay un QR en curso, se espera a que termine.
            pending.first { it == null }
            multicast.release()
        }
    }

    // ── PairingRepository ──────────────────────────────────────────────────────────────────

    override suspend fun pair(code: String) {
        val parsed = PairingCode.parse(code)
        if (parsed == null) {
            pairing.value = PairingState.Missed(MissReason.INVALID_CODE)
            return
        }
        val expiresAt = clock.nowMillis() + PENDING_MILLIS
        pending.value = Pending(parsed.pcFingerprint, parsed.secret, expiresAt)
        pairing.value = PairingState.Linking(null)
        holdMulticast(PENDING_MILLIS)
        expiry?.cancel()
        expiry = scope.launch {
            delay(PENDING_MILLIS)
            if (pending.value?.expiresAt == expiresAt) {
                pending.value = null
                pairing.value = PairingState.Missed(MissReason.NOT_FOUND)
            }
        }
    }

    override fun reset() {
        expiry?.cancel()
        pending.value = null
        pairing.value = PairingState.Scanning
    }

    // ── PhoneHost: lo que pregunta el servidor ────────────────────────────────────────────

    private fun livePending(pcFingerprint: String): Pending? =
        pending.value?.takeIf {
            it.pcFingerprint == pcFingerprint && clock.nowMillis() < it.expiresAt
        }

    private fun pc(fingerprint: String) = pcs.value.firstOrNull { it.fingerprint == fingerprint }

    override fun admits(pcFingerprint: String): Boolean =
        livePending(pcFingerprint) != null || pc(pcFingerprint) != null

    override fun admission(pcFingerprint: String): Admission {
        livePending(pcFingerprint)?.let { return Admission.Pair(it.secret) }
        val pc = pc(pcFingerprint) ?: return Admission.Refuse(Reasons.UNPAIRED)
        return when {
            !pc.autoReconnect -> Admission.Refuse(Reasons.SCAN_REQUIRED)
            !NetworkPolicy.allows(pc, wifi.current.value?.network) ->
                Admission.Refuse(Reasons.NETWORK_NOT_ALLOWED)
            else -> Admission.Session
        }
    }

    override fun onPairingStarted(pcFingerprint: String, hello: Hello) {
        pairing.value = PairingState.Linking(Device(hello.name, platformOf(hello.os)))
    }

    override fun completePairing(pcFingerprint: String, hello: Hello): Boolean {
        if (livePending(pcFingerprint) == null) return false
        val network = wifi.current.value?.network
        updatePcs { list ->
            val existing = list.firstOrNull { it.fingerprint == pcFingerprint }
            val base = existing?.copy(name = hello.name, platform = platformOf(hello.os))
                ?: PairedPc(pcFingerprint, hello.name, platformOf(hello.os))
            // La red donde se vinculó queda permitida: aquí se reconectará sola.
            val pc = NetworkPolicy.withNetwork(base, network)
            list.filterNot { it.fingerprint == pcFingerprint } + pc
        }
        qrSessions.update { it + pcFingerprint }
        expiry?.cancel()
        pending.value = null
        pairing.value = PairingState.Linked(Device(hello.name, platformOf(hello.os)))
        return true
    }

    override fun onPairingFailed(pcFingerprint: String) {
        expiry?.cancel()
        pending.value = null
        pairing.value = PairingState.Missed(MissReason.BAD_PROOF)
    }

    override fun autoReconnect(pcFingerprint: String): Boolean =
        pc(pcFingerprint)?.autoReconnect ?: true

    override fun presenceKey(): String = Base64.getEncoder().encodeToString(presenceKey)

    override fun beaconActive(): Boolean = beacon.state.value == BeaconState.ADVERTISING

    override fun battery(): BatteryBody? = battery.state.value

    override fun topics(): List<String> =
        listOf(Protocol.TOPIC_BATTERY) + relays.mapNotNull { it.topic }

    override fun opening(memo: MutableSet<String>): List<Outgoing> =
        relays.flatMap { it.opening(memo) }

    override fun order(
        pcFingerprint: String,
        envelope: Envelope,
        respond: (JsonObject) -> Unit,
    ): Boolean {
        val relay = relays.firstOrNull { it.handles(envelope.type) } ?: return false
        scope.launch {
            val body = try {
                relay.handle(envelope.type, envelope.body)
            } catch (error: IOException) {
                log.log("la orden ${envelope.type} falló: ${error.message}")
                failure(Errors.FAILED)
            } catch (error: SecurityException) {
                log.log("la orden ${envelope.type} no tiene permiso: ${error.message}")
                failure(Errors.NO_ACCESS)
            }
            respond(body)
        }
        return true
    }

    override fun onActivity() = beacon.refresh()

    override fun onSessionsChanged(connected: Set<String>) {
        // Solo las que se cerraron dejan de contar como sesión por QR; una recién emparejada
        // todavía no aparece como conectada.
        val closed = this.connected.value - connected
        // Antes de publicar: la sesión nueva manda la batería justo después.
        battery.setActive(connected.isNotEmpty())
        relays.forEach { it.setActive(connected.isNotEmpty()) }
        this.connected.value = connected
        qrSessions.update { it - closed }
    }

    override fun onRevokedByPc(pcFingerprint: String) = removePc(pcFingerprint)

    // ── LinkRepository: ajustes de cada PC ────────────────────────────────────────────────

    override fun setAutoReconnect(fingerprint: String, enabled: Boolean) {
        updatePc(fingerprint) { it.copy(autoReconnect = enabled) }
        running?.refreshWelcome()
    }

    override fun allowCurrentNetwork(fingerprint: String) {
        val network = wifi.current.value?.network
        updatePc(fingerprint) { NetworkPolicy.withNetwork(it, network) }
    }

    override fun removeNetwork(fingerprint: String, ssid: String) {
        updatePc(fingerprint) { pc ->
            pc.copy(allowedNetworks = pc.allowedNetworks.filterNot { it.ssid == ssid })
        }
    }

    override fun pinAccessPoint(fingerprint: String, ssid: String, pinned: Boolean) {
        val current = wifi.current.value?.network
        val bssid = current?.bssid?.takeIf { current.ssid == ssid }
        if (pinned && bssid == null) return
        updatePc(fingerprint) { pc ->
            pc.copy(
                allowedNetworks = pc.allowedNetworks.map { network ->
                    when {
                        network.ssid != ssid -> network
                        pinned && bssid != null -> network.copy(bssids = network.bssids + bssid)
                        else -> network.copy(bssids = emptySet())
                    }
                },
            )
        }
    }

    override fun forget(fingerprint: String) {
        running?.revoke(fingerprint)
        removePc(fingerprint)
    }

    override fun refreshEnvironment() {
        wifi.refresh()
        beacon.stop()
        updateBeacon(pcs.value)
    }

    // ── Persistencia ──────────────────────────────────────────────────────────────────────

    private fun removePc(fingerprint: String) {
        updatePcs { list -> list.filterNot { it.fingerprint == fingerprint } }
        // Llave nueva: la PC olvidada ya no puede reconocer al celular por Bluetooth.
        presenceKey = store.rotatePresenceKey()
        if (running != null && pcs.value.isNotEmpty()) {
            beacon.stop()
            beacon.start(presenceKey)
        }
        running?.refreshWelcome()
    }

    private fun updatePc(fingerprint: String, change: (PairedPc) -> PairedPc) =
        updatePcs { list -> list.map { if (it.fingerprint == fingerprint) change(it) else it } }

    private fun updatePcs(change: (List<PairedPc>) -> List<PairedPc>) {
        synchronized(saveLock) {
            val next = change(pcs.value)
            try {
                store.savePcs(next)
            } catch (error: IOException) {
                // Sigue funcionando en memoria; se pierde al cerrar la app.
                log.log("no se pudo guardar: ${error.message}")
            }
            pcs.value = next
        }
    }

    private fun loadPcs(): List<PairedPc> = try {
        store.loadPcs()
    } catch (error: IOException) {
        // Un archivo dañado no debe impedir abrir la app: se empieza de cero.
        log.log("no se pudieron leer las PCs: ${error.message}")
        emptyList()
    }

    private fun connectionOf(pc: PairedPc, connected: Set<String>, link: WifiLink?) = when {
        pc.fingerprint in connected -> PcConnection.CONNECTED
        !pc.autoReconnect -> PcConnection.NEEDS_QR
        !NetworkPolicy.allows(pc, link?.network) -> PcConnection.NETWORK_NOT_ALLOWED
        else -> PcConnection.WAITING
    }

    private fun waiting(pc: PairedPc) = PcLink(pc, PcConnection.WAITING)

    private companion object {
        // Lo que vive un QR escaneado esperando a su PC (lo mismo que vive en la PC).
        const val PENDING_MILLIS = 60_000L
        // Tras unirse a una red, un rato para que la PC lo encuentre por difusión.
        const val JOIN_MULTICAST_MILLIS = 120_000L
    }
}
