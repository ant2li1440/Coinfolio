package com.coinfolio.portfolio

import com.coinfolio.portfolio.data.wallets.AddressReading
import com.coinfolio.portfolio.data.wallets.Coin
import com.coinfolio.portfolio.data.wallets.FollowedAddress
import com.coinfolio.portfolio.data.wallets.Network
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletPlace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A wallet of thirty coins on three networks: every one is found, summed up, and may be left out. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class WalletOfManyCoinsTest : WalletsTestBase() {
    /** Coin number n is worth a dollar, and there are n of them. */
    private val coins = (1..COINS).map { Coin("T$it", "token-$it", 18) }
    private val networks = listOf(Network.ETHEREUM, Network.BASE, Network.POLYGON)

    private fun networkOf(number: Int) = networks[number % networks.size]

    override fun shows(address: FollowedAddress) = AddressReading(
        now,
        networks.map { network ->
            val held = (1..COINS).filter { networkOf(it) == network }.map { coins[it - 1] to "$it" }
            read(network, *held.toTypedArray())
        },
    )

    private fun row(number: Int): String {
        val held = number.toDouble()
        return "T$number, ${networkOf(number).title}: ${Formats.quantity(held)}, ${Formats.money(held)}"
    }

    @Test fun everyCoinIsFoundAndMayBeLeftOut() {
        prices = coins.associate { it.priceId to 1.0 }
        follow(EVM, "", Wallet.METAMASK)
        page()
        answer()

        val root = page()
        val shown = texts(root)
        val spoken = UiNodes.all(root, whole = true).map { it.description }
        assertEquals("Each has a row", emptyList<String>(), (1..COINS).map(::row).filter { it !in spoken })
        assertTrue(shown.toString(), Formats.money(TOTAL) in shown)
        val found = "Адресов: 1 · монет: $COINS · сетей прочитано: 3 из 9"
        assertTrue(shown.toString(), shown.any { it.endsWith("\n$found") })
        assertEquals("Each price is asked for once", coins.map { it.priceId }.sorted(), asked.flatten().sorted())

        tap(page(), row(COINS))
        tap(page(), "Добавить в портфель «Основной»")
        assertEquals(WalletPlace(null), repository.state.value.wallets.first().place)
        val counted = "Считается в портфеле «Основной». Из этой суммы в портфеле — ${Formats.money(TOTAL - COINS)}."
        assertTrue(shown().toString(), counted in shown())
    }

    private companion object {
        const val COINS = 30
        const val TOTAL = 465.0
    }
}
