// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.hub

import com.mexadev.kinlo.data.link.server.Outgoing
import com.mexadev.kinlo.domain.media.Cover
import com.mexadev.kinlo.domain.media.MediaCommand
import com.mexadev.kinlo.domain.media.MediaOutcome
import com.mexadev.kinlo.domain.media.MediaSessionInfo
import com.mexadev.kinlo.domain.media.NowPlaying
import com.mexadev.kinlo.domain.media.OpenOutcome
import com.mexadev.kinlo.domain.media.QueueEntry
import com.mexadev.kinlo.domain.media.RepeatMode
import com.mexadev.kinlo.domain.messages.Channel
import com.mexadev.kinlo.domain.messages.Contact
import com.mexadev.kinlo.domain.messages.SendOutcome
import com.mexadev.kinlo.domain.notify.FeedChange
import com.mexadev.kinlo.domain.notify.NotificationMedia
import com.mexadev.kinlo.domain.notify.PhoneNotification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonObject

// Las notificaciones del celular tal como las entrega Android.
interface NotificationSource {
    // Kinlo tiene permiso de leer notificaciones y Android conectó el lector.
    val access: StateFlow<Boolean>

    // Cambios mientras se comparten.
    val changes: SharedFlow<FeedChange>

    // Sin PCs conectadas no se lee nada: los avisos de Android se ignoran al llegar. Al volver a
    // compartir, se lee de nuevo lo que hay activo.
    fun setSharing(active: Boolean)

    // Lo visible ahora, de la más reciente a la más vieja.
    fun snapshot(): List<PhoneNotification>

    fun dismiss(keys: List<String>)

    fun reply(key: String, text: String): SendOutcome

    // Adjunto de una notificación viva (miniatura o tamaño grande), bajo pedido de la PC.
    fun media(id: String, full: Boolean): NotificationMedia?
}

// La música del celular tal como la cuenta la sesión de medios de Android, de cualquier app.
interface MediaSource {
    // Avisa que algo cambió (canción, pausa, salto, volumen); el estado se lee con `current`.
    // Varios avisos seguidos pueden llegar como uno solo.
    val changes: Flow<Unit>

    // Sin PCs conectadas no se escucha a ninguna app.
    fun setActive(active: Boolean)

    // Lo que suena ahora, con la posición medida en este momento; null si no hay nada.
    fun current(): NowPlaying?

    // Portada de la canción actual si su id coincide.
    fun cover(id: String): Cover?

    // Portada en grande (hasta 640 px), solo bajo pedido con el reproductor completo abierto.
    fun largeCover(id: String): Cover?

    // Ícono PNG de una acción propia de la app, si ya se rasterizó.
    fun actionIcon(id: String): ByteArray?

    fun command(command: MediaCommand): MediaOutcome

    fun seek(positionMs: Long): MediaOutcome

    fun volume(percent: Int): MediaOutcome

    fun like(liked: Boolean): MediaOutcome

    fun customAction(id: String): MediaOutcome

    fun shuffle(on: Boolean): MediaOutcome

    fun repeat(mode: RepeatMode): MediaOutcome

    fun speed(rate: Float): MediaOutcome

    fun queue(): List<QueueEntry>

    fun skipTo(queueId: Long): MediaOutcome

    fun sessions(): List<MediaSessionInfo>

    fun useSession(app: String): MediaOutcome

    fun openApp(): OpenOutcome
}

// Nombre, ícono y color de una app instalada.
class AppInfo(val app: String, val name: String, val icon: ByteArray?, val tint: Int?)

interface AppCatalog {
    fun app(packageName: String): AppInfo?
}

interface ContactsSource {
    fun hasAccess(): Boolean

    fun contacts(limit: Int): List<Contact>
}

// Un canal instalado en el celular. `ready` es falso si le falta un permiso.
class ChannelInfo(val channel: Channel, val app: String, val ready: Boolean)

interface MessageSender {
    fun channels(): List<ChannelInfo>

    // Canales donde ese contacto tiene un chat que se responde sin tocar el celular.
    fun direct(numbers: List<String>, name: String?): Set<Channel>

    suspend fun send(channel: Channel, to: String, text: String, name: String?): SendOutcome
}

// Algo que el celular comparte con sus PCs además del enlace: un tema con su foto inicial, sus
// avisos y sus órdenes.
interface Relay {
    // Tema que se anuncia en `sys.welcome`, si tiene.
    val topic: String?

    // Empieza a escuchar a su fuente y manda los cambios por `out`.
    fun start(scope: CoroutineScope, out: Broadcaster)

    // Hay o no alguna PC conectada: sin ninguna, no se trabaja.
    fun setActive(active: Boolean)

    // Lo que una sesión recién abierta recibe.
    fun opening(memo: MutableSet<String>): List<Outgoing>

    fun handles(type: String): Boolean

    // Cuerpo de `sys.result` para una orden que `handles` aceptó.
    suspend fun handle(type: String, body: JsonObject): JsonObject
}

// Manda algo a cada PC conectada; cada una lo arma con lo que ya sabe.
fun interface Broadcaster {
    fun send(build: (memo: MutableSet<String>) -> List<Outgoing>)
}
