// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.link.android

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertisingSet
import android.bluetooth.le.AdvertisingSetCallback
import android.bluetooth.le.AdvertisingSetParameters
import android.bluetooth.le.BluetoothLeAdvertiser
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.ParcelUuid
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import androidx.core.content.ContextCompat
import com.mexadev.kinlo.data.link.BatterySource
import com.mexadev.kinlo.data.link.MulticastGuard
import com.mexadev.kinlo.data.link.PresenceBeacon
import com.mexadev.kinlo.data.link.WifiLink
import com.mexadev.kinlo.data.link.WifiSource
import com.mexadev.kinlo.data.link.protocol.BatteryBody
import com.mexadev.kinlo.data.link.protocol.Protocol
import com.mexadev.kinlo.data.link.server.LinkLog
import com.mexadev.kinlo.data.link.tls.TlsIdentity
import com.mexadev.kinlo.domain.Clock
import com.mexadev.kinlo.domain.link.BeaconState
import com.mexadev.kinlo.domain.link.PresenceToken
import com.mexadev.kinlo.domain.link.WifiNetwork
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.math.BigInteger
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Date
import java.util.UUID
import javax.security.auth.x500.X500Principal

private const val TAG = "Kinlo"

val AndroidLinkLog = LinkLog { Log.i(TAG, it) }

// La identidad del celular: la llave vive en el Android Keystore y nunca sale de él.
class AndroidKeystoreIdentity private constructor(
    override val certificate: X509Certificate,
    override val privateKey: PrivateKey,
) : TlsIdentity {
    companion object {
        private const val KEYSTORE = "AndroidKeyStore"
        private const val ALIAS = "kinlo-identity"
        private const val CURVE = "secp256r1"
        private const val SUBJECT = "CN=kinlo-android"
        // Fechas fijas: la validez se ignora (lo que cuenta es la huella fijada).
        private const val NOT_BEFORE_MILLIS = 1_767_225_600_000L
        private const val NOT_AFTER_MILLIS = 4_922_899_200_000L

        fun loadOrCreate(): AndroidKeystoreIdentity {
            val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
            if (!keyStore.containsAlias(ALIAS)) generate()
            val certificate = keyStore.getCertificate(ALIAS) as X509Certificate
            val key = keyStore.getKey(ALIAS, null) as PrivateKey
            return AndroidKeystoreIdentity(certificate, key)
        }

        private fun generate() {
            val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(ECGenParameterSpec(CURVE))
                .setDigests(
                    KeyProperties.DIGEST_NONE,
                    KeyProperties.DIGEST_SHA256,
                    KeyProperties.DIGEST_SHA384,
                    KeyProperties.DIGEST_SHA512,
                )
                .setCertificateSubject(X500Principal(SUBJECT))
                .setCertificateSerialNumber(BigInteger.ONE)
                .setCertificateNotBefore(Date(NOT_BEFORE_MILLIS))
                .setCertificateNotAfter(Date(NOT_AFTER_MILLIS))
                .build()
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, KEYSTORE).run {
                initialize(spec)
                generateKeyPair()
            }
        }
    }
}

// El Wi-Fi actual. Con permiso de ubicación (y la ubicación encendida) también su nombre y punto
// de acceso; sin él, solo la dirección.
class AndroidWifiSource(context: Context) : WifiSource {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val link = MutableStateFlow<WifiLink?>(null)
    private var callback: ConnectivityManager.NetworkCallback? = null

    override val current: StateFlow<WifiLink?> = link.asStateFlow()

    fun start() = register()

    override fun refresh() {
        callback?.let(connectivity::unregisterNetworkCallback)
        callback = null
        register()
    }

    private fun register() {
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
        val callback = WifiCallback()
        connectivity.registerNetworkCallback(request, callback)
        this.callback = callback
    }

    private inner class WifiCallback :
        ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
        private var capabilities: NetworkCapabilities? = null
        private var properties: LinkProperties? = null

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            capabilities = caps
            publish(network)
        }

        override fun onLinkPropertiesChanged(network: Network, props: LinkProperties) {
            properties = props
            publish(network)
        }

        override fun onLost(network: Network) {
            link.value = null
        }

        private fun publish(network: Network) {
            val address = properties?.linkAddresses
                ?.map { it.address }
                ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                ?: return
            val info = capabilities?.transportInfo as? WifiInfo
            val ssid = info?.ssid?.removeSurrounding("\"")
                ?.takeUnless { it.isBlank() || it == WifiManager.UNKNOWN_SSID }
            val bssid = info?.bssid?.takeUnless { it == UNKNOWN_BSSID }
            val wifi = WifiNetwork(ssid, bssid)
            // La señal cambia a cada rato y llega aquí: solo se publica si cambió la red.
            val current = link.value
            if (current?.network == wifi && current.address == address) return
            link.value = WifiLink(wifi, address) { udpOn(network) }
        }
    }

    // Socket UDP atado a la red Wi-Fi: los sondeos nunca se atienden por datos móviles.
    private fun udpOn(network: Network): DatagramSocket = DatagramSocket(null).apply {
        reuseAddress = true
        broadcast = true
        network.bindSocket(this)
        bind(InetSocketAddress(Protocol.PORT))
    }

    private companion object {
        const val UNKNOWN_BSSID = "02:00:00:00:00:00"
    }
}

class AndroidBatterySource(private val context: Context) : BatterySource {
    private val battery = MutableStateFlow<BatteryBody?>(null)
    private var receiver: BroadcastReceiver? = null

    override val state: StateFlow<BatteryBody?> = battery.asStateFlow()

    @Synchronized
    override fun setActive(active: Boolean) {
        when {
            active && receiver == null -> listen()
            !active && receiver != null -> {
                receiver?.let(context::unregisterReceiver)
                receiver = null
            }
        }
    }

    private fun listen() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = read(intent)
        }
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        // Es un aviso pegajoso: registrarse devuelve el estado actual al instante.
        val flags = ContextCompat.RECEIVER_NOT_EXPORTED
        ContextCompat.registerReceiver(context, receiver, filter, flags)?.let(::read)
        this.receiver = receiver
    }

    private fun read(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level < 0 || scale <= 0) return
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        battery.value = BatteryBody(level * PERCENT / scale, charging)
    }

    private companion object {
        const val PERCENT = 100
    }
}

// Señal BLE de presencia: anuncio no conectable, de bajo consumo, con el token de 8 bytes. El
// token se renueva cuando el celular ya está despierto (cada latido), sin alarmas propias.
class BlePresenceBeacon(private val context: Context, private val clock: Clock) : PresenceBeacon {
    private val beacon = MutableStateFlow(BeaconState.IDLE)
    private var key: ByteArray? = null
    private var set: AdvertisingSet? = null
    private var advertiser: BluetoothLeAdvertiser? = null
    private var window = -1L

    override val state: StateFlow<BeaconState> = beacon.asStateFlow()

    private val callback = object : AdvertisingSetCallback() {
        override fun onAdvertisingSetStarted(set: AdvertisingSet?, txPower: Int, status: Int) {
            this@BlePresenceBeacon.set = set
            beacon.value = when (status) {
                ADVERTISE_SUCCESS -> BeaconState.ADVERTISING
                else -> BeaconState.UNSUPPORTED
            }
        }

        override fun onAdvertisingSetStopped(set: AdvertisingSet?) {
            this@BlePresenceBeacon.set = null
        }
    }

    // Si el Bluetooth se apaga o se enciende desde los ajustes rápidos, la señal lo sigue sola.
    private val adapterWatcher = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val adapterState = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)
            onAdapterState(adapterState)
        }
    }

    init {
        ContextCompat.registerReceiver(
            context,
            adapterWatcher,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    @Synchronized
    private fun onAdapterState(adapterState: Int) {
        val key = key ?: return
        when (adapterState) {
            BluetoothAdapter.STATE_ON -> if (beacon.value == BeaconState.BLUETOOTH_OFF) restart(key)
            BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> {
                advertiser = null
                set = null
                beacon.value = BeaconState.BLUETOOTH_OFF
            }
        }
    }

    // Sin resultado inmediato, el sistema lo confirma en el callback (que puede llegar antes de
    // que esto termine, por eso no se pisa el estado).
    private fun restart(key: ByteArray) {
        beacon.value = BeaconState.IDLE
        val failed = try {
            begin(key)
        } catch (_: SecurityException) {
            BeaconState.NO_PERMISSION
        }
        failed?.let { beacon.value = it }
    }

    @Synchronized
    override fun start(key: ByteArray) {
        val running = beacon.value == BeaconState.ADVERTISING || advertiser != null
        if (running && this.key?.contentEquals(key) == true) return
        stop()
        this.key = key
        restart(key)
    }

    private fun begin(key: ByteArray): BeaconState? {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.BLUETOOTH_ADVERTISE,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return BeaconState.NO_PERMISSION
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
            ?: return BeaconState.UNSUPPORTED
        if (!adapter.isEnabled) return BeaconState.BLUETOOTH_OFF
        val advertiser = adapter.bluetoothLeAdvertiser ?: return BeaconState.UNSUPPORTED
        val parameters = AdvertisingSetParameters.Builder()
            .setLegacyMode(true)
            .setConnectable(false)
            .setScannable(false)
            .setInterval(AdvertisingSetParameters.INTERVAL_HIGH)
            .setTxPowerLevel(AdvertisingSetParameters.TX_POWER_MEDIUM)
            .build()
        window = currentWindow()
        this.advertiser = advertiser
        advertiser.startAdvertisingSet(parameters, data(key, window), null, null, null, callback)
        return null
    }

    @Synchronized
    override fun refresh() {
        val key = key ?: return
        val set = set ?: return
        val now = currentWindow()
        if (now == window) return
        window = now
        try {
            set.setAdvertisingData(data(key, now))
        } catch (error: SecurityException) {
            Log.i(TAG, "BLE: sin permiso para renovar el token: ${error.message}")
        }
    }

    @Synchronized
    override fun stop() {
        try {
            advertiser?.stopAdvertisingSet(callback)
        } catch (error: SecurityException) {
            Log.i(TAG, "BLE: sin permiso para detener: ${error.message}")
        }
        advertiser = null
        set = null
        key = null
        beacon.value = BeaconState.IDLE
    }

    private fun currentWindow() = PresenceToken.windowOf(clock.nowMillis() / MILLIS)

    private fun data(key: ByteArray, window: Long): AdvertiseData = AdvertiseData.Builder()
        .setIncludeDeviceName(false)
        .setIncludeTxPowerLevel(false)
        .addServiceData(SERVICE_UUID, PresenceToken.of(key, window))
        .build()

    private companion object {
        const val MILLIS = 1000L
        val SERVICE_UUID: ParcelUuid =
            ParcelUuid(UUID.fromString("a6c3f1e2-5b7d-4e9a-8c21-3f6e0d9b4a17"))
    }
}

class AndroidMulticastGuard(context: Context) : MulticastGuard {
    private val lock = context.getSystemService(WifiManager::class.java)
        .createMulticastLock(TAG)
        .apply { setReferenceCounted(false) }

    override fun acquire() = lock.acquire()

    override fun release() {
        if (lock.isHeld) lock.release()
    }
}
