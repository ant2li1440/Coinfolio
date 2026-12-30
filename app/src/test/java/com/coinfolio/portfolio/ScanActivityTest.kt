package com.coinfolio.portfolio

import android.Manifest
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import com.coinfolio.portfolio.data.LockDelay
import com.coinfolio.portfolio.data.ScreenPrivacy
import com.coinfolio.portfolio.data.wallets.Wallet
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/**
 * The screen that reads an address with the camera: Android is asked for the camera once the screen opens and not
 * before, an address read closes it, and of a secret, a link or a text of another kind it says what that is and keeps
 * nothing. The camera is the test's own.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ScanActivityTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val scan get() = AppContainer.of(app).addressScan
    private val camera = ShownCamera()
    private var opened: ActivityController<ScanActivity>? = null
    private val screen get() = opened!!.get()

    @Before fun start() {
        AppLanguage.use(false)
        AppContainer.of(app).codeCamera = camera
        scan.begin(Wallet.LEDGER, "7")
    }

    @After fun stop() {
        AppContainer.of(app).appLock.choose(false)
        opened?.close()
        settle()
    }

    private fun settle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))

    private fun allow() = shadowOf(app).grantPermissions(Manifest.permission.CAMERA)

    private fun open() {
        opened = Robolectric.buildActivity(ScanActivity::class.java).setup()
        settle()
    }

    private fun root(): View = screen.window.decorView

    private fun texts() = UiNodes.texts(root(), whole = true).map { it.value }

    private fun tap(said: String) {
        assertTrue(said, UiNodes.find(root(), said)!!.click())
        settle()
    }

    private fun shows(code: String) {
        camera.read!!(code)
        settle()
    }

    /** Android's own question is answered. */
    private fun answered(allowed: Boolean) {
        val asked = shadowOf(screen).lastRequestedPermission
        if (allowed) allow()
        val answer = if (allowed) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
        screen.onRequestPermissionsResult(asked.requestCode, asked.requestedPermissions, intArrayOf(answer))
        settle()
    }

    @Test fun anAddressReadClosesTheScreen() {
        allow()
        open()
        assertNull("Allowed already", shadowOf(screen).lastRequestedPermission)
        assertTrue(texts().toString(), "Наведите камеру на QR-код адреса" in texts())
        shows("ethereum:$EVM@1")
        assertTrue(screen.isFinishing)
        shows("bitcoin:1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa")
        val answer = scan.take()!!
        assertEquals("The first one is taken", EVM, answer.address)
        assertEquals(listOf(Wallet.LEDGER, "7"), listOf(answer.asked.kind, answer.asked.owner))
        assertNull("Once", scan.take())
    }

    @Test fun whatIsNoAddressIsSaidAndTheCameraLooksOn() {
        allow()
        open()
        shows("wc:abc@2?relay-protocol=irn&symKey=1")
        assertTrue(texts().any { it.startsWith("Это код для подключения к сайту, а не адрес.") })
        shows("hello")
        assertTrue(texts().toString(), Texts.get(app, R.string.refused_unknown) in texts())
        for (secret in listOf(WORDS, KEY)) {
            shows(secret)
            assertTrue(texts().any { it.startsWith("Это секретный код кошелька, а не адрес") })
            assertFalse("Not shown", texts().any { it.contains(secret) })
        }
        assertFalse(screen.isFinishing)
        assertNull(scan.take())
        assertNotNull("Still looked for", scan.asked)
        shows(EVM)
        assertEquals(EVM, scan.take()!!.address)
    }

    /** Sui or Starknet: which one its owner says once the screen is closed (FollowForm). */
    @Test fun anAddressOfOneOfSeveralNetworksIsTaken() {
        allow()
        open()
        val sui = "0x2F7fe60029c6cea307f1b1ef07a42b6a41055b46c95379d5636143f7451b584e"
        shows(sui)
        assertEquals(sui, scan.take()!!.address)
    }

    @Test fun theCameraIsAskedForAndUsedOnceAllowed() {
        open()
        val asked = shadowOf(screen).lastRequestedPermission.requestedPermissions
        assertEquals(listOf(Manifest.permission.CAMERA), asked.toList())
        assertNull("Not before it is allowed", camera.read)
        answered(true)
        assertNotNull(camera.read)
    }

    /** Refused for good, only the phone's settings can allow it; the address can be typed in either case. */
    @Test fun withoutTheCameraItSaysWhyAndLeadsElsewhere() {
        open()
        answered(false)
        assertTrue(texts().any { it.startsWith("Камера нужна, только чтобы прочитать QR-код.") })
        assertNull(camera.read)
        tap("Разрешить камеру")
        val settings = shadowOf(screen).nextStartedActivity
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, settings.action)
        assertEquals("package:${app.packageName}", settings.dataString)
        opened!!.pause()
        allow()
        opened!!.resume()
        settle()
        assertNotNull("Allowed there", camera.read)

        tap("Добавить адрес вручную")
        assertTrue(screen.isFinishing)
        val answer = scan.take()!!
        assertNull(answer.address)
        assertEquals(Wallet.LEDGER, answer.asked.kind)
    }

    @Test fun aCameraThatDoesNotStartIsSaid() {
        allow()
        open()
        camera.failed!!()
        settle()
        assertTrue(texts().toString(), texts().any { it.startsWith("Камера не включилась.") })
        assertFalse("There is nothing to allow", "Разрешить камеру" in texts())
    }

    @Test fun closedItAnswersNothing() {
        allow()
        open()
        tap("Закрыть")
        assertTrue(screen.isFinishing)
        assertNull(scan.take())
    }

    /** Android closed the app while the screen was open: nobody knows any more what the address was for. */
    @Test fun withNothingToReadItCloses() {
        scan.done(EVM)
        scan.take()
        open()
        assertTrue(screen.isFinishing)
        assertNull(shadowOf(screen).lastRequestedPermission)
    }

    @Test fun overALockedAppItCloses() {
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(true)
        val lock = AppContainer.of(app).appLock
        lock.delay = LockDelay.AT_ONCE
        lock.choose(true)
        allow()
        open()
        assertFalse("Open for its owner", screen.isFinishing)
        opened!!.pause().stop()
        opened!!.restart().start().resume()
        assertTrue(lock.locked())
        assertTrue(screen.isFinishing)
    }

    @Test fun noOtherAppOpensItAndNoPictureIsTakenOfIt() {
        val info = app.packageManager.getActivityInfo(ComponentName(app, ScanActivity::class.java), 0)
        assertFalse(info.exported)
        allow()
        ScreenPrivacy.of(app).noPictures = true
        open()
        assertTrue(screen.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
    }

    private companion object {
        const val EVM = "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed"
        val WORDS = "abandon ".repeat(11) + "about"

        /** The private key of the first of Bitcoin's own examples, which everybody knows. */
        const val KEY = "5HueCGU8rMjxEXxiPuD5BDku4MkFqeZyd4dZ1jvhTVqvbTLvyTJ"
    }
}
