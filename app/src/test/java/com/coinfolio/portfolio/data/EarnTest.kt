package com.coinfolio.portfolio.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.coinfolio.portfolio.AppLanguage
import com.coinfolio.portfolio.EarnNotes
import com.coinfolio.portfolio.data.Exchanges.ExchangeException
import com.coinfolio.portfolio.data.Exchanges.Snapshot
import java.time.LocalDateTime
import java.time.ZoneId
import org.json.JSONException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Coins in the exchanges' earn products: counted once, kept while a product does not answer, and stored. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class EarnTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val prefs = context.getSharedPreferences("coinfolio_exchanges_v1", Context.MODE_PRIVATE)

    @Before fun russian() = AppLanguage.use(false)

    @After fun forget() = prefs.edit().clear().apply()

    private fun position(asset: String, amount: Double, inBalance: Boolean = false) =
        EarnPosition(asset, amount, EarnKind.FLEXIBLE, inBalance = inBalance)

    /** An exchange with two bitcoins in the ordinary balance and [asked] in an earn product. */
    private fun client(asked: () -> List<EarnPosition>) = object : Exchanges.Client {
        override fun verify() = Unit
        override fun balances() = mapOf("BTC" to 2.0)
        override fun prices(assets: Set<String>) = assets.associateWith { 10.0 }
        override fun earn() = listOf(EarnSource("savings", ask = asked))
    }

    private fun Snapshot.held() = balances.associate { it.asset to it.quantity }

    @Test fun aCoinIsCountedOnce() {
        val held = Exchanges.load(
            Exchanges.OKX,
            client { listOf(position("BTC", 1.0), position("ETH", 3.0), position("BTC", 0.5, inBalance = true)) },
        )

        assertEquals(mapOf("BTC" to 3.0, "ETH" to 3.0), held.held())
        assertEquals(60.0, held.total, 0.0)
        assertEquals(3, held.earn.single().positions.size)
    }

    /**
     * Ether staked for mETH is counted by the mETH, also when that lies in savings or was withdrawn; ether staked for
     * nothing by itself, and so is what the mETH was not given for yet.
     */
    @Test fun aStakedCoinIsCountedByTheOneGivenForIt() {
        val cases = listOf(
            Triple("BTC", EarnKind.STAKING, null), Triple("METH", EarnKind.STAKING, null),
            Triple(null, EarnKind.STAKING, 4.0), Triple("METH", EarnKind.STARTING, 4.0),
            Triple("BTC", EarnKind.STARTING, null),
        )
        for ((receipt, kind, ether) in cases) {
            val staked = EarnPosition("ETH", 4.0, kind, EarnTerms(receipt = receipt))
            val held = Exchanges.load(Exchanges.BYBIT, client { listOf(staked) })
            assertEquals(ether, held.held()["ETH"])
            assertEquals(ether == null, held.earn.single().positions.single().inBalance)
        }
    }

    @Test fun whatDoesNotAnswerIsAsBeforeWithItsDay() {
        val first = Exchanges.load(Exchanges.OKX, client { listOf(position("BTC", 1.0)) })
        val broken = listOf(
            "50001" to { throw ExchangeException("busy", "50001") }, "" to { throw JSONException("not JSON") },
        )
        for ((code, ask) in broken) {
            val second = Exchanges.load(Exchanges.OKX, client(ask), first)
            assertEquals(mapOf("BTC" to 3.0), second.held())
            assertEquals(first.earn.single().at, second.earn.single().at)
            assertEquals(code, second.earn.single().failure)
            // It goes on being kept, and is replaced by the next answer, though that says there is nothing left.
            assertEquals(mapOf("BTC" to 3.0), Exchanges.load(Exchanges.OKX, client(ask), second).held())
            assertEquals(mapOf("BTC" to 2.0), Exchanges.load(Exchanges.OKX, client { emptyList() }, second).held())
        }
    }

    @Test fun theStoredSnapshotTellsTheSame() {
        val terms = EarnTerms("Lido", EarnRate(0.031, 0.04), since = 5, until = 6, renews = false, receipt = "stETH")
        val rewards = listOf(EarnReward("LDO", 0.25))
        val readings = listOf(
            EarnReading("a", 7, listOf(EarnPosition("ETH", 1.5, EarnKind.LOCKED, terms, rewards, inBalance = true))),
            EarnReading("b", 0, emptyList(), "", adds = false),
            EarnReading("c", 8, listOf(position("BTC", 1.0)), "10005"),
        )
        Exchanges.keep(context, Snapshot(Exchanges.OKX, 9, listOf(Exchanges.Balance("BTC", 1.0, 2.0)), readings))

        val earn = Exchanges.last(context, Exchanges.OKX)!!.earn

        assertEquals(listOf("a", "b", "c"), earn.map { it.source })
        assertEquals(listOf(7L, 0L, 8L), earn.map { it.at })
        assertEquals(listOf(null, "", "10005"), earn.map { it.failure })
        assertEquals(listOf(true, false, true), earn.map { it.adds })
        val locked = earn[0].positions.single()
        assertEquals(listOf("ETH", 1.5, EarnKind.LOCKED, true), locked.run { listOf(asset, amount, kind, inBalance) })
        assertEquals(
            listOf("Lido", 0.031, 0.04, 5L, 6L, false, "stETH"),
            locked.terms.run { listOf(product, rate?.yearly, rate?.upTo, since, until, renews, receipt) },
        )
        assertEquals(listOf("LDO" to 0.25), locked.rewards.map { it.asset to it.amount })
        val savings = earn[2].positions.single()
        assertEquals(List(6) { null }, savings.terms.run { listOf(product, rate, since, until, renews, receipt) })
    }

    /** Written by the app before it told earn products apart. */
    @Test fun aSnapshotOfAnEarlierVersionIsRead() {
        val stored = """{"at":5,"balances":[{"asset":"BTC","quantity":1.5,"price":60000}]}"""
        prefs.edit().putString("snapshot/binance", stored).apply()

        val last = Exchanges.last(context, Exchanges.BINANCE)!!

        assertEquals(90_000.0, last.total, 0.0)
        assertEquals(0, last.earn.size)
    }

    @Test fun thePageSaysWhatIsNotOfNow() {
        val noon = LocalDateTime.of(2026, 12, 26, 9, 5).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val some = listOf(position("BTC", 1.0))
        fun said(exchange: String, vararg readings: EarnReading) =
            EarnNotes.said(context, exchange, readings.toList())?.replace('\u00A0', ' ')

        assertNull(said(Exchanges.OKX, EarnReading("a", noon, some), EarnReading("b", noon, emptyList())))
        // Its coins are in the ordinary balances: nothing is missing.
        assertNull(said(Exchanges.OKX, EarnReading("eth", noon, some, "50001", adds = false)))
        assertEquals(
            "Сейчас не отвечает: Simple Earn. Монеты оттуда показаны на 26.12 09:05.",
            said(Exchanges.OKX, EarnReading("savings", noon, some, "50001"), EarnReading("b", noon + 1, emptyList())),
        )
        assertEquals(
            "Не удалось прочитать: Simple Earn, On-chain Earn (код 50001). Монет оттуда нет в сумме.",
            said(
                Exchanges.OKX, EarnReading("savings", 0, emptyList(), "50001"),
                EarnReading("onchain", 0, emptyList(), "50001"),
            ),
        )
        assertEquals(
            "Не удалось прочитать: On-chain Yields. Монет оттуда нет в сумме.",
            said(Exchanges.BINANCE, EarnReading("onchain", 0, emptyList(), "")),
        )
        assertEquals(
            "Ключ Bybit не показывает Earn. Если у вас там есть монеты, создайте ключ «Только чтение» с отмеченным " +
                "разрешением «Earn».",
            said(Exchanges.BYBIT, EarnReading("a", 0, emptyList(), "10005"), EarnReading("b", 0, emptyList(), "10005")),
        )
    }
}
