package com.coinfolio.portfolio.data

import java.net.URI
import java.time.Instant
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What the app reads of each exchange's earn products. The answers are the examples of the exchanges' documentation; a
 * product the test does not answer for answers with an error, as one the account may not see.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class EarnProductsTest {
    private val real = Exchanges.http
    private val answers = HashMap<String, String>()
    private val sent = mutableListOf<String>()

    @Before fun fake() {
        Exchanges.http = Exchanges.Http { url, _, headers, body ->
            val uri = URI(url)
            sent += uri.path + (uri.rawQuery?.let { "?$it" } ?: "") + (if (headers.isEmpty()) " public" else "")
            val key = answers.keys.filter { (url + body).contains(it) }.maxByOrNull { it.length }
            Exchanges.Reply(if (key == null) 400 else 200, answers[key] ?: "{}")
        }
        answers["/api/v3/time"] = """{"serverTime":1700000000000}"""
        answers["/v5/market/time"] = """{"retCode":0,"time":1700000000000}"""
    }

    @After fun restore() {
        Exchanges.http = real
    }

    private fun read(exchange: String, source: String, balances: Map<String, Double> = emptyMap()): EarnReading {
        val client = Exchanges.client(exchange, Exchanges.Credentials("key", "c2VjcmV0", "pass"))
        return client.earn().single { it.source == source }.read(NOW, null, balances)
    }

    /** A position in one line: coin, amount, kind, whether it is in the balance, rates, days and rewards. */
    private fun EarnReading.told(): List<String> {
        assertEquals(null, failure)
        return positions.map { p ->
            val rate = p.terms.rate?.let { listOfNotNull(it.yearly, it.upTo).joinToString("-") }
            listOfNotNull(
                "${p.amount} ${p.asset}", p.kind.name, if (p.inBalance) "in balance" else null, p.terms.product, rate,
                p.terms.since?.let { "since $it" }, p.terms.until?.let { "until $it" },
                p.terms.renews?.let { if (it) "renews" else "ends" },
                p.rewards.takeIf { it.isNotEmpty() }?.joinToString(" ", "+ ") { "${it.amount} ${it.asset}" },
            ).joinToString(", ")
        }
    }

    @Test fun binanceOnChainYields() {
        answers["/sapi/v1/onchain-yields/locked/position"] =
            """{"rows":[{"positionId":"123123","asset":"BTC","amount":"122.09202928",""" +
            """"purchaseTime":"1646182276000","duration":"60",""" +
            """"rewardAsset":"SOLV","APY":"0.039","rewardAmt":"5.17181528",""" +
            """"deliverDate":"1651536000000","autoSubscribe":true,"status":"HOLDING"}],"total":1}"""
        val reading = read(Exchanges.BINANCE, "onchain")
        assertTrue(reading.adds)
        assertEquals(
            listOf(
                "122.09202928 BTC, STAKING, 0.039, since 1646182276000, until 1651536000000, renews, + 5.17181528 SOLV",
            ),
            reading.told(),
        )
    }

    @Test fun binanceStakedCoinsAreOnlyToldOf() {
        answers["/sapi/v2/eth-staking/account"] =
            """{"holdingInETH":"1.22330928","holdings":{"wbethAmount":"1.10928781","bethAmount":"1.90002112"},""" +
            """"thirtyDaysProfitInETH":"0.22330928","profit":{"amountFromWBETH":"0.12330928","amountFromBETH":"0.1"}}"""
        answers["/sapi/v1/eth-staking/eth/history/rateHistory"] =
            """{"rows":[{"annualPercentageRate":"0.02","time":1577233578000},""" +
            """{"annualPercentageRate":"0.025","time":1577233579000}],"total":"2"}"""
        // The rate of solana's staking is not told: the amount is, all the same.
        answers["/sapi/v1/sol-staking/account"] = """{"bnsolAmount":"1.10928781","holdingInSOL":"1.22330928"}"""
        answers["/sapi/v1/soft-staking/list"] =
            """{"status":true,"rows":[{"asset":"BNB","apr":"0.0015","stakedAmount":"2.14","totalProfit":"0.0017"},""" +
            """{"asset":"SOL","apr":"0.01","stakedAmount":"0","totalProfit":"0"}],"total":2}"""

        assertEquals(
            listOf(
                "1.10928781 WBETH, STAKING, in balance, 0.025, + 0.12330928 ETH",
                "1.90002112 BETH, STAKING, in balance, 0.025, + 0.1 ETH",
            ),
            read(Exchanges.BINANCE, "eth").told(),
        )
        assertEquals(listOf("1.10928781 BNSOL, STAKING, in balance"), read(Exchanges.BINANCE, "sol").told())
        assertEquals(
            listOf("2.14 BNB, FLEXIBLE, in balance, 0.0015, + 0.0017 BNB"),
            read(Exchanges.BINANCE, "soft").told(),
        )
        assertEquals(List(3) { false }, listOf("eth", "sol", "soft").map { read(Exchanges.BINANCE, it).adds })
    }

    @Test fun okxSavingsHaveTheRateLendersGetAndNotTheUsersOwnLeast() {
        answers["/api/v5/finance/savings/balance"] =
            """{"code":"0","msg":"","data":[{"earnings":"0.0010737388791526","redemptAmt":"","rate":"0.01",""" +
            """"ccy":"USDT","amt":"11.0010737453457821","loanAmt":"11.0010630707982819","pendingAmt":"0.00001"}]}"""
        answers["/api/v5/finance/savings/lending-rate-history"] =
            """{"code":"0","data":[{"amt":"","ccy":"SHIB","lendingRate":"0.0004","rate":"0.01",""" +
            """"ts":"1798477200000"},""" +
            """{"amt":"","ccy":"USDT","lendingRate":"0.0204","rate":"0.032","ts":"1798477200000"}]}"""

        assertEquals(
            listOf("${"11.0010737453457821".toDouble()} USDT, FLEXIBLE, 0.0204, + 0.0010737388791526 USDT"),
            read(Exchanges.OKX, "savings").told(),
        )
        assertTrue(sent.toString(), "/api/v5/finance/savings/lending-rate-history?limit=1 public" in sent)
    }

    @Test fun okxOnChainEarn() {
        answers["/api/v5/finance/staking-defi/orders-active"] =
            """{"code":"0","data":[{"ordId":"1","ccy":"DOT","state":"1","protocol":"Polkadot","term":"0",""" +
            """"apy":"0.1014","investData":[{"ccy":"DOT","amt":"2"}],"earningData":[{"ccy":"DOT","earningType":"0",""" +
            """"earnings":"0.10615025"}],"purchasedTime":"1729839328000","estSettlementTime":""},""" +
            """{"ordId":"2","ccy":"USDT","state":"1","protocol":"On-Chain Defi","term":"30","apy":"0.0323",""" +
            """"investData":[{"ccy":"USDT","amt":"1"},{"ccy":"USDC","amt":"3"}],"earningData":[{"ccy":"USDT",""" +
            """"earnings":"0.02"},{"ccy":"COMP","earnings":"0.0001"}],"purchasedTime":"1725345790000",""" +
            """"estSettlementTime":""}]}"""

        val month = 1_725_345_790_000 + 30 * 86_400_000L
        assertEquals(
            listOf(
                "2.0 DOT, STAKING, Polkadot, 0.1014, since 1729839328000, + 0.10615025 DOT",
                "1.0 USDT, STAKING, On-Chain Defi, 0.0323, since 1725345790000, until $month, + 0.02 USDT 1.0E-4 COMP",
                "3.0 USDC, STAKING, On-Chain Defi, 0.0323, since 1725345790000, until $month",
            ),
            read(Exchanges.OKX, "onchain").told(),
        )
    }

    @Test fun okxStakedCoinsAreOnlyToldOf() {
        answers["/api/v5/finance/staking-defi/eth/balance"] =
            """{"code":"0","data":[{"amt":"0.63926191","ccy":"BETH","latestInterestAccrual":"0.00006549",""" +
            """"totalInterestAccrual":"0.01490596","ts":"1699257600000"}],"msg":""}"""
        answers["/api/v5/finance/staking-defi/eth/apy-history"] =
            """{"code":"0","data":[{"rate":"0.02331162","ts":"1798423500000"},""" +
            """{"rate":"0.0231","ts":"1798335900000"}]}"""
        answers["/api/v5/finance/staking-defi/sol/balance"] = """{"code":"0","data":[{"amt":"0","ccy":"OKSOL"}]}"""

        assertEquals(
            listOf("0.63926191 BETH, STAKING, in balance, 0.02331162, + 0.01490596 BETH"),
            read(Exchanges.OKX, "eth").told(),
        )
        assertEquals(emptyList<String>(), read(Exchanges.OKX, "sol").told())
    }

    @Test fun bybitSavingsAndStaking() {
        answers["/v5/earn/position?category=FlexibleSaving"] =
            """{"retCode":0,"result":{"list":[{"coin":"USDT","productId":"430","amount":"0.1","totalPnl":"",""" +
            """"claimableYield":"0.0002","settlementTime":"1744675200000","autoReinvest":""}]}}"""
        answers["/v5/earn/product?category=FlexibleSaving&coin=USDT"] =
            """{"retCode":0,"result":{"list":[{"estimateApr":"9%","coin":"USDT","productId":"1","swapCoin":""},""" +
            """{"estimateApr":"3.45%","coin":"USDT","productId":"430","swapCoin":""}]}}"""
        answers["/v5/earn/position?category=OnChain"] =
            """{"retCode":0,"result":{"list":[{"coin":"ETH","productId":"7","amount":"4","totalPnl":"0.01",""" +
            """"settlementTime":"1744675200000","autoReinvest":"Enable"}]}}"""
        answers["/v5/earn/product?category=OnChain&coin=ETH"] =
            """{"retCode":0,"result":{"list":[{"estimateApr":"2.5%","productId":"7","swapCoin":"METH"}]}}"""

        assertEquals(
            listOf("0.1 USDT, FLEXIBLE, 0.0345, + 2.0E-4 USDT"),
            read(Exchanges.BYBIT, "FlexibleSaving").told(),
        )
        val ether = "0.025, until 1744675200000, renews, + 0.01 ETH"
        val staked = listOf("4.0 ETH, STAKING, in balance, $ether")
        assertEquals(staked, read(Exchanges.BYBIT, "OnChain", mapOf("METH" to 3.8)).told())
        assertEquals("the mETH may be in savings or elsewhere", staked, read(Exchanges.BYBIT, "OnChain").told())
        assertTrue(sent.toString(), "/v5/earn/product?category=OnChain&coin=ETH public" in sent)
    }

    /** Whether mETH was given for the ether is told by the product alone: without it the ether may be counted twice. */
    @Test fun bybitStakingIsNotGuessedAt() {
        val position = """{"coin":"ETH","productId":"7","amount":"4","status":"Active"}"""
        answers["/v5/earn/position?category=OnChain"] = """{"retCode":0,"result":{"list":[$position]}}"""
        val refusal = """{"retCode":10006,"retMsg":"Too many visits."}"""
        answers["/v5/earn/product?category=OnChain&coin=ETH"] = refusal
        val busy = read(Exchanges.BYBIT, "OnChain")
        assertNotNull(busy.failure)
        assertEquals(emptyList<EarnPosition>(), busy.positions)

        // Savings give no other coin: they are told, without their rate.
        answers["/v5/earn/position?category=FlexibleSaving"] = """{"retCode":0,"result":{"list":[$position]}}"""
        answers["/v5/earn/product?category=FlexibleSaving&coin=ETH"] = refusal
        assertEquals(listOf("4.0 ETH, FLEXIBLE"), read(Exchanges.BYBIT, "FlexibleSaving").told())
    }

    @Test fun bybitStakingCountsUntilItsCoinIsGiven() {
        answers["/v5/earn/position?category=OnChain"] =
            """{"retCode":0,"result":{"list":[{"coin":"ETH","productId":"7","amount":"4","status":"Processing"}]}}"""
        answers["/v5/earn/product?category=OnChain&coin=ETH"] =
            """{"retCode":0,"result":{"list":[{"productId":"7","swapCoin":"METH"}]}}"""
        assertEquals(listOf("4.0 ETH, STARTING"), read(Exchanges.BYBIT, "OnChain").told())
        assertEquals(
            listOf("4.0 ETH, STARTING, in balance"),
            read(Exchanges.BYBIT, "OnChain", mapOf("METH" to 3.8)).told(),
        )
    }

    @Test fun bybitFixedTerms() {
        answers["/v5/earn/fixed-term/position"] =
            """{"retCode":0,"result":{"list":[{"positionId":"4064","category":"FixedTermSaving","coin":"USDT",""" +
            """"amount":"201","effectiveAmount":"201","duration":"3d","status":"Active","settlementTime":""" +
            """"1776385800000","createdAt":"1776068177000","autoReinvest":"Disable","interestCoinApyList":[""" +
            """{"coin":"MNT","apy":"1%"},{"coin":"USDT","apy":"5.55%","expectReturnEarning":"9.1689"}]}]}}"""
        assertEquals(
            listOf("201.0 USDT, LOCKED, 0.0555, since 1776068177000, until 1776385800000, ends"),
            read(Exchanges.BYBIT, "FixedTerm").told(),
        )
    }

    @Test fun krakenEarnIsOnlyToldOf() {
        answers["/0/public/Assets"] = """{"error":[],"result":{"XETH":{"altname":"ETH"},"DOT":{"altname":"DOT"}}}"""
        answers["/0/private/Earn/Allocations"] =
            """{"error":[],"result":{"next_cursor":"2","items":[{"strategy_id":"A","native_asset":"XETH",""" +
            """"amount_allocated":{"bonding":{"native":"0.021","allocations":[{"created_at":"2023-07-06T10:52:05Z",""" +
            """"expires":"2023-08-19T02:34:05.807Z","native":"0.001"},{"expires":"2023-09-06T07:55:52.648Z",""" +
            """"native":"0.02"}]},"total":{"native":"0.021"}},"total_rewarded":{"native":"0.0003"}}]}}"""
        answers["hide_zero_allocations=true&cursor=2"] =
            """{"error":[],"result":{"next_cursor":null,"items":[{"strategy_id":"B","native_asset":"DOT",""" +
            """"amount_allocated":{"total":{"native":"5"}},"total_rewarded":{"native":"0"}}]}}"""
        answers["/0/private/Earn/Strategies"] =
            """{"error":[],"result":{"items":[{"id":"A","asset":"ETH","lock_type":{"type":"bonded"},""" +
            """"apr_estimate":{"low":"2.5000","high":"4.0000"},"auto_compound":{"type":"enabled"}},""" +
            """{"id":"B","asset":"DOT","lock_type":{"type":"instant"},"apr_estimate":{"low":"8.0000",""" +
            """"high":"8.0000"},"auto_compound":{"type":"disabled"}}]}}"""

        val reading = read(Exchanges.KRAKEN, "earn")

        val first = Instant.parse("2023-08-19T02:34:05.807Z").toEpochMilli()
        assertEquals(
            listOf(
                "0.021 ETH, STAKING, in balance, 0.025-0.04, until $first, renews, + 3.0E-4 ETH",
                "5.0 DOT, FLEXIBLE, in balance, 0.08, ends",
            ),
            reading.told(),
        )
        assertEquals(false, reading.adds)
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
    }
}
