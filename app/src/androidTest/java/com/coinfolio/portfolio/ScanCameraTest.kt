package com.coinfolio.portfolio

import android.Manifest
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.camera.view.PreviewView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.wallets.Wallet
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The screen that scans an address, with Android's own camera under it: the picture runs and is looked through for
 * codes for a while without a crash. The emulator's camera shows no code, so none is read here: that is
 * CodeReaderTest's.
 */
@RunWith(AndroidJUnit4::class)
class ScanCameraTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext
    private val scan = AppContainer.of(app).addressScan

    @Test fun theCamerasPictureRunsAndIsLookedThrough() {
        instrumentation.uiAutomation.grantRuntimePermission(app.packageName, Manifest.permission.CAMERA)
        scan.begin(Wallet.LEDGER, null)
        val screen = instrumentation.startActivitySync(
            ScanActivity.intent(app).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        ) as ScanActivity
        try {
            waitForPicture(screen)
            SystemClock.sleep(LOOKING_MS)
            assertFalse("It goes on looking", screen.isFinishing)
            assertNull("No code is in sight", scan.take())
            keepPicture()
        } finally {
            instrumentation.runOnMainSync(screen::finish)
        }
    }

    private fun waitForPicture(screen: ScanActivity) {
        val until = SystemClock.uptimeMillis() + STARTS_MS
        var state: PreviewView.StreamState? = null
        while (state != PreviewView.StreamState.STREAMING && SystemClock.uptimeMillis() < until) {
            SystemClock.sleep(STEP_MS)
            instrumentation.runOnMainSync { state = preview(screen.window.decorView)?.previewStreamState?.value }
        }
        assertTrue("The camera's picture runs: $state", state == PreviewView.StreamState.STREAMING)
    }

    private fun preview(view: View): PreviewView? = view as? PreviewView
        ?: (view as? ViewGroup)?.let { group ->
            (0 until group.childCount).firstNotNullOfOrNull { preview(group.getChildAt(it)) }
        }

    private fun keepPicture() {
        val folder = File(app.filesDir, "aurora-scan").apply { mkdirs() }
        val picture = instrumentation.uiAutomation.takeScreenshot() ?: return
        FileOutputStream(File(folder, "scan.png")).use { picture.compress(Bitmap.CompressFormat.PNG, FULL, it) }
    }

    private companion object {
        const val STARTS_MS = 40_000L
        const val LOOKING_MS = 5_000L
        const val STEP_MS = 200L
        const val FULL = 100
    }
}
