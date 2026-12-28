package com.coinfolio.portfolio

import android.content.Context
import com.coinfolio.portfolio.data.CoinGeckoClient
import com.coinfolio.portfolio.data.unlocks.UnlockSources
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers

/** A calendar of a few coins on a day of its own, for the tests of «Разлоки токенов». */
internal class UnlockFixture(private val context: Context) : UnlockSources {
    /** Nobody answers: neither the site nor the sources of prices. */
    var offline = false

    /** The coin that has the first of the schedules, one of the open portfolio's when the whole app is tested. */
    var coin = "arbitrum"

    /** Each question asked: «site», or the coins whose price was wanted. */
    val asked = mutableListOf<Any>()

    fun install() {
        File(context.filesDir, "unlocks.json").delete()
        val noon = TODAY.atTime(HOUR, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        AppContainer.of(context).replaceUnlocks(this, Dispatchers.Unconfined) { noon }
    }

    fun forget() {
        AppContainer.of(context).settings.setUnlockReminders(false)
        UnlockWork.forget(context)
        File(context.filesDir, "unlocks.json").delete()
    }

    override fun own() = BASE.replace("arbitrum", coin)

    override fun site(): String {
        asked += "site"
        if (offline) throw IOException("offline")
        return own()
    }

    override fun market(ids: Set<String>): CoinGeckoClient.MarketSnapshot? {
        asked.add(ids)
        if (offline) return null
        val none = emptyMap<String, Int>()
        return CoinGeckoClient.MarketSnapshot(PRICES, none, emptyMap(), emptyMap(), emptyMap(), SUPPLIES)
    }

    companion object {
        val TODAY: LocalDate = LocalDate.of(2027, 1, 4)
        private const val HOUR = 12

        private val PRICES = mapOf("arbitrum" to 0.4, "ripple" to 2.5, "celestia" to 5.0)
        private val SUPPLIES = mapOf("arbitrum" to 5.8e9, "ripple" to 6.0e10)

        /** Days, months without a day, a release every day that changes, and what nobody tells the price of. */
        private const val BASE = """
            {"format": 1, "checked": "2026-12-28", "coins": [
              {"id": "arbitrum", "ticker": "ARB", "name": "Arbitrum", "source": "https://docs.example.com/arb",
               "checked": "2026-12-28", "groups": [
                 {"to": ["team", "investors"],
                  "every": {"from": "2027-01-16", "months": 1, "times": 20, "amount": 92645833}},
                 {"to": ["foundation"], "daily": [{"from": "2023-04-17", "until": "2027-04-17", "amount": 478782}]}]},
              {"id": "ripple", "ticker": "XRP", "name": "XRP", "source": "https://xrp.example.com/escrow",
               "checked": "2026-12-20", "notes": ["relocked"], "groups": [
                 {"to": ["company"], "on": {"2027-01-05": 1000000000, "2027-02-01": 1000000000}}]},
              {"id": "berachain-bera", "ticker": "BERA", "name": "Berachain", "source": "https://www.example.com/bera",
               "checked": "2026-12-28", "notes": ["upTo", "startElsewhere", "othersToo"], "groups": [
                 {"to": ["investors"], "every": {"from": "2027-02", "months": 1, "times": 2, "amount": 9500000}},
                 {"to": ["team"], "every": {"from": "2027-02", "months": 1, "times": 2, "amount": 4200000.5}}]},
              {"id": "celestia", "ticker": "TIA", "name": "Celestia", "source": "https://docs.example.com/tia",
               "checked": "2026-12-28", "groups": [
                 {"to": ["team", "ecosystem"], "daily": [
                   {"from": "2025-10-31", "until": "2027-10-31", "amount": 183000},
                   {"from": "2027-10-31", "until": "2028-10-31", "amount": 91500}]}]},
              {"id": "pyth-network", "ticker": "PYTH", "name": "Pyth Network", "source": "https://docs.example.com/pyth",
               "checked": "2026-12-28", "groups": [{"to": ["community"], "on": {"2027-05-19": 2125000000}}]}
            ]}
        """
    }
}

/** The app as the calendar sees it: notes what it opens. */
internal class TestUnlocksHost(private val kit: () -> ViewKit) : UnlocksHost {
    var held = setOf("bitcoin")
    var redraws = 0
    var permissions = 0
    val opened = mutableListOf<String>()

    override fun look() = TestNftHost(kit).look()
    override fun held() = held
    override fun open(section: String) {
        opened += section
    }

    override fun browse(address: String) {
        opened += address
    }

    override fun askNotifications() {
        permissions++
    }

    override fun scope() = TestNftHost(kit).scope()
    override fun redraw() {
        redraws++
    }
}
