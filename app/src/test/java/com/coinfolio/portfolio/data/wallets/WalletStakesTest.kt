package com.coinfolio.portfolio.data.wallets

import com.coinfolio.portfolio.data.EarnKind
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What the wallets staked, as the page «Стейкинг» is told of it: by portfolio, each coin once. */
class WalletStakesTest {
    private fun sol(amount: String) = Holding(Network.SOLANA.coin, BigDecimal(amount))

    private val stakes = StakeReading(
        listOf(
            StakedPart(BigDecimal("4"), EarnKind.STAKING, "validator"),
            StakedPart(BigDecimal("1"), EarnKind.ENDING, "validator", until = 9),
        ),
        over = true,
    )
    private val solana = NetworkReading.Read(Network.SOLANA, listOf(sol("2")), stakes = stakes)
    private val ada = StakedPart(BigDecimal("50"), EarnKind.FLEXIBLE, "pool", reward = BigDecimal("0.5"))
    private val cardano = NetworkReading.Read(
        Network.CARDANO, listOf(Holding(Network.CARDANO.coin, BigDecimal("50"))),
        stakes = StakeReading(listOf(ada), over = false),
    )

    /** The wallets of [places], each with one address, which showed what is beside its place. */
    private fun state(vararg places: Pair<WalletPlace?, NetworkReading>, left: Set<String> = emptySet()): WalletsState {
        val wallets = places.mapIndexed { i, (place, _) -> ConnectedWallet("$i", Wallet.OTHER, "", place, left) }
        val addresses = wallets.map { FollowedAddress("a${it.id}", "", "a${it.id}", AddressKind.SOLANA, it.id) }
        val readings = places.withIndex().associate { (i, shown) -> "a$i" to AddressReading(AT, listOf(shown.second)) }
        return WalletsState(wallets, addresses, readings, WalletPrices(AT, mapOf("solana" to 100.0)))
    }

    @Test fun aWalletTellsWhatItStakedInItsPortfolio() {
        val state = state(WalletPlace(null) to solana, WalletPlace("b1") to cardano, null to solana)

        val place = state.stakesIn(null).single()
        assertEquals("wallet/0", place.holder)
        assertEquals(500.0, place.value, 0.0)
        val (working, ending) = place.stakes
        val told = working.run { listOf(source, coin, position.amount, price) }
        assertEquals(listOf("Solana", "solana", 4.0, 100.0), told)
        assertEquals(EarnKind.STAKING to "validator", working.position.run { kind to terms.product })
        assertEquals(EarnKind.ENDING to 9L, ending.position.run { kind to terms.until })
        assertEquals("Among the wallet's coins already", listOf(true, true), place.stakes.map { it.position.inBalance })
        assertEquals(AT, place.readings.single().at)

        val pool = state.stakesIn("b1").single().stakes.single()
        assertNull("No price is known", pool.value)
        assertEquals(listOf("ADA" to 0.5), pool.position.rewards.map { it.asset to it.amount })
        assertEquals(1 to 2, state.stakesBeside(null) to state.stakesBeside("b1"))
        assertEquals(2, state.stakesUncounted())
    }

    /** The staked coins are in the wallet's holdings once, whether its network tells them apart or not. */
    @Test fun whatIsStakedIsHeldOnce() {
        val state = state(WalletPlace(null) to solana, WalletPlace(null) to cardano)
        assertEquals(listOf("solana" to 7.0, "cardano" to 50.0), state.heldIn(null).map { it.coin to it.quantity })
        val solana = state.holdings("0")
        assertEquals(BigDecimal("5"), solana.staked(Network.SOLANA))
        assertEquals(BigDecimal.ZERO, solana.staked(Network.CARDANO))
    }

    @Test fun aCoinLeftOutOfThePortfolioIsNoStakeOfIt() {
        val state = state(WalletPlace(null) to solana, left = setOf("SOLANA:"))
        assertEquals(emptyList<Any>(), state.stakesIn(null))
        assertEquals(emptyList<Any>(), state.heldIn(null))
    }

    /** What could not be read now is told as it was, with when that was, and why. */
    @Test fun aNetworkThatDoesNotAnswerKeepsItsStakes() {
        val down = NetworkReading.Failed(Network.SOLANA, "HTTP 503", LastRead(5, listOf(sol("2")), stakes = stakes))
        val reading = state(WalletPlace(null) to down).stakesIn(null).single().readings.single()
        assertEquals(listOf("HTTP 503", 5L, 2), reading.run { listOf(failure, at, positions.size) })

        val silent = solana.copy(stakes = stakes.copy(failure = "HTTP 429", at = 3))
        val kept = state(WalletPlace(null) to silent).stakesIn(null).single().readings.single()
        assertEquals(listOf("HTTP 429", 3L, 2), kept.run { listOf(failure, at, positions.size) })
    }

    @Test fun aNetworkWithoutStakesTellsOfNone() {
        val none = NetworkReading.Read(Network.SOLANA, listOf(sol("2")))
        assertEquals(emptyList<Any>(), state(WalletPlace(null) to none).stakesIn(null))
    }

    private companion object {
        const val AT = 1_765_641_600_000L
    }
}
