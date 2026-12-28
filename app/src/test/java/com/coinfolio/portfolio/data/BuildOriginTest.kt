package com.coinfolio.portfolio.data

import android.content.pm.PackageInfo
import android.content.pm.Signature
import android.content.pm.SigningInfo
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowSigningInfo

/** Whose build the app says it is. The developer's certificate itself is not here: its key signs the releases alone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class BuildOriginTest {
    private val app = RuntimeEnvironment.getApplication()
    private val packages = shadowOf(app.packageManager)

    private fun signedBy(certificate: ByteArray) {
        val info: SigningInfo = Shadow.newInstanceOf(SigningInfo::class.java)
        Shadow.extract<ShadowSigningInfo>(info).setSignatures(arrayOf(Signature(certificate)))
        packages.installPackage(
            PackageInfo().apply {
                packageName = app.packageName
                applicationInfo = app.applicationInfo
                signingInfo = info
            },
        )
    }

    @Test fun aTestingBuildSaysSo() {
        assertEquals(BuildOrigin.TEST, BuildOrigin.of(app))
    }

    @Test fun someoneElsesBuildIsUnknownUnlessGooglePlayInstalledIt() {
        signedBy(byteArrayOf(1, 2, 3))
        assertEquals(BuildOrigin.UNKNOWN, BuildOrigin.of(app, testing = false))
        packages.setInstallSourceInfo(app.packageName, "com.example.files", "com.example.files")
        assertEquals(BuildOrigin.UNKNOWN, BuildOrigin.of(app, testing = false))
        packages.setInstallSourceInfo(app.packageName, "com.android.vending", "com.android.vending")
        assertEquals(BuildOrigin.STORE, BuildOrigin.of(app, testing = false))
    }
}
