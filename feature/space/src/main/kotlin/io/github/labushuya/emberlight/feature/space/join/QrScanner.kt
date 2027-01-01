package io.github.labushuya.emberlight.feature.space.join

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
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

private const val ANALYSIS_WIDTH = 1280
private const val ANALYSIS_HEIGHT = 720

/** Liest einen QR-Code aus den Helligkeitswerten eines Bildes. `null`, wenn keiner zu lesen ist. */
internal fun decodeQr(
    luminance: ByteArray,
    width: Int,
    height: Int,
): String? {
    val source = PlanarYUVLuminanceSource(luminance, width, height, 0, 0, width, height, false)
    return try {
        QRCodeReader()
            .decode(BinaryBitmap(HybridBinarizer(source)), mapOf(DecodeHintType.TRY_HARDER to true))
            .text
    } catch (_: ReaderException) {
        null
    }
}

/**
 * Kamera-Vorschau mit QR-Erkennung (CameraX, ZXing). Liefert den ersten gelesenen Text genau einmal. Die Bilder werden
 * nur im Arbeitsspeicher ausgewertet, nie gespeichert oder gesendet.
 */
@Composable
internal fun QrScanner(
    onResult: (String) -> Unit,
    onUnavailable: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnResult by rememberUpdatedState(onResult)
    val currentOnUnavailable by rememberUpdatedState(onUnavailable)
    val view = remember { PreviewView(context) }

    DisposableEffect(lifecycleOwner) {
        val analysisExecutor = Executors.newSingleThreadExecutor()
        val mainExecutor = ContextCompat.getMainExecutor(context)
        val delivered = AtomicBoolean(false)
        var disposed = false
        var bound: (() -> Unit)? = null
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener(
            {
                if (disposed) return@addListener
                try {
                    val provider = future.get()
                    val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
                    // Der Code des Gastgebers hat bis zu 93 Module je Seite, die Vorgabe von 640x480 ist dafür knapp.
                    val resolution =
                        ResolutionSelector
                            .Builder()
                            .setResolutionStrategy(
                                ResolutionStrategy(
                                    Size(ANALYSIS_WIDTH, ANALYSIS_HEIGHT),
                                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                                ),
                            ).build()
                    val analysis =
                        ImageAnalysis
                            .Builder()
                            .setResolutionSelector(resolution)
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                    analysis.setAnalyzer(analysisExecutor) { image ->
                        val text = image.use { if (delivered.get()) null else readFrame(it) }
                        if (text != null && delivered.compareAndSet(false, true)) {
                            mainExecutor.execute { if (!disposed) currentOnResult(text) }
                        }
                    }
                    provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                    bound = { provider.unbind(preview, analysis) }
                } catch (failure: Exception) {
                    // Keine Kamera, belegt oder gesperrt.
                    currentOnUnavailable()
                }
            },
            mainExecutor,
        )
        onDispose {
            disposed = true
            bound?.invoke()
            analysisExecutor.shutdown()
        }
    }

    AndroidView(factory = { view }, modifier = modifier)
}

private fun readFrame(image: ImageProxy): String? {
    val plane = image.planes.firstOrNull() ?: return null
    val width = image.width
    val height = image.height
    val buffer = plane.buffer
    val luminance = ByteArray(width * height)
    for (y in 0 until height) {
        val offset = y * plane.rowStride
        if (buffer.limit() - offset < width) break
        buffer.position(offset)
        buffer.get(luminance, y * width, width)
    }
    return decodeQr(luminance, width, height)
}
