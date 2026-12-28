package com.coinfolio.portfolio

import androidx.work.WorkManager
import com.coinfolio.portfolio.data.wallets.Network
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletGroup
import com.coinfolio.portfolio.data.wallets.renameWallet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The wallets' tabs of «Биржи и кошельки» on their own: the connected wallets and the kinds to connect, and what each
 * row opens; when the addresses are read again; what a search finds; and the rows the home page has for the wallets.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class WalletsScreenTest : WalletsTestBase() {
    /** The texts of what the search finds for [query] among the wallets of [group]; null when it finds none. */
    private fun found(group: WalletGroup, query: String): List<String>? =
        screen.found(group, query)?.let { part -> texts(onScreen(part)) }

    @Test fun withNoWalletConnectedATabListsTheKindsToConnectAndReadsNothing() {
        val root = tab(WalletGroup.HARDWARE)
        val shown = texts(root)
        assertTrue(shown.toString(), shown.first().startsWith("Выберите кошелёк, чтобы подключить его. Само"))
        val wallets = listOf("Ledger", "Trezor", "Tangem", "SafePal", "Keystone", "BitBox", "Другой аппаратный кошелёк")
        assertEquals(wallets, shown.filter { it in wallets })
        assertEquals(wallets.size, shown.count { it == "Подключить" })
        assertTrue(shown.contains("ПОДКЛЮЧИТЬ КОШЕЛЁК"))
        assertFalse("None is connected", shown.contains("ПОДКЛЮЧЕНЫ"))
        val footer = shown.takeLast(2)
        assertTrue(footer[0].startsWith("В стоимость портфеля входят только кошельки, которые вы в него добавили."))
        assertTrue(footer[1].startsWith("Coinfolio читает балансы двадцати сетей — Bitcoin, Litecoin"))
        assertNull("Nothing to refresh", UiNodes.find(root, "Обновить адреса"))
        tap(root, "Trezor: Подключить. Через приложение или по адресу")
        assertEquals(listOf("connect/trezor"), host.opened)

        val apps = texts(tab(WalletGroup.APP))
        assertTrue(apps.toString(), apps.first().startsWith("Выберите кошелёк, чтобы подключить его. Секретная"))
        val names = listOf(
            "MetaMask", "Trust Wallet", "Phantom", "Exodus", "Rabby", "Coinbase Wallet", "OKX Wallet", "Tonkeeper",
            "Другой кошелёк",
        )
        assertEquals(names, apps.filter { it in names })
        assertFalse("No hardware wallet among the apps", apps.contains("Ledger"))
        answer()
        assertEquals(emptyList<String>(), read)
    }

    /** A connected wallet is on its own tab, with what all its addresses are worth; a tap opens its page. */
    @Test fun aConnectedWalletHasARowOverTheKindsOfItsTab() {
        follow(GENESIS, "Cold", Wallet.TREZOR)
        follow(EVM, "Deep", Wallet.TREZOR)
        follow(SOLANA, "Hot", Wallet.PHANTOM)
        assertTrue(texts(tab(WalletGroup.HARDWARE)).contains("Обновляем кошельки…"))
        answer()
        val root = tab(WalletGroup.HARDWARE)
        val shown = texts(root)
        val worth = Formats.money(0.5 * BTC_USD + 1.75 * ETH_USD)
        assertEquals(listOf("ПОДКЛЮЧЕНЫ", "Trezor"), shown.filter { it in listOf("ПОДКЛЮЧЕНЫ", "Trezor") }.take(2))
        assertTrue(shown.toString(), shown.contains(worth))
        assertTrue(shown.indexOf(worth) < shown.indexOf("ПОДКЛЮЧИТЬ КОШЕЛЁК"))
        assertFalse("Its addresses are on its own page", shown.contains("Cold"))
        assertFalse("Phantom is of the other tab", shown.contains("Phantom"))
        assertTrue(UiNodes.find(root, "Обновить адреса")!!.enabled)
        tap(root, "Trezor: $worth. обновлено ${ExchangesScreen.clock(AT)} · прочитаны не все сети · не в портфеле")
        assertEquals(listOf("wallet/1"), host.opened)

        val apps = texts(tab(WalletGroup.APP))
        assertTrue(apps.toString(), apps.contains("ПОДКЛЮЧЕНЫ"))
        assertEquals("Connected, and still a kind to connect", 2, apps.count { it == "Phantom" })
        assertFalse(apps.contains("Trezor"))
    }

    /**
     * The search finds a connected wallet by its name, its kind and by an address's name or text, and a kind by its
     * name; letter case aside. What it finds has no introduction and no notes, and reads nothing.
     */
    @Test fun theSearchFindsWalletsByNameAndByTheirAddresses() {
        val cold = follow(GENESIS, "Cold", Wallet.LEDGER)
        follow(SOLANA, "Deep", Wallet.LEDGER)
        follow(EVM, "Hot", Wallet.METAMASK)
        repository.change { it.renameWallet(cold.owner, "Сейф") }

        val kind = found(WalletGroup.HARDWARE, " lEdG ")!!
        assertEquals(listOf("ПОДКЛЮЧЕНЫ", "Сейф"), kind.take(2))
        assertTrue(kind.toString(), kind.containsAll(listOf("ПОДКЛЮЧИТЬ КОШЕЛЁК", "Ledger")))
        assertFalse(kind.contains("Trezor"))
        assertFalse(kind.any { it.startsWith("Выберите кошелёк") || it.startsWith("В стоимость портфеля") })
        for (query in listOf("сей", "deep", GENESIS.lowercase().take(8))) {
            assertEquals(query, listOf("ПОДКЛЮЧЕНЫ", "Сейф"), found(WalletGroup.HARDWARE, query)!!.take(2))
            assertFalse("$query is no kind", found(WalletGroup.HARDWARE, query)!!.contains("ПОДКЛЮЧИТЬ КОШЕЛЁК"))
        }
        assertEquals("MetaMask", found(WalletGroup.APP, EVM.lowercase().take(8))!![1])
        assertNull(found(WalletGroup.HARDWARE, EVM.take(8)))
        assertNull(found(WalletGroup.APP, "ledger"))
        assertEquals(listOf("ПОДКЛЮЧИТЬ КОШЕЛЁК", "Другой кошелёк"), found(WalletGroup.APP, "кошел")!!.take(2))
        answer()
        assertEquals("A search reads nothing", emptyList<String>(), read)
    }

    @Test fun aReadingIsReadAgainOnlyOnceItIsOlderThanFiveMinutes() {
        follow(GENESIS)
        tab()
        answer()
        now += FIVE_MINUTES
        tab()
        answer()
        assertEquals("Five minutes old: not read again", 1, read.size)
        now += 1
        val reading = texts(tab())
        assertTrue(reading.toString(), reading.contains("Обновляем кошельки…"))
        assertTrue("The last reading stays", reading.contains("обновлено ${ExchangesScreen.clock(AT)} · не в портфеле"))
        assertFalse("No second refresh meanwhile", UiNodes.find(tab(), "Обновить адреса")!!.enabled)
        answer()
        assertEquals(2, read.size)
    }

    @Test fun drawingThePageAgainWhileItIsReadReadsTheAddressOnce() {
        follow(GENESIS)
        tab()
        page()
        answer()
        assertEquals(listOf(GENESIS), read)
    }

    /** The first page that shows the wallet reads it, and from then on it is read in the background too. */
    @Test fun aWalletReadOnItsPageIsReadInTheBackgroundFromThenOn() {
        val planned = {
            WorkManager.getInstance(activity).getWorkInfosForUniqueWork(WalletWork.WORK).get()
                .count { !it.state.isFinished }
        }
        tab()
        assertEquals(0, planned())
        follow(GENESIS)
        tab()
        assertEquals(1, planned())
    }

    @Test fun withoutPricesTheTabSaysSo() {
        prices = null
        follow(GENESIS, "Cold")
        tab()
        answer()
        val shown = texts(tab())
        assertTrue(shown.contains("Цены не обновились: показаны прежние."))
        assertFalse("No sum of nothing", shown.contains(Formats.money(0.0)))
    }

    @Test fun aRefreshOfAnAccountClosedReadsNothingMore() {
        follow(GENESIS)
        follow(EVM)
        tab()
        session.next()
        answer()
        assertTrue("At most the first address", read.size <= 1)
        assertFalse(repository.state.value.refreshing)
    }

    /** On the home page each wallet has a row: its title, its worth, when it was read; a tap opens its page. */
    @Test fun eachWalletHasAHomeRowWithItsWorthAndWhenItWasRead() {
        val trezor = follow(GENESIS, "Cold", Wallet.TREZOR)
        follow(EVM, "Hot")
        follow(SOLANA, "", Wallet.PHANTOM)
        repository.change { it.renameWallet(trezor.owner, "Сейф") }
        tab()
        answer()
        val rows = screen.homeRows()
        val lines = rows.map { it.line }
        val read = "обновлено ${ExchangesScreen.clock(AT)} · не в портфеле"
        val partly = "обновлено ${ExchangesScreen.clock(AT)} · прочитаны не все сети · не в портфеле"
        assertEquals(listOf("Сейф", "Другой кошелёк", "Phantom"), lines.map { it.title })
        val worth = listOf(Formats.money(0.5 * BTC_USD), Formats.money(1.75 * ETH_USD), Formats.money(0.0))
        assertEquals(worth, lines.map { it.amount })
        assertEquals("Base was not read", listOf(read, partly, read), lines.map { it.date })
        assertEquals("Сейф: ${worth[0]}. $read", lines[0].description)
        assertEquals(kit.ink, lines[0].tone)
        rows[1].open.run()
        rows[0].open.run()
        assertEquals(listOf("wallet/2", "wallet/1"), host.opened)
        val signs = rows.map { it.brand!! }
        assertEquals("Each row begins with the sign of its wallet", R.drawable.brand_wallet_trezor, signs[0].logo)
        val named = signs.take(2).map { it.name }
        assertEquals("The kind's name, not the owner's", listOf("Trezor", "Другой кошелёк"), named)
        assertNull("«Другой кошелёк» has no logo: its letter stands for it", signs[1].logo)
        assertEquals("Д", signs[1].letter)
    }

    /**
     * A wallet not read yet has a row without a sum, and the home page does not have it read; nor has a wallet whose
     * every network failed: its sum would say nothing.
     */
    @Test fun aWalletNotReadOrReadNowhereHasAHomeRowWithoutASum() {
        follow(GENESIS, "", Wallet.LEDGER)
        assertEquals("Ledger: —. ещё не загружено · не в портфеле", screen.homeRows().single().line.description)
        answer()
        assertEquals("Not read for the home page", emptyList<String>(), read)
        solanaFails = true
        follow(SOLANA, "", Wallet.PHANTOM)
        tab()
        answer()
        val phantom = screen.homeRows().last().line
        assertEquals("—", phantom.amount)
        assertEquals("обновлено ${ExchangesScreen.clock(AT)} · прочитаны не все сети · не в портфеле", phantom.date)
    }

    @Test fun homeRowsHideTheirSumsWithTheAmounts() {
        follow(GENESIS, "", Wallet.LEDGER)
        tab()
        answer()
        hidden = true
        val line = screen.homeRows().single().line
        assertEquals(ExchangesScreen.PRIVATE_VALUE, line.amount)
        assertEquals("Ledger: ••••. обновлено ${ExchangesScreen.clock(AT)} · не в портфеле", line.description)
    }

    /** The list of tokens the app is shipped with is where the app looks for it. */
    @Test fun theAppHasItsOwnListOfTokens() {
        val catalogue = AppContainer.of(activity).tokenCatalogue
        assertEquals(26, catalogue.of(Network.LINEA).size)
        assertEquals("usd-coin", catalogue.find(Network.LINEA, LINEA_USDC)?.coin?.priceId)
    }

    private companion object {
        const val FIVE_MINUTES = 5 * 60_000L
        const val LINEA_USDC = "0x176211869cA2b568f2A7D4EE941E073a821EE1ff"
    }
}
