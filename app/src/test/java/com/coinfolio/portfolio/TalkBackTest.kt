package com.coinfolio.portfolio

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.HistoryScreen.Page
import com.coinfolio.portfolio.data.wallets.Wallet
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The app's pages as TalkBack reads them, in Russian and in English: everything that can be tapped says what it is,
 * and each page has a heading to jump to. The home page, a coin's page, «История», «Аналитика», «Покупки»,
 * «Настройки», «Что произошло сегодня», «Анализ», «Биржи» and «Другие активы».
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class TalkBackTest {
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

    /** The nodes TalkBack moves between in the views shown in the window, as it hears them (merged). */
    private fun spoken(): List<SemanticsNode> {
        val nodes = mutableListOf<SemanticsNode>()
        fun walk(node: SemanticsNode) {
            if (node.config.contains(SemanticsProperties.InvisibleToUser)) return
            nodes += node
            node.children.forEach(::walk)
        }
        fun views(view: View) {
            if (!view.isShown) return
            if (view is ViewRootForTest) walk(view.semanticsOwner.rootSemanticsNode)
            if (view is ViewGroup) for (i in 0 until view.childCount) views(view.getChildAt(i))
        }
        views(fixture.activity.window.decorView)
        return nodes
    }

    /** What TalkBack says for [node]: its description, else its text. */
    private fun said(node: SemanticsNode): String {
        val description = node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        val text = node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        val edited = listOfNotNull(node.config.getOrNull(SemanticsProperties.EditableText)?.text)
        return (description + text + edited).joinToString(" ").trim()
    }

    /** Views outside Compose that can be tapped and say nothing. */
    private fun silentViews(): List<String> {
        val silent = mutableListOf<String>()
        fun views(view: View) {
            if (!view.isShown) return
            val said = view.contentDescription?.toString().orEmpty() + (view as? TextView)?.text?.toString().orEmpty()
            if (view.isClickable && view !is ViewRootForTest && said.isBlank()) silent += view.javaClass.simpleName
            if (view is ViewGroup) for (i in 0 until view.childCount) views(view.getChildAt(i))
        }
        views(fixture.activity.window.decorView)
        return silent
    }

    /** What is wrong with the page called [name] for TalkBack. */
    private fun faults(name: String): List<String> {
        val nodes = spoken()
        val wrong = mutableListOf<String>()
        for (node in nodes) {
            val tappable = node.config.contains(SemanticsActions.OnClick)
            if (tappable && said(node).isEmpty()) {
                val tag = node.config.getOrNull(SemanticsProperties.TestTag).orEmpty()
                val role = node.config.getOrNull(SemanticsProperties.Role)
                wrong += "$name: silent tap at ${node.boundsInRoot} role=$role tag=$tag"
            }
        }
        val headings = nodes.filter { it.config.contains(SemanticsProperties.Heading) && said(it).isNotEmpty() }
        if (headings.isEmpty()) wrong += "$name: no heading"
        wrong += silentViews().map { "$name: silent view $it" }
        return wrong
    }

    @Test fun everyPageSaysWhatCanBeTappedAndHasAHeading() {
        val wrong = mutableListOf<String>()
        for (english in listOf(false, true)) {
            val language = if (english) "en" else "ru"
            screen.start("light", english)
            for ((page, coin) in PANELS) {
                screen.openEachTab(page, coin, ::settle) { wrong += faults("$language-${page.name.lowercase()}$it") }
            }
            // The page of a connected wallet needs one: never read, so nothing is asked of the network.
            AppContainer.of(fixture.activity).walletRepository.followed(ADDRESS, "Основной", Wallet.LEDGER)
            for (section in SECTIONS) {
                show(section)
                wrong += faults("$language-$section")
            }
        }
        assertEquals("Pages TalkBack cannot read", emptyList<String>(), wrong)
    }

    companion object {
        private const val SETTLE_STEPS = 20
        private const val STEP_MS = 100L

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
                "connect/ledger", "wallet/1", "security", "sections",
            )
    }
}
