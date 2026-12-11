package com.coinfolio.portfolio

import android.app.Dialog
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.CoinSearch
import com.coinfolio.portfolio.domain.Portfolio
import java.time.Duration
import java.util.function.BooleanSupplier
import java.util.function.Consumer
import kotlin.math.roundToInt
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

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
        override fun question(): KitDialog.Builder = dialogs.question()
        override fun show(dialog: Dialog) = dialogs.show(dialog)
        override fun render() { renders++ }
    })

    @Before fun russian() {
        AppLanguage.use(false)
        AppContainer.of(activity).replaceCoinSearch(CoinSearch({ listOf(coin) }, coinGecko))
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun latest(): Dialog = ShadowDialog.getLatestDialog()

    /** The text fields under [v], an EditText or a Compose field alike. */
    private fun fields(v: View): List<UiFields.Field> = UiFields.all(v)

    /** Every text under [v], from a TextView or a Compose text alike (the dialog's lines are drawn by Compose). */
    private fun texts(v: View): List<String> = UiNodes.texts(v).map { it.value }

    /**
     * Every text of [dialog] once Compose has shown its last change: a part of the dialog drawn by Compose (what the
     * search is doing, what is wrong, the coin's row) shows a change on its next frame, which the test's own clock
     * gives.
     */
    private fun shown(dialog: Dialog): List<String> {
        Snapshot.sendApplyNotifications()
        compose.waitForIdleIfShown()
        return texts(dialog.window!!.decorView)
    }

    private fun fill(id: String, name: String, symbol: String): Dialog {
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
        UiDialogs.positive(latest()).press()
        idle()
        assertEquals(listOf("bitcoin"), picked.map { it.id })
    }

    /**
     * The list of «Выберите монету» shows the first coin, without its ID; it opens over the dialog in a window of its
     * own, each coin named with its ID. The coin tapped there closes the list, is shown in it, and is passed on.
     */
    @Test fun theCoinTappedInTheOpenListIsPassedOn() {
        picker.choose { picked += it }
        idle()
        val dialog = latest()
        val choice = UiDropDowns.find(dialog.window!!.decorView)
        assertEquals(listOf("Bitcoin · BTC"), choice.shown)
        assertTrue(choice.open())
        pass(FRAME_MS)
        val list = openList()!!
        val named = list.rows.map { row -> row.texts.filter { " · " in it } }
        assertEquals(listOf(listOf("Bitcoin · BTC\nID: bitcoin"), listOf("Ethereum · ETH\nID: ethereum")), named)

        assertTrue(list.rows[1].click())
        pass(FRAME_MS)
        assertNull("The list closed", openList())
        // The closed list shows the coin on its next frame, which the test's own clock gives when Compose draws it.
        Snapshot.sendApplyNotifications()
        compose.waitForIdleIfShown()
        assertEquals(listOf("Ethereum · ETH"), UiDropDowns.find(dialog.window!!.decorView).shown)
        UiDialogs.positive(dialog).press()
        idle()
        assertEquals(listOf("ethereum"), picked.map { it.id })
    }

    /** The list open over the dialog, or null. */
    private fun openList(): UiDropDowns.OpenList? = UiDropDowns.open(ComposeWindows.windows())

    /** «Выберите монету» with its list opened: the dialog and the list closed in it. */
    private fun opened(): Pair<Dialog, UiDropDowns.DropDown> {
        picker.choose { picked += it }
        idle()
        val dialog = latest()
        val choice = UiDropDowns.find(dialog.window!!.decorView)
        assertTrue(choice.open())
        pass(FRAME_MS)
        return dialog to choice
    }

    /**
     * The list opens over the closed one, at its top left corner, as wide as it less the place its arrow takes at its
     * end (48dp), and as tall as its rows when they fit on the screen.
     */
    @Test fun theListOpensOverTheClosedOneAtItsPlace() {
        val (_, choice) = opened()
        val list = openList()!!
        val arrow = (ARROW_DP * activity.resources.displayMetrics.density).roundToInt()
        assertEquals(choice.bounds.left, list.bounds.left)
        assertEquals(choice.bounds.top, list.bounds.top)
        assertEquals(choice.bounds.width() - arrow, list.bounds.width())
        assertEquals(list.rows.sumOf { it.bounds.height() }, list.bounds.height())
        assertEquals(list.bounds.top, list.rows.first().bounds.top)
    }

    /** Back closes the open list: the dialog stays, with the coin it showed, and that coin is passed on. */
    @Test fun backClosesTheListAndKeepsTheCoin() {
        val (dialog, _) = opened()
        assertTrue(openList()!!.back())
        pass(FRAME_MS)
        assertNull("The list closed", openList())
        assertTrue("The dialog stays", dialog.isShowing)
        assertEquals(listOf("Bitcoin · BTC"), UiDropDowns.find(dialog.window!!.decorView).shown)
        assertTrue(picked.isEmpty())
        UiDialogs.positive(dialog).press()
        idle()
        assertEquals(listOf("bitcoin"), picked.map { it.id })
    }

    /** A tap outside the open list closes it, and only it: the dialog stays, with the coin it showed. */
    @Test fun aTapOutsideTheListClosesItAndKeepsTheCoin() {
        val (dialog, _) = opened()
        assertTrue(openList()!!.tapBelow())
        pass(FRAME_MS)
        assertNull("The list closed", openList())
        assertTrue("The dialog stays", dialog.isShowing)
        assertEquals(listOf("Bitcoin · BTC"), UiDropDowns.find(dialog.window!!.decorView).shown)
        assertTrue(picked.isEmpty())
    }

    /** The labels of [dialog]'s buttons in their places: negative, positive, neutral; null where none is. */
    private fun buttons(dialog: Dialog): List<String?> = listOf(UiDialogs.negative(dialog), UiDialogs.positive(dialog),
        UiDialogs.neutral(dialog)).map { button -> button.text.takeIf { button.shown } }

    /** «Выберите монету» offers «Отмена», «Продолжить» and «Добавить монету», and nothing more. */
    @Test fun theChoiceOffersCancelContinueAndAddACoin() {
        picker.choose { picked += it }
        idle()
        val choice = latest()
        assertEquals("Выберите монету", UiDialogs.title(choice))
        assertEquals(listOf("Отмена", "Продолжить", "Добавить монету"), buttons(choice))
    }

    /** «Отмена» closes «Выберите монету», passing no coin on; «Добавить монету» opens the search in its place. */
    @Test fun cancelPassesNoCoinOnAndAddACoinOpensTheSearch() {
        picker.choose { picked += it }
        idle()
        val choice = latest()
        assertTrue(UiDialogs.negative(choice).press())
        idle()
        assertFalse("«Отмена» closes the dialog", choice.isShowing)
        picker.choose { picked += it }
        idle()
        val again = latest()
        assertTrue(UiDialogs.neutral(again).press())
        idle()
        assertFalse("«Добавить монету» closes the choice", again.isShowing)
        val search = latest()
        assertEquals("Добавить монету", UiDialogs.title(search))
        assertEquals(listOf("Закрыть", null, "Ввести вручную"), buttons(search))
        assertTrue("No coin is passed on", picked.isEmpty())
    }

    /** «Ввести вручную» opens «Данные монеты»; «Отмена» there and «Закрыть» of the search save and pass on nothing. */
    @Test fun byHandOpensTheCoinFormAndClosingEitherPassesNothingOn() {
        picker.search { picked += it }
        idle()
        val search = latest()
        assertTrue(UiDialogs.neutral(search).press())
        idle()
        assertFalse("«Ввести вручную» closes the search", search.isShowing)
        val form = latest()
        assertEquals("Данные монеты", UiDialogs.title(form))
        assertEquals(listOf("Отмена", "Добавить", null), buttons(form))
        assertTrue(UiDialogs.negative(form).press())
        idle()
        assertFalse("«Отмена» closes the form", form.isShowing)
        picker.search { picked += it }
        idle()
        val closed = latest()
        assertTrue(UiDialogs.negative(closed).press())
        idle()
        assertFalse("«Закрыть» closes the search", closed.isShowing)
        assertTrue("Nothing is saved", saved.isEmpty())
        assertTrue("No coin is passed on", picked.isEmpty())
    }

    @Test fun theWindowsAreDrawnByCompose() {
        picker.choose { picked += it }
        idle()
        assertEquals("KitDialog", latest().javaClass.simpleName)
        picker.search { picked += it }
        idle()
        assertEquals("KitDialog", latest().javaClass.simpleName)
        picker.confirm(null) { picked += it }
        idle()
        assertEquals("KitDialog", latest().javaClass.simpleName)
    }

    @Test fun theWindowsAreSaidInEnglish() {
        AppLanguage.use(true)
        picker.choose { picked += it }
        idle()
        val choice = latest()
        assertEquals("Choose a coin", UiDialogs.title(choice))
        assertEquals(listOf("Cancel", "Continue", "Add a coin"), buttons(choice))
        picker.search { picked += it }
        idle()
        val search = latest()
        assertEquals("Add a coin", UiDialogs.title(search))
        assertEquals(listOf("Close", null, "Enter manually"), buttons(search))
        picker.confirm(null) { picked += it }
        idle()
        val form = latest()
        assertEquals("Coin details", UiDialogs.title(form))
        assertEquals(listOf("Cancel", "Add", null), buttons(form))
    }

    private fun views(view: View): List<View> {
        val group = view as? ViewGroup ?: return listOf(view)
        return listOf(view) + (0 until group.childCount).flatMap { views(group.getChildAt(it)) }
    }

    @Test fun aCoinAddedByHandIsShownAtOnceAndRemovedWhenTheCloudRefusesIt() {
        val form = fill("my-coin", "Моя монета", "my")
        UiDialogs.positive(form).press()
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
        UiDialogs.positive(fill("my-coin", "Новая", "new")).press()
        assertEquals("NEW", custom["my-coin"]!!.symbol)
        answer!!.accept(null)
        assertEquals("A saved edit stays", "NEW", custom["my-coin"]!!.symbol)
        UiDialogs.positive(fill("my-coin", "Ещё", "more")).press()
        answer!!.accept("network")
        assertEquals("NEW", custom["my-coin"]!!.symbol)
    }

    @Test fun thePreviewShowsTheCoinOnceTypingPauses() {
        val form = fill("my-co", "Моя монета", "my")
        pass(PREVIEW_PAUSE / 2)
        fields(form.window!!.decorView)[0].type("my-coin")
        pass(PREVIEW_PAUSE - 1)
        // Read as it is: waiting for Compose's next frame would move the clock on past the pause. Any row shown before
        // would be drawn already: Compose draws a frame as the clock passes.
        assertFalse("Each change restarts the pause", texts(form.window!!.decorView).contains("Моя монета · MY"))
        pass(1)
        val shown = shown(form)
        assertTrue(shown.toString(), shown.contains("Моя монета · MY"))
    }

    @Test fun anInvalidIdKeepsTheFormOpenWithItsError() {
        val form = fill("Not An Id!", "Монета", "x")
        UiDialogs.positive(form).press()
        idle()
        assertTrue(form.isShowing)
        assertTrue(saved.isEmpty())
        val shown = shown(form)
        assertTrue(shown.toString(), shown.contains("Укажите корректный идентификатор CoinGecko."))
    }

    /** «Добавить монету» opened, [term] typed and «Найти» pressed. */
    private fun searchFor(term: String): Dialog {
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
    private fun findButton(dialog: Dialog): UiNodes.Node {
        Snapshot.sendApplyNotifications()
        compose.waitForIdleIfShown()
        return UiNodes.find(dialog.window!!.decorView, "Найти")!!
    }

    /** CoinGecko answers the searches made so far, and the dialog hears it. */
    private fun answer() {
        coinGecko.scheduler.runCurrent()
        idle()
    }

    /** Whether the coin is listed under «Найти», once Compose has shown the dialog's last change ([shown]). */
    private fun listed(dialog: Dialog) = shown(dialog).any { it.startsWith("${coin.name} · ${coin.symbol}") }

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
        UiDialogs.positive(form).press()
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

        /** The place the closed list's arrow takes at its end, which the open list leaves out. */
        const val ARROW_DP = 48
    }
}
