package com.coinfolio.portfolio

import android.content.pm.PackageInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.CoinGeckoClient
import com.coinfolio.portfolio.data.PriceChain
import com.coinfolio.portfolio.data.wallets.AddressKind
import com.coinfolio.portfolio.data.wallets.AddressReading
import com.coinfolio.portfolio.data.wallets.Coin
import com.coinfolio.portfolio.data.wallets.FollowedAddress
import com.coinfolio.portfolio.data.wallets.Holding
import com.coinfolio.portfolio.data.wallets.Network
import com.coinfolio.portfolio.data.wallets.NetworkReading
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.connect.RelaySide
import com.coinfolio.portfolio.data.wallets.connect.WalletServers
import com.coinfolio.portfolio.data.wallets.moves.MoveTeller
import com.coinfolio.portfolio.data.wallets.moves.WalletMove
import com.google.firebase.FirebaseApp
import java.io.File
import java.io.FileOutputStream
import java.math.BigDecimal
import java.time.Duration
import java.util.TimeZone
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * «Биржи и кошельки» in the real MainActivity as it is drawn, every pixel of the window, where the page of the
 * exchanges (PageLookTest, ExchangesPageLookTest) does not show it: the tab of the hardware wallets with none
 * connected, the tab of the wallet apps with a MetaMask connected and read, what the search finds in all three tabs,
 * and a search that finds nothing; the pages that connect a Ledger by hand, a Tonkeeper through its app, a SafePal,
 * whose app tells one address of many, and, in a build with a project at WalletConnect, a MetaMask by it and a Rabby,
 * which no link opens; the page of the MetaMask with two addresses, its top and its end; and that of a Ledger with a
 * Bitcoin address whose transfers the network tells. The phone has a camera and, of the wallets' apps, Tonkeeper
 * alone. In the light and dark themes and in English; each picture is
 * recorded in connections/.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class ConnectionsPageLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private var controller: ActivityController<MainActivity>? = null
    private val fixture = ScreensVisualTest()
    private val zone = TimeZone.getDefault()

    /**
     * A state of the page: its [tab], what is searched for, and how many addresses the MetaMask has, if connected; or
     * another page, [section], at its top or its [end]. It is in a build with WalletConnect's [relay] if named so, and
     * the only wallet is a Ledger with [moves] if named that.
     */
    private class Scene(
        val name: String,
        val tab: Int = 0,
        val query: String = "",
        val addresses: Int = 0,
        val section: String = "exchanges",
        val end: Boolean = false,
    ) {
        val relay = "relay" in name
        val moves = "moves" in name
    }

    /** The app in [theme] and in English or Russian, signed in with the fixture's portfolio and a Binance key. */
    private fun start(theme: String, english: Boolean) {
        controller?.pause()?.stop()?.destroy()
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(english)
        AuroraTheme.setMode(app, theme)
        OfflineQuotes.install(app)
        withCamera()
        shadowOf(app.packageManager).installPackage(PackageInfo().apply { packageName = "com.ton_keeper" })
        // An address says when it was read («обновлено 00:00»), in the device's zone.
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller!!.get()
        fixture.seed()
        // The nodes answer with 1.5 ETH and 250 USDC on Ethereum (0.8 BTC on Bitcoin), read at a time to come: never
        // too old to be read again, and said the same in every run.
        AppContainer.of(fixture.activity).replaceWalletNetwork(
            { address ->
                val read = if (address.kind == AddressKind.BITCOIN) BITCOIN else ETHEREUM
                AddressReading(TAKEN_AT, listOf(read))
            },
            { ids ->
                PriceChain.Answer(CoinGeckoClient.MarketSnapshot(USD.filterKeys { it in ids }, emptyMap()), null)
            },
            Dispatchers.Unconfined,
            Moves,
        )
    }

    /** The activity goes and what it left scheduled runs (see PageLookTest). */
    @After fun stop() {
        controller?.pause()?.stop()?.destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
        AppLanguage.use(false)
        AuroraTheme.setMode(RuntimeEnvironment.getApplication(), "light")
        TimeZone.setDefault(zone)
    }

    /** Runs what is due, with the clock moved on so a page's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The page in [scene], as the window shows it. */
    private fun draw(scene: Scene): Bitmap {
        val activity = fixture.activity
        val wallets = AppContainer.of(activity).walletRepository
        val servers = WalletServers(RelaySide().relay().takeIf { scene.relay }) { error("no bridge") }
        AppContainer.of(activity).replaceWalletServers(Dispatchers.Unconfined, servers)
        if (scene.moves) wallets.forgetAll()
        for (address in ADDRESSES.take(scene.addresses)) wallets.followed(address, "Основной", Wallet.METAMASK)
        if (scene.moves) wallets.followed(GENESIS, "Основной", Wallet.LEDGER)
        activity.pages.connectionsMemory().restore(scene.tab, scene.query)
        fixture.set("selectedCoinId", null)
        fixture.set("selectedSection", scene.section)
        fixture.invoke("render")
        settle()
        if (scene.end) {
            (fixture.get("columnScroll") as ScrollState).let { it.dispatchRawDelta(it.maxValue.toFloat()) }
            settle()
        }
        val root = activity.window.decorView
        root.measure(
            View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, root.width, root.height)
        shadowOf(Looper.getMainLooper()).idle()
        if (scene.moves) wallets.forgetAll()
        return Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
    }

    /** The Bitcoin network tells six transfers of the address, and a seventh worth less than a cent. */
    private object Moves : MoveTeller {
        override fun reads(address: FollowedAddress) = address.kind == AddressKind.BITCOIN

        override fun read(address: FollowedAddress) = MOVED.mapIndexed { i, quantity ->
            WalletMove(Network.BITCOIN, "t$i", MOVED_AT - i * MOVED_EVERY, Network.BITCOIN.coin, BigDecimal(quantity))
        }
    }

    @Test fun everyStateOfThePageIsDrawnAsRecorded() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in RUNS) {
            SCENES.mapNotNullTo(wrong) { scene -> compare(theme, english, scene, out) }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to connections/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    /** Draws [scene] in a fresh app and holds it against its recorded picture: what is wrong, or null. */
    private fun compare(theme: String, english: Boolean, scene: Scene, out: File?): String? {
        start(theme, english)
        val drawn = draw(scene)
        val name = "$theme-${if (english) "en" else "ru"}-${scene.name.replace(' ', '-')}"
        out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
        val recorded = javaClass.classLoader!!.getResourceAsStream("$FOLDER/$name.png")
            ?.use { BitmapFactory.decodeStream(it) }
            ?: return "$name: not recorded"
        val differs = DrawnPictures.keepIfDifferent("ConnectionsPageLookTest-$name", recorded, drawn) != null
        return if (differs) "$name: drawn differently" else null
    }

    private companion object {
        /** Where the pictures are recorded: one for each state, look and language, as `light-ru-hardware.png`. */
        const val FOLDER = "connections"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100
        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val DRAIN_MS = 500L

        /** 2100-01-01 00:00 UTC. */
        const val TAKEN_AT = 4_102_444_800_000L
        val ADDRESSES = listOf(
            "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed",
            "0xfB6916095ca1df60bB79Ce92cE3Ea74c37c5d359",
        )
        val ETHEREUM = NetworkReading.Read(
            Network.ETHEREUM,
            listOf(
                Holding(Network.ETHEREUM.coin, BigDecimal("1.5")),
                Holding(Coin("USDC", "usd-coin", 6), BigDecimal("250")),
            ),
        )
        val USD = mapOf("ethereum" to 3_200.0, "usd-coin" to 1.0, "bitcoin" to 92_480.5)
        const val GENESIS = "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa"
        val BITCOIN = NetworkReading.Read(Network.BITCOIN, listOf(Holding(Network.BITCOIN.coin, BigDecimal("0.8"))))

        /** The transfers of [Moves], the last on 2025-11-14 at 18:20 UTC, one every 31 hours. */
        val MOVED = listOf("0.25", "-0.0125", "0.00000001", "0.4", "-0.15", "0.1125", "0.2")
        const val MOVED_AT = 1_763_144_400_000L
        const val MOVED_EVERY = 31 * 3_600_000L

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)
        val SCENES = listOf(
            Scene("hardware", tab = 1),
            Scene("apps address", tab = 2, addresses = 1),
            Scene("found", tab = 0, query = "x"),
            Scene("nothing found", tab = 0, query = "zzz"),
            Scene("connect", section = "connect/ledger"),
            Scene("connect app", section = "connect/tonkeeper"),
            Scene("connect app end", section = "connect/tonkeeper", end = true),
            Scene("connect both", section = "connect/safepal"),
            Scene("connect relay", section = "connect/metamask"),
            Scene("connect relay code", section = "connect/rabby"),
            Scene("wallet", section = "wallet/1", addresses = 2),
            Scene("wallet end", section = "wallet/1", addresses = 2, end = true),
            Scene("wallet moves", section = "wallet/1"),
        )
    }
}
