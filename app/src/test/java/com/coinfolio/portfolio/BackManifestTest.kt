package com.coinfolio.portfolio

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element

/**
 * The app tells Android ahead of each back gesture whether it takes Back (BackNavigation), so from Android 13 on the
 * system can show where the gesture leads: home or out of the app. Android asks it that way only when the manifest
 * says the app answers so.
 */
class BackManifestTest {
    @Test fun theManifestSaysTheAppAnswersBackAheadOfTheGesture() {
        val manifest = DocumentBuilderFactory.newInstance()
            .apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(File("src/main/AndroidManifest.xml"))
        val application = manifest.getElementsByTagName("application").item(0) as Element
        assertEquals("true", application.getAttributeNS(ANDROID, "enableOnBackInvokedCallback"))
    }

    private companion object {
        const val ANDROID = "http://schemas.android.com/apk/res/android"
    }
}
