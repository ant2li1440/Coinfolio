package com.coinfolio.portfolio

import android.app.Dialog
import android.content.Context
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.ExchangeGateway
import com.coinfolio.portfolio.data.ExchangeRepository
import com.coinfolio.portfolio.data.Exchanges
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
 * «Подключить Binance» / «Подключить OKX» across a recreation of the activity (FormMemory): the form is kept as the
 * form of its exchange and opens again for it, but the keys typed in it are secrets and are never kept: it opens
 * again with its fields empty and says that the keys are to be pasted once more.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class ExchangeConnectMemoryTest {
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

    private val host = object : ExchangesScreen.Host {
        override fun amountsHidden() = false
        override fun recordedByTicker() = emptyMap<String, Double>()
        override fun question(): KitDialog.Builder = dialogs.question()
        override fun showForm(dialog: Dialog) = dialogs.showForm(dialog)
        override fun sessionScope() = account.scope()
        override fun showingExchanges() = true
        override fun showingHome() = false
        override fun render() = Unit
        override fun requestRender() = Unit
        override fun post(action: Runnable) = Unit
        override fun forms() = memory
    }
    private val screen = ExchangesScreen(activity, kit, host)

    /** Binance and OKX never answer here: the form only has to be open. */
    private class Gateway : ExchangeGateway {
        override fun connect(context: Context, exchange: String, credentials: Exchanges.Credentials) = Unit
        override fun refresh(context: Context, exchange: String) = Unit
    }

    @Before fun russian() {
        AppLanguage.use(false)
        AppContainer.of(activity).replaceExchanges(ExchangeRepository(activity, Gateway(), StandardTestDispatcher()))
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

    /** The form of [exchange], opened by its button on the «Биржи» page. */
    private fun form(exchange: String): Dialog {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        val page = LinearLayout(activity).also { it.addPart(screen.part()) }
        activity.setContentView(page)
        settle()
        assertTrue(UiNodes.find(page, Texts.get(activity, R.string.connect_exchange, exchange))!!.click())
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
        memory.reopen { kind, args -> if (kind == ExchangesScreen.KIND) screen.reopen(args) }
        settle()
        return ShadowDialog.getLatestDialog()?.takeIf { it !== before && it.isShowing }?.let(::drawn)
    }

    @Test fun theFormOpensAgainForItsExchangeWithoutTheKeys() {
        val form = form("OKX")
        for ((at, key) in listOf("okx-api-key", "okx-secret", "okx-pass").withIndex()) fields(form)[at].type(key)
        settle()
        val kept = state()
        assertEquals("exchange", kept.getBundle(FormMemory.KEY)!!.getString("kind"))
        assertFalse("No key is kept", keptTexts(kept).any { it.startsWith("okx-") })

        val again = checkNotNull(recreated())

        assertEquals("Подключить OKX", UiDialogs.title(again))
        assertEquals(listOf("", "", ""), fields(again).map { it.text })
        assertTrue(texts(again).toString(), texts(again).contains(KEYS_NOT_KEPT))
    }

    @Test fun aFormOpenedAnewDoesNotSayTheKeysWereNotKept() {
        val form = form("Binance")

        assertFalse(texts(form).contains(KEYS_NOT_KEPT))
    }

    @Test fun anExchangeConnectedSinceDoesNotOpenAgain() {
        form("Binance")
        activity.getSharedPreferences("coinfolio_exchange_keys_v1", Context.MODE_PRIVATE).edit()
            .putString("binance", "sealed").commit()

        assertNull(recreated())
    }

    companion object {
        const val SETTLE_STEPS = 10
        const val STEP_MS = 50L
        const val KEYS_NOT_KEPT = "Ключи не сохраняются, когда экран создаётся заново: вставьте их ещё раз."
    }
}
