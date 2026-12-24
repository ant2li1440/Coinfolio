package com.coinfolio.portfolio

import android.app.Dialog
import android.os.Looper
import android.view.View
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.domain.Portfolio
import com.google.firebase.FirebaseApp
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * Where another asset (cash, a deposit, gold) is added, in the real MainActivity with the fixture's portfolio. The
 * «+» opens the page of coins, which offers «Добавить другой актив» under «Добавить монету»; that closes the page and
 * opens the form of another asset. The home page has a row for the other assets only while there are some.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AddOtherAssetTest {
    @get:Rule val compose = createEmptyComposeRule()

    private lateinit var controller: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()

    @Before fun start() {
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        OfflineQuotes.install(app)
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller.get()
        fixture.seed()
    }

    /** The activity goes and what it left scheduled runs (see PageHeadingTest). */
    @After fun stop() {
        AppLanguage.use(false)
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The home page, drawn anew. */
    private fun home(): View {
        fixture.set("selectedSection", "portfolio")
        fixture.set("selectedCoinId", null)
        fixture.invoke("render")
        idle()
        return fixture.get("pageView") as View
    }

    private fun texts(root: View) = UiNodes.texts(root).map { it.value }

    /** The dialog shown last, drawn after each layout as on a device (see WindowFrames). */
    private fun latest(): Dialog {
        val dialog = ShadowDialog.getLatestDialog()
        WindowFrames.drawAfterLayout(dialog.window!!)
        idle()
        return dialog
    }

    /** The «+» of the bottom bar is tapped on the home page: the page it opens. */
    private fun plus(): Dialog {
        home()
        fixture.invoke("addPurchaseFromNavigation")
        idle()
        return latest()
    }

    @Test fun thePlusOpensThePageOfCoinsWithBothButtons() {
        val page = plus()
        val shown = texts(page.window!!.decorView)
        assertTrue(shown.toString(), shown.contains("Выберите монету"))
        val add = UiNodes.find(page.window!!.decorView, "Добавить монету")
        val other = UiNodes.find(page.window!!.decorView, OTHER)
        assertNotNull("«Добавить монету» stays", add)
        assertNotNull("«$OTHER» is offered", other)
        assertTrue(other!!.bounds.top >= add!!.bounds.bottom)
        page.dismiss()
    }

    @Test fun addAnotherAssetClosesThePageAndOpensTheFormOfAnotherAsset() {
        val page = plus()

        assertTrue(UiNodes.find(page.window!!.decorView, OTHER)!!.click())
        idle()

        assertFalse("The page of coins closed", page.isShowing)
        val form = latest()
        assertTrue("Another form is open", form !== page && form.isShowing)
        assertEquals("Другой актив", UiDialogs.title(form))
        assertEquals("Отмена", UiDialogs.negative(form).text)
        assertEquals("Сохранить", UiDialogs.positive(form).text)
        form.dismiss()
    }

    /** A coin is still chosen as before: its purchase form opens. */
    @Test fun aCoinChosenOnThePageStillOpensItsPurchase() {
        val page = plus()

        assertTrue(UiCoinChoice.pick(page.window!!.decorView, "ethereum"))
        idle()

        val form = latest()
        assertTrue(form !== page && form.isShowing)
        val shown = texts(form.window!!.decorView)
        form.dismiss()
        assertTrue(shown.toString(), shown.contains("Добавить покупку"))
    }

    @Test fun theHomePageHasARowForOtherAssetsOnlyWhileThereAreSome() {
        assertTrue("The fixture has two", texts(home()).contains("Другие активы"))

        @Suppress("UNCHECKED_CAST")
        (fixture.get("otherAssets") as MutableList<Portfolio.OtherAsset>).clear()

        val none = texts(home())
        assertFalse(none.toString(), none.contains("Другие активы"))
        assertFalse(none.toString(), none.any { it.contains("наличные") })
    }

    private companion object {
        const val DRAIN_MS = 500L

        /** Under «Добавить монету» on the page the «+» opens. */
        const val OTHER = "Добавить другой актив"
    }
}
