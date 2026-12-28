package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.text.TextLayoutResult
import com.coinfolio.portfolio.HistoryScreen.Page
import com.coinfolio.portfolio.data.PaidReward
import com.coinfolio.portfolio.data.PaidRewards
import com.coinfolio.portfolio.data.RewardBook
import com.coinfolio.portfolio.data.RewardSource
import com.coinfolio.portfolio.data.wallets.Wallet
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The app's pages with the system's type at 200%, the largest Android offers, in Russian and in English: no text is
 * cut (a line wider than its box, lines past the most it shows, a last line mostly below its box), no word or number
 * is broken across two lines, and no amount is shortened with «…». The home page, a coin's page, «История»,
 * «Аналитика», «Покупки», «Настройки», «Что произошло сегодня», «Анализ», «Биржи» and «Другие активы».
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi", fontScale = LargeTypeTest.LARGEST_TYPE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LargeTypeTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val screen = HistoryScreen { compose.mainClock.advanceTimeByFrame() }
    private val fixture get() = screen.fixture

    @After fun stop() = screen.stop()

    /** Runs what is due, with the clock moved on so a page's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Opens [section] as the navigation does. */
    private fun show(section: String) {
        fixture.set("selectedCoinId", null)
        fixture.set("assetHistoryCoin", null)
        fixture.set("selectedSection", section)
        fixture.invoke("render")
        settle()
    }

    /**
     * The texts Compose has laid out in the views shown in the window: the whole of a page that scrolls, not what is
     * composed unseen (the analytics page composed ahead while the home page is shown).
     */
    private fun laidOut(): List<TextLayoutResult> {
        val laid = mutableListOf<TextLayoutResult>()
        fun walk(node: SemanticsNode) {
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(laid)
            node.children.forEach(::walk)
        }
        fun views(view: View) {
            if (!view.isShown) return
            if (view is ViewRootForTest) walk(view.semanticsOwner.unmergedRootSemanticsNode)
            if (view is ViewGroup) for (i in 0 until view.childCount) views(view.getChildAt(i))
        }
        views(fixture.activity.window.decorView)
        return laid
    }

    /** What is wrong with the texts of the page called [name]: each text cut or with a word broken. */
    private fun faults(name: String): List<String> = laidOut().mapNotNull { text ->
        val count = text.lineCount
        val lines = (0 until count).map { text.layoutInput.text.substring(text.getLineStart(it), text.getLineEnd(it)) }
        val shortened = (0 until count).any(text::isLineEllipsized)
        // Cut: a line wider than the text's box, lines past the most it shows, or a last line mostly below its box
        // (a sliver of a line's own space below the letters is no cut).
        val wide = (0 until count).any {
            !text.isLineEllipsized(it) && text.getLineRight(it) - text.getLineLeft(it) > text.size.width + SLACK_PX
        }
        val lost = text.multiParagraph.didExceedMaxLines && !shortened
        val last = count - 1
        val hidden = text.getLineBottom(last) - text.size.height
        val below = hidden > (text.getLineBottom(last) - text.getLineTop(last)) * PART_BELOW
        // A line ends where a word does: at a space, never inside a word or a number. A public address is one word
        // longer than any line: it goes on to the next one.
        val whole = text.layoutInput.text.length >= ADDRESS_LETTERS && text.layoutInput.text.none(Char::isWhitespace)
        val broken = !whole && lines.dropLast(1).any { it.lastOrNull()?.isWhitespace() != true }
        // An amount shortened with «…» says another amount.
        val number = shortened && text.layoutInput.text.any(Char::isDigit)
        val shown = lines.joinToString(" | ")
        when {
            wide || lost || below -> "$name: cut «$shown»"
            broken -> "$name: broken «$shown»"
            number -> "$name: shortened «$shown»"
            else -> null
        }
    }

    /** The window as it is drawn, kept in SCREENS_OUT (when it is set) to be looked at. */
    private fun keep(name: String) {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File) ?: return
        val root: View = fixture.activity.window.decorView
        val scroll = runCatching { fixture.get("columnScroll") as ScrollState? }.getOrNull()
        var part = 0
        do {
            val drawn = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(drawn))
            FileOutputStream(File(out, "large-$name-$part.png")).use {
                drawn.compress(Bitmap.CompressFormat.PNG, FULL, it)
            }
            part++
            val more = scroll != null && scroll.value < scroll.maxValue
            scroll?.takeIf { more }?.let {
                it.dispatchRawDelta(root.height * PAGE_PART)
                settle()
            }
        } while (more)
        scroll?.dispatchRawDelta(-scroll.value.toFloat())
        settle()
    }

    /** «NFT», those put apart and the page of one need a wallet that has them. */
    private fun collectibles(language: String): List<String> {
        val nfts = NftFixture(fixture.activity)
        nfts.install()
        nfts.follow(others = true)
        fixture.activity.pages.nftMemory().item = "SOLANA:bait"
        return listOf("nfts", "nfts_apart", "nft").flatMap { section ->
            show(section)
            keep("$language-$section")
            faults("$language-$section")
        }.also { nfts.forget() }
    }

    /** «Разлоки токенов» and the schedule of one coin. */
    private fun calendar(language: String): List<String> {
        val unlocks = UnlockFixture(fixture.activity)
        unlocks.install()
        fixture.activity.pages.unlockMemory().restore("arbitrum", true, 0)
        return listOf("unlocks", "unlock").flatMap { section ->
            show(section)
            keep("$language-$section")
            faults("$language-$section")
        }.also { unlocks.forget() }
    }

    @Test fun everyPageReadsWholeAtTheLargestType() {
        val wrong = mutableListOf<String>()
        for (english in listOf(false, true)) {
            val language = if (english) "en" else "ru"
            screen.start("light", english)
            for ((page, coin) in PANELS) {
                screen.openEachTab(page, coin, ::settle) { tab ->
                    val name = "$language-${page.name.lowercase()}$tab"
                    keep(name)
                    wrong += faults(name)
                }
            }
            // The page of a connected wallet needs one: never read, so nothing is asked of the network.
            AppContainer.of(fixture.activity).walletRepository.followed(ADDRESS, "Основной", Wallet.LEDGER)
            for (section in SECTIONS) {
                show(section)
                val name = "$language-${section.replace('/', '-')}"
                keep(name)
                wrong += faults(name)
            }
            // «Стейкинг» and its row on the home page need coins that earn in the open portfolio, the history of the
            // rewards an exchange that tells them.
            val paid = listOf("USDT" to 1250.75, "ETH" to 0.000123, "BTC" to 0.00000042)
                .map { (coin, amount) -> PaidReward(System.currentTimeMillis() - 1, coin, amount) }
            val source = RewardSource("flexible") { _, _ -> PaidRewards(paid) }
            AppContainer.of(fixture.activity).replaceRewards(RewardBook({ listOf(source) }, Dispatchers.Unconfined))
            StakingFixture.connect(fixture.activity, StakingFixture.binance())
            StakingFixture.connect(fixture.activity, StakingFixture.okx())
            for (section in listOf("staking", "rewards", "portfolio")) {
                show(section)
                keep("$language-$section-earns")
                wrong += faults("$language-$section-earns")
            }
            wrong += collectibles(language)
            wrong += calendar(language)
        }
        assertEquals("Texts cut or broken at the largest type", emptyList<String>(), wrong)
    }

    companion object {
        /** The largest type Android's settings offer: 200%. */
        const val LARGEST_TYPE = 2f

        private const val SETTLE_STEPS = 20
        private const val STEP_MS = 100L
        private const val FULL = 100

        /** A pixel's rounding between a line and its box. */
        private const val SLACK_PX = 1f

        /** How much of a last line may be below the text's box: the space under its letters. */
        private const val PART_BELOW = 0.25f

        /** How far down a page each picture kept in SCREENS_OUT is from the last: most of a screen. */
        private const val PAGE_PART = 0.7f

        /** A text without a space at least this long is an address, or a key: no word of the app is. */
        private const val ADDRESS_LETTERS = 26

        /**
         * The pages opened as HistoryScreen opens them: the home page, a coin's page, «История» and «Аналитика»
         * (each of its tabs).
         */
        private val PANELS = listOf(
            Page.HOME to null,
            Page.COIN to HistoryScreen.COIN,
            Page.HISTORY to null,
            Page.ANALYTICS to null,
        )

        private const val ADDRESS = "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa"

        /** The other pages, as the navigation names them. */
        private val SECTIONS =
            listOf(
                "purchases", "settings", "today", "insights", "exchanges", "exchange/binance", "other",
                "connect/ledger", "wallet/1", "security",
            )
    }
}
