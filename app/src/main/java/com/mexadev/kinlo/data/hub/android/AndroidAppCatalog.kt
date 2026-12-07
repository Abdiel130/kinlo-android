// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.hub.android

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.core.graphics.drawable.toBitmap
import com.mexadev.kinlo.data.hub.AppCatalog
import com.mexadev.kinlo.data.hub.AppInfo
import com.mexadev.kinlo.domain.messages.Tints
import java.io.ByteArrayOutputStream

// Lado de las imágenes que viajan a la PC: 64 px bastan para el tamaño al que se dibujan.
const val IMAGE_SIZE_PX = 64
private const val PNG_QUALITY = 100

// Un dibujo de Android como PNG pequeño.
fun Drawable.toPng(size: Int = IMAGE_SIZE_PX): ByteArray = toBitmap(size, size).toPng()

fun Bitmap.toPng(): ByteArray = ByteArrayOutputStream().also {
    compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, it)
}.toByteArray()

// Nombre, ícono y color de cada app, leídos una vez y guardados en memoria.
class AndroidAppCatalog(private val context: Context) : AppCatalog {
    private val cache = LruCache<String, AppInfo>(CACHE_SIZE)

    override fun app(packageName: String): AppInfo? {
        cache.get(packageName)?.let { return it }
        val info = read(packageName) ?: return null
        cache.put(packageName, info)
        return info
    }

    private fun read(packageName: String): AppInfo? {
        val manager = context.packageManager
        val application = try {
            manager.getApplicationInfo(packageName, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            return null
        }
        val bitmap = manager.getApplicationIcon(application).toBitmap(IMAGE_SIZE_PX, IMAGE_SIZE_PX)
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return AppInfo(
            app = packageName,
            name = manager.getApplicationLabel(application).toString(),
            icon = bitmap.toPng(),
            tint = Tints.dominant(pixels),
        )
    }

    private companion object {
        const val CACHE_SIZE = 64
    }
}
