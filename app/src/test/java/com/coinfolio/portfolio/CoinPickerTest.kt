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
import com.coinfolio.portfolio.ui.purchases.CoinChoicePageView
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * Choosing a coin on «Выберите монету» (its list, its search and «Добавить монету») and adding one by hand: what is
 * saved, and what a refused save brings back.
 */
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

    /** The coins the portfolio knows: what «Выберите монету» lists. */
    private var known: List<Portfolio.Asset> = listOf(Portfolio.asset("bitcoin"), Portfolio.asset("ethereum"))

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
        override fun assets() = known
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

    /** «Выберите монету» open, drawn after each layout as on a device (see WindowFrames). */
    private fun choice(): Dialog {
        picker.choose { picked += it }
        idle()
        val page = latest()
        WindowFrames.drawAfterLayout(page.window!!)
        compose.waitForIdleIfShown()
        return page
    }

    /** The ids of the coins [page] lists, from the top, once Compose has shown its last change. */
    private fun coins(page: Dialog): List<String> {
        Snapshot.sendApplyNotifications()
        compose.waitForIdleIfShown()
        return UiCoinChoice.listed(page.window!!.decorView)
    }

    /** Types [words] in the search of [page], in place of what was typed there. */
    private fun search(page: Dialog, words: String) {
        fields(page.window!!.decorView).single().type(words)
        idle()
    }

    /** The control of [page] a screen reader calls [description], once Compose has shown its last change. */
    private fun control(page: Dialog, description: String): UiNodes.Node {
        Snapshot.sendApplyNotifications()
        compose.waitForIdleIfShown()
        return UiNodes.find(page.window!!.decorView, description)!!
    }

    /** «Выберите монету» with «Добавить другой актив», which counts in [others], drawn as [choice] is. */
    private fun choiceWithOther(others: IntArray): Dialog {
        picker.choose(null, { picked += it }) { others[0]++ }
        idle()
        val page = latest()
        WindowFrames.drawAfterLayout(page.window!!)
        compose.waitForIdleIfShown()
        return page
    }

    /** Opened for a coin alone (the coin a swap gives), the page offers «Добавить монету» and no other asset. */
    @Test fun aChoiceOfACoinAloneOffersNoOtherAsset() {
        val page = choice()
        control(page, "Добавить монету")
        assertNull(UiNodes.find(page.window!!.decorView, OTHER))
    }

    /**
     * Opened for a new purchase, the page has «Добавить другой актив» under «Добавить монету»: a tap closes the page
     * and adds another asset, and no coin is passed on.
     */
    @Test fun theOtherAssetButtonIsUnderAddACoinAndAddsAnotherAsset() {
        val others = IntArray(1)
        val page = choiceWithOther(others)
        assertEquals("The coins are listed as before", listOf("bitcoin", "ethereum"), coins(page))
        val add = control(page, "Добавить монету")
        val other = control(page, OTHER)
        assertTrue("Under «Добавить монету»: $add, $other", other.bounds.top >= add.bounds.bottom)

        assertTrue(other.click())
        idle()

        assertFalse("The page closed", page.isShowing)
        assertEquals(1, others[0])
        assertTrue("No coin is passed on", picked.isEmpty())
    }

    /** After another account opened, the button only closes the page. */
    @Test fun theOtherAssetButtonAddsNothingForAnotherAccount() {
        val others = IntArray(1)
        val page = choiceWithOther(others)
        sameSession = false

        assertTrue(control(page, OTHER).click())
        idle()

        assertFalse(page.isShowing)
        assertEquals(0, others[0])
    }

    @Test fun theOtherAssetButtonIsSaidInEnglish() {
        AppLanguage.use(true)
        try {
            val page = choiceWithOther(IntArray(1))
            control(page, "Add another asset")
            page.dismiss()
        } finally {
            AppLanguage.use(false)
        }
    }

    /** «Выберите монету» lists every coin; a tap on one closes the page and passes that coin on. */
    @Test fun theCoinTappedIsPassedOnAndThePageCloses() {
        val page = choice()
        assertTrue(shown(page).toString(), shown(page).contains("Выберите монету"))
        assertEquals(listOf("bitcoin", "ethereum"), coins(page))
        assertTrue(UiCoinChoice.pick(page.window!!.decorView, "ethereum"))
        idle()
        assertFalse("The page closed", page.isShowing)
        assertEquals(listOf("ethereum"), picked.map { it.id })
    }

    /**
     * The words typed at the top leave the coins they find, by name, ticker or id, in letters of either case; with
     * none typed (or only spaces) every coin is listed again.
     */
    @Test fun theSearchLeavesTheCoinsItFinds() {
        val page = choice()
        search(page, "ETH")
        assertEquals(listOf("ethereum"), coins(page))
        search(page, "bitc")
        assertEquals(listOf("bitcoin"), coins(page))
        search(page, "  ")
        assertEquals(listOf("bitcoin", "ethereum"), coins(page))
        search(page, " eth ")
        assertTrue(UiCoinChoice.pick(page.window!!.decorView, "ethereum"))
        idle()
        assertEquals(listOf("ethereum"), picked.map { it.id })
    }

    /**
     * The coins found best come first: for «t», the coins whose ticker starts with it (TRX, TON), then the one whose
     * name does (Tether, USDT); one letter finds none of the coins that only have it inside (Bitcoin). Three letters
     * find those too, after the rest: «eth» finds Ethereum, then Tether.
     */
    @Test fun theCoinsFoundBestComeFirst() {
        known = Portfolio.ASSETS
        val page = choice()
        search(page, "t")
        assertEquals(listOf("tron", "the-open-network", "tether"), coins(page))
        search(page, "usd")
        assertEquals(listOf("tether", "usd-coin"), coins(page))
        search(page, "eth")
        assertEquals(listOf("ethereum", "tether"), coins(page))
    }

    /**
     * Words that find no coin say so in the place of the list, and «Добавить монету» closes the page and opens the
     * CoinGecko search with those words typed in it already.
     */
    @Test fun wordsThatFindNoCoinSaySoAndAddACoinSearchesForThem() {
        val page = choice()
        search(page, "pepe")
        assertEquals(emptyList<String>(), coins(page))
        assertTrue(shown(page).toString(), shown(page).any { it.startsWith("Такой монеты в списке нет.") })
        assertTrue(control(page, "Добавить монету").click())
        idle()
        assertFalse("«Добавить монету» closes the page", page.isShowing)
        val search = latest()
        assertEquals("Добавить монету", UiDialogs.title(search))
        assertEquals(listOf("Закрыть", null, "Ввести вручную"), buttons(search))
        WindowFrames.drawAfterLayout(search.window!!)
        compose.waitForIdleIfShown()
        assertEquals(listOf("pepe"), fields(search.window!!.decorView).map { it.text })
        assertTrue("No coin is passed on", picked.isEmpty())
    }

    /** The back arrow closes «Выберите монету», passing no coin on. */
    @Test fun theBackArrowClosesThePagePassingNoCoinOn() {
        val page = choice()
        assertTrue(control(page, "Закрыть форму").click())
        idle()
        assertFalse("The back arrow closes the page", page.isShowing)
        assertTrue("No coin is passed on", picked.isEmpty())
    }

    /** A coin tapped after another account opened closes the page, but is passed on to nothing. */
    @Test fun aCoinTappedForAnotherAccountIsNotPassedOn() {
        val page = choice()
        sameSession = false
        assertTrue(UiCoinChoice.pick(page.window!!.decorView, "bitcoin"))
        idle()
        assertFalse(page.isShowing)
        assertTrue("No coin is passed on", picked.isEmpty())
    }

    /** The labels of [dialog]'s buttons in their places: negative, positive, neutral; null where none is. */
    private fun buttons(dialog: Dialog): List<String?> = listOf(UiDialogs.negative(dialog), UiDialogs.positive(dialog),
        UiDialogs.neutral(dialog)).map { button -> button.text.takeIf { button.shown } }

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
        assertTrue(views(latest().window!!.decorView).any { it is CoinChoicePageView })
        picker.search { picked += it }
        idle()
        assertEquals("KitDialog", latest().javaClass.simpleName)
        picker.confirm(null) { picked += it }
        idle()
        assertEquals("KitDialog", latest().javaClass.simpleName)
    }

    @Test fun theWindowsAreSaidInEnglish() {
        AppLanguage.use(true)
        val choice = choice()
        assertTrue(shown(choice).toString(), shown(choice).contains("Choose a coin"))
        assertTrue(control(choice, "Add a coin").enabled)
        assertTrue(control(choice, "Close form").enabled)
        assertTrue(control(choice, "Choose Bitcoin, BTC, ID bitcoin").enabled)
        search(choice, "pepe")
        assertTrue(shown(choice).toString(), shown(choice).any { it.startsWith("No such coin in the list.") })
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
        /** Under «Добавить монету» on the page a new purchase opens. */
        const val OTHER = "Добавить другой актив"

        /** The preview waits this long after the last change of the id. */
        const val PREVIEW_PAUSE = 800L
    }
}
