package com.coinfolio.portfolio.data.unlocks

import java.time.LocalDate

/** Who gets released tokens, by the [key] the base calls them. */
enum class UnlockParty(val key: String) {
    TEAM("team"),
    INVESTORS("investors"),
    FOUNDATION("foundation"),
    ECOSYSTEM("ecosystem"),
    COMMUNITY("community"),
    VALIDATORS("validators"),
    PARTNERS("partners"),
    CREATORS("creators"),
    COMPANY("company"),

    /** Somebody a later base tells of and this version does not know. */
    OTHERS("others"),
}

/** What has to be said with the amounts of a coin, by the [key] the base calls it. */
enum class UnlockNote(val key: String) {
    /** Most of the amount is usually locked again. */
    RELOCKED("relocked"),

    /** The project calls the amount the most there may be. */
    UP_TO("upTo"),

    /** A part of the amount depends on terms of the project. */
    CONDITIONAL("conditional"),

    /** The rule is the project's, the day it counts from is known from elsewhere. */
    START_ELSEWHERE("startElsewhere"),

    /** Others may get tokens on days nobody has published. */
    OTHERS_TOO("othersToo"),
}

/** A day of a release or, when its project names the month alone ([wholeMonth]), the first day of that month. */
data class UnlockDay(val day: LocalDate, val wholeMonth: Boolean = false)

/** [amount] tokens released on [on]. */
class Release(val on: UnlockDay, val amount: Double)

/** [perDay] tokens released a day, evenly, from [from] until [until]. */
class Flow(val from: LocalDate, val until: LocalDate, val perDay: Double)

/** What [parties] get together: at once on days ([releases]) or a little every day ([flows]). */
class UnlockGroup(val parties: List<UnlockParty>, val releases: List<Release>, val flows: List<Flow>)

/**
 * The published schedule of the coin [id]: what is said with it ([notes]) and who gets the tokens ([groups]), as the
 * project's own page [source] told on [checked].
 */
class UnlockCoin(
    val id: String,
    val sign: CoinSign,
    val source: String,
    val checked: LocalDate,
    val notes: List<UnlockNote>,
    val groups: List<UnlockGroup>,
) {
    val ticker: String get() = sign.ticker
    val name: String get() = sign.name
}

/** What a coin is called. */
class CoinSign(val ticker: String, val name: String)

/** The schedules the app knows ([coins]), last compared with their sources on [checked]. */
class UnlockBase(val checked: LocalDate, val coins: List<UnlockCoin>)
