// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.hub.android

import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.mexadev.kinlo.KinloApplication
import com.mexadev.kinlo.data.hub.NotificationSource
import com.mexadev.kinlo.domain.messages.ReplyBook
import com.mexadev.kinlo.domain.messages.SendError
import com.mexadev.kinlo.domain.messages.SendOutcome
import com.mexadev.kinlo.domain.notify.FeedChange
import com.mexadev.kinlo.domain.notify.NotificationBook
import com.mexadev.kinlo.domain.notify.NotificationMedia
import com.mexadev.kinlo.domain.notify.PhoneNotification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private const val TAG = "Kinlo"

// Las notificaciones del celular a través del lector que Android conecta cuando la persona le da
// permiso a Kinlo. Mientras no hay PCs conectadas, cada aviso de Android se descarta al llegar:
// no se lee ni se guarda nada.
class AndroidNotificationSource(
    private val context: Context,
    private val replies: ReplyBook<ReplyHandle>,
    private val scope: CoroutineScope,
) : NotificationSource {
    private val mediaStore = NotificationMediaStore(context)
    private val reader = NotificationReader(context, mediaStore)
    private val book = NotificationBook(context.packageName)
    private val lock = Any()
    private val accessState = MutableStateFlow(false)
    private val feed = MutableSharedFlow<FeedChange>(extraBufferCapacity = FEED_BUFFER)

    // Leer una notificación (su foto, sus mensajes) se hace fuera del hilo principal, una a la
    // vez y en el orden en que Android las avisa.
    @OptIn(ExperimentalCoroutinesApi::class)
    private val worker = Dispatchers.Default.limitedParallelism(1)

    @Volatile
    private var listener: NotificationListenerService? = null

    @Volatile
    private var sharing = false

    override val access: StateFlow<Boolean> = accessState.asStateFlow()
    override val changes: SharedFlow<FeedChange> = feed.asSharedFlow()

    fun attach(service: NotificationListenerService) {
        listener = service
        accessState.value = true
        if (sharing) scope.launch(worker) { reload() }
    }

    fun detach(service: NotificationListenerService) {
        if (listener !== service) return
        listener = null
        accessState.value = false
        synchronized(lock) { book.reset(emptyList()) }
        mediaStore.clear()
    }

    fun onPosted(sbn: StatusBarNotification, ranking: NotificationListenerService.RankingMap?) {
        if (!sharing) return
        scope.launch(worker) {
            val read = read(sbn, ranking) ?: return@launch
            val (changes, activeIds) = synchronized(lock) {
                book.posted(read) to book.activeMediaIds()
            }
            mediaStore.retain(activeIds)
            changes.forEach(feed::tryEmit)
        }
    }

    fun onRemoved(sbn: StatusBarNotification) {
        if (!sharing) return
        scope.launch(worker) {
            val (changes, activeIds) = synchronized(lock) {
                book.removed(sbn.key) to book.activeMediaIds()
            }
            mediaStore.retain(activeIds)
            changes.forEach(feed::tryEmit)
        }
    }

    override fun setSharing(active: Boolean) {
        if (active == sharing) return
        sharing = active
        if (active) {
            reload()
        } else {
            synchronized(lock) { book.reset(emptyList()) }
            mediaStore.clear()
        }
    }

    override fun snapshot(): List<PhoneNotification> = synchronized(lock) { book.snapshot() }

    override fun media(id: String, full: Boolean): NotificationMedia? = mediaStore.get(id, full)

    override fun dismiss(keys: List<String>) {
        val service = listener ?: return
        try {
            service.cancelNotifications(keys.toTypedArray())
        } catch (error: SecurityException) {
            Log.i(TAG, "no se pudo descartar: ${error.message}")
        }
    }

    override fun reply(key: String, text: String): SendOutcome {
        val service = listener ?: return SendOutcome.Failed(SendError.NO_ACCESS)
        val sbn = try {
            service.getActiveNotifications(arrayOf(key))?.firstOrNull()
        } catch (error: SecurityException) {
            Log.i(TAG, "no se pudo leer la notificación a responder: ${error.message}")
            null
        } ?: return SendOutcome.Failed(SendError.NOT_FOUND)
        val handle = reader.replyOf(sbn.notification)
            ?: return SendOutcome.Failed(SendError.CANNOT_REPLY)
        return if (handle.send(context, text)) {
            SendOutcome.Sent
        } else {
            SendOutcome.Failed(SendError.FAILED)
        }
    }

    // Lee de nuevo todo lo activo: es la foto que reciben las PCs al conectarse.
    private fun reload() {
        val service = listener
        val active = try {
            service?.activeNotifications.orEmpty().toList()
        } catch (error: SecurityException) {
            Log.i(TAG, "el lector de notificaciones aún no está listo: ${error.message}")
            emptyList()
        }
        val ranking = service?.let(::rankingOf)
        val items = active.mapNotNull { read(it, ranking) }
        val activeIds = synchronized(lock) {
            book.reset(items)
            book.activeMediaIds()
        }
        mediaStore.retain(activeIds)
    }

    private fun rankingOf(service: NotificationListenerService) = try {
        service.currentRanking
    } catch (error: SecurityException) {
        Log.i(TAG, "sin acceso al orden de notificaciones: ${error.message}")
        null
    }

    private fun read(
        sbn: StatusBarNotification,
        map: NotificationListenerService.RankingMap?,
    ): PhoneNotification? {
        val ranking = NotificationListenerService.Ranking()
        val ranked = map?.getRanking(sbn.key, ranking) == true
        val read = try {
            reader.read(sbn, if (ranked) ranking else null)
        } catch (error: RuntimeException) {
            // Una app con una notificación rara no debe tumbar a las demás.
            Log.i(TAG, "no se pudo leer una notificación de ${sbn.packageName}: ${error.message}")
            return null
        }
        if (read.reply != null && read.conversation != null) {
            replies.remember(read.conversation, read.reply)
        }
        return read.item
    }

    private companion object {
        const val FEED_BUFFER = 256
    }
}

// El lector que Android conecta cuando la persona le da a Kinlo acceso a las notificaciones. No
// guarda nada: le pasa los avisos a la fuente, que decide si alguien los necesita.
class KinloNotificationListener : NotificationListenerService() {
    private val source: AndroidNotificationSource
        get() = (application as KinloApplication).container.notificationSource

    override fun onListenerConnected() = source.attach(this)

    override fun onListenerDisconnected() {
        source.detach(this)
        // Android lo suelta a veces para ahorrar memoria; se pide de vuelta.
        requestRebind(ComponentName(this, KinloNotificationListener::class.java))
    }

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap?) =
        source.onPosted(sbn, rankingMap)

    // Android llama a las otras variantes y por omisión terminan aquí.
    override fun onNotificationRemoved(sbn: StatusBarNotification) = source.onRemoved(sbn)
}
