// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.hub.android

import android.app.Notification
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.core.graphics.drawable.toBitmap
import androidx.core.graphics.scale
import com.mexadev.kinlo.domain.notify.MediaFormat
import com.mexadev.kinlo.domain.notify.MediaKind
import com.mexadev.kinlo.domain.notify.MediaRef
import com.mexadev.kinlo.domain.notify.NotificationMedia
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest
import kotlin.math.roundToInt

private const val TAG = "Kinlo"

// Lee, escala y mantiene en RAM las fotos y stickers de las notificaciones activas. Los URIs de
// Android caducan en cuanto la app actualiza o quita la notificación, así que los bytes útiles se
// capturan al recibirla y se liberan cuando deja de estar activa o sin PCs conectadas.
class NotificationMediaStore(private val context: Context) {
    private class Entry(
        val format: MediaFormat,
        val thumb: ByteArray,
        val full: ByteArray,
    ) {
        val bytes: Int get() = thumb.size + full.size
    }

    private val lock = Any()
    private val entries = LinkedHashMap<String, Entry>(INITIAL_CAPACITY, LOAD_FACTOR, true)
    private val uriCache = HashMap<String, MediaRef>()
    private var totalBytes = 0

    // Lee un adjunto de `MessagingStyle.Message` desde su URI si es una imagen.
    fun fromUri(uri: Uri, mimeType: String?): MediaRef? {
        if (!isImageMime(mimeType)) return null
        val key = uri.toString()
        cachedRef(key)?.let { return it }
        val kind = if (isStickerMime(mimeType)) MediaKind.STICKER else MediaKind.IMAGE
        val maxSide = if (kind == MediaKind.STICKER) FULL_STICKER_PX else FULL_IMAGE_PX
        val decoded = decodeUri(uri, maxSide) ?: return null
        return try {
            store(decoded.bitmap, decoded.origWidth, decoded.origHeight, kind)?.also { ref ->
                synchronized(lock) { uriCache[key] = ref }
            }
        } finally {
            decoded.bitmap.recycle()
        }
    }

    // Lee la imagen grande de una notificación (`BigPictureStyle`), si trae una.
    @Suppress("DEPRECATION")
    fun fromBigPicture(extras: Bundle): MediaRef? {
        val icon = extras.get(Notification.EXTRA_PICTURE_ICON) as? Icon
        if (icon != null) {
            return fromIcon(icon)
        }
        val bitmap = extras.get(Notification.EXTRA_PICTURE) as? Bitmap ?: return null
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return null
        return storeBorrowedBitmap(bitmap)
    }

    fun get(id: String, full: Boolean): NotificationMedia? = synchronized(lock) {
        val entry = entries[id] ?: return null
        val bytes = if (full) entry.full else entry.thumb
        NotificationMedia(id, entry.format, bytes)
    }

    // Mantiene solo los adjuntos que siguen referenciados por alguna notificación viva.
    fun retain(activeIds: Set<String>) = synchronized(lock) {
        val iterator = entries.entries.iterator()
        while (iterator.hasNext()) {
            val next = iterator.next()
            if (next.key !in activeIds) {
                totalBytes -= next.value.bytes
                iterator.remove()
            }
        }
        uriCache.entries.removeAll { it.value.id !in entries }
    }

    fun clear() = synchronized(lock) {
        entries.clear()
        uriCache.clear()
        totalBytes = 0
    }

    private fun cachedRef(uriKey: String): MediaRef? = synchronized(lock) {
        val ref = uriCache[uriKey] ?: return null
        if (ref.id in entries) ref else null
    }

    private fun fromIcon(icon: Icon): MediaRef? {
        if (icon.type == Icon.TYPE_URI || icon.type == Icon.TYPE_URI_ADAPTIVE_BITMAP) {
            return fromUri(icon.uri, GENERIC_IMAGE_MIME)
        }
        val drawable = loadDrawable(icon) ?: return null
        val origWidth = drawable.intrinsicWidth.takeIf { it > 0 } ?: FULL_IMAGE_PX
        val origHeight = drawable.intrinsicHeight.takeIf { it > 0 } ?: FULL_IMAGE_PX
        val (targetW, targetH) = fitWithin(origWidth, origHeight, FULL_IMAGE_PX)
        val bitmap = drawable.toBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        return try {
            store(bitmap, origWidth, origHeight, MediaKind.IMAGE)
        } finally {
            bitmap.recycle()
        }
    }

    private fun loadDrawable(icon: Icon): Drawable? = try {
        icon.loadDrawable(context)
    } catch (error: SecurityException) {
        Log.i(TAG, "sin permiso para leer la imagen de una notificación: ${error.message}")
        null
    } catch (error: RuntimeException) {
        Log.i(TAG, "no se pudo cargar la imagen de una notificación: ${error.message}")
        null
    }

    // El bitmap viene de `Notification.extras` y le pertenece al sistema: nunca se recicla.
    private fun storeBorrowedBitmap(bitmap: Bitmap): MediaRef? {
        val soft = if (bitmap.config == Bitmap.Config.HARDWARE) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return null
        } else {
            bitmap
        }
        return try {
            store(soft, bitmap.width, bitmap.height, MediaKind.IMAGE)
        } finally {
            if (soft !== bitmap) soft.recycle()
        }
    }

    private class Decoded(val bitmap: Bitmap, val origWidth: Int, val origHeight: Int)

    private fun decodeUri(uri: Uri, maxSide: Int): Decoded? = try {
        var origWidth = 0
        var origHeight = 0
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            origWidth = info.size.width
            origHeight = info.size.height
            // Comprimir a JPEG/PNG exige un bitmap en memoria de software.
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val (w, h) = fitWithin(origWidth, origHeight, maxSide)
            if (w != origWidth || h != origHeight) {
                decoder.setTargetSize(w, h)
            }
        }
        if (origWidth <= 0 || origHeight <= 0) {
            bitmap.recycle()
            null
        } else {
            Decoded(bitmap, origWidth, origHeight)
        }
    } catch (error: SecurityException) {
        Log.i(TAG, "sin permiso para leer adjunto de notificación: ${error.message}")
        null
    } catch (error: IOException) {
        Log.i(TAG, "no se pudo leer adjunto de notificación: ${error.message}")
        null
    } catch (error: RuntimeException) {
        Log.i(TAG, "adjunto de notificación inválido: ${error.message}")
        null
    }

    private fun store(bitmap: Bitmap, origWidth: Int, origHeight: Int, kind: MediaKind): MediaRef? {
        val entry = when (kind) {
            MediaKind.STICKER -> encodeSticker(bitmap)
            MediaKind.IMAGE -> encodeImage(bitmap)
        } ?: return null
        val id = hashId(entry.thumb)
        put(id, entry)
        return MediaRef(id, kind, origWidth, origHeight)
    }

    private fun encodeImage(bitmap: Bitmap): Entry? {
        val thumb = encodeJpegBounded(bitmap, THUMB_IMAGE_PX, THUMB_JPEG_QUALITY) ?: return null
        val full = encodeJpegBounded(bitmap, FULL_IMAGE_PX, FULL_JPEG_QUALITY) ?: thumb
        return Entry(MediaFormat.JPEG, thumb, full)
    }

    private fun encodeSticker(bitmap: Bitmap): Entry? {
        val thumb = encodePngBounded(bitmap, THUMB_STICKER_PX) ?: return null
        val full = encodePngBounded(bitmap, FULL_STICKER_PX) ?: thumb
        return Entry(MediaFormat.PNG, thumb, full)
    }

    private fun encodeJpegBounded(bitmap: Bitmap, maxSide: Int, quality: Int): ByteArray? {
        val first = compressJpeg(bitmap, maxSide, quality)
        if (first.size <= MAX_PAYLOAD_BYTES) return first
        val reduced = compressJpeg(bitmap, FALLBACK_IMAGE_PX, FALLBACK_JPEG_QUALITY)
        return reduced.takeIf { it.size <= MAX_PAYLOAD_BYTES }
    }

    private fun compressJpeg(bitmap: Bitmap, maxSide: Int, quality: Int): ByteArray {
        val scaled = scaleDown(bitmap, maxSide)
        return try {
            ByteArrayOutputStream().also {
                scaled.compress(Bitmap.CompressFormat.JPEG, quality, it)
            }.toByteArray()
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
    }

    // Si un sticker grande en PNG supera el tope del marco, baja de tamaño hasta caber.
    private fun encodePngBounded(bitmap: Bitmap, maxSide: Int): ByteArray? {
        val steps = listOf(maxSide, FALLBACK_STICKER_PX, THUMB_STICKER_PX, MIN_STICKER_PX)
            .filter { it <= maxSide }
            .distinct()
        for (side in steps) {
            val bytes = compressPng(bitmap, side)
            if (bytes.size <= MAX_PAYLOAD_BYTES) return bytes
        }
        return null
    }

    private fun compressPng(bitmap: Bitmap, maxSide: Int): ByteArray {
        val scaled = scaleDown(bitmap, maxSide)
        return try {
            ByteArrayOutputStream().also {
                scaled.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, it)
            }.toByteArray()
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
    }

    private fun scaleDown(bitmap: Bitmap, maxSide: Int): Bitmap {
        val (w, h) = fitWithin(bitmap.width, bitmap.height, maxSide)
        if (w == bitmap.width && h == bitmap.height) return bitmap
        return bitmap.scale(w, h)
    }

    private fun fitWithin(width: Int, height: Int, maxSide: Int): Pair<Int, Int> {
        val largest = maxOf(width, height)
        if (largest <= maxSide) return width to height
        val factor = maxSide.toFloat() / largest
        return (width * factor).roundToInt().coerceAtLeast(1) to
            (height * factor).roundToInt().coerceAtLeast(1)
    }

    private fun put(id: String, entry: Entry) = synchronized(lock) {
        entries.remove(id)?.let { totalBytes -= it.bytes }
        entries[id] = entry
        totalBytes += entry.bytes
        val iterator = entries.entries.iterator()
        while (iterator.hasNext() && (entries.size > MAX_ENTRIES || totalBytes > MAX_CACHE_BYTES)) {
            val evicted = iterator.next()
            if (evicted.key == id) continue
            totalBytes -= evicted.value.bytes
            iterator.remove()
        }
    }

    private fun hashId(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance(HASH_ALGO).digest(bytes)
        val out = StringBuilder(ID_BYTES * HEX_CHARS_PER_BYTE)
        for (i in 0 until ID_BYTES) {
            out.append(HEX_DIGITS[(digest[i].toInt() ushr NIBBLE_SHIFT) and NIBBLE_MASK])
            out.append(HEX_DIGITS[digest[i].toInt() and NIBBLE_MASK])
        }
        return out.toString()
    }

    private fun isImageMime(mime: String?): Boolean =
        mime != null && mime.startsWith(IMAGE_MIME_PREFIX, ignoreCase = true)

    private fun isStickerMime(mime: String?): Boolean =
        mime != null && mime.equals(WEBP_MIME, ignoreCase = true)

    private companion object {
        const val INITIAL_CAPACITY = 16
        const val LOAD_FACTOR = 0.75f
        const val MAX_ENTRIES = 24
        // Límite de RAM para todos los adjuntos en caché: 8 MiB.
        const val MAX_CACHE_BYTES = 8 * 1024 * 1024
        // Tope por imagen antes de base64 (~667 KB en base64, muy por debajo del marco de 1 MiB).
        const val MAX_PAYLOAD_BYTES = 500_000
        const val THUMB_IMAGE_PX = 360
        const val FULL_IMAGE_PX = 1024
        const val FALLBACK_IMAGE_PX = 768
        const val THUMB_JPEG_QUALITY = 80
        const val FULL_JPEG_QUALITY = 85
        const val FALLBACK_JPEG_QUALITY = 72
        const val THUMB_STICKER_PX = 256
        const val FULL_STICKER_PX = 512
        const val FALLBACK_STICKER_PX = 384
        const val MIN_STICKER_PX = 160
        const val PNG_QUALITY = 100
        const val IMAGE_MIME_PREFIX = "image/"
        const val WEBP_MIME = "image/webp"
        const val GENERIC_IMAGE_MIME = "image/*"
        const val HASH_ALGO = "SHA-256"
        const val ID_BYTES = 8
        const val HEX_CHARS_PER_BYTE = 2
        const val NIBBLE_SHIFT = 4
        const val NIBBLE_MASK = 0x0F
        const val HEX_DIGITS = "0123456789abcdef"
    }
}
