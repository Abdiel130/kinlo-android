// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.ui.scan

import android.util.Log
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

private const val TAG = "Kinlo"
// Resolución de análisis: de sobra para un QR a un palmo y ligera para el procesador.
private const val ANALYSIS_WIDTH = 1280
private const val ANALYSIS_HEIGHT = 720

// Vista previa de la cámara trasera que avisa cada vez que lee un código QR. Solo se analiza el
// cuadro más reciente: si el anterior aún se procesa, los nuevos se descartan.
@Composable
fun QrCamera(onCode: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    val latest by rememberUpdatedState(onCode)
    val executor = remember { Executors.newSingleThreadExecutor() }
    val view = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    DisposableEffect(lifecycle) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener(
            { bind(future.get(), view, lifecycle, executor) { latest(it) } },
            ContextCompat.getMainExecutor(context),
        )
        onDispose {
            if (future.isDone) future.get().unbindAll()
            executor.shutdown()
        }
    }

    AndroidView(factory = { view }, modifier = modifier)
}

private fun bind(
    provider: ProcessCameraProvider,
    view: PreviewView,
    lifecycle: androidx.lifecycle.LifecycleOwner,
    executor: ExecutorService,
    onCode: (String) -> Unit,
) {
    val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
    val selector = ResolutionSelector.Builder()
        .setResolutionStrategy(
            ResolutionStrategy(
                Size(ANALYSIS_WIDTH, ANALYSIS_HEIGHT),
                ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER,
            ),
        )
        .build()
    val analysis = ImageAnalysis.Builder()
        .setResolutionSelector(selector)
        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
        .build()
    val reader = QrReader()
    analysis.setAnalyzer(executor) { image ->
        val text = image.use(reader::decode)
        if (text != null) ContextCompat.getMainExecutor(view.context).execute { onCode(text) }
    }
    try {
        provider.unbindAll()
        provider.bindToLifecycle(lifecycle, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
    } catch (error: IllegalArgumentException) {
        // Sin cámara trasera: la pantalla sigue, solo no hay vista previa.
        Log.i(TAG, "cámara no disponible: ${error.message}")
    } catch (error: IllegalStateException) {
        Log.i(TAG, "cámara no disponible: ${error.message}")
    }
}

// Lee QR sobre el plano Y (luminancia): no hace falta convertir a color.
private class QrReader {
    private val reader = MultiFormatReader().apply {
        setHints(
            mapOf(
                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                DecodeHintType.TRY_HARDER to true,
            ),
        )
    }

    fun decode(image: ImageProxy): String? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val data = ByteArray(buffer.remaining()).also(buffer::get)
        val source = PlanarYUVLuminanceSource(
            data,
            plane.rowStride,
            image.height,
            0,
            0,
            image.width,
            image.height,
            false,
        )
        return try {
            reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text
        } catch (_: NotFoundException) {
            null
        } catch (_: ReaderException) {
            null
        } finally {
            reader.reset()
        }
    }
}
