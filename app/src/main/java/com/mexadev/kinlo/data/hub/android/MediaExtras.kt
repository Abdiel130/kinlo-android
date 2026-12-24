// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.hub.android

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Resources
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.util.Log
import android.util.LruCache
import androidx.core.content.res.ResourcesCompat
import com.mexadev.kinlo.domain.media.AudioOutput
import com.mexadev.kinlo.domain.media.AudioOutputKind
import com.mexadev.kinlo.domain.media.CustomMediaAction
import com.mexadev.kinlo.domain.media.QueueEntry

private const val TAG = "Kinlo"

// Lee lo extra que ya trae la sesión de medios de Android: acciones propias de la app con su
// ícono cacheado, salida de audio actual y próximas canciones de la cola.
class MediaExtras(
    private val context: Context,
    private val audio: AudioManager,
) {
    // Íconos de acciones rasterizados una sola vez por app + recurso.
    private val icons = LruCache<String, ByteArray>(ICON_CACHE_SIZE)

    fun actionsOf(controller: MediaController, state: PlaybackState?): List<CustomMediaAction> {
        val raw = state?.customActions.orEmpty()
        if (raw.isEmpty()) return emptyList()
        val pkg = controller.packageName
        return raw.take(MAX_ACTIONS).mapNotNull { action ->
            val id = action.action?.trim().orEmpty()
            val name = action.name?.toString()?.trim().orEmpty()
            if (id.isEmpty() || name.isEmpty()) return@mapNotNull null
            val iconId = cacheIcon(pkg, action.icon)
            CustomMediaAction(id, name, iconId)
        }
    }

    fun actionIcon(id: String): ByteArray? = icons.get(id)

    fun outputOf(controller: MediaController): AudioOutput {
        val info = controller.playbackInfo
        if (info.playbackType == MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE) {
            return AudioOutput(AudioOutputKind.CAST)
        }
        val outputs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val bluetooth = outputs.firstOrNull { it.type in BLUETOOTH_TYPES }
        if (bluetooth != null) {
            return AudioOutput(AudioOutputKind.BLUETOOTH, deviceName(bluetooth))
        }
        val wired = outputs.firstOrNull { it.type in WIRED_TYPES }
        if (wired != null) {
            return AudioOutput(AudioOutputKind.WIRED, deviceName(wired))
        }
        val speaker = outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
        if (speaker != null) {
            return AudioOutput(AudioOutputKind.SPEAKER)
        }
        return AudioOutput(AudioOutputKind.OTHER)
    }

    fun queueOf(controller: MediaController): List<QueueEntry> {
        val items = controller.queue.orEmpty()
        if (items.isEmpty()) return emptyList()
        val activeId = controller.playbackState?.activeQueueItemId ?: MediaSession.QueueItem.UNKNOWN_ID
        val start = if (activeId != MediaSession.QueueItem.UNKNOWN_ID) {
            val idx = items.indexOfFirst { it.queueId == activeId }
            if (idx >= 0) idx + 1 else 0
        } else {
            0
        }
        return items.drop(start).take(MAX_QUEUE).mapNotNull { item ->
            val desc = item.description
            val title = desc.title?.toString()?.trim().orEmpty()
            if (title.isEmpty()) return@mapNotNull null
            val artist = desc.subtitle?.toString()?.trim().orEmpty()
            QueueEntry(item.queueId, title, artist)
        }
    }

    fun hasQueue(controller: MediaController): Boolean = queueOf(controller).isNotEmpty()

    private fun cacheIcon(packageName: String, resId: Int): String? {
        if (resId == 0) return null
        val key = "act:$packageName:$resId"
        if (icons.get(key) != null) return key
        val png = rasterize(packageName, resId) ?: return null
        icons.put(key, png)
        return key
    }

    private fun rasterize(packageName: String, resId: Int): ByteArray? = try {
        val res = context.packageManager.getResourcesForApplication(packageName)
        val drawable = ResourcesCompat.getDrawable(res, resId, null) ?: return null
        drawable.toPng()
    } catch (_: PackageManager.NameNotFoundException) {
        null
    } catch (_: Resources.NotFoundException) {
        null
    } catch (error: RuntimeException) {
        Log.i(TAG, "no se pudo leer el ícono de acción de $packageName: ${error.message}")
        null
    }

    private fun deviceName(device: AudioDeviceInfo): String? {
        val raw = device.productName?.toString()?.trim().orEmpty()
        return raw.takeIf { it.isNotEmpty() }
    }

    private companion object {
        const val ICON_CACHE_SIZE = 64
        const val MAX_ACTIONS = 8
        const val MAX_QUEUE = 12
        val BLUETOOTH_TYPES = setOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_BLE_BROADCAST,
            AudioDeviceInfo.TYPE_HEARING_AID,
        )
        val WIRED_TYPES = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE,
        )
    }
}
