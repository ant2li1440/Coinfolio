package com.coinfolio.portfolio

import com.coinfolio.portfolio.domain.Portfolio
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    private val xyzToken = Portfolio.Asset("xyz-token", "XYZ", "XYZ Token", "\u25C8")
    private val xyzOther = Portfolio.Asset("xyz-other", "XYZO", "XYZ Other", "\u25C8")

    /**
     * No coin the app knows is XYZ: CoinGecko is searched for it, the coins with that very ticker come first, and the
     * coin chosen is added under its name.
     */
    @Test fun anUnknownTickerIsSearchedForAndTheFileReadWithTheCoinChosen() {
        finder = { listOf(xyzOther, xyzToken) }
        read(file("$HEADER\n$XYZ_ROW\n"))
        val asked = next(null)
        assertEquals(listOf("XYZ"), searched)
        assertEquals("Ищу монету XYZ в CoinGecko…", ShadowToast.getTextOfLatestToast())
        assertEquals(
            "В файле есть XYZ, а в приложении такой монеты нет. Какая это монета?",
            UiDialogs.title(asked),
        )
        assertEquals(
            listOf("XYZ Token (XYZ, xyz-token)", "XYZ Other (XYZO, xyz-other)", "Пропустить сделки с XYZ"),
            UiDialogs.items(asked),
        )
        assertEquals("Отмена", UiDialogs.negative(asked).text)
        val toasts = ShadowToast.shownToastCount()
        UiDialogs.choose(asked, 0)
        val question = next(asked)
        assertEquals("Read again", toasts + 1, ShadowToast.shownToastCount())
        assertEquals("Читаю файл и ищу цены дней сделок…", ShadowToast.getTextOfLatestToast())
        val (buys, assets) = writtenOnYes(question)
        assertEquals(
            listOf(Triple("xyz-token", "2024-03-10", 100.0)),
            buys.map { Triple(it.coin, it.date, it.quantity) },
        )
        assertEquals(listOf(listOf("xyz-token", "XYZ", "XYZ Token")), assets.map { listOf(it.id, it.symbol, it.name) })
    }

    @Test fun aTickerCoinGeckoDoesNotKnowCanOnlyBeLeftOut() {
        finder = { emptyList() }
        read(file("$HEADER\n$XYZ_ROW\n$BTC_ROW\n"))
        val asked = next(null)
        assertEquals("В CoinGecko нет монеты XYZ", UiDialogs.title(asked))
        assertEquals(listOf("Пропустить сделки с XYZ"), UiDialogs.items(asked))
        val toasts = ShadowToast.shownToastCount()
        UiDialogs.choose(asked, 0)
        val question = next(asked)
        assertEquals("Not read again", toasts, ShadowToast.shownToastCount())
        val message = UiDialogs.message(question).orEmpty()
        assertTrue(message, message.contains("Монета XYZ не найдена"))
        assertEquals(listOf("XYZ"), searched)
        assertEquals(listOf(Triple("bitcoin", "2024-03-10", 0.01)), importedOnYes(question))
    }

    /** A coin chosen under another ticker in CoinGecko is added under the file's: the ticker files call it by. */
    @Test fun aFailedSearchSaysWhyAndIsMadeAgainOnRequest() {
        var tries = 0
        finder = { if (++tries == 1) throw IOException("Нет связи с CoinGecko.") else listOf(xyzOther) }
        read(file("$HEADER\n$XYZ_ROW\n"))
        val failed = next(null)
        assertEquals("Поиск монеты XYZ не удался. Нет связи с CoinGecko.", UiDialogs.title(failed))
        assertEquals(listOf("Искать снова", "Пропустить сделки с XYZ"), UiDialogs.items(failed))
        UiDialogs.choose(failed, 0)
        val asked = next(failed)
        assertEquals(listOf("XYZ", "XYZ"), searched)
        assertEquals(listOf("XYZ Other (XYZO, xyz-other)", "Пропустить сделки с XYZ"), UiDialogs.items(asked))
        UiDialogs.choose(asked, 0)
        val (buys, assets) = writtenOnYes(next(asked))
        assertEquals(listOf("xyz-other"), buys.map { it.coin })
        assertEquals(listOf(listOf("xyz-other", "XYZ", "XYZ Other")), assets.map { listOf(it.id, it.symbol, it.name) })
    }

    /** A ticker the app does not know and one of several own coins: asked in the file's order, then read once. */
    @Test fun unknownAndSharedTickersAreAskedInTheFileOrder() {
        keep(myBitcoin)
        finder = { listOf(xyzToken) }
        read(file("$HEADER\n$XYZ_ROW\n$BTC_ROW\n"))
        val xyz = next(null)
        assertEquals("В файле есть XYZ, а в приложении такой монеты нет. Какая это монета?", UiDialogs.title(xyz))
        val toasts = ShadowToast.shownToastCount()
        UiDialogs.choose(xyz, 0)
        val btc = next(xyz)
        assertEquals(
            "В файле есть BTC, а у вас несколько монет с этим тикером. Какая из них в файле?",
            UiDialogs.title(btc),
        )
        assertEquals("Not read again before the last answer", toasts, ShadowToast.shownToastCount())
        UiDialogs.choose(btc, 0)
        val question = next(btc)
        assertEquals("Read again once, after the last answer", toasts + 1, ShadowToast.shownToastCount())
        assertEquals(
            listOf(Triple("xyz-token", "2024-03-10", 100.0), Triple("my-btc", "2024-03-10", 0.01)),
            importedOnYes(question),
        )
    }

    @Test fun aSearchAnsweredForAnAccountNoLongerOpenIsDropped() {
        finder = {
            fixture.activity.account.next()
            listOf(xyzToken)
        }
        read(file("$HEADER\n$XYZ_ROW\n"))
        val until = System.currentTimeMillis() + 2_000
        while (System.currentTimeMillis() < until) {
            idle()
            Thread.sleep(10)
        }
        assertEquals(listOf("XYZ"), searched)
        assertNull(ShadowDialog.getLatestDialog())
        assertEquals("Ищу монету XYZ в CoinGecko…", ShadowToast.getTextOfLatestToast())
    }

    @Test fun inEnglishTheSearchForACoinIsInEnglish() {
        AppLanguage.use(true)
        finder = { listOf(xyzToken) }
        read(file("$HEADER\n$XYZ_ROW\n"))
        val asked = next(null)
        assertEquals("Searching CoinGecko for XYZ…", ShadowToast.getTextOfLatestToast())
        assertEquals("The file has XYZ, and the app knows no such coin. Which coin is it?", UiDialogs.title(asked))
        assertEquals(listOf("XYZ Token (XYZ, xyz-token)", "Leave out the trades in XYZ"), UiDialogs.items(asked))
        assertEquals("Cancel", UiDialogs.negative(asked).text)
    }

    @Test fun inEnglishAFailedSearchAndNoCoinFoundAreSaidInEnglish() {
        AppLanguage.use(true)
        var tries = 0
        finder = { if (++tries == 1) throw IOException("No connection.") else emptyList() }
        read(file("$HEADER\n$XYZ_ROW\n"))
        val failed = next(null)
        assertEquals("The search for XYZ failed. No connection.", UiDialogs.title(failed))
        assertEquals(listOf("Search again", "Leave out the trades in XYZ"), UiDialogs.items(failed))
        UiDialogs.choose(failed, 0)
        val none = next(failed)
        assertEquals("CoinGecko has no coin XYZ", UiDialogs.title(none))
        assertEquals(listOf("Leave out the trades in XYZ"), UiDialogs.items(none))
    }
}
