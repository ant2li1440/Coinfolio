package com.coinfolio.portfolio

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element

/**
 * The app tells Android ahead of each back gesture whether it takes Back (BackNavigation), so from Android 13 on the
 * system can show where the gesture leads: home or out of the app. Android asks it that way only when the manifest
 * says the app answers so.
 */
class BackManifestTest {
    private val manifest = parsed("src/main/AndroidManifest.xml")

    private fun parsed(path: String): Document = DocumentBuilderFactory.newInstance()
        .apply { isNamespaceAware = true }
        .newDocumentBuilder()
        .parse(File(path))

    private fun Document.elements(kind: String): List<Element> =
        getElementsByTagName(kind).let { found -> List(found.length) { found.item(it) as Element } }

    private fun elements(kind: String): List<Element> = manifest.elements(kind)

    private fun Element.of(name: String): String = getAttributeNS(ANDROID, name)

    @Test fun theManifestSaysTheAppAnswersBackAheadOfTheGesture() {
        assertEquals("true", elements("application").single().of("enableOnBackInvokedCallback"))
    }

    /**
     * What the manifest promises for the safety of the data: nothing in Android's own backups, no traffic that is not
     * encrypted, only the main screen open to other apps, and no other app's screen inside this app's task.
     */
    @Test fun theManifestKeepsTheDataInTheApp() {
        val application = elements("application").single()
        assertEquals("false", application.of("allowBackup"))
        assertEquals("false", application.of("usesCleartextTraffic"))
        assertEquals("Not a debuggable build", "", application.of("debuggable"))
        val open = listOf("activity", "activity-alias", "service", "receiver", "provider").flatMap(::elements)
            .filter { it.of("exported") != "false" }
        assertEquals(listOf(".MainActivity"), open.map { it.of("name") })
        assertEquals("", open.single().getAttributeNodeNS(ANDROID, "taskAffinity").value)
    }

    /** Android's own copying takes nothing either: neither to the cloud nor, from Android 12 on, to a new phone. */
    @Test fun androidsOwnCopiesTakeNothing() {
        assertEquals("@xml/data_extraction_rules", elements("application").single().of("dataExtractionRules"))
        val rules = parsed("src/main/res/xml/data_extraction_rules.xml")
        for (way in listOf("cloud-backup", "device-transfer")) {
            val children = rules.elements(way).single().childNodes
            val parts = List(children.length) { children.item(it) }.filterIsInstance<Element>()
            assertEquals(way, setOf("exclude"), parts.map { it.tagName }.toSet())
            assertEquals(way, PLACES, parts.map { it.getAttribute("domain") }.toSet())
            assertEquals("No path narrows it: $way", setOf(""), parts.map { it.getAttribute("path") }.toSet())
        }
    }

    /**
     * The app asks for nothing on the phone but the network, to show notifications, and the camera for a wallet's QR
     * code, without which it works as well.
     */
    @Test fun theAppAsksForFewPermissions() {
        val asked = elements("uses-permission").filter { it.getAttributeNS(TOOLS, "node") != "remove" }
        val names = asked.map { it.of("name").removePrefix("android.permission.") }.toSet()
        assertEquals(setOf("INTERNET", "ACCESS_NETWORK_STATE", "POST_NOTIFICATIONS", "USE_BIOMETRIC", "CAMERA"), names)
        val parts = elements("uses-feature")
        assertTrue(parts.any { it.of("name") == "android.hardware.camera.any" })
        assertEquals(setOf("false"), parts.map { it.of("required") }.toSet())
    }

    private companion object {
        const val ANDROID = "http://schemas.android.com/apk/res/android"
        const val TOOLS = "http://schemas.android.com/tools"

        /** Every place Android can copy an app's data from. */
        val PLACES = listOf("root", "file", "database", "sharedpref").flatMap { listOf(it, "device_$it") }.toSet() +
            "external"
    }
}
