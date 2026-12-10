package com.coinfolio.portfolio

import android.app.AlertDialog
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ListView
import android.widget.Spinner
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.CoinSearch
import com.coinfolio.portfolio.domain.Portfolio
import java.time.Duration
import java.util.function.BooleanSupplier
import java.util.function.Consumer
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog

/** Choosing a coin and adding one by hand: what is saved, and what a refused save brings back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CoinPickerTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }

    /** The dialogs are made and shown as the app makes and shows them. */
    private val dialogs = AccountDialogs(activity, kit, motion) { false }
    private val custom = LinkedHashMap<String, Portfolio.Asset>()
    private val saved = mutableListOf<Portfolio.Asset>()
    private var answer: Consumer<String?>? = null
    private var canSave = true
    private var sameSession = true
    private var renders = 0
    private val picked = mutableListOf<Portfolio.Asset>()

    /** The open account, as the app keeps it; [AccountSession.next] is what opening another one does. */
    private val account = AccountSession(activity) { null }

    /** What CoinGecko finds for any term. */
    private val coin = Portfolio.asset("solana")!!

    /** Where CoinGecko is asked: the search waits there until the test lets it answer. */
    private val coinGecko = StandardTestDispatcher()

    private val picker = CoinPicker(activity, kit, object : CoinPicker.Host {
        override fun session() = BooleanSupplier { sameSession }
        override fun sessionScope() = account.scope()
        override fun canSave() = canSave
        override fun assets() = listOf(Portfolio.asset("bitcoin"), Portfolio.asset("ethereum"))
        override fun customAssets() = custom
        override fun save(asset: Portfolio.Asset, answered: Consumer<String?>) {
            saved += asset
            answer = answered
        }
        override fun dialog(): AlertDialog.Builder = dialogs.builder()
        override fun show(dialog: AlertDialog) = dialogs.show(dialog)
        override fun render() { renders++ }
    })

    @Before fun russian() {
        I18n.use(false)
        AppContainer.of(activity).replaceCoinSearch(CoinSearch({ listOf(coin) }, coinGecko))
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun latest() = ShadowAlertDialog.getLatestAlertDialog() as AlertDialog

    /** The text fields under [v], an EditText or a Compose field alike. */
    private fun fields(v: View): List<UiFields.Field> = UiFields.all(v)

    /** Every text under [v], from a TextView or a Compose text alike (the dialog's lines are drawn by Compose). */
    private fun texts(v: View): List<String> = UiNodes.texts(v).map { it.value }

    /**
     * Every text of [dialog] once Compose has shown its last change: a line of the dialog drawn by Compose (what the
     * search is doing, what is wrong) shows a new text on its next frame, which the test's own clock gives.
     */
    private fun shown(dialog: AlertDialog): List<String> {
        Snapshot.sendApplyNotifications()
        compose.waitForIdleIfShown()
        return texts(dialog.window!!.decorView)
    }

    private fun fill(id: String, name: String, symbol: String): AlertDialog {
        picker.confirm(null) { picked += it }
        idle()
        val form = latest()
        // Drawn after each layout, as on a device: Compose waits for that before it is idle (see WindowFrames).
        WindowFrames.drawAfterLayout(form.window!!)
        for ((at, value) in listOf(id, name, symbol).withIndex()) {
            fields(form.window!!.decorView)[at].type(value)
            idle()
        }
        return form
    }

    @Test fun theChosenCoinIsPassedOn() {
        picker.choose { picked += it }
        idle()
        latest().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        idle()
        assertEquals(listOf("bitcoin"), picked.map { it.id })
    }

    /**
     * The list of «Выберите монету» opens over the dialog in a window of its own: each coin named with its ID, as
     * the rows show it, and the coin tapped there is the one passed on.
     */
    @Test fun theCoinTappedInTheOpenListIsPassedOn() {
        picker.choose { picked += it }
        idle()
        val dialog = latest()
        val spinner = views(dialog.window!!.decorView).filterIsInstance<Spinner>().single()
        assertTrue(spinner.performClick())
        pass(FRAME_MS)
        val list = shadowOf(RuntimeEnvironment.getApplication()).latestPopupWindow.contentView
            .let { views(it) }.filterIsInstance<ListView>().single()
        val named = texts(list).filter { " · " in it }
        assertEquals(listOf("Bitcoin · BTC\nID: bitcoin", "Ethereum · ETH\nID: ethereum"), named)

        val ethereum = list.getChildAt(1)
        list.performItemClick(ethereum, 1, list.getItemIdAtPosition(1))
        pass(FRAME_MS)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        idle()
        assertEquals(listOf("ethereum"), picked.map { it.id })
    }

    private fun views(view: View): List<View> {
        val group = view as? ViewGroup ?: return listOf(view)
        return listOf(view) + (0 until group.childCount).flatMap { views(group.getChildAt(it)) }
    }

    @Test fun aCoinAddedByHandIsShownAtOnceAndRemovedWhenTheCloudRefusesIt() {
        val form = fill("my-coin", "Моя монета", "my")
        form.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        idle()
        assertFalse(form.isShowing)
        assertEquals("MY", custom["my-coin"]!!.symbol)
        assertEquals(listOf("my-coin"), saved.map { it.id })
        assertEquals(listOf("my-coin"), picked.map { it.id })
        assertEquals(1, renders)
        answer!!.accept("PERMISSION_DENIED")
        assertNull("The refused coin is gone", custom["my-coin"])
        assertEquals(2, renders)
    }

    @Test fun aRefusedEditBringsBackThePreviousDefinition() {
        custom["my-coin"] = Portfolio.Asset("my-coin", "OLD", "Старая", "◈")
        fill("my-coin", "Новая", "new").getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        assertEquals("NEW", custom["my-coin"]!!.symbol)
        answer!!.accept(null)
        assertEquals("A saved edit stays", "NEW", custom["my-coin"]!!.symbol)
        fill("my-coin", "Ещё", "more").getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        answer!!.accept("network")
        assertEquals("NEW", custom["my-coin"]!!.symbol)
    }

    @Test fun thePreviewShowsTheCoinOnceTypingPauses() {
        val form = fill("my-co", "Моя монета", "my")
        pass(PREVIEW_PAUSE / 2)
        fields(form.window!!.decorView)[0].type("my-coin")
        pass(PREVIEW_PAUSE - 1)
        assertFalse("Each change restarts the pause", texts(form.window!!.decorView).contains("Моя монета · MY"))
        pass(1)
        val shown = texts(form.window!!.decorView)
        assertTrue(shown.toString(), shown.contains("Моя монета · MY"))
    }

    @Test fun anInvalidIdKeepsTheFormOpenWithItsError() {
        val form = fill("Not An Id!", "Монета", "x")
        form.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        idle()
        assertTrue(form.isShowing)
        assertTrue(saved.isEmpty())
        val shown = shown(form)
        assertTrue(shown.toString(), shown.contains("Укажите корректный идентификатор CoinGecko."))
    }

    /** «Добавить монету» opened, [term] typed and «Найти» pressed. */
    private fun searchFor(term: String): AlertDialog {
        picker.search { picked += it }
        idle()
        val dialog = latest()
        // Drawn after each layout, as on a device: Compose waits for that before it is idle (see WindowFrames).
        WindowFrames.drawAfterLayout(dialog.window!!)
        fields(dialog.window!!.decorView).single().type(term)
        assertTrue("«Найти» handled the tap", findButton(dialog).click())
        return dialog
    }

    /**
     * «Найти» as a screen reader finds it, once Compose has shown the dialog's last change: it shows one on its next
     * frame, which the test's own clock gives (see QuoteControlsTest.onScreen).
     */
    private fun findButton(dialog: AlertDialog): UiNodes.Node {
        Snapshot.sendApplyNotifications()
        compose.waitForIdleIfShown()
        return UiNodes.find(dialog.window!!.decorView, "Найти")!!
    }

    /** CoinGecko answers the searches made so far, and the dialog hears it. */
    private fun answer() {
        coinGecko.scheduler.runCurrent()
        idle()
    }

    private fun listed(dialog: AlertDialog) =
        texts(dialog.window!!.decorView).any { it.startsWith("${coin.name} · ${coin.symbol}") }

    @Test fun theCoinsFoundAreListedForTheSameAccount() {
        val dialog = searchFor("sol")
        assertTrue(shown(dialog).contains("Ищем монеты…"))
        assertFalse("One search at a time", findButton(dialog).enabled)
        answer()
        assertTrue("The coin found is listed", listed(dialog))
        assertFalse(shown(dialog).contains("Ищем монеты…"))
        assertTrue("Another search can start", findButton(dialog).enabled)
    }

    @Test fun coinsFoundAfterTheAccountChangedAreNotListed() {
        val dialog = searchFor("sol")
        sameSession = false
        account.next()
        answer()
        assertFalse("Nothing found for the old account is listed", listed(dialog))
    }

    @Test fun nothingIsSavedForAnotherAccountOrWithoutTheCloud() {
        val form = fill("my-coin", "Моя монета", "my")
        sameSession = false
        form.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        idle()
        assertFalse(form.isShowing)
        assertTrue(saved.isEmpty())
        assertTrue(custom.isEmpty())
        canSave = false
        val before = latest()
        picker.confirm(null) { picked += it }
        picker.search { picked += it }
        idle()
        assertTrue("No form without the cloud", before === latest())
    }

    private companion object {
        /** The preview waits this long after the last change of the id. */
        const val PREVIEW_PAUSE = 800L

        /** Long enough for a window just opened to be laid out. */
        const val FRAME_MS = 100L
    }
}
