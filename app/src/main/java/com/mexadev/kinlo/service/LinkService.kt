// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.service

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.mexadev.kinlo.KinloApplication
import com.mexadev.kinlo.MainActivity
import com.mexadev.kinlo.R
import com.mexadev.kinlo.domain.link.LinkOverview
import com.mexadev.kinlo.domain.link.PcConnection
import com.mexadev.kinlo.domain.link.ServerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

// Mantiene vivo el enlace mientras haya PCs vinculadas. No trabaja por su cuenta: solo le da al
// proceso la prioridad de un servicio en primer plano, que conserva la red aun en Doze. El
// servidor, el Bluetooth y la batería los maneja el coordinador.
class LinkService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        val container = (application as KinloApplication).container
        container.linkCoordinator.start()
        createChannel()
        val started = try {
            startForeground(
                NOTIFICATION_ID,
                notification(container.linkRepository.overview.value),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
            true
        } catch (error: ForegroundServiceStartNotAllowedException) {
            Log.i(TAG, "no se pudo iniciar en primer plano: ${error.message}")
            false
        }
        if (!started) {
            stopSelf()
            return
        }
        scope.launch {
            container.linkRepository.overview
                .map(::summary)
                .distinctUntilChanged()
                .collect { summary ->
                    if (summary.noPcs) {
                        stopSelf()
                        return@collect
                    }
                    val manager = getSystemService(NotificationManager::class.java)
                    manager.notify(NOTIFICATION_ID, build(summary))
                }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private data class Summary(val noPcs: Boolean, val connected: List<String>, val state: Int)

    private fun summary(overview: LinkOverview): Summary {
        val connected = overview.pcs
            .filter { it.connection == PcConnection.CONNECTED }
            .map { it.pc.name }
        val state = when (overview.server) {
            ServerState.NoWifi -> R.string.notification_no_wifi
            ServerState.NoAllowedNetwork -> R.string.notification_network_not_allowed
            ServerState.Failed -> R.string.notification_failed
            ServerState.NoPcs, is ServerState.Listening -> R.string.notification_waiting
        }
        return Summary(overview.pcs.isEmpty(), connected, state)
    }

    private fun notification(overview: LinkOverview) = build(summary(overview))

    private fun build(summary: Summary): Notification {
        val text = when {
            summary.connected.isNotEmpty() ->
                getString(R.string.notification_connected, summary.connected.joinToString())
            else -> getString(summary.state)
        }
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_link)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel),
            NotificationManager.IMPORTANCE_MIN,
        ).apply { setShowBadge(false) }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    companion object {
        private const val TAG = "Kinlo"
        private const val CHANNEL_ID = "link"
        private const val NOTIFICATION_ID = 1

        fun start(context: Context) {
            try {
                val intent = Intent(context, LinkService::class.java)
                ContextCompat.startForegroundService(context, intent)
            } catch (error: IllegalStateException) {
                // Desde segundo plano Android puede negarlo; la app lo intenta de nuevo al abrir.
                Log.i(TAG, "no se pudo iniciar el servicio: ${error.message}")
            }
        }
    }
}

// Al encender el celular o actualizar la app, vuelve a escuchar a las PCs vinculadas.
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val wanted = intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == Intent.ACTION_MY_PACKAGE_REPLACED
        if (!wanted) return
        val container = (context.applicationContext as KinloApplication).container
        if (container.linkRepository.overview.value.pcs.isNotEmpty()) LinkService.start(context)
    }
}
