package com.coinfolio.portfolio

import com.coinfolio.portfolio.data.EarnKind
import com.coinfolio.portfolio.data.wallets.StakeReading
import com.coinfolio.portfolio.data.wallets.StakedPart
import com.coinfolio.portfolio.data.wallets.Wallet
import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What the page of a connected wallet shows: when it is read, what it is worth, its coins, the dearest first, its
 * addresses, the networks that did not answer, the tokens that are not counted, and what hidden amounts hide.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class WalletPageTest : WalletsTestBase() {
    /** What the page says was found at the wallet's one address: how many [coins], and on how many networks. */
    private fun found(coins: Int, networks: String) = "Адресов: 1 · монет: $coins · сетей прочитано: $networks"

    @Test fun aWalletNeverReadIsReadWhenShownAndShowsItsCoinsAndWorth() {
        follow(EVM, "Main", Wallet.LEDGER)
        assertTrue("Read first", shown().contains("Загружаем балансы…"))
        answer()
        assertEquals(listOf(EVM), read)
        assertEquals(listOf(setOf("ethereum", "arbitrum")), asked)
        val shown = shown()
        assertTrue(shown.toString(), shown.containsAll(listOf("Ledger", "Main", "ПОДКЛЮЧЁН · ТОЛЬКО ЧТЕНИЕ")))
        val networks = "ETHEREUM · ARBITRUM · BASE · BNB SMART CHAIN · POLYGON · OPTIMISM · AVALANCHE · LINEA · ZKSYNC"
        assertTrue(shown.toString(), shown.contains(networks))
        assertTrue(shown.contains(EVM))
        assertTrue(shown.contains("Не удалось прочитать: Base"))
        val total = Formats.money(1.75 * ETH_USD)
        assertEquals("ETH on two networks, ARB without a price; its one address does not say it again",
            1, shown.count { it == total })
        assertTrue(shown.contains("обновлено ${ExchangesScreen.clock(AT)} · без цены: ARB\n" + found(3, "3 из 9")))
        assertTrue(shown.contains(Formats.quantity(1.25)))
        assertTrue(shown.contains(Formats.money(1.25 * ETH_USD)))
        assertTrue(shown.contains("Arbitrum"))
        val coins = shown.subList(shown.indexOf("МОНЕТЫ") + 1, shown.indexOf("АДРЕСА"))
        assertEquals("The dearest first, those without a price last", listOf("ETH", "ETH", "ARB"),
            coins.filter { it in listOf("ETH", "ARB") })
        assertTrue(shown.contains("нет цены"))
        assertFalse("An empty balance is not shown", shown.contains("USDC"))
        assertTrue(UiNodes.find(page(), "Обновить адреса")!!.enabled)
    }

    /** What several addresses hold on one network is one coin of the wallet; each address says its own part. */
    @Test fun theAddressesOfAWalletAreCountedTogether() {
        follow(GENESIS, "Savings", Wallet.LEDGER)
        follow(SEGWIT, "Daily", Wallet.LEDGER)
        assertFalse("Not said twice for one address", shown().contains(Formats.money(0.5 * BTC_USD)))
        answer()
        val shown = shown()
        assertEquals("The total and the one coin", 2, shown.count { it == Formats.money(BTC_USD) })
        assertTrue(shown.contains(Formats.quantity(1.0)))
        assertEquals(1, shown.count { it == "BTC" })
        assertEquals("Each address", 2, shown.count { it == Formats.money(0.5 * BTC_USD) })
        assertTrue(shown.indexOf("Savings") in (shown.indexOf("АДРЕСА") + 1) until shown.indexOf("Daily"))
    }

    /** An address followed before the account it is of: its coins are the account's, and are counted once. */
    @Test fun anAddressOfAFollowedAccountIsNotCountedTwice() {
        follow(SEGWIT, "Old", Wallet.TREZOR)
        follow(ACCOUNT, "Счёт", Wallet.TREZOR)
        accountAddresses = listOf(SEGWIT)
        shown()
        answer()
        val shown = shown()
        assertTrue(shown.toString(), shown.contains("Входит в счёт «Счёт»: отдельно не считается."))
        assertTrue("The account's 0.5 BTC alone", shown.contains(Formats.quantity(0.5)))
        assertFalse(shown.contains(Formats.money(BTC_USD)))
        val row = screen.homeRows().single().line
        assertEquals(Formats.money(0.5 * BTC_USD), row.amount)
    }

    /** Staked coins are among the wallet's, and the row says how many; one that could not be read is said to be so. */
    @Test fun whatIsStakedIsAPartOfItsCoin() {
        prices = mapOf("solana" to 100.0)
        solana = "2"
        solanaStakes = StakeReading(listOf(StakedPart(BigDecimal("4.5"), EarnKind.STAKING, "validator")), over = true)
        follow(SOLANA, "", Wallet.PHANTOM)
        shown()
        answer()
        val shown = shown()
        assertTrue(shown.toString(), shown.containsAll(listOf(Formats.quantity(6.5), "Solana · в стейкинге 4,5")))
        assertEquals("The total and the coin", 2, shown.count { it == Formats.money(650.0) })
        hidden = true
        assertTrue(shown().contains("Solana · в стейкинге " + ExchangesScreen.PRIVATE_VALUE))
        hidden = false

        solanaStakes = StakeReading(emptyList(), over = true, failure = "HTTP 429")
        tap(page(), "Обновить адреса")
        answer()
        val kept = shown()
        assertTrue(kept.toString(), kept.contains("Solana · в стейкинге 4,5"))
        assertTrue(kept.toString(), kept.contains("Не удалось прочитать монеты в стейкинге, " +
            "поэтому суммы могут быть неточными: Solana"))
    }

    @Test fun hiddenAmountsHideQuantitiesAndValuesButNotTheNetworks() {
        follow(EVM, "Ledger")
        shown()
        answer()
        hidden = true
        val shown = shown()
        assertFalse(shown.contains(Formats.money(1.75 * ETH_USD)))
        assertFalse(shown.contains(Formats.quantity(1.25)))
        assertFalse(shown.contains("нет цены"))
        assertTrue(shown.count { it == ExchangesScreen.PRIVATE_VALUE } >= 5)
        assertTrue(shown.contains("Ethereum"))
    }

    @Test fun withoutPricesNoTotalIsShownAndTheCoinIsSaidToHaveNone() {
        prices = null
        follow(GENESIS, "Cold")
        shown()
        answer()
        val shown = shown()
        assertTrue(shown.contains("обновлено ${ExchangesScreen.clock(AT)} · без цены: BTC\n" + found(1, "1 из 1")))
        assertFalse("No sum of nothing", shown.contains(Formats.money(0.0)))
        assertTrue(shown.contains(Formats.quantity(0.5)))
    }

    @Test fun dollarsAreShownInTheChosenCurrency() {
        follow(GENESIS)
        shown()
        answer()
        Formats.rates = mapOf("EUR" to EUR_PER_USD)
        try {
            Formats.currency = "EUR"
            val shown = shown()
            assertTrue(shown.toString(), shown.contains("€42\u202F541,03"))
            assertTrue("The coins stay coins", shown.contains(Formats.quantity(0.5)))
        } finally {
            Formats.currency = "USD"
            Formats.rates = emptyMap()
        }
    }

    @Test fun anEmptyAddressIsWorthNothingAndSaysSo() {
        follow(SOLANA)
        shown()
        answer()
        val shown = shown()
        assertTrue(shown.toString(), shown.contains("EPjFWd…Dt1v"))
        assertTrue(shown.contains(Formats.money(0.0)))
        assertTrue(shown.contains("обновлено ${ExchangesScreen.clock(AT)} · монет нет\n" + found(0, "1 из 1")))
        assertEquals("Nothing to price", emptyList<Set<String>>(), asked)
    }

    @Test fun anAddressReadNowhereHasNoWorthAndIsNotSaidEmpty() {
        solanaFails = true
        follow(SOLANA)
        shown()
        answer()
        val shown = shown()
        assertTrue(shown.toString(), shown.contains("Не удалось прочитать: Solana"))
        assertFalse("Not worth nothing: unknown", shown.contains(Formats.money(0.0)))
        assertTrue(shown.contains("обновлено ${ExchangesScreen.clock(AT)}\n" + found(0, "0 из 1")))
    }

    /** A node that stops answering takes nothing away: the coins it gave last are shown, and since when. */
    @Test fun aNetworkThatStopsAnsweringKeepsItsLastBalances() {
        follow(SOLANA)
        solana = "3"
        prices = mapOf("solana" to SOL_USD)
        shown()
        answer()
        assertTrue(shown().contains(Formats.money(3 * SOL_USD)))

        solanaFails = true
        now += 10 * 60_000L
        shown()
        answer()

        val shown = shown()
        val day = SimpleDateFormat("dd.MM\u00A0HH:mm", Locale.ROOT).format(Date(AT))
        assertTrue(shown.toString(), shown.contains("Сейчас не отвечают, показаны прежние балансы: Solana ($day)"))
        assertTrue(shown.contains(Formats.money(3 * SOL_USD)))
        assertTrue("The coins stay on the list", shown.contains(Formats.quantity(3.0)))
        assertFalse(shown.any { it.startsWith("Не удалось прочитать") })
    }

    /** A network known to hold nothing is known still when its node fails: the address is worth nothing, not «—». */
    @Test fun anEmptyNetworkThatStopsAnsweringIsStillWorthNothing() {
        follow(SOLANA)
        shown()
        answer()
        assertTrue(shown().contains(Formats.money(0.0)))

        solanaFails = true
        now += 10 * 60_000L
        shown()
        answer()

        assertTrue(shown().contains(Formats.money(0.0)))
    }

    /** Tokens the app does not know, often sent unasked, are told of but not counted: with them it is not empty. */
    @Test fun unknownTokensAreToldOfAndNotCounted() {
        follow(SOLANA)
        unlisted = 3
        shown()
        answer()
        val updated = "обновлено ${ExchangesScreen.clock(AT)}"
        val none = found(0, "1 из 1")
        val shown = shown()
        assertTrue(shown.toString(), shown.contains("$updated · ещё 3 неизвестных токена не учтены\n$none"))
        assertTrue(shown.contains(Formats.money(0.0)))

        unlisted = 0
        now += 10 * 60_000L
        shown()
        answer()
        assertTrue(shown().contains("обновлено ${ExchangesScreen.clock(now)} · монет нет\n$none"))
    }

    private companion object {
        const val SOL_USD = 210.5
        const val EUR_PER_USD = 0.92
        const val SEGWIT = "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4"
        const val ACCOUNT = "zpub6rszzdAK6RuafeRwyN8z1cgWcXCuKbLmjjfnrW4fWKtcoXQ8787214pNJjnBG5UATyghuNzjn6L" +
            "fp5k5xymrLFJnCy46bMYJPyZsbpFGagT"
    }
}
