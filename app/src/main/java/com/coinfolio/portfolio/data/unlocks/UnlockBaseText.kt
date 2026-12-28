package com.coinfolio.portfolio.data.unlocks

import com.coinfolio.portfolio.domain.Portfolio
import java.net.URI
import java.time.DateTimeException
import java.time.LocalDate
import java.time.YearMonth
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Reads the base of unlocks (site/data/unlocks.json, described in docs/unlocks.md). A text that breaks the rules
 * anywhere is refused whole: a schedule read halfway would tell wrong amounts.
 */
object UnlockBaseText {
    private const val FORMAT = 1
    private const val MOST_COINS = 500
    private const val MOST_GROUPS = 40
    private const val MOST_TIMES = 400
    private const val MOST_AMOUNT = 1e16
    private const val MOST_NAME = 40
    private const val MONTH_LETTERS = 7

    /** The base written in [text]; null when it is no base this version reads. */
    fun read(text: String): UnlockBase? = try {
        val root = JSONObject(text)
        require(root.getInt("format") == FORMAT)
        UnlockBase(LocalDate.parse(root.getString("checked")), objects(root, "coins", MOST_COINS).map(::coin))
    } catch (ignored: JSONException) {
        null
    } catch (ignored: DateTimeException) {
        null
    } catch (ignored: IllegalArgumentException) {
        null
    }

    private fun coin(row: JSONObject): UnlockCoin {
        val id = row.getString("id")
        require(Portfolio.validCoinId(id))
        val notes = strings(row.optJSONArray("notes")).mapNotNull { key -> UnlockNote.entries.find { it.key == key } }
        val groups = objects(row, "groups", MOST_GROUPS).map(::group)
        require(groups.isNotEmpty())
        val sign = CoinSign(called(row, "ticker"), called(row, "name"))
        return UnlockCoin(id, sign, link(row.getString("source")), row.day("checked"), notes, groups)
    }

    private fun group(row: JSONObject): UnlockGroup {
        val parties = strings(row.getJSONArray("to")).map { key ->
            UnlockParty.entries.find { it.key == key } ?: UnlockParty.OTHERS
        }.distinct()
        val once = row.optJSONObject("on")?.let { on ->
            on.keys().asSequence().map { Release(UnlockDay(LocalDate.parse(it)), amount(on, it)) }.toList()
        }.orEmpty()
        val flows = if (row.has("daily")) objects(row, "daily", MOST_GROUPS).map(::flow) else emptyList()
        val group = UnlockGroup(parties, once + row.optJSONObject("every")?.let(::repeated).orEmpty(), flows)
        require(parties.isNotEmpty() && (group.releases.isNotEmpty() || group.flows.isNotEmpty()))
        return group
    }

    /** The same amount every so many months, counted from the first day: the 31st is the last day of a short month. */
    private fun repeated(row: JSONObject): List<Release> {
        val months = row.getInt("months")
        val times = row.getInt("times")
        require(months in 1..MOST_TIMES && times in 1..MOST_TIMES)
        val amount = amount(row, "amount")
        val first = row.getString("from")
        val wholeMonth = first.length == MONTH_LETTERS
        val start = if (wholeMonth) YearMonth.parse(first).atDay(1) else LocalDate.parse(first)
        return (0 until times).map { Release(UnlockDay(start.plusMonths(it.toLong() * months), wholeMonth), amount) }
    }

    private fun flow(row: JSONObject): Flow {
        val flow = Flow(row.day("from"), row.day("until"), amount(row, "amount"))
        require(flow.from < flow.until)
        return flow
    }

    private fun amount(row: JSONObject, key: String): Double {
        val amount = row.getDouble(key)
        require(amount > 0 && amount < MOST_AMOUNT)
        return amount
    }

    private fun called(row: JSONObject, key: String): String {
        val name = row.getString(key)
        require(name.isNotBlank() && name.length <= MOST_NAME && name.none(Char::isISOControl))
        return name
    }

    /** The page is opened in the phone's browser when asked for: only a plain https address of a site. */
    private fun link(address: String): String {
        val uri = URI.create(address)
        require(uri.scheme == "https" && !uri.host.isNullOrEmpty() && uri.rawUserInfo == null && uri.port == -1)
        return address
    }

    private fun objects(row: JSONObject, key: String, most: Int): List<JSONObject> {
        val list = row.getJSONArray(key)
        require(list.length() in 1..most)
        return (0 until list.length()).map(list::getJSONObject)
    }

    private fun strings(list: JSONArray?): List<String> =
        if (list == null) emptyList() else (0 until minOf(list.length(), MOST_GROUPS)).map(list::getString)
}

private fun JSONObject.day(key: String): LocalDate = LocalDate.parse(getString(key))
