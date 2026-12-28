package com.coinfolio.portfolio

import android.content.Context
import com.coinfolio.portfolio.data.CoinGeckoClient
import com.coinfolio.portfolio.data.EarnKind
import com.coinfolio.portfolio.data.EarnPosition
import com.coinfolio.portfolio.data.EarnRate
import com.coinfolio.portfolio.data.EarnReading
import com.coinfolio.portfolio.data.EarnReward
import com.coinfolio.portfolio.data.EarnTerms
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.data.Exchanges.Balance
import com.coinfolio.portfolio.data.Exchanges.Snapshot
import com.coinfolio.portfolio.data.PriceChain
import com.coinfolio.portfolio.data.wallets.AddressReading
import com.coinfolio.portfolio.data.wallets.Holding
import com.coinfolio.portfolio.data.wallets.Network
import com.coinfolio.portfolio.data.wallets.NetworkReading
import com.coinfolio.portfolio.data.wallets.StakeReading
import com.coinfolio.portfolio.data.wallets.StakedPart
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletChoice
import com.coinfolio.portfolio.data.wallets.WalletPlace
import com.coinfolio.portfolio.data.wallets.count
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

/** Exchanges with coins in earn products, for the tests of «Стейкинг». */
internal object StakingFixture {
    /** A snapshot taken in the future is fresh whenever the test runs. */
    private const val FRESH = 4_102_444_800_000L // 2100-01-01 00:00 UTC

    fun day(date: String): Long = LocalDate.parse(date).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    /** Binance: savings at any time, a term that renews and staked ether that is in the balance already. */
    fun binance(at: Long = FRESH) = Snapshot(
        Exchanges.BINANCE, at,
        listOf(
            Balance("BNB", 4.0, 612.5), Balance("USDT", 1250.4, 1.0), Balance("WBETH", 0.5, 3600.0),
            Balance("ETH", 0.25, 3400.0),
        ),
        listOf(
            EarnReading(
                "flexible", at,
                listOf(
                    EarnPosition(
                        "USDT", 1250.4, EarnKind.FLEXIBLE, EarnTerms(rate = EarnRate(0.0312)),
                        listOf(EarnReward("USDT", 14.25)),
                    ),
                ),
            ),
            EarnReading(
                "locked", at,
                listOf(
                    EarnPosition(
                        "BNB", 4.0, EarnKind.LOCKED,
                        EarnTerms(rate = EarnRate(0.052), until = day("2099-01-05"), renews = true),
                        listOf(EarnReward("BNB", 0.0125)),
                    ),
                ),
            ),
            EarnReading(
                "eth", at,
                listOf(
                    EarnPosition(
                        "WBETH", 0.5, EarnKind.STAKING, EarnTerms(rate = EarnRate(0.025)),
                        listOf(EarnReward("ETH", 0.0123)), inBalance = true,
                    ),
                ),
                adds = false,
            ),
        ),
    )

    /** OKX: an order of On-chain Earn until a day, with a coin without a price; its savings do not answer. */
    fun okx(at: Long = FRESH) = Snapshot(
        Exchanges.OKX, at, listOf(Balance("DOT", 120.0, 6.5), Balance("NEWT", 300.0, null)),
        listOf(
            EarnReading("savings", 0, emptyList(), "50001"),
            EarnReading(
                "onchain", at,
                listOf(
                    EarnPosition(
                        "DOT", 120.0, EarnKind.STAKING,
                        EarnTerms("Polkadot", EarnRate(0.1014, 0.12), until = day("2098-11-20"), renews = false),
                        listOf(EarnReward("DOT", 1.5), EarnReward("NEWT", 2.0)),
                    ),
                    EarnPosition("NEWT", 300.0, EarnKind.STAKING, EarnTerms("Newton", until = day("2026-01-10"))),
                ),
            ),
        ),
    )

    /** Connects the exchange of [snapshot], counted in the portfolio [book] (null is the main one). */
    fun connect(context: Context, snapshot: Snapshot, book: String? = null) {
        context.getSharedPreferences("coinfolio_exchange_keys_v1", Context.MODE_PRIVATE).edit()
            .putString(snapshot.exchange, "sealed").commit()
        Exchanges.setBook(context, snapshot.exchange, book)
        Exchanges.keep(context, snapshot)
    }

    /**
     * Connects a Phantom with SOL at work and on its way back, whose stakes [failure] kept from being read again, and
     * a Trust Wallet with TRX that comes back on a day, both counted in the portfolio [place].
     */
    fun wallets(context: Context, place: WalletPlace? = WalletPlace(null), failure: String? = null) {
        val container = AppContainer.of(context)
        fun parts(vararg parts: StakedPart, over: Boolean) = StakeReading(parts.toList(), over, failure.takeIf { over })
        container.replaceWalletNetwork(
            { address ->
                val network = Network.of(address.kind).single()
                val solana = network == Network.SOLANA
                val stakes = if (solana) {
                    parts(
                        StakedPart(BigDecimal("4.5"), EarnKind.STAKING, VALIDATOR),
                        StakedPart(BigDecimal("1.25"), EarnKind.ENDING, VALIDATOR), over = true,
                    )
                } else {
                    parts(
                        StakedPart(BigDecimal("800"), EarnKind.STAKING),
                        StakedPart(BigDecimal("200"), EarnKind.ENDING, until = day("2098-03-01")), over = false,
                    )
                }
                val held = Holding(network.coin, BigDecimal(if (solana) "0.75" else "1100"))
                AddressReading(FRESH, listOf(NetworkReading.Read(network, listOf(held), stakes = stakes)))
            },
            { ids ->
                val usd = mapOf("solana" to 150.0, "tron" to 0.25).filterKeys { it in ids }
                PriceChain.Answer(CoinGeckoClient.MarketSnapshot(usd, emptyMap()), null)
            },
            Dispatchers.Unconfined,
        )
        val repository = container.walletRepository
        repository.follow(SOLANA, "", WalletChoice.New(Wallet.PHANTOM))
        repository.follow(TRON, "", WalletChoice.New(Wallet.TRUST))
        runBlocking { repository.refresh() }
        repository.change { book -> book.wallets.forEach { book.count(it.id, place) } }
    }

    private const val VALIDATOR = "FgiteGaHbA22Wt4Quzv3muscQtvX7gzVwvUHbFnb3rTJ"
    private const val SOLANA = "S3yeAvXGu59SKQZDxCVv4mSpLLTDpXYBHFb1x2y97ux"
    private const val TRON = "TWPYG19tPB7zpEfkYv7dqKhF2CKhHfDwsN"

    fun forget(context: Context) {
        AppContainer.of(context).walletRepository.forgetAll()
        for (name in listOf("coinfolio_exchange_keys_v1", "coinfolio_exchanges_v1")) {
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }
}
