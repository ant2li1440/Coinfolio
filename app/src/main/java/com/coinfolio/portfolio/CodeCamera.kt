package com.coinfolio.portfolio

import android.util.Size
import android.view.View
import androidx.activity.ComponentActivity
import androidx.camera.core.CameraInfoUnavailableException
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.coinfolio.portfolio.data.wallets.CodeReader
import java.util.concurrent.ExecutionException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor

/** Shows what a camera sees and reads the QR codes in it. */
internal fun interface CodeCamera {
    /**
     * The picture, live while [screen] is in front. [read] is told each code, again while it stays in sight; [failed],
     * that the camera cannot be used. Both on the main thread.
     */
    fun view(screen: ComponentActivity, read: (String) -> Unit, failed: () -> Unit): View
}

/** The phone's own camera, the one on its back if there is one. Its pictures are only looked at, never kept. */
internal object PhoneCamera : CodeCamera {
    /** Enough to read the dense code of an account's key; the phone takes the nearest it has. */
    private const val WIDE = 1280
    private const val HIGH = 720

    override fun view(screen: ComponentActivity, read: (String) -> Unit, failed: () -> Unit): View {
        val view = PreviewView(screen)
        val cameras = ProcessCameraProvider.getInstance(screen)
        cameras.addListener({
            try {
                start(cameras.get(), screen, view, read)
            } catch (_: ExecutionException) {
                failed()
            } catch (_: CameraInfoUnavailableException) {
                failed()
            } catch (_: IllegalArgumentException) {
                // No camera that can do both, or the screen is closed already.
                failed()
            } catch (_: IllegalStateException) {
                failed()
            }
        }, ContextCompat.getMainExecutor(screen))
        return view
    }

    private fun start(cameras: ProcessCameraProvider, screen: ComponentActivity, view: PreviewView,
                      read: (String) -> Unit) {
        val back = CameraSelector.DEFAULT_BACK_CAMERA
        val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
        val nearest = ResolutionStrategy(Size(WIDE, HIGH), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
        val codes = ImageAnalysis.Builder()
            .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(nearest).build())
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
        codes.setAnalyzer(Dispatchers.Default.asExecutor()) { picture ->
            picture.use(::code)?.let { said -> view.post { read(said) } }
        }
        cameras.unbindAll()
        cameras.bindToLifecycle(
            screen,
            if (cameras.hasCamera(back)) back else CameraSelector.DEFAULT_FRONT_CAMERA,
            preview,
            codes,
        )
    }

    /** What the code in [picture] says: its first plane is how light each point is. */
    private fun code(picture: ImageProxy): String? {
        val plane = picture.planes[0]
        val light = ByteArray(plane.rowStride * picture.height)
        plane.buffer.get(light, 0, minOf(plane.buffer.remaining(), light.size))
        return CodeReader.read(light, plane.rowStride, picture.width, picture.height)
    }
}
