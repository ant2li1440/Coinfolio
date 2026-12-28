package com.coinfolio.portfolio

import com.coinfolio.portfolio.data.unlocks.Drip
import com.coinfolio.portfolio.data.unlocks.Unlock
import com.coinfolio.portfolio.data.unlocks.UnlockCalendar
import com.coinfolio.portfolio.data.unlocks.UnlockCoin
import com.coinfolio.portfolio.data.unlocks.UnlockFigures
import com.coinfolio.portfolio.ui.kit.ButtonLabel
import com.coinfolio.portfolio.ui.kit.PageAction
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.nfts.nftsFooterPart
import com.coinfolio.portfolio.ui.unlocks.UnlockCoinView
import com.coinfolio.portfolio.ui.unlocks.UnlockFact
import com.coinfolio.portfolio.ui.unlocks.UnlockFacts
import com.coinfolio.portfolio.ui.unlocks.unlockPart
import java.net.URI
import java.time.LocalDate

/** The page of one coin's schedule: what comes next, what is released every day, the days after and the source. */
internal class UnlockCoinPage(
    private val kit: ViewKit,
    private val host: UnlocksHost,
    private val say: UnlockWords,
    private val amounts: UnlockAmounts,
) {
    /** The page of [coin] on [today] with its [figures]; says so when the calendar has it no more (null). */
    fun part(coin: UnlockCoin?, figures: UnlockFigures?, today: LocalDate): PagePart {
        if (coin == null) return nftsFooterPart(listOf(say.text(R.string.unlock_gone)), host.look())
        val coming = UnlockCalendar.coming(listOf(coin), today)
        val blocks = listOfNotNull(
            coming.firstOrNull()?.let { next(it, figures, today) },
            UnlockCalendar.drips(listOf(coin), today).firstOrNull()?.let { daily(it, figures) },
            coming.drop(1).takeIf { it.isNotEmpty() }?.let(::later),
            UnlockFacts(
                say.text(R.string.unlock_source),
                listOf(
                    UnlockFact(say.text(R.string.unlock_site), URI(coin.source).host.removePrefix("www.")),
                    UnlockFact(say.text(R.string.unlock_checked), say.day(coin.checked)),
                ),
            ),
        )
        val source = PageAction(ButtonLabel(say.text(R.string.unlock_open_source), null), kit.pageButtonLook(0), true) {
            host.browse(coin.source)
        }
        val name = if (coin.name == coin.ticker) coin.name else "${coin.name} · ${coin.ticker}"
        val view = UnlockCoinView(name, blocks, coin.notes.map(say::note), source, say.text(R.string.unlock_footer))
        return unlockPart(view, host.look())
    }

    private fun next(unlock: Unlock, figures: UnlockFigures?, today: LocalDate): UnlockFacts {
        val amount = unlock.amount
        val single = unlock.parts.singleOrNull()
        val who = if (single != null) listOf(fact(R.string.unlock_people, say.people(single.parties)))
        else unlock.parts.map { UnlockFact(say.people(it.parties), amounts.whole(it.amount, unlock.coin)) }
        return UnlockFacts(
            say.text(R.string.unlock_next),
            listOfNotNull(
                fact(R.string.unlock_day, say.day(unlock.on)),
                fact(R.string.unlock_left, say.left(unlock.on, today)),
                fact(R.string.unlock_amount, amounts.whole(amount, unlock.coin)),
                amounts.share(amount, figures)?.let { fact(R.string.unlock_share, it) },
                amounts.worthInFull(amount, figures)?.let { fact(R.string.unlock_worth, it) },
            ) + who,
        )
    }

    /** What is released every day now, and how that changes until it ends. */
    private fun daily(drip: Drip, figures: UnlockFigures?): UnlockFacts {
        val changes = drip.steps.drop(1).dropLast(1).map { step ->
            UnlockFact(say.text(R.string.unlock_from, say.day(step.from)), amounts.whole(step.perDay, drip.coin))
        }
        val facts = listOfNotNull(
            fact(R.string.unlock_day_amount, amounts.whole(drip.perDay, drip.coin)),
            amounts.share(drip.perDay, figures)?.let { fact(R.string.unlock_share, it) },
            amounts.worthInFull(drip.perDay, figures)?.let { fact(R.string.unlock_worth, it) },
            fact(R.string.unlock_people, say.people(drip.parties)),
        )
        val end = fact(R.string.unlock_ends, say.day(drip.until))
        return UnlockFacts(say.text(R.string.unlocks_daily), facts + changes + end)
    }

    /** The days after the next one, [MOST] of them at most. */
    private fun later(unlocks: List<Unlock>): UnlockFacts {
        val rest = unlocks.size - MOST
        val more = if (rest <= 0) null
        else say.plural(R.plurals.unlock_later_more, rest, rest, say.day(unlocks.last().on))
        val facts = unlocks.take(MOST).map { UnlockFact(say.day(it.on), amounts.many(it)) }
        return UnlockFacts(say.text(R.string.unlock_later), facts, more)
    }

    private fun fact(label: Int, value: String) = UnlockFact(say.text(label), value)

    private companion object {
        const val MOST = 12
    }
}
