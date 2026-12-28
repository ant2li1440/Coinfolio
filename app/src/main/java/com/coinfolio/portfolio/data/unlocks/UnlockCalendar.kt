package com.coinfolio.portfolio.data.unlocks

import java.time.LocalDate

/** What [parties] get of one release. */
class UnlockPart(val parties: List<UnlockParty>, val amount: Double)

/** The tokens of [coin] released on [on], by who gets them ([parts], the largest first). */
class Unlock(val coin: UnlockCoin, val on: UnlockDay, val parts: List<UnlockPart>) {
    val amount: Double = parts.sumOf { it.amount }

    /** Most of it is usually locked again. */
    val relocked: Boolean get() = UnlockNote.RELOCKED in coin.notes
}

/** From [from] on, [perDay] tokens are released a day; zero once the release is over. */
class DripStep(val from: LocalDate, val perDay: Double)

/** The tokens of [coin] released a little every day: how many now, how that changes later, and who gets them. */
class Drip(val coin: UnlockCoin, val steps: List<DripStep>, val parties: List<UnlockParty>) {
    val perDay: Double get() = steps.first().perDay

    /** The day after the last one with a release. */
    val until: LocalDate get() = steps.last().from
}

/** What is still to be released by the schedules of the base. */
object UnlockCalendar {
    /** The releases of [coins] from [today] on, the nearest first; a month named whole comes after its days. */
    fun coming(coins: List<UnlockCoin>, today: LocalDate): List<Unlock> =
        coins.flatMap { coming(it, today) }.sortedWith(
            compareBy<Unlock> { it.last }.thenBy { it.on.wholeMonth }.thenBy { it.coin.ticker },
        )

    private fun coming(coin: UnlockCoin, today: LocalDate): List<Unlock> {
        val days = LinkedHashMap<UnlockDay, MutableList<UnlockPart>>()
        for (group in coin.groups) for (release in group.releases) {
            days.getOrPut(release.on) { mutableListOf() } += UnlockPart(group.parties, release.amount)
        }
        return days.map { (day, parts) -> Unlock(coin, day, parts.sortedByDescending { it.amount }) }
            .filter { it.last >= today }
    }

    /** The coins of [coins] that are being released a little every day on [today], by their tickers. */
    fun drips(coins: List<UnlockCoin>, today: LocalDate): List<Drip> =
        coins.mapNotNull { drip(it, today) }.sortedBy { it.coin.ticker }

    private fun drip(coin: UnlockCoin, today: LocalDate): Drip? {
        val groups = coin.groups.filter { group -> group.flows.any { today >= it.from && today < it.until } }
        val flows = coin.groups.flatMap { it.flows }.filter { it.until > today }
        val turns = (flows.map { it.from } + flows.map { it.until }).filter { it > today }.distinct().sorted()
        val steps = (listOf(today) + turns).map { day ->
            DripStep(day, flows.filter { day >= it.from && day < it.until }.sumOf { it.perDay })
        }
        return if (groups.isEmpty()) null else Drip(coin, steps, groups.flatMap { it.parties }.distinct())
    }

    /** The last day the release may come. */
    private val Unlock.last: LocalDate
        get() = if (on.wholeMonth) on.day.plusMonths(1).minusDays(1) else on.day
}
