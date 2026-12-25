package com.coinfolio.portfolio

import android.app.Dialog
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.PriceChain
import com.coinfolio.portfolio.data.wallets.AddressReading
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletBook
import com.coinfolio.portfolio.data.wallets.WalletGroup
import com.coinfolio.portfolio.ui.exchanges.ExchangesColors
import java.time.Duration
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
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
 * «Добавить адрес» and «Название адреса» across a recreation of the activity (FormMemory): each form is kept and opens
 * again, the rename form for its address. What is typed as the address is never kept, so it never reaches the
 * screen's saved state: the follow form opens again with that field empty and says to paste the address once more. The
 * name is kept.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class WalletFormMemoryTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity).apply { close() }) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val dialogs = AccountDialogs(activity, kit, motion) { false }
    private val account = AccountSession(activity) { null }

    /** The memory of the activity as it is now: another one after a recreation. */
    private var memory = FormMemory()

    private val host = object : WalletsHost {
        override fun amountsHidden() = false
        override fun colors() = ExchangesColors(kit.ink, kit.muted, kit.line, kit.positive, kit.negative)
        override fun buttonLook() = kit.pageButtonLook(0)
        override fun formLook() = kit.formLook()
        override fun motion() = kit.motion()
        override fun question(): KitDialog.Builder = dialogs.question()
        override fun showForm(dialog: Dialog) = dialogs.showForm(dialog)
        override fun sessionScope() = account.scope()
        override fun redraw() = Unit
        override fun forms() = memory
    }
    private val screen = WalletsScreen(activity, host)
    private val repository get() = AppContainer.of(activity).walletRepository

    /** The nodes never answer here: the forms only have to be open. */
    @Before fun russian() {
        AppLanguage.use(false)
        AppContainer.of(activity).replaceWalletNetwork(
            { AddressReading(0, emptyList()) },
            { PriceChain.Answer(null, "not asked") },
            StandardTestDispatcher(),
        )
    }

    @After fun close() {
        dialogs.dismissAll()
        AppLanguage.use(false)
        compose.waitForIdleIfShown()
        activity.setContentView(View(activity))
        controller.pause().stop().destroy()
    }

    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun drawn(dialog: Dialog): Dialog {
        WindowFrames.drawAfterLayout(dialog.window!!)
        settle()
        return dialog
    }

    /** The form opened by the button said as [button] on the tab of [group]. */
    private fun form(button: String, group: WalletGroup = WalletGroup.APP): Dialog {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        val page = LinearLayout(activity).also { it.addPart(screen.part(group)) }
        activity.setContentView(page)
        settle()
        assertTrue(UiNodes.find(page, button)!!.click())
        return drawn(ShadowDialog.getLatestDialog())
    }

    private fun fields(form: Dialog): List<UiFields.Field> = UiFields.all(form.window!!.decorView)

    private fun texts(form: Dialog): List<String> = UiNodes.texts(form.window!!.decorView).map { it.value }

    /** What the memory keeps now, as the activity saves it. */
    private fun state(): Bundle = Bundle().also { memory.save(it) }

    /** Every text kept in [state], however deep. */
    private fun keptTexts(state: Bundle): List<String> = state.keySet().flatMap { key ->
        @Suppress("DEPRECATION")
        when (val value = state.get(key)) {
            is Bundle -> keptTexts(value)
            is String -> listOf(value)
            is Array<*> -> value.filterIsInstance<String>()
            else -> emptyList()
        }
    }

    /** The activity recreated: what the memory kept, as after the death of its process, opens again. Its dialog. */
    private fun recreated(): Dialog? {
        val state = parcelled(state())
        val before = ShadowDialog.getLatestDialog()
        dialogs.dismissAll()
        memory = FormMemory()
        memory.restore(state)
        memory.reopen { kind, args -> if (kind == WalletForms.KIND) screen.reopen(args) }
        settle()
        return ShadowDialog.getLatestDialog()?.takeIf { it !== before && it.isShowing }?.let(::drawn)
    }

    @Test fun theFollowFormOpensAgainWithTheNameButNotTheAddress() {
        val form = form("Добавить адрес: Другой кошелёк")
        fields(form)[0].type(GENESIS)
        fields(form)[1].type("Cold")
        settle()
        val kept = state()
        assertEquals("wallet", kept.getBundle(FormMemory.KEY)!!.getString("kind"))
        assertFalse("The address is not kept", keptTexts(kept).any { GENESIS in it })
        assertTrue("The name is", keptTexts(kept).contains("Cold"))

        val again = checkNotNull(recreated())

        assertEquals("Добавить адрес", UiDialogs.title(again))
        assertEquals(listOf("", "Cold"), fields(again).map { it.text })
        assertTrue(texts(again).toString(), texts(again).contains(ADDRESS_NOT_KEPT))
    }

    /** The follow form of a wallet opens again as that wallet's: the address then followed is its own. */
    @Test fun theFollowFormOfAWalletOpensAgainForThatWallet() {
        val form = form("Добавить адрес Ledger", WalletGroup.HARDWARE)
        fields(form)[1].type("Cold")
        settle()

        val again = checkNotNull(recreated())

        assertEquals("Добавить адрес Ledger", UiDialogs.title(again))
        fields(again)[0].type(GENESIS)
        assertTrue(UiDialogs.positive(again).press())
        settle()
        assertEquals(listOf("Cold" to Wallet.LEDGER), repository.state.value.addresses.map { it.name to it.wallet })
    }

    @Test fun aFollowFormOpenedAnewDoesNotSayTheAddressWasNotKept() {
        val form = form("Добавить адрес: Другой кошелёк")

        assertFalse(texts(form).contains(ADDRESS_NOT_KEPT))
    }

    @Test fun theRenameFormOpensAgainForItsAddressAndRenamesIt() {
        follow(GENESIS, "Cold")
        follow(EVM, "Ledger")
        val form = form("Переименовать «Ledger»")
        assertTrue(texts(form).contains(EVM))
        fields(form)[0].type("Paper")
        settle()

        val again = checkNotNull(recreated())

        assertEquals("Название адреса", UiDialogs.title(again))
        assertTrue("For the address it was open for", texts(again).contains(EVM))
        assertEquals(listOf("Paper"), fields(again).map { it.text })
        assertTrue(UiDialogs.positive(again).press())
        settle()
        assertEquals(listOf("Cold", "Paper"), repository.state.value.addresses.map { it.name })
    }

    @Test fun theRenameFormOfAnAddressForgottenSinceDoesNotOpenAgain() {
        val address = follow(GENESIS, "Cold")
        form("Переименовать «Cold»")
        repository.forget(address.id)

        assertNull(recreated())
    }

    private fun follow(address: String, name: String) =
        (repository.follow(address, name) as WalletBook.Follow.Followed).address

    companion object {
        const val SETTLE_STEPS = 10
        const val STEP_MS = 50L
        const val GENESIS = "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa"
        const val EVM = "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed"
        const val ADDRESS_NOT_KEPT =
            "Вставьте адрес ещё раз: введённое в это поле не сохраняется, когда экран создаётся заново."
    }
}
