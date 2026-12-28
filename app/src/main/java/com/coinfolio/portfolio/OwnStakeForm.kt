package com.coinfolio.portfolio

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.DialogInterface
import android.os.Bundle
import com.coinfolio.portfolio.data.OwnStake
import com.coinfolio.portfolio.data.OwnStakeBook
import com.coinfolio.portfolio.data.OwnTerms
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.ui.kit.DialogForm
import com.coinfolio.portfolio.ui.kit.FormLook
import com.coinfolio.portfolio.ui.kit.FormPart
import com.coinfolio.portfolio.ui.kit.FormTint
import com.coinfolio.portfolio.ui.kit.FormTone
import com.coinfolio.portfolio.ui.kit.KitDates
import com.coinfolio.portfolio.ui.kit.KitFieldState
import com.coinfolio.portfolio.ui.kit.KitForm
import com.coinfolio.portfolio.ui.kit.KitKeyboard
import com.coinfolio.portfolio.ui.kit.KitLineText
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.math.max

/** What the form of an own mark needs of the app. */
internal interface OwnStakeHost {
    /** The open portfolio: its id, null for the main one. */
    fun book(): String?

    /** The coins the open portfolio holds, the largest value first. */
    fun held(): List<Portfolio.Asset>
    fun asset(coin: String): Portfolio.Asset

    /** How much of [coin] can be marked: what the portfolio holds and is not known as staked, the mark [but] aside. */
    fun free(coin: String, but: String?): Double

    /** True when amounts are shown; otherwise asks to show them first. */
    fun requireRevealed(): Boolean
    fun question(): KitDialog.Builder
    fun showForm(dialog: Dialog)
    fun formLook(): FormLook
    fun forms(): FormMemory
    fun render()
}

/**
 * The form of a mark that coins of the portfolio are staked where the app does not see it ([OwnStake]): how many,
 * where, at what rate and until when. No more can be marked than the portfolio holds, so the marks never count what is
 * not there. What is typed is kept across a recreation (FormMemory).
 */
internal class OwnStakeForm(private val activity: Activity, private val host: OwnStakeHost) {
    private val stakes: OwnStakeBook get() = AppContainer.of(activity).ownStakes

    /** Asks which of the coins held is staked, then for the rest. */
    fun choose() {
        val coins = host.held()
        val question = host.question().setTitle(text(R.string.choose_coin))
        if (coins.isEmpty()) {
            question.setMessage(text(R.string.own_stake_no_coins)).setPositiveButton(text(R.string.done), null).show()
            return
        }
        val names = coins.map { it.symbol + " · " + it.name }.toTypedArray<CharSequence>()
        question.setItems(names) { _, index -> show(coins[index].id, null) }
            .setNegativeButton(text(R.string.cancel), null).show()
    }

    /** Opens the form of a new mark on [coin], or of [existing]. */
    fun show(coin: String, existing: OwnStake?) {
        if (!host.requireRevealed()) return
        val asset = host.asset(coin)
        val kept = host.forms().open(KIND, Bundle().apply {
            putString(COIN, coin)
            putString(ID, existing?.id)
        })
        val typed = TypedStake(activity, kept, existing)
        val error = KitLineText()
        val builder = host.question().setTitle(Texts.get(activity, R.string.own_stake_title, asset.symbol))
            .setForm(DialogForm(activity, parts(typed, asset.symbol, error), host.formLook()))
            .setNegativeButton(text(R.string.cancel), null).setPositiveButton(text(R.string.save), null)
        if (existing != null) builder.setNeutralButton(text(R.string.delete)) { _, _ -> change { remove(existing.id) } }
        val dialog = builder.create()
        val book = host.book()
        dialog.setButtonAction(DialogInterface.BUTTON_POSITIVE) {
            try {
                require(existing != null || stakes.room()) {
                    Texts.get(activity, R.string.own_stake_many, OwnStakeBook.MAX)
                }
                val amount = typed.amount(host.free(coin, existing?.id), asset.symbol)
                val stake = OwnStake(existing?.id.orEmpty(), book, coin, asset.symbol, amount, typed.terms())
                change { save(stake) }
                dialog.dismiss()
            } catch (ignored: NumberFormatException) {
                error.setText(text(R.string.own_stake_number))
            } catch (e: IllegalArgumentException) {
                error.setText(e.message)
            }
        }
        host.showForm(dialog)
        kept.shown(dialog)
    }

    private fun parts(typed: TypedStake, symbol: String, error: KitLineText): List<FormPart> {
        fun number(label: String, field: KitFieldState) =
            KitForm.field(label, field, FormParts.NO_WORDS, KitKeyboard.DECIMAL)
        val latest = LocalDate.now().plusYears(YEARS)
        val calendar = DateFields.calendar(activity) {
            DateFields.pick(activity, host.question(), host.formLook(), typed.until, latest)
        }
        return listOf(
            KitForm.remark(text(R.string.own_stake_note), NOTE, FormTone.MUTED, false),
            number(Texts.get(activity, R.string.own_stake_amount, symbol), typed.amount),
            KitForm.field(text(R.string.own_stake_place), typed.place, FormParts.NO_WORDS, KitKeyboard.SENTENCES),
            number(text(R.string.own_stake_rate), typed.rate),
            KitDates.part(
                text(R.string.own_stake_until), DateFields.boxes(activity, typed.until, latest), calendar,
            ),
            number(Texts.get(activity, R.string.own_stake_reward, symbol), typed.reward),
            KitForm.line(error, SMALL, FormTint(FormTone.NEGATIVE), false),
            KitForm.remark(text(R.string.own_stake_kept), SMALL, FormTone.MUTED, false),
        )
    }

    /** Opens the form kept before a recreation again, for what [args] says; not for a mark gone since. */
    fun reopen(args: Bundle) {
        val coin = args.getString(COIN) ?: return
        val id = args.getString(ID)
        val existing = stakes.of(host.book()).firstOrNull { it.id == id }
        if (id == null || existing != null) show(coin, existing)
    }

    private fun change(what: OwnStakeBook.() -> Unit) {
        stakes.what()
        host.render()
    }

    private fun text(id: Int) = Texts.get(activity, id)

    companion object {
        /** The form in FormMemory: part of the saved state of installed apps, it must not change. */
        const val KIND = "ownStake"
        private const val COIN = "coin"
        private const val ID = "id"

        /** How many years ahead the coins may come back. */
        private const val YEARS = 20L
        private const val NOTE = 13
        private const val SMALL = 12
    }
}

/** What is typed in the form of a mark, from [existing] or empty, kept in [form]. */
private class TypedStake(private val context: Context, form: FormMemory.Form, existing: OwnStake?) {
    private val was = existing?.terms ?: OwnTerms()
    val amount: KitFieldState = form.field("amount", digits(existing?.amount))
    val place: KitFieldState = form.field("place", was.place)
    val rate: KitFieldState = form.field("rate", digits(was.rate, PERCENT))
    val until: KitFieldState = form.field("until", was.until?.let(Portfolio::displayDate).orEmpty())
    val reward: KitFieldState = form.field("reward", digits(was.reward))

    /** The amount typed: more than nothing and no more than is [free] to be marked. */
    fun amount(free: Double, symbol: String): Double {
        val typed = ViewKit.number(amount.text)
        require(typed > 0 && typed.isFinite()) { Texts.get(context, R.string.own_stake_number) }
        require(typed <= free * (1 + SAME)) {
            Texts.get(context, R.string.own_stake_too_much, Formats.quantity(max(free, 0.0)), symbol)
        }
        return typed
    }

    fun terms(): OwnTerms {
        val where = place.text.trim()
        require(where.length <= OwnStakeBook.MAX_PLACE) {
            Texts.get(context, R.string.own_stake_place_long, OwnStakeBook.MAX_PLACE)
        }
        val yearly = number(rate)?.movePointLeft(PERCENT)?.toDouble()
        require(yearly == null || yearly <= OwnStakeBook.MAX_RATE) {
            Texts.get(context, R.string.own_stake_rate_high, Formats.percent(OwnStakeBook.MAX_RATE * ALL))
        }
        val day = until.text.trim().takeIf { it.isNotEmpty() }?.let(Portfolio::parseDisplayDate)
        return OwnTerms(where, yearly, day, number(reward)?.toDouble())
    }

    /** The number in [field], nothing or more; null for an empty one. */
    private fun number(field: KitFieldState): BigDecimal? {
        if (field.text.isBlank()) return null
        val typed = ViewKit.number(field.text)
        require(typed >= 0 && typed.isFinite()) { Texts.get(context, R.string.own_stake_number) }
        return BigDecimal.valueOf(typed)
    }

    /** [value], its point moved by [move] places, as it is typed: all its digits; nothing for null. */
    private fun digits(value: Double?, move: Int = 0): String =
        value?.let { BigDecimal.valueOf(it).movePointRight(move).stripTrailingZeros().toPlainString() }.orEmpty()

    private companion object {
        /** A fraction in percent: its point moves two places. */
        const val PERCENT = 2
        const val ALL = 100

        /** Two quantities this near, as a part of the larger, are one. */
        const val SAME = 1e-9
    }
}
