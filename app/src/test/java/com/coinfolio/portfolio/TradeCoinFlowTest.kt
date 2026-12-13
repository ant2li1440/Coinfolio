package com.coinfolio.portfolio

import com.coinfolio.portfolio.domain.Portfolio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast

/**
 * The coins of a trades file's tickers, asked about inside the app: which of the coins the user keeps under one ticker
 * the file means, or to leave its trades out.
 */
class TradeCoinFlowTest : TradeFlowTest() {
    /**
     * A coin of the user's own under the ticker of a coin they also hold: the trade could be either's, and it is not
     * given to one of them unasked; left out by the user, it is told so.
     */
    @Test fun aTickerOfTwoCoinsTheUserHoldsIsLeftOutWhenTheUserSaysSo() {
        @Suppress("UNCHECKED_CAST")
        val own = fixture.get("customAssets") as MutableMap<String, Portfolio.Asset>
        own["my-btc"] = Portfolio.Asset("my-btc", "BTC", "My BTC", "B")
        read(file("$HEADER\n2024-03-10 15:00:00,BTCUSDT,BUY,60000,0.01,600,,,7\n"))
        val asked = next(null)
        UiDialogs.choose(asked, 2)
        assertEquals(
            listOf("Добавлять нечего", "Пропущено:\n• Под BTC у вас несколько монет — строка 2", null, "Закрыть"),
            said(next(asked)),
        )
        verify(cloud, never()).importPortfolio(any(), any(), any(), any())
    }

    /** Coins the user adds by hand, kept with the catalog's coins they hold: a hand-made one may share a ticker. */
    @Suppress("UNCHECKED_CAST")
    private fun keep(vararg assets: Portfolio.Asset) {
        val custom = fixture.get("customAssets") as MutableMap<String, Portfolio.Asset>
        for (asset in assets) custom[asset.id] = asset
    }

    private val myBitcoin = Portfolio.Asset("my-btc", "BTC", "Мой BTC", "B")

    /** BTC is both the user's own «Мой BTC» and the bitcoin they hold: the user says which the file means. */
    @Test fun aTickerOfSeveralOwnCoinsIsAskedAboutAndTheFileReadWithTheCoinChosen() {
        keep(myBitcoin)
        read(file("$HEADER\n2024-03-10 15:00:00,BTCUSDT,BUY,60000,0.01,600,,,7\n"))
        val asked = next(null)
        assertEquals(
            "В файле есть BTC, а у вас несколько монет с этим тикером. Какая из них в файле?",
            UiDialogs.title(asked),
        )
        assertEquals(
            listOf("Мой BTC (my-btc)", "Bitcoin (bitcoin)", "Пропустить сделки с BTC"),
            UiDialogs.items(asked),
        )
        assertEquals("Отмена", UiDialogs.negative(asked).text)
        val toasts = ShadowToast.shownToastCount()
        UiDialogs.choose(asked, 0)
        val question = next(asked)
        assertEquals("Read again", toasts + 1, ShadowToast.shownToastCount())
        assertEquals(listOf(Triple("my-btc", "2024-03-10", 0.01)), importedOnYes(question))
    }

    @Test fun aTickerLeftOutKeepsItsTradesOutWithoutReadingTheFileAgain() {
        keep(myBitcoin)
        read(file("$HEADER\n$BTC_ROW\n$ETH_ROW\n"))
        val asked = next(null)
        val toasts = ShadowToast.shownToastCount()
        UiDialogs.choose(asked, 2)
        val question = next(asked)
        assertEquals("Not read again", toasts, ShadowToast.shownToastCount())
        val message = UiDialogs.message(question).orEmpty()
        assertTrue(message, message.contains("Под BTC у вас несколько монет"))
        assertEquals(listOf(Triple("ethereum", "2024-03-10", 1.0)), importedOnYes(question))
    }

    /** Each ticker is asked about in the file's order; the file is read again once, and one left out is not asked. */
    @Test fun severalTickersAreAskedInTurnAndTheFileReadOnceWithEveryAnswer() {
        keep(myBitcoin, Portfolio.Asset("my-eth", "eth", "Мой эфир", "E"))
        read(file("$HEADER\n$ETH_ROW\n$BTC_ROW\n"))
        val eth = next(null)
        assertEquals(
            listOf("Мой эфир (my-eth)", "Ethereum (ethereum)", "Пропустить сделки с ETH"),
            UiDialogs.items(eth),
        )
        val toasts = ShadowToast.shownToastCount()
        UiDialogs.choose(eth, 0)
        val btc = next(eth)
        assertEquals(
            "В файле есть BTC, а у вас несколько монет с этим тикером. Какая из них в файле?",
            UiDialogs.title(btc),
        )
        assertEquals("Not read again before the last answer", toasts, ShadowToast.shownToastCount())
        UiDialogs.choose(btc, 2)
        val question = next(btc)
        assertEquals("Read again once, after the last answer", toasts + 1, ShadowToast.shownToastCount())
        val message = UiDialogs.message(question).orEmpty()
        assertTrue(message, message.contains("Под BTC у вас несколько монет"))
        assertEquals(listOf(Triple("my-eth", "2024-03-10", 1.0)), importedOnYes(question))
    }

    @Test fun cancellingACoinQuestionLeavesTheFileUnread() {
        keep(myBitcoin)
        read(file("$HEADER\n2024-03-10 15:00:00,BTCUSDT,BUY,60000,0.01,600,,,7\n"))
        val asked = next(null)
        val toasts = ShadowToast.shownToastCount()
        UiDialogs.negative(asked).press()
        val until = System.currentTimeMillis() + 1_000
        while (System.currentTimeMillis() < until) {
            idle()
            Thread.sleep(10)
        }
        assertFalse(asked.isShowing)
        assertTrue("No other dialog", ShadowDialog.getLatestDialog() === asked)
        assertEquals("Not read again", toasts, ShadowToast.shownToastCount())
        verify(cloud, never()).importPortfolio(any(), any(), any(), any())
    }

    @Test fun inEnglishTheCoinQuestionIsInEnglish() {
        AppLanguage.use(true)
        keep(myBitcoin)
        read(file("$HEADER\n2024-03-10 15:00:00,BTCUSDT,BUY,60000,0.01,600,,,7\n"))
        val asked = next(null)
        assertEquals(
            "The file has BTC, and you keep several coins with this ticker. Which of them is in the file?",
            UiDialogs.title(asked),
        )
        assertEquals(
            listOf("Мой BTC (my-btc)", "Bitcoin (bitcoin)", "Leave out the trades in BTC"),
            UiDialogs.items(asked),
        )
        assertEquals("Cancel", UiDialogs.negative(asked).text)
    }
}
