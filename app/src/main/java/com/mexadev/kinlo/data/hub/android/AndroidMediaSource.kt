// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.hub.android

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.Rating
import android.media.VolumeProvider
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.graphics.scale
import com.mexadev.kinlo.data.hub.MediaSource
import com.mexadev.kinlo.domain.media.Cover
import com.mexadev.kinlo.domain.media.MediaCommand
import com.mexadev.kinlo.domain.media.MediaError
import com.mexadev.kinlo.domain.media.MediaOutcome
import com.mexadev.kinlo.domain.media.NowPlaying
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
import java.util.zip.CRC32
import kotlin.math.roundToInt

private const val TAG = "Kinlo"

// La música del celular a través de la sesión de medios de Android: sirve con cualquier app que
// la publique (Spotify, YouTube Music, podcasts…). Android solo la entrega a quien tiene acceso a
// las notificaciones, el mismo permiso que ya usa Kinlo.
//
// Todo es por avisos: Android llama cuando cambia la canción, la pausa o el volumen, y aquí no
// hay temporizadores ni consultas periódicas. Sin PCs conectadas no se escucha a nadie.
class AndroidMediaSource(
    private val context: Context,
    // Si el lector de notificaciones está conectado; sin él, Android no deja ver la música.
    private val access: StateFlow<Boolean>,
    scope: CoroutineScope,
) : MediaSource {
    private val manager = context.getSystemService(MediaSessionManager::class.java)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val listener = ComponentName(context, KinloNotificationListener::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val pulses = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    // Solo se tocan en el hilo principal.
    private var active = false
    private var watched: List<MediaController> = emptyList()
    private var listening = false
    private var lastVolume = -1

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

        override fun onSessionDestroyed() = pulse()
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
        val controller = pick(sessions()) ?: return null
        val metadata = controller.metadata ?: return null
        val state = controller.playbackState
        val title = metadata.text(MediaMetadata.METADATA_KEY_TITLE)
            ?: metadata.text(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            ?: return null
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
        )
    }

    override fun cover(id: String): Cover? = cached?.second?.takeIf { it.id == id }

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

    private fun withController(block: (MediaController) -> MediaOutcome): MediaOutcome {
        if (!access.value) return MediaOutcome.Failed(MediaError.NO_ACCESS)
        val controller = pick(sessions()) ?: return MediaOutcome.Failed(MediaError.NOT_FOUND)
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
        watch(sessions())
        lastVolume = deviceVolume()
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
            context.contentResolver.unregisterContentObserver(volumeObserver)
            context.unregisterReceiver(volumeReceiver)
            listening = false
        }
        watch(emptyList())
        cached = null
    }

    // Se escucha a todas las apps con sesión (suelen ser una o dos): la que suena puede cambiar.
    private fun watch(controllers: List<MediaController>) {
        watched.forEach { it.unregisterCallback(controllerCallback) }
        watched = controllers
        controllers.forEach { it.registerCallback(controllerCallback, main) }
    }

    private fun sessions(): List<MediaController> {
        if (!access.value) return emptyList()
        return try {
            manager.getActiveSessions(listener)
        } catch (error: SecurityException) {
            Log.i(TAG, "sin acceso a la música: ${error.message}")
            emptyList()
        }
    }

    // La que suena; si ninguna, la más reciente que tenga algo cargado (Android las ordena así).
    private fun pick(controllers: List<MediaController>): MediaController? =
        controllers.firstOrNull { it.playbackState?.isPlaying() == true }
            ?: controllers.firstOrNull { it.metadata != null && it.playbackState.isLoaded() }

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

    // La portada pequeña y en JPEG. Se comprime una sola vez por canción: las siguientes
    // lecturas (pausas, saltos, volumen) reusan la misma.
    private fun coverOf(app: String, title: String, metadata: MediaMetadata): Cover? {
        val bitmap = metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            ?: return null
        val album = metadata.text(MediaMetadata.METADATA_KEY_ALBUM).orEmpty()
        val key = "$app|$title|$album|${bitmap.width}x${bitmap.height}"
        cached?.let { (known, cover) -> if (known == key) return cover }
        val cover = try {
            compress(bitmap)
        } catch (error: IllegalStateException) {
            // Un bitmap que la app ya recicló: la canción va sin portada.
            Log.i(TAG, "no se pudo leer la portada: ${error.message}")
            return null
        }
        cached = key to cover
        return cover
    }

    private fun compress(bitmap: Bitmap): Cover {
        val side = maxOf(bitmap.width, bitmap.height)
        val small = if (side > COVER_SIDE_PX) {
            val factor = COVER_SIDE_PX.toFloat() / side
            bitmap.scale(
                (bitmap.width * factor).roundToInt().coerceAtLeast(1),
                (bitmap.height * factor).roundToInt().coerceAtLeast(1),
            )
        } else {
            bitmap
        }
        val bytes = ByteArrayOutputStream().also {
            small.compress(Bitmap.CompressFormat.JPEG, COVER_QUALITY, it)
        }.toByteArray()
        if (small !== bitmap) small.recycle()
        val crc = CRC32().apply { update(bytes) }.value
        return Cover(crc.toString(HEX).padStart(COVER_ID_DIGITS, '0'), bytes)
    }

    private fun MediaMetadata.text(key: String): String? =
        getText(key)?.toString()?.trim()?.takeIf { it.isNotEmpty() }

    private companion object {
        const val PERCENT = 100
        const val VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"
        // La PC la dibuja a 64 px; 256 px se ve nítida en pantallas de alta densidad.
        const val COVER_SIDE_PX = 256
        const val COVER_QUALITY = 82
        const val HEX = 16
        const val COVER_ID_DIGITS = 8
        const val VOLUME_FIXED = VolumeProvider.VOLUME_CONTROL_FIXED
        val LIKE_RATINGS = setOf(Rating.RATING_HEART, Rating.RATING_THUMB_UP_DOWN)
    }
}
