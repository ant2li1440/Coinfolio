package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.domain.CoinOfTicker
import com.coinfolio.portfolio.ui.exchanges.ExchangesColors
import com.coinfolio.portfolio.ui.kit.KitColors
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.wallets.WalletsLook
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.TimeZone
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * «Стейкинг» and its row on the home page on their own: what they say, where their rows lead, and how they are drawn,
 * pixel for pixel, in the light and dark themes and in English. Each picture is recorded in staking/.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class StakingLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private var hidden = false
    private var ready = true
    private val opened = mutableListOf<String>()
    private val kit = ViewKit(
        activity, AuroraMotion(activity, activity.getSharedPreferences("m", 0)), CoinLogoLoader(activity),
    ) { hidden }.apply { setPalette(AuroraTheme.palette(activity)) }
    private val screen = StakingScreen(
        activity, kit,
        object : StakingHost {
            override fun amountsHidden() = hidden
            override fun ledgerReady() = ready
            override fun book(): String? = null
            override fun look() = WalletsLook(
                ExchangesColors(kit.ink, kit.muted, kit.line, kit.positive, kit.negative),
                KitColors.from(kit.palette), kit.motion(),
            )
            override fun coins() = CoinOfTicker { mapOf("BNB" to "binancecoin", "USDT" to "tether")[it] }
            override fun openAsset(coin: String) {
                opened += coin
            }
            override fun open(section: String) {
                opened += section
            }
        },
    )
    private val zone: TimeZone = TimeZone.getDefault()

    @Before fun start() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        AppLanguage.use(false)
    }

    @After fun stop() {
        TimeZone.setDefault(zone)
        StakingFixture.forget(activity)
        AppLanguage.use(false)
        AuroraTheme.setMode(RuntimeEnvironment.getApplication(), "light")
        activity.setContentView(View(activity))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
    }

    private fun both() {
        StakingFixture.connect(activity, StakingFixture.binance())
        StakingFixture.connect(activity, StakingFixture.okx())
    }

    /** [part] on a phone-wide column, as the app's page column holds it. */
    private fun show(part: PagePart): LinearLayout {
        val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val side = kit.dp(SIDE_DP)
        column.setPadding(side, kit.dp(TOP_DP), side, kit.dp(BOTTOM_DP))
        column.setBackgroundColor(kit.palette.background)
        column.addPart(part)
        val scroll = ScrollView(activity)
        scroll.addView(column, ViewGroup.LayoutParams(-1, -2))
        activity.setContentView(scroll)
        settle()
        val width = activity.window.decorView.width
        column.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        column.layout(0, 0, column.measuredWidth, column.measuredHeight)
        settle()
        return column
    }

    /** Runs what is due and lets Compose draw it. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        Snapshot.sendApplyNotifications()
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun texts(part: PagePart) = UiNodes.texts(show(part)).map { it.value.replace('\u00A0', ' ') }

    private fun compare(name: String, part: PagePart, out: File?): String? {
        val column = show(part)
        val drawn = Bitmap.createBitmap(column.width, column.height, Bitmap.Config.ARGB_8888)
            .also { column.draw(Canvas(it)) }
        out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
        val recorded = javaClass.classLoader!!.getResourceAsStream("staking/$name.png")
            ?.use { BitmapFactory.decodeStream(it) } ?: return "$name: not recorded"
        val kept = DrawnPictures.keepIfDifferent("StakingLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    @Test fun everyStateIsDrawnAsRecorded() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in RUNS) {
            AppLanguage.use(english)
            AuroraTheme.setMode(RuntimeEnvironment.getApplication(), theme)
            kit.setPalette(AuroraTheme.palette(activity))
            val look = "$theme-${if (english) "en" else "ru"}"
            StakingFixture.forget(activity)
            compare("$look-nothing", screen.part(), out)?.let { wrong += it }
            both()
            compare("$look-positions", screen.part(), out)?.let { wrong += it }
            compare("$look-row", screen.entry()!!, out)?.let { wrong += it }
            hidden = true
            compare("$look-hidden", screen.part(), out)?.let { wrong += it }
            hidden = false
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to staking/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    @Test fun thePageSaysWhatEarnsAndWhen() {
        both()
        val said = texts(screen.part())
        for (text in listOf(
            "5 позиций. Эти монеты уже входят в стоимость портфеля.",
            // $1250.40 at 3.12 %, $2450 at 5.2 %, $1800 at 2.5 % and $780 at 10.14 %.
            "Средняя ставка в год", "4,63%", "За год при нынешних ставках", "$290,50",
            // 14.25 USDT, 0.0125 BNB, 0.0123 ETH and 1.5 DOT; NEWT has no price.
            "Награды по нынешней цене", "$73,48 + NEWT",
            "Ближайшая разблокировка", "20.11.2098",
            "Simple Earn Locked", "5,20% годовых · до 05.01.2099, затем продлится",
            "Simple Earn Flexible", "3,12% годовых · без срока", "Награды: 14,25 USDT",
            "ETH Staking", "2,50% годовых",
            "On-chain Earn · Polkadot", "10,14%–12,00% годовых · разблокировка 20.11.2098",
            "On-chain Earn · Newton", "срок вышел 10.01.2026", "нет цены",
            "Не удалось прочитать: Simple Earn (код 50001). Монет оттуда нет в сумме.",
        )) assertTrue("«$text» in $said", text in said)
        assertEquals(1, texts(screen.entry()!!).count { it == "5 позиций · 4,63% годовых" })
    }

    @Test fun hiddenAmountsAreNowhere() {
        both()
        hidden = true
        val said = texts(screen.part()) + texts(screen.entry()!!)
        for (amount in listOf("$", "1250", "1 250", "14,25", "0,5 ", "120")) {
            assertEquals(emptyList<String>(), said.filter { amount in it })
        }
    }

    @Test fun rowsLeadToTheCoinAndTheExchange() {
        both()
        show(screen.part())
        compose.onNodeWithContentDescription("BNB: ", substring = true).performClick()
        compose.onNodeWithText("OKX").performClick()
        assertEquals(listOf("binancecoin", "exchange/okx"), opened)
    }

    @Test fun withNothingThatEarnsThereIsNoRow() {
        assertNull(screen.entry())
        val said = texts(screen.part())
        assertTrue(said.toString(), said.any { it.startsWith("Здесь собраны монеты") } && "Подключить биржу" in said)
        // Connected, counted in another portfolio.
        StakingFixture.connect(activity, StakingFixture.binance(), "b1")
        assertNull(screen.entry())
        val other = texts(screen.part())
        assertTrue(other.toString(), other.any { it.startsWith("Ещё 3 позиции — на биржах других портфелей.") })
        assertTrue(other.toString(), "Подключить биржу" !in other)
        Exchanges.setBook(activity, Exchanges.BINANCE, null)
        ready = false
        assertNull("The records are not loaded", screen.entry())
    }

    private companion object {
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        /** The page column's sides, top and bottom in the app (ScreenFrame on a phone). */
        const val SIDE_DP = 16
        const val TOP_DP = 10
        const val BOTTOM_DP = 24

        const val SETTLE_STEPS = 6
        const val STEP_MS = 100L
        const val DRAIN_MS = 500L

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)
    }
}
