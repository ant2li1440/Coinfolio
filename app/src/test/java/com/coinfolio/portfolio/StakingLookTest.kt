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
import com.coinfolio.portfolio.data.OwnStake
import com.coinfolio.portfolio.data.OwnTerms
import com.coinfolio.portfolio.data.wallets.WalletPlace
import com.coinfolio.portfolio.data.wallets.count
import com.coinfolio.portfolio.domain.CoinOfTicker
import com.coinfolio.portfolio.domain.Portfolio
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
    private var held = mapOf("ethereum" to 3.0, "solana" to 12.0)
    private val marks get() = AppContainer.of(activity).ownStakes
    private val forms = OwnStakeForm(activity, object : OwnStakeHost {
        override fun book(): String? = null
        override fun held() = emptyList<Portfolio.Asset>()
        override fun asset(coin: String) = Portfolio.Asset(coin, coin.take(TICKER).uppercase(), coin, "")
        override fun free(coin: String, but: String?) = 0.0
        override fun requireRevealed(): Boolean {
            opened += "form"
            return false
        }
        override fun question() = error("no question here")
        override fun showForm(dialog: android.app.Dialog) = Unit
        override fun formLook() = error("no form here")
        override fun forms() = FormMemory()
        override fun render() = Unit
    })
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
            override fun price(coin: String) = mapOf("ethereum" to 3400.0, "solana" to 150.0)[coin]
            override fun held() = held
            override fun ownStakes() = forms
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
        marks.forgetAll()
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

    /** Ether in a pool, said in full, and all the solana with no more said than how much. */
    private fun mark() {
        marks.save(OwnStake("", null, "ethereum", "ETH", 2.0, OwnTerms("Ledger Live", 0.031, "2097-06-01", 0.05)))
        marks.save(OwnStake("", null, "solana", "SOL", 12.0, OwnTerms()))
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

    private fun texts(part: PagePart) = UiNodes.texts(show(part)).map { it.value.replace(SPACES, " ") }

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
            mark()
            compare("$look-marked", screen.part(), out)?.let { wrong += it }
            marks.forgetAll()
            StakingFixture.forget(activity)
            StakingFixture.wallets(activity, failure = "HTTP 429")
            compare("$look-wallets", screen.part(), out)?.let { wrong += it }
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

    @Test fun whatTheUserMarkedIsAGroupOfItsOwn() {
        mark()
        val said = texts(screen.part())
        for (text in listOf(
            "2 позиции. Эти монеты уже входят в стоимость портфеля.", "Отмечено вами", "$8 600,00", "$6 800,00",
            "Ledger Live", "3,10% годовых · разблокировка 01.06.2097", "Награды: 0,05 ETH", "$1 800,00",
            // $6800 at 3.1 %; the solana has no rate.
            "3,10%", "$210,80", "Отметить стейкинг", "Подключить биржу",
        )) assertTrue("«$text» in $said", text in said)
        assertEquals(1, texts(screen.entry()!!).count { it == "2 позиции · 3,10% годовых" })
        show(screen.part())
        compose.onNodeWithContentDescription("ETH: ", substring = true).performClick()
        assertEquals("The mark's form", listOf("form"), opened)
    }

    /** What is staked from a wallet is told of as an exchange's positions are, with the validator's address cut. */
    @Test fun whatTheWalletsStakedIsToldByWallet() {
        StakingFixture.wallets(activity)
        val said = texts(screen.part())
        for (text in listOf(
            "4 позиции. Эти монеты уже входят в стоимость портфеля.", "$1 112,50", "Phantom", "$862,50", "Trust Wallet",
            "$250,00", "Solana · FgiteG…3rTJ", "выводятся из стейкинга", "Tron",
            "выводятся из стейкинга, разблокировка 01.03.2098", "Ближайшая разблокировка", "01.03.2098",
        )) assertTrue("«$text» in $said", text in said)
        assertEquals("Nothing failed", 0, said.count { it.startsWith("Не удалось") })
        assertEquals("Of 1100 TRX, 1000 are staked", 100.0, run {
            held = mapOf("tron" to 1100.0)
            screen.free("tron", null)
        }, 1e-9)
        show(screen.part())
        compose.onNodeWithText("Phantom").performClick()
        assertEquals(listOf("wallet/1"), opened)
    }

    /** Stakes read before stay when they cannot be read now; those of wallets elsewhere are only counted. */
    @Test fun walletsThatDoNotAnswerOrAreNotCountedAreSaidToBeSo() {
        StakingFixture.wallets(activity, failure = "HTTP 429")
        val silent = "Не удалось прочитать: Solana. Позиции оттуда могут быть устаревшими или не показаны."
        assertEquals(1, texts(screen.part()).count { it == silent })
        val repository = AppContainer.of(activity).walletRepository
        repository.change { it.count("1", null) }
        repository.change { it.count("2", WalletPlace("b1")) }
        val said = texts(screen.part()).joinToString("\n")
        assertTrue(said, "Ещё 2 позиции — в других портфелях." in said)
        assertTrue(said, "Ещё 2 позиции — в кошельках, которые не добавлены в портфель." in said)
        assertNull(screen.entry())
    }

    @Test fun noMoreIsFreeToMarkThanIsHeldAndNotStaked() {
        assertEquals(3.0, screen.free("ethereum", null), 1e-9)
        mark()
        assertEquals(1.0, screen.free("ethereum", null), 1e-9)
        val ether = marks.of(null).first()
        assertEquals("The mark being edited is no obstacle to itself", 3.0, screen.free("ethereum", ether.id), 1e-9)
        assertEquals("What an exchange stakes is taken off", -5.0, run {
            held = held + ("binancecoin" to 1.0)
            StakingFixture.connect(activity, StakingFixture.binance())
            marks.save(OwnStake("", null, "binancecoin", "BNB", 2.0, OwnTerms()))
            screen.free("binancecoin", null)
        }, 1e-9)
        // Some of the ether has been sold since it was marked.
        held = mapOf("ethereum" to 1.5, "solana" to 12.0)
        val said = texts(screen.part())
        assertEquals(1, said.count { it == "Отмечено больше, чем есть: в портфеле 1,5 ETH" })
        assertEquals(0, said.count { it.endsWith("SOL") && it.startsWith("Отмечено больше") })
        ready = false
        assertEquals(0, texts(screen.part()).count { it.startsWith("Отмечено больше") })
    }

    @Test fun withNothingThatEarnsThereIsNoRow() {
        assertNull(screen.entry())
        val said = texts(screen.part())
        assertTrue(said.toString(), said.any { it.startsWith("Здесь собраны монеты") } && "Подключить биржу" in said)
        // Connected, counted in another portfolio.
        StakingFixture.connect(activity, StakingFixture.binance(), "b1")
        assertNull(screen.entry())
        val other = texts(screen.part())
        assertTrue(other.toString(), other.any { it.startsWith("Ещё 3 позиции — в других портфелях.") })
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
        const val TICKER = 3

        /** The spaces between the digits of an amount. */
        val SPACES = Regex("[\\u00A0\\u202F\\u2009]")

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)
    }
}
