package com.coinfolio.portfolio

import android.content.pm.PackageManager
import android.view.View
import androidx.activity.ComponentActivity
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** The test's phone has a camera from now on: Robolectric's has none. */
internal fun withCamera() =
    shadowOf(RuntimeEnvironment.getApplication().packageManager)
        .setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, true)

/** A camera that sees what the test shows it ([read]), or cannot start ([failed]). */
internal class ShownCamera : CodeCamera {
    var read: ((String) -> Unit)? = null
    var failed: (() -> Unit)? = null

    override fun view(screen: ComponentActivity, read: (String) -> Unit, failed: () -> Unit): View {
        this.read = read
        this.failed = failed
        return View(screen)
    }
}
