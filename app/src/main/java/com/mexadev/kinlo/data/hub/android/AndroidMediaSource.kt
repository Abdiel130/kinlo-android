// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.hub.android

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.Bitmap
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.Rating
import android.media.VolumeProvider
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.scale
import com.mexadev.kinlo.R
import com.mexadev.kinlo.data.hub.MediaSource
import com.mexadev.kinlo.domain.media.Cover
import com.mexadev.kinlo.domain.media.MediaCommand
import com.mexadev.kinlo.domain.media.MediaError
import com.mexadev.kinlo.domain.media.MediaOutcome
import com.mexadev.kinlo.domain.media.MediaSessionInfo
import com.mexadev.kinlo.domain.media.NowPlaying
import com.mexadev.kinlo.domain.media.OpenDelivery
import com.mexadev.kinlo.domain.media.OpenOutcome
import com.mexadev.kinlo.domain.media.QueueEntry
import com.mexadev.kinlo.domain.media.RepeatMode
import com.mexadev.kinlo.domain.media.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.CRC32
import kotlin.math.roundToInt

private const val TAG = "Kinlo"

// La música del celular a través de la sesión de medios de Android: sirve con cualquier app que
// la publique (Spotify, YouTube Music, podcasts…). Android solo la entrega a quien tiene acceso a
// las notificaciones, el mismo permiso que ya usa Kinlo.
//
// Todo es por avisos: Android llama cuando cambia la canción, la pausa, la salida o el volumen, y
// aquí no hay temporizadores ni consultas periódicas. Sin PCs conectadas no se escucha a nadie.
class AndroidMediaSource(
    private val context: Context,
    // Si el lector de notificaciones está conectado; sin él, Android no deja ver la música.
    private val access: StateFlow<Boolean>,
    scope: CoroutineScope,
) : MediaSource {
    private val manager = context.getSystemService(MediaSessionManager::class.java)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val extras = MediaExtras(context, audio)
    private val listener = ComponentName(context, KinloNotificationListener::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val requests = AtomicInteger()
    private val pulses = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    // Solo se tocan en el hilo principal.
    private var active = false
    private var watched: List<MediaController> = emptyList()
    private var listening = false
    private var lastVolume = -1

    // App elegida a mano desde la PC; null vuelve a elegir la que suena.
    @Volatile
    private var preferredApp: String? = null

    // La portada de la canción actual ya comprimida: se arma una vez por canción.
    @Volatile
    private var cached: Pair<String, Cover>? = null

    override val changes: Flow<Unit> = pulses.asSharedFlow()

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener {
        watch(it.orEmpty())
        pulse()
    }

    private val controllerCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = pulse()

        override fun onMetadataChanged(metadata: MediaMetadata?) = pulse()

        override fun onAudioInfoChanged(info: MediaController.PlaybackInfo) = pulse()

        override fun onQueueChanged(queue: MutableList<MediaSession.QueueItem>?) = pulse()

        override fun onExtrasChanged(extras: Bundle?) = pulse()

        override fun onSessionDestroyed() = pulse()
    }

    private val audioDevicesCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = pulse()

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = pulse()
    }

    // El volumen del celular no tiene un aviso público propio: se escucha el que manda el
    // sistema al moverlo y, por si una versión de Android no lo manda, el cambio en Settings
    // donde se guarda. Solo pasa al mover el volumen y se ignora si el valor no cambió.
    private val volumeObserver = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) = volumeMoved()
    }
    private val volumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = volumeMoved()
    }

    private fun volumeMoved() {
        val volume = deviceVolume()
        if (volume == lastVolume) return
        lastVolume = volume
        pulse()
    }

    init {
        // Si el permiso llega (o se va) con PCs conectadas, se vuelve a escuchar.
        scope.launch {
            access.drop(1).distinctUntilChanged().collect {
                main.post { if (active) restart() }
            }
        }
    }

    override fun setActive(active: Boolean) {
        main.post {
            if (this.active == active) return@post
            this.active = active
            if (active) listen() else stop()
        }
    }

    override fun current(): NowPlaying? {
        val all = loadedSessions()
        val controller = pick(all) ?: return null
        val metadata = controller.metadata ?: return null
        val state = controller.playbackState
        val title = titleOf(metadata) ?: return null
        val now = SystemClock.elapsedRealtime()
        val cover = coverOf(controller.packageName, title, metadata)
        val actions = state?.actions ?: 0L
        val ratingType = controller.ratingType
        return NowPlaying(
            app = controller.packageName,
            track = Track(
                title = title,
                artists = artistsOf(metadata),
                album = metadata.text(MediaMetadata.METADATA_KEY_ALBUM).orEmpty(),
                durationMs = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION)
                    .coerceAtLeast(0),
                coverId = cover?.id,
            ),
            positionMs = positionOf(state, now),
            measuredAt = now,
            // Cargando no cuenta: la PC no debe avanzar el tiempo mientras no suena.
            playing = state?.state == PlaybackState.STATE_PLAYING,
            speed = state?.playbackSpeed?.takeIf { it > 0f } ?: 1f,
            volume = volumeOf(controller),
            canSeek = actions and PlaybackState.ACTION_SEEK_TO != 0L,
            canNext = actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L,
            canPrevious = actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L,
            canLike = ratingType in LIKE_RATINGS,
            liked = likedOf(metadata),
            canSpeed = actions and PlaybackState.ACTION_SET_PLAYBACK_SPEED != 0L,
            actions = extras.actionsOf(controller, state),
            output = extras.outputOf(controller),
            hasQueue = extras.hasQueue(controller),
            sessions = all.size,
        )
    }

    override fun cover(id: String): Cover? = cached?.second?.takeIf { it.id == id }

    override fun largeCover(id: String): Cover? {
        if (cached?.second?.id != id) return null
        val controller = pick(loadedSessions()) ?: return null
        val metadata = controller.metadata ?: return null
        val bitmap = artBitmap(metadata) ?: return null
        return try {
            Cover(id, encodeJpeg(bitmap, LARGE_COVER_SIDE_PX, LARGE_COVER_QUALITY))
        } catch (error: IllegalStateException) {
            Log.i(TAG, "no se pudo leer la portada grande: ${error.message}")
            null
        }
    }

    override fun actionIcon(id: String): ByteArray? = extras.actionIcon(id)

    override fun command(command: MediaCommand): MediaOutcome = withController { controller ->
        val controls = controller.transportControls
        when (command) {
            MediaCommand.PLAY -> controls.play()
            MediaCommand.PAUSE -> controls.pause()
            MediaCommand.NEXT -> controls.skipToNext()
            MediaCommand.PREVIOUS -> controls.skipToPrevious()
        }
        MediaOutcome.Done
    }

    override fun seek(positionMs: Long): MediaOutcome = withController { controller ->
        val actions = controller.playbackState?.actions ?: 0L
        if (actions and PlaybackState.ACTION_SEEK_TO == 0L) {
            return@withController MediaOutcome.Failed(MediaError.UNAVAILABLE)
        }
        controller.transportControls.seekTo(positionMs)
        MediaOutcome.Done
    }

    override fun volume(percent: Int): MediaOutcome = withController { controller ->
        val info = controller.playbackInfo
        if (info.playbackType == MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE) {
            if (info.volumeControl == VOLUME_FIXED) {
                return@withController MediaOutcome.Failed(MediaError.UNAVAILABLE)
            }
            controller.setVolumeTo(indexOf(percent, info.maxVolume), 0)
        } else {
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, indexOf(percent, max), 0)
        }
        MediaOutcome.Done
    }

    override fun like(liked: Boolean): MediaOutcome = withController { controller ->
        val rating = when (controller.ratingType) {
            Rating.RATING_HEART -> Rating.newHeartRating(liked)
            Rating.RATING_THUMB_UP_DOWN -> Rating.newThumbRating(liked)
            else -> return@withController MediaOutcome.Failed(MediaError.UNAVAILABLE)
        }
        controller.transportControls.setRating(rating)
        MediaOutcome.Done
    }

    override fun customAction(id: String): MediaOutcome = withController { controller ->
        val exists = controller.playbackState?.customActions.orEmpty().any { it.action == id }
        if (!exists) return@withController MediaOutcome.Failed(MediaError.UNAVAILABLE)
        controller.transportControls.sendCustomAction(id, null)
        MediaOutcome.Done
    }

    // La sesión del framework de Android no expone shuffle/repeat estándar; las apps suelen
    // publicarlos como acciones propias (customActions) y Spotify los sumará por su Web API.
    override fun shuffle(on: Boolean): MediaOutcome = MediaOutcome.Failed(MediaError.UNAVAILABLE)

    override fun repeat(mode: RepeatMode): MediaOutcome = MediaOutcome.Failed(MediaError.UNAVAILABLE)

    override fun speed(rate: Float): MediaOutcome = withController { controller ->
        val actions = controller.playbackState?.actions ?: 0L
        if (actions and PlaybackState.ACTION_SET_PLAYBACK_SPEED == 0L) {
            return@withController MediaOutcome.Failed(MediaError.UNAVAILABLE)
        }
        controller.transportControls.setPlaybackSpeed(rate.coerceIn(MIN_SPEED, MAX_SPEED))
        MediaOutcome.Done
    }

    override fun queue(): List<QueueEntry> {
        val controller = pick(loadedSessions()) ?: return emptyList()
        return extras.queueOf(controller)
    }

    override fun skipTo(queueId: Long): MediaOutcome = withController { controller ->
        val actions = controller.playbackState?.actions ?: 0L
        if (actions and PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM == 0L) {
            return@withController MediaOutcome.Failed(MediaError.UNAVAILABLE)
        }
        controller.transportControls.skipToQueueItem(queueId)
        MediaOutcome.Done
    }

    override fun sessions(): List<MediaSessionInfo> {
        val all = loadedSessions()
        val chosen = pick(all)
        return all.mapNotNull { controller ->
            val metadata = controller.metadata ?: return@mapNotNull null
            val title = titleOf(metadata) ?: return@mapNotNull null
            MediaSessionInfo(
                app = controller.packageName,
                title = title,
                artist = artistsOf(metadata).joinToString(", "),
                playing = controller.playbackState?.state == PlaybackState.STATE_PLAYING,
                active = controller == chosen,
            )
        }
    }

    override fun useSession(app: String): MediaOutcome {
        if (!access.value) return MediaOutcome.Failed(MediaError.NO_ACCESS)
        if (app.isBlank()) {
            preferredApp = null
            pulse()
            return MediaOutcome.Done
        }
        val exists = loadedSessions().any { it.packageName == app }
        if (!exists) return MediaOutcome.Failed(MediaError.NOT_FOUND)
        preferredApp = app
        pulse()
        return MediaOutcome.Done
    }

    override fun openApp(): OpenOutcome {
        if (!access.value) return OpenOutcome.Failed(MediaError.NO_ACCESS)
        val controller = pick(loadedSessions()) ?: return OpenOutcome.Failed(MediaError.NOT_FOUND)
        val pkg = controller.packageName
        val intent = context.packageManager.getLaunchIntentForPackage(pkg)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ?: return OpenOutcome.Failed(MediaError.UNAVAILABLE)
        if (Settings.canDrawOverlays(context)) {
            return try {
                context.startActivity(intent)
                OpenOutcome.Done(OpenDelivery.OPENED)
            } catch (error: ActivityNotFoundException) {
                Log.i(TAG, "no se pudo abrir $pkg: ${error.message}")
                OpenOutcome.Failed(MediaError.UNAVAILABLE)
            }
        }
        return notifyOpen(intent, appLabel(pkg))
    }

    private fun notifyOpen(intent: Intent, appName: String): OpenOutcome {
        val notifications = NotificationManagerCompat.from(context)
        val allowed = notifications.areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED)
        if (!allowed) return OpenOutcome.Failed(MediaError.NO_ACCESS)
        notifications.createNotificationChannel(
            NotificationChannel(
                OPEN_CHANNEL_ID,
                context.getString(R.string.media_open_channel),
                NotificationManager.IMPORTANCE_HIGH,
            ),
        )
        val pending = PendingIntent.getActivity(
            context,
            requests.incrementAndGet(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, OPEN_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_external)
            .setContentTitle(context.getString(R.string.media_open_title, appName))
            .setContentText(context.getString(R.string.media_open_body))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        return try {
            notifications.notify(OPEN_NOTIFICATION_ID, notification)
            OpenOutcome.Done(OpenDelivery.NOTIFIED)
        } catch (error: SecurityException) {
            Log.i(TAG, "sin permiso para avisar al abrir app: ${error.message}")
            OpenOutcome.Failed(MediaError.NO_ACCESS)
        }
    }

    private fun appLabel(packageName: String): String = try {
        val info = context.packageManager.getApplicationInfo(packageName, 0)
        context.packageManager.getApplicationLabel(info).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        packageName
    }

    private fun withController(block: (MediaController) -> MediaOutcome): MediaOutcome {
        if (!access.value) return MediaOutcome.Failed(MediaError.NO_ACCESS)
        val controller = pick(loadedSessions()) ?: return MediaOutcome.Failed(MediaError.NOT_FOUND)
        return try {
            block(controller)
        } catch (error: SecurityException) {
            Log.i(TAG, "la app de música rechazó la orden: ${error.message}")
            MediaOutcome.Failed(MediaError.NO_ACCESS)
        }
    }

    private fun pulse() {
        pulses.tryEmit(Unit)
    }

    private fun restart() {
        stop()
        listen()
        pulse()
    }

    private fun listen() {
        if (!access.value) return
        try {
            manager.addOnActiveSessionsChangedListener(sessionsChanged, listener, main)
        } catch (error: SecurityException) {
            Log.i(TAG, "sin acceso a la música: ${error.message}")
            return
        }
        listening = true
        watch(rawSessions())
        lastVolume = deviceVolume()
        audio.registerAudioDeviceCallback(audioDevicesCallback, main)
        context.contentResolver.registerContentObserver(
            Settings.System.CONTENT_URI,
            true,
            volumeObserver,
        )
        ContextCompat.registerReceiver(
            context,
            volumeReceiver,
            IntentFilter(VOLUME_CHANGED),
            null,
            main,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    private fun stop() {
        if (listening) {
            manager.removeOnActiveSessionsChangedListener(sessionsChanged)
            audio.unregisterAudioDeviceCallback(audioDevicesCallback)
            context.contentResolver.unregisterContentObserver(volumeObserver)
            context.unregisterReceiver(volumeReceiver)
            listening = false
        }
        watch(emptyList())
        cached = null
        preferredApp = null
    }

    // Se escucha a todas las apps con sesión (suelen ser una o dos): la que suena puede cambiar.
    private fun watch(controllers: List<MediaController>) {
        watched.forEach { it.unregisterCallback(controllerCallback) }
        watched = controllers
        controllers.forEach { it.registerCallback(controllerCallback, main) }
    }

    private fun rawSessions(): List<MediaController> {
        if (!access.value) return emptyList()
        return try {
            manager.getActiveSessions(listener)
        } catch (error: SecurityException) {
            Log.i(TAG, "sin acceso a la música: ${error.message}")
            emptyList()
        }
    }

    private fun loadedSessions(): List<MediaController> = rawSessions().filter {
        it.metadata != null && titleOf(it.metadata) != null && it.playbackState.isLoaded()
    }

    // Si la PC eligió una app y sigue cargada, se respeta; si no, la que suena o la más reciente.
    private fun pick(controllers: List<MediaController>): MediaController? {
        val chosen = preferredApp
        if (chosen != null) {
            val found = controllers.firstOrNull { it.packageName == chosen }
            if (found != null) return found
            preferredApp = null
        }
        return controllers.firstOrNull { it.playbackState?.isPlaying() == true }
            ?: controllers.firstOrNull()
    }

    private fun PlaybackState?.isLoaded() =
        this != null && state != PlaybackState.STATE_NONE && state != PlaybackState.STATE_STOPPED &&
            state != PlaybackState.STATE_ERROR

    private fun PlaybackState.isPlaying() =
        state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING ||
            state == PlaybackState.STATE_FAST_FORWARDING || state == PlaybackState.STATE_REWINDING

    // La posición que reportó la app más lo que avanzó desde entonces.
    private fun positionOf(state: PlaybackState?, now: Long): Long {
        state ?: return 0
        if (state.position < 0) return 0
        if (state.state != PlaybackState.STATE_PLAYING) return state.position
        val since = (now - state.lastPositionUpdateTime).coerceAtLeast(0)
        return state.position + (since * state.playbackSpeed).toLong()
    }

    private fun volumeOf(controller: MediaController): Int {
        val info = controller.playbackInfo
        if (info.playbackType == MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE) {
            return percentOf(info.currentVolume, info.maxVolume)
        }
        return deviceVolume()
    }

    private fun deviceVolume(): Int = percentOf(
        audio.getStreamVolume(AudioManager.STREAM_MUSIC),
        audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC),
    )

    private fun percentOf(index: Int, max: Int): Int =
        if (max <= 0) 0 else (index * PERCENT.toFloat() / max).roundToInt()

    private fun indexOf(percent: Int, max: Int): Int =
        (percent * max / PERCENT.toFloat()).roundToInt().coerceIn(0, max)

    private fun titleOf(metadata: MediaMetadata?): String? =
        metadata?.text(MediaMetadata.METADATA_KEY_TITLE)
            ?: metadata?.text(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)

    private fun artistsOf(metadata: MediaMetadata): List<String> {
        val artist = metadata.text(MediaMetadata.METADATA_KEY_ARTIST)
            ?: metadata.text(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: metadata.text(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
            ?: return emptyList()
        return listOf(artist)
    }

    private fun likedOf(metadata: MediaMetadata): Boolean? {
        val rating = metadata.getRating(MediaMetadata.METADATA_KEY_USER_RATING) ?: return null
        if (!rating.isRated) return null
        return when (rating.ratingStyle) {
            Rating.RATING_HEART -> rating.hasHeart()
            Rating.RATING_THUMB_UP_DOWN -> rating.isThumbUp
            else -> null
        }
    }

    private fun artBitmap(metadata: MediaMetadata): Bitmap? =
        metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)

    // La portada pequeña y en JPEG. Se comprime una sola vez por canción: las siguientes
    // lecturas (pausas, saltos, volumen) reusan la misma.
    private fun coverOf(app: String, title: String, metadata: MediaMetadata): Cover? {
        val bitmap = artBitmap(metadata) ?: return null
        val album = metadata.text(MediaMetadata.METADATA_KEY_ALBUM).orEmpty()
        val key = "$app|$title|$album|${bitmap.width}x${bitmap.height}"
        cached?.let { (known, cover) -> if (known == key) return cover }
        val cover = try {
            val bytes = encodeJpeg(bitmap, COVER_SIDE_PX, COVER_QUALITY)
            val crc = CRC32().apply { update(bytes) }.value
            Cover(crc.toString(HEX).padStart(COVER_ID_DIGITS, '0'), bytes)
        } catch (error: IllegalStateException) {
            // Un bitmap que la app ya recicló: la canción va sin portada.
            Log.i(TAG, "no se pudo leer la portada: ${error.message}")
            return null
        }
        cached = key to cover
        return cover
    }

    private fun encodeJpeg(bitmap: Bitmap, maxSide: Int, quality: Int): ByteArray {
        val side = maxOf(bitmap.width, bitmap.height)
        val scaled = if (side > maxSide) {
            val factor = maxSide.toFloat() / side
            bitmap.scale(
                (bitmap.width * factor).roundToInt().coerceAtLeast(1),
                (bitmap.height * factor).roundToInt().coerceAtLeast(1),
            )
        } else {
            bitmap
        }
        val bytes = ByteArrayOutputStream().also {
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, it)
        }.toByteArray()
        if (scaled !== bitmap) scaled.recycle()
        return bytes
    }

    private fun MediaMetadata.text(key: String): String? =
        getText(key)?.toString()?.trim()?.takeIf { it.isNotEmpty() }

    private companion object {
        const val PERCENT = 100
        const val VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"
        // La PC la dibuja a 64 px; 256 px se ve nítida en pantallas de alta densidad.
        const val COVER_SIDE_PX = 256
        const val COVER_QUALITY = 82
        // El reproductor completo la pide bajo demanda hasta 640 px.
        const val LARGE_COVER_SIDE_PX = 640
        const val LARGE_COVER_QUALITY = 85
        const val HEX = 16
        const val COVER_ID_DIGITS = 8
        const val MIN_SPEED = 0.5f
        const val MAX_SPEED = 3.0f
        const val OPEN_CHANNEL_ID = "media_open"
        const val OPEN_NOTIFICATION_ID = 3
        const val VOLUME_FIXED = VolumeProvider.VOLUME_CONTROL_FIXED
        val LIKE_RATINGS = setOf(Rating.RATING_HEART, Rating.RATING_THUMB_UP_DOWN)
    }
}
