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
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.data.Exchanges.ExchangeException
import com.coinfolio.portfolio.data.PaidReward
import com.coinfolio.portfolio.data.PaidRewards
import com.coinfolio.portfolio.data.RewardBook
import com.coinfolio.portfolio.data.RewardSource
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.TimeZone
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * «История наград» on its own, the exchanges' answers replaced: what it says while they are asked, of what came and of
 * what did not answer, and how it is drawn in the light and dark themes and in English (recorded in staking/).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class RewardsScreenTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val host: TestStakingHost = TestStakingHost({ kit })
    private val kit: ViewKit = ViewKit(
        activity, AuroraMotion(activity, activity.getSharedPreferences("m", 0)), CoinLogoLoader(activity),
    ) { host.hidden }.apply { setPalette(AuroraTheme.palette(activity)) }
    private val screen = RewardsScreen(activity, kit, host)
    private val zone: TimeZone = TimeZone.getDefault()

    /** What Binance's savings brought; null when they do not answer. */
    private var savings: List<PaidReward>? = listOf(
        paid("2026-12-28", "USDT", 0.10), paid("2026-12-28", "USDT", 0.05), paid("2026-12-27", "USDT", 0.12),
    )
    private var whole = true

    @Before fun start() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        AppLanguage.use(false)
        StakingFixture.connect(activity, StakingFixture.binance())
        StakingFixture.connect(activity, StakingFixture.okx())
        answerOn(Dispatchers.Unconfined)
    }

    @After fun stop() {
        TimeZone.setDefault(zone)
        StakingFixture.forget(activity)
        AppLanguage.use(false)
        AuroraTheme.setMode(RuntimeEnvironment.getApplication(), "light")
        activity.setContentView(View(activity))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
    }

    private fun paid(day: String, asset: String, amount: Double) = PaidReward(StakingFixture.day(day), asset, amount)

    private fun answerOn(io: CoroutineDispatcher) {
        val staked = listOf(
            paid("2026-12-27", "ETH", 0.0004), paid("2026-12-20", "ETH", 0.0003), paid("2026-12-20", "NEWT", 7.5),
        )
        val sources = mapOf(
            Exchanges.BINANCE to listOf(
                RewardSource("flexible") { _, _ -> PaidRewards(savings ?: throw ExchangeException("no"), whole) },
                RewardSource("eth") { _, _ -> PaidRewards(staked) },
            ),
        )
        val book = RewardBook({ sources[it].orEmpty() }, io) { StakingFixture.day("2026-12-28") + 1 }
        AppContainer.of(activity).replaceRewards(book)
    }

    private fun show(): LinearLayout {
        val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        column.setPadding(kit.dp(SIDE_DP), kit.dp(TOP_DP), kit.dp(SIDE_DP), kit.dp(BOTTOM_DP))
        column.setBackgroundColor(kit.palette.background)
        column.addPart(screen.part())
        val scroll = ScrollView(activity)
        scroll.addView(column, ViewGroup.LayoutParams(-1, -2))
        activity.setContentView(scroll)
        settle()
        column.measure(
            View.MeasureSpec.makeMeasureSpec(activity.window.decorView.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        column.layout(0, 0, column.measuredWidth, column.measuredHeight)
        settle()
        return column
    }

    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun texts() = UiNodes.texts(show()).map { it.value.replace(SPACES, " ") }

    private fun assertSaid(vararg expected: String) {
        val said = texts()
        for (text in expected) assertTrue("«$text» in $said", text in said)
    }

    @Test fun eachDayIsARowOfItsExchange() {
        assertSaid(
            // 0.27 USDT and 0.0007 ETH at $3400; NEWT has no price.
            "$2,65", "За последние 30 дней, по нынешним ценам.\nНет цены, не вошли в сумму: NEWT",
            "USDT", "0,27 · $0,27", "ETH", "0,0007 · $2,38", "NEWT", "7,5",
            "Binance", "28.12.2026", "0,15 USDT", "$0,15", "27.12.2026", "0,12 USDT, 0,0004 ETH", "$1,48",
            "20.12.2026", "0,0003 ETH, 7,5 NEWT", "$1,02", "Нет цены, не вошли в сумму: NEWT", "Прочитать ещё раз",
        )
        assertFalse("OKX brought nothing", "OKX" in texts())
        show()
        compose.onNodeWithText("Binance").performClick()
        assertEquals(listOf("exchange/binance"), host.opened)
    }

    /** A coin the exchange holds none of is priced by another exchange; a day of coins without a price has no sum. */
    @Test fun aPriceIsTakenWhereThereIsOne() {
        savings = listOf(paid("2026-12-28", "DOT", 2.0), paid("2026-12-27", "NEWT", 1.0))
        val said = texts()
        // DOT is $6.5 on OKX.
        assertTrue(said.toString(), "$13,00" in said)
        StakingFixture.connect(activity, StakingFixture.binance())
        savings = listOf(paid("2026-12-26", "NEWT", 1.0))
        answerOn(Dispatchers.Unconfined)
        assertSaid("26.12.2026", "1 NEWT", "нет цены")
    }

    @Test fun whatIsMissingIsSaid() {
        savings = null
        assertSaid("Не удалось прочитать: Simple Earn Flexible. Этих наград здесь нет.", "$2,38")
        savings = listOf(paid("2026-12-22", "USDT", 1.0))
        whole = false
        answerOn(Dispatchers.Unconfined)
        assertSaid("Показаны награды с 22.12.2026: их слишком много, чтобы прочитать всё сразу.")
        assertFalse("Older than the first whole day", "20.12.2026" in texts())
    }

    @Test fun hiddenAmountsAreNowhere() {
        host.hidden = true
        val said = texts()
        for (amount in listOf("$", "0,15", "0,0004", "7,5")) {
            assertEquals(emptyList<String>(), said.filter { amount in it })
        }
    }

    @Test fun thePageSaysThatItAsksAndIsDrawnAgain() {
        val io = StandardTestDispatcher()
        answerOn(io)
        assertSaid("Читаем награды с бирж…")
        assertEquals(0, host.redraws)
        io.scheduler.advanceUntilIdle()
        assertEquals(1, host.redraws)
        assertSaid("$2,65")
        savings = emptyList()
        show()
        compose.onNodeWithText("Прочитать ещё раз").performClick()
        assertSaid("$2,65")
        io.scheduler.advanceUntilIdle()
        assertSaid("$2,38")
    }

    @Test fun withoutAnExchangeThatTellsThereIsNothingToAsk() {
        assertTrue(screen.any())
        StakingFixture.forget(activity)
        assertFalse(screen.any())
        assertSaid("За последние 30 дней наград не было.")
    }

    @Test fun everyStateIsDrawnAsRecorded() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in listOf("light" to false, "dark" to false, "light" to true)) {
            AppLanguage.use(english)
            AuroraTheme.setMode(RuntimeEnvironment.getApplication(), theme)
            kit.setPalette(AuroraTheme.palette(activity))
            val name = "$theme-${if (english) "en" else "ru"}-rewards"
            val column = show()
            val drawn = Bitmap.createBitmap(column.width, column.height, Bitmap.Config.ARGB_8888)
                .also { column.draw(Canvas(it)) }
            out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
            val recorded = javaClass.classLoader!!.getResourceAsStream("staking/$name.png")
                ?.use { BitmapFactory.decodeStream(it) }
            if (recorded == null) wrong += "$name: not recorded"
            else DrawnPictures.keepIfDifferent("RewardsScreenTest-$name", recorded, drawn)?.let { wrong += name }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to staking/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    private companion object {
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100
        const val SIDE_DP = 16
        const val TOP_DP = 10
        const val BOTTOM_DP = 24
        const val SETTLE_STEPS = 6
        const val STEP_MS = 50L
        const val DRAIN_MS = 500L
        val SPACES = Regex("[\u00A0\u202F]")
    }
}
