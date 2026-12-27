package com.coinfolio.portfolio

import android.app.Dialog
import android.os.Bundle
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.CoinForms.Companion.ADJUSTMENT
import com.coinfolio.portfolio.CoinForms.Companion.COIN
import com.coinfolio.portfolio.CoinForms.Companion.FEE
import com.coinfolio.portfolio.data.CloudRepository
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import java.time.Duration
import java.util.function.BooleanSupplier
import java.util.function.Consumer
import org.junit.After
import org.junit.Assert.assertEquals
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
 * The forms of a coin's balance (a fee, the actual balance, an adjustment), of an asset other than coins and of a
 * portfolio's name survive a recreation of the activity and the death of its process (FormMemory), as the purchase
 * form does (FormMemoryTest): they open again with what was typed and what was chosen. An edited fee or adjustment is
 * written under its own id and does not open again once deleted; an edited other asset opens again as the form had it
 * even before the other assets have loaded; the name of a portfolio opens again only while it is the open one.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class MoreFormMemoryTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private var coin = CoinForms(activity)
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity).apply { close() }) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val dialogs = AccountDialogs(activity, kit, motion) { false }

    @Before fun russianInDollars() {
        AppLanguage.use(false)
        Formats.currency = "USD"
        Formats.rounded = false
    }

    /** Closes what the test opened and lets Compose finish (see InsightsScreenTest). */
    @After fun close() {
        coin.dismissAll()
        dialogs.dismissAll()
        compose.waitForIdleIfShown()
        controller.pause().stop().destroy()
    }

    /** Runs what is due, with the clock moved on so the form's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The form [show] opened, on a phone in a hand; returns it once shown. */
    private fun open(show: () -> Unit): Dialog {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        show()
        return drawn(ShadowDialog.getLatestDialog())
    }

    private fun drawn(dialog: Dialog): Dialog {
        WindowFrames.drawAfterLayout(dialog.window!!)
        settle()
        return dialog
    }

    /**
     * The activity recreated with the form on screen: what [memory] kept, written out and read back as after the death
     * of its process, is restored in [after], whose form [reopen] opens again. Returns its dialog, or null if none
     * opened.
     */
    private fun recreated(memory: FormMemory, after: FormMemory, reopen: (String, Bundle) -> Unit): Dialog? {
        val state = parcelled(Bundle().also { memory.save(it) })
        val before = ShadowDialog.getLatestDialog()
        coin.dismissAll()
        dialogs.dismissAll()
        after.restore(state)
        after.reopen { kind, args -> reopen(kind, args) }
        return ShadowDialog.getLatestDialog()?.takeIf { it !== before && it.isShowing }?.let(::drawn)
    }

    /** The coin's forms recreated: made anew, their portfolio holding [operations], their form opened again. */
    private fun coinRecreated(operations: List<Portfolio.BalanceOperation> = coin.ledgerOperations): Dialog? {
        val state = parcelled(Bundle().also { coin.memory.save(it) })
        val before = ShadowDialog.getLatestDialog()
        coin.dismissAll()
        coin = CoinForms(activity).also { it.ledgerOperations += operations }
        coin.memory.restore(state)
        coin.reopen()
        return ShadowDialog.getLatestDialog()?.takeIf { it !== before && it.isShowing }?.let(::drawn)
    }

    private fun fields(dialog: Dialog): List<UiFields.Field> = UiDates.fields(dialog.window!!.decorView)

    private fun typed(dialog: Dialog): List<String> = fields(dialog).map { it.text }

    /** Puts [value] in the field [at] in place of what is there, as pasted; the form drawn after it. */
    private fun paste(dialog: Dialog, at: Int, value: String) {
        fields(dialog)[at].type(value)
        settle()
    }

    private fun texts(dialog: Dialog): List<String> = UiNodes.texts(dialog.window!!.decorView).map { it.value }

    /** Taps «Сохранить». */
    private fun save(dialog: Dialog) {
        assertTrue(UiDialogs.positive(dialog).press())
        settle()
    }

    @Test fun aFeeOpensAgainAsTyped() {
        val dialog = open { coin.show(null, true) }
        paste(dialog, DATE, "20-05-2026")
        paste(dialog, QUANTITY, "0.001")
        paste(dialog, NOTE, "сеть")

        val again = checkNotNull(coinRecreated()) { "The form opens again" }

        assertEquals("Списать комиссию", UiDialogs.title(again))
        assertEquals(listOf("20-05-2026", "0.001", "сеть"), typed(again))
        save(again)
        val fee = coin.saved.single()
        assertEquals(listOf<Any>(COIN, "fee", -0.001, "2026-05-20", "сеть"),
            listOf(fee.coin, fee.type, fee.quantity, fee.date, fee.note))
    }

    @Test fun theActualBalanceOpensAgainAsTyped() {
        val dialog = open { coin.show(null, false) }
        paste(dialog, QUANTITY, "0.45")

        val again = checkNotNull(coinRecreated())

        assertEquals("Указать фактический остаток", UiDialogs.title(again))
        assertEquals("0.45", typed(again)[QUANTITY])
    }

    @Test fun anEditedFeeOrAdjustmentOpensAgainForItselfAndNotOnceDeleted() {
        coin.ledgerOperations += listOf(FEE, ADJUSTMENT)
        paste(open { coin.show(FEE, true) }, QUANTITY, "0.002")

        val fee = checkNotNull(coinRecreated())

        assertEquals("Изменить комиссию", UiDialogs.title(fee))
        save(fee)
        assertEquals(listOf<Any>(FEE.id, -0.002), coin.saved.single().let { listOf(it.id, it.quantity) })
        paste(open { coin.show(ADJUSTMENT, false) }, QUANTITY, "-0.01")
        val adjustment = checkNotNull(coinRecreated())
        assertEquals("Изменить корректировку", UiDialogs.title(adjustment))
        assertEquals("-0.01", typed(adjustment)[QUANTITY])
        paste(open { coin.show(FEE, true) }, QUANTITY, "0.003")
        assertNull("Deleted on another device: the form does not open", coinRecreated(operations = emptyList()))
    }

    /** «Другие активы» of [held], its forms kept in [memory]; what «Сохранить» saves goes to [saved]. */
    private fun others(memory: FormMemory, held: List<Portfolio.OtherAsset>, saved: MutableList<Portfolio.OtherAsset>) =
        OtherAssetsScreen(activity, kit, motion, object : OtherAssetsScreen.Host {
            override fun amountsHidden() = false
            override fun ledgerReady() = true
            override fun otherAssets() = held
            override fun snapshot(): PortfolioAnalytics.Snapshot? = null
            override fun asset(coin: String): Portfolio.Asset = Portfolio.asset(coin)
            override fun openOperations(coin: String) = Unit
            override fun openOtherAssets() = Unit
            override fun render() = Unit
            override fun canEdit() = true
            override fun session() = BooleanSupplier { true }
            override fun save(asset: Portfolio.OtherAsset) {
                saved += asset
            }
            override fun delete(id: String) = Unit
            override fun question(): KitDialog.Builder = dialogs.question()
            override fun showForm(dialog: Dialog) = dialogs.showForm(dialog)
            override fun forms() = memory
        })

    @Test fun anOtherAssetOpensAgainAsTypedInTheCurrencyChosen() {
        val memory = FormMemory()
        val saved = mutableListOf<Portfolio.OtherAsset>()
        val dialog = open { others(memory, emptyList(), saved).showEditor(null) }
        paste(dialog, 0, "Вклад")
        paste(dialog, 1, "1000")
        assertTrue(UiNodes.find(dialog.window!!.decorView, "Валюта: EUR")!!.click())
        settle()
        val after = FormMemory()
        val screen = others(after, emptyList(), saved)

        val again = checkNotNull(recreated(memory, after) { _, args -> screen.reopen(args) })

        assertEquals("Другой актив", UiDialogs.title(again))
        assertEquals(listOf("Вклад", "1000"), typed(again))
        save(again)
        assertEquals(listOf<Any>("Вклад", 1000.0, "EUR"), saved.single().let { listOf(it.name, it.value, it.currency) })
    }

    @Test fun anEditedOtherAssetOpensAgainBeforeTheOtherAssetsHaveLoaded() {
        val memory = FormMemory()
        val saved = mutableListOf<Portfolio.OtherAsset>()
        val gold = Portfolio.OtherAsset("o2", "Золото", 4200.0, "USD")
        paste(open { others(memory, listOf(gold), saved).showEditor(gold) }, 1, "4300")
        val after = FormMemory()
        val screen = others(after, emptyList(), saved)

        val again = checkNotNull(recreated(memory, after) { _, args -> screen.reopen(args) })

        assertEquals("Изменить актив", UiDialogs.title(again))
        assertEquals(listOf("Золото", "4300"), typed(again))
        save(again)
        assertEquals(listOf<Any>("o2", "Золото", 4300.0, "USD"),
            saved.single().let { listOf(it.id, it.name, it.value, it.currency) })
    }

    /** The portfolios' screen, «trade» the open one, its forms kept in [memory]. */
    private fun books(memory: FormMemory, active: String? = "trade") =
        BooksScreen(activity, kit, object : BooksScreen.Host {
            override fun books() = emptyList<CloudRepository.Book>()
            override fun activeBook() = active
            override fun repository() = offlineCloud("u1")
            override fun requireRevealed() = true
            override fun session() = BooleanSupplier { true }
            override fun open(id: String?) = Unit
            override fun operation(action: Consumer<CloudRepository.Completion>) = Unit
            override fun question(): KitDialog.Builder = dialogs.question()
            override fun toast(message: String) = Unit
            override fun post(action: Runnable) = action.run()
            override fun forms() = memory
        })

    @Test fun aPortfoliosNameOpensAgainAsTypedWhileItIsOpen() {
        val memory = FormMemory()
        paste(open { books(memory).edit(null) }, 0, "Долгосрок")
        val after = FormMemory()
        val screen = books(after)

        val fresh = checkNotNull(recreated(memory, after) { _, args -> screen.reopen(args) })

        assertEquals("Новый портфель", UiDialogs.title(fresh))
        assertEquals(listOf("Долгосрок"), typed(fresh))
        val renamed = FormMemory()
        paste(open { books(renamed).edit("trade") }, 0, "Трейдинг")
        val next = FormMemory()
        val open = books(next)
        val again = checkNotNull(recreated(renamed, next) { _, args -> open.reopen(args) })
        assertEquals("Портфель", UiDialogs.title(again))
        assertEquals(listOf("Трейдинг"), typed(again))
        paste(open { books(renamed).edit("trade") }, 0, "Другое")
        val closed = books(FormMemory(), active = null)
        assertNull("Another portfolio is open now", recreated(renamed, FormMemory()) { _, a -> closed.reopen(a) })
    }

    companion object {
        const val DATE = 0
        const val QUANTITY = 1
        const val NOTE = 2
        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
    }
}
