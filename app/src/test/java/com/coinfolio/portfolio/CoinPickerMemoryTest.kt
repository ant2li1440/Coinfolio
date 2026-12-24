package com.coinfolio.portfolio

import android.app.Dialog
import android.os.Bundle
import android.os.Looper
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * The choice of the coin of a new purchase across a recreation of the activity (FormMemory): the page of coins with
 * the words searched for in it, the CoinGecko search with what was typed to search for, and the coin's details as
 * typed open again, and the coin chosen in them goes where it went before.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CoinPickerMemoryTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val dialogs = AccountDialogs(activity, kit, motion) { false }
    private val account = AccountSession(activity) { null }
    private val saved = mutableListOf<Portfolio.Asset>()
    private val picked = mutableListOf<Portfolio.Asset>()

    /** The memory of the activity as it is now: another one after a recreation. */
    private var memory = FormMemory()

    private val picker = CoinPicker(activity, kit, object : CoinPicker.Host {
        override fun session() = BooleanSupplier { true }
        override fun sessionScope() = account.scope()
        override fun canSave() = true
        override fun assets() = listOf(Portfolio.asset("bitcoin"), Portfolio.asset("ethereum"))
        override fun customAssets() = LinkedHashMap<String, Portfolio.Asset>()
        override fun save(asset: Portfolio.Asset, answered: Consumer<String?>) {
            saved += asset
        }
        override fun question(): KitDialog.Builder = dialogs.question()
        override fun show(dialog: Dialog) = dialogs.show(dialog)
        override fun render() = Unit
        override fun forms() = memory
    })

    @Before fun russian() {
        AppLanguage.use(false)
        AppContainer.of(activity).replaceCoinSearch(CoinSearch({ emptyList() }, StandardTestDispatcher()))
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    /** What the choice is kept for, as the purchase form keeps it. */
    private fun kept() = Bundle().apply { putString("for", "purchase") }

    /** The dialog [show] opens, drawn after each layout as on a device (see WindowFrames). */
    private fun open(show: () -> Unit): Dialog {
        show()
        idle()
        return drawn(ShadowDialog.getLatestDialog())
    }

    private fun drawn(dialog: Dialog): Dialog {
        WindowFrames.drawAfterLayout(dialog.window!!)
        idle()
        return dialog
    }

    /** What the memory keeps now, as the activity saves it. */
    private fun state(): Bundle = Bundle().also { memory.save(it) }

    /**
     * The activity recreated: what the memory kept, written out and read back as after the death of its process, is
     * restored in a new one, whose form opens again with the coin chosen in it passed on. Its dialog, or null.
     */
    private fun recreated(): Dialog? {
        val state = parcelled(state())
        val before = ShadowDialog.getLatestDialog()
        dialogs.dismissAll()
        memory = FormMemory()
        memory.restore(state)
        memory.reopen { kind, args -> picker.reopen(kind, args) { picked += it } }
        idle()
        return ShadowDialog.getLatestDialog()?.takeIf { it !== before && it.isShowing }?.let(::drawn)
    }

    private fun fields(dialog: Dialog): List<UiFields.Field> = UiFields.all(dialog.window!!.decorView)

    /** Every text of [dialog] once Compose has shown its last change. */
    private fun texts(dialog: Dialog): List<String> {
        Snapshot.sendApplyNotifications()
        compose.waitForIdleIfShown()
        return UiNodes.texts(dialog.window!!.decorView).map { it.value }
    }

    private fun type(dialog: Dialog, values: List<String>) {
        for ((at, value) in values.withIndex()) fields(dialog)[at].type(value)
        idle()
    }

    /** The ids of the coins [page] lists, from the top, once Compose has shown its last change. */
    private fun coins(page: Dialog): List<String> {
        Snapshot.sendApplyNotifications()
        compose.waitForIdleIfShown()
        return UiCoinChoice.listed(page.window!!.decorView)
    }

    /** The control of [page] a screen reader calls [description], once Compose has shown its last change. */
    private fun control(page: Dialog, description: String): UiNodes.Node {
        Snapshot.sendApplyNotifications()
        compose.waitForIdleIfShown()
        return UiNodes.find(page.window!!.decorView, description)!!
    }

    @Test fun theWordsSearchedForOpenAgainAndTheCoinFoundGoesOn() {
        val page = open { picker.choose(kept()) { picked += it } }
        type(page, listOf("eth"))
        val kept = checkNotNull(state().getBundle(FormMemory.KEY))
        assertEquals("coinChoice", kept.getString("kind"))
        assertEquals("purchase", kept.getBundle("args")!!.getString("for"))

        val again = checkNotNull(recreated())

        assertTrue(texts(again).toString(), texts(again).contains("Выберите монету"))
        assertEquals(listOf("eth"), fields(again).map { it.text })
        assertEquals(listOf("ethereum"), coins(again))
        assertTrue(UiCoinChoice.pick(again.window!!.decorView, "ethereum"))
        idle()
        assertEquals(listOf("ethereum"), picked.map { it.id })
    }

    @Test fun aChoiceWithNothingTypedOpensAgainWithEveryCoin() {
        open { picker.choose(kept()) { picked += it } }

        val again = checkNotNull(recreated())

        assertEquals(listOf(""), fields(again).map { it.text })
        assertEquals(listOf("bitcoin", "ethereum"), coins(again))
    }

    /** The page of a new purchase opens again with «Добавить другой актив», which still adds another asset. */
    @Test fun theChoiceOfANewPurchaseOpensAgainWithTheOtherAssetButton() {
        var others = 0
        open { picker.choose(kept(), { picked += it }) { others++ } }
        val state = parcelled(state())
        dialogs.dismissAll()
        memory = FormMemory()
        memory.restore(state)
        memory.reopen { kind, args -> picker.reopen(kind, args, { picked += it }) { others++ } }
        idle()
        val again = drawn(ShadowDialog.getLatestDialog())

        assertEquals(listOf("bitcoin", "ethereum"), coins(again))
        assertTrue(control(again, "Добавить другой актив").click())
        idle()
        assertFalse(again.isShowing)
        assertEquals(1, others)
    }

    /** Opened again for a coin alone, the page has no such button. */
    @Test fun aChoiceOpenedAgainForACoinAloneHasNoOtherAssetButton() {
        open { picker.choose(kept()) { picked += it } }

        val again = checkNotNull(recreated())

        control(again, "Добавить монету")
        assertNull(UiNodes.find(again.window!!.decorView, "Добавить другой актив"))
    }

    @Test fun aChoiceForAFormKeptItselfIsNotKept() {
        open { picker.choose { picked += it } }

        assertTrue("Nothing is kept", state().isEmpty)
    }

    @Test fun theSearchOpensAgainWithWhatWasTyped() {
        val page = open { picker.choose(kept()) { picked += it } }
        assertTrue(control(page, "Добавить монету").click())
        idle()
        val search = drawn(ShadowDialog.getLatestDialog())
        type(search, listOf("sol"))

        val again = checkNotNull(recreated())

        assertEquals("Добавить монету", UiDialogs.title(again))
        assertEquals(listOf("sol"), fields(again).map { it.text })
    }

    @Test fun theCoinsDetailsOpenAgainAsTypedWithItsRowAndTheCoinGoesOn() {
        val search = open { picker.search(kept()) { picked += it } }
        assertTrue(UiDialogs.neutral(search).press())
        idle()
        val form = drawn(ShadowDialog.getLatestDialog())
        type(form, listOf("my-coin", "Моя монета", "my"))
        val kept = checkNotNull(state().getBundle(FormMemory.KEY))
        assertEquals("coinDetails", kept.getString("kind"))
        assertEquals("purchase", kept.getBundle("args")!!.getString("for"))

        val again = checkNotNull(recreated())

        assertEquals("Данные монеты", UiDialogs.title(again))
        assertEquals(listOf("my-coin", "Моя монета", "my"), fields(again).map { it.text })
        pass(PREVIEW_MS)
        assertTrue(texts(again).toString(), texts(again).any { it.startsWith("Моя монета") })
        assertTrue(UiDialogs.positive(again).press())
        idle()
        assertFalse("Added", again.isShowing)
        assertEquals(listOf("my-coin"), saved.map { it.id })
        assertEquals(listOf("my-coin"), picked.map { it.id })
    }

    @Test fun aChoiceClosedBeforeTheRecreationDoesNotOpenAgain() {
        val page = open { picker.choose(kept()) { picked += it } }
        assertTrue(control(page, "Закрыть форму").click())
        idle()

        assertNull(recreated())
    }

    companion object {
        const val FRAME_MS = 100L

        /** The row of the coin is shown 800 ms after its id is typed. */
        const val PREVIEW_MS = 900L
    }
}
