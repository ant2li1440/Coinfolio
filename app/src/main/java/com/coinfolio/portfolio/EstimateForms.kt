package com.coinfolio.portfolio

import android.app.Activity
import android.app.DatePickerDialog
import android.app.Dialog
import android.content.DialogInterface
import com.coinfolio.portfolio.data.Correction
import com.coinfolio.portfolio.data.Estimate
import com.coinfolio.portfolio.data.ExchangeCorrections
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.data.HeldRecords
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.ui.kit.DialogForm
import com.coinfolio.portfolio.ui.kit.FormButton
import com.coinfolio.portfolio.ui.kit.FormLook
import com.coinfolio.portfolio.ui.kit.FormPart
import com.coinfolio.portfolio.ui.kit.FormTint
import com.coinfolio.portfolio.ui.kit.FormTone
import com.coinfolio.portfolio.ui.kit.KitFieldState
import com.coinfolio.portfolio.ui.kit.KitFieldWords
import com.coinfolio.portfolio.ui.kit.KitForm
import com.coinfolio.portfolio.ui.kit.KitKeyboard
import com.coinfolio.portfolio.ui.kit.KitLineText
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import java.util.function.Supplier

/**
 * «Исправить оценку»: the form that an estimate among an exchange's records opens from a coin's «Операции». Of coins
 * that came, the user says the day they were bought and the USD price of one; of coins that went, the price alone.
 * What is said is kept on this phone ([ExchangeCorrections]), and the pages count it from then on; «Вернуть оценку»
 * makes the record the app's estimate again. The form is drawn with the app's [look] at the time.
 */
class EstimateForms(private val activity: Activity, private val look: Supplier<FormLook>, private val host: Host) {
    interface Host {
        fun question(): KitDialog.Builder

        /** Shows a form with fields, as the app shows its forms. */
        fun showForm(dialog: Dialog)

        /** Shows a dialog of Android's own: the date picker. */
        fun show(dialog: Dialog)

        /** What the exchanges add to the open portfolio's records. */
        fun held(): HeldRecords

        /** The ticker of [coin]. */
        fun symbol(coin: String): String

        /** True when amounts are shown; otherwise asks to show them first. */
        fun requireRevealed(): Boolean
    }

    /** The estimate the form is of: its record's id, its [exchange], and what the app's own estimate [was]. */
    private class Subject(val exchange: String, val id: String, val was: Estimate, val corrected: Boolean)

    /**
     * Opens the form of the record [id], an estimate as the app made it or as the user has corrected it. Nothing
     * opens for another record: the estimate may be gone since the page was drawn.
     */
    fun show(id: String) {
        val held = host.held()
        val exchange = held.source(id)?.takeIf { held.estimate(id) || held.was(id) != null } ?: return
        if (!host.requireRevealed()) return
        val bought = held.purchases.firstOrNull { it.id == id }
        val sold = held.operations.firstOrNull { it.id == id }
        val was = held.was(id)
        fun subject(date: String, price: Double) = Subject(exchange, id, was ?: Estimate(date, price), was != null)
        when {
            bought != null -> came(subject(bought.date, bought.price), bought)
            sold != null -> went(subject(sold.date, sold.price), sold)
        }
    }

    /** Coins that came without a trade the app knows: when they were bought, and for how much each. */
    private fun came(of: Subject, bought: Portfolio.Purchase) {
        val symbol = host.symbol(bought.coin)
        val limit = of.was.date
        val date = KitFieldState(Portfolio.displayDate(bought.date))
        val price = KitFieldState(typed(bought.price))
        val error = KitLineText()
        val parts = listOf(
            KitForm.remark(said(R.string.estimate_came_note, of, bought.quantity, symbol), NOTE, FormTone.MUTED, false),
            KitForm.field(text(R.string.estimate_bought_on), date, NO_WORDS, KitKeyboard.DATE),
            KitForm.button(FormButton(text(R.string.choose_date), false) { pickDate(date, LocalDate.parse(limit)) }),
            KitForm.field(Texts.get(activity, R.string.price_per_one_usd, symbol), price, NO_WORDS,
                KitKeyboard.DECIMAL),
            KitForm.line(error, SMALL, FormTint(FormTone.NEGATIVE), false),
            KitForm.remark(dateLimit(limit), SMALL, FormTone.MUTED, false),
            KitForm.remark(text(R.string.estimate_kept_here), SMALL, FormTone.MUTED, false),
        )
        form(of, parts, error) {
            val day = Portfolio.parseDisplayDate(date.text.trim())
            require(day <= limit) { Texts.get(activity, R.string.estimate_date_late, Portfolio.displayDate(limit)) }
            Correction(ViewKit.number(price.text), day.takeIf { it != limit }).also { it.of(bought) }
        }
    }

    /** Coins that went without a trade the app knows: for how much each. Their day is the app's. */
    private fun went(of: Subject, sold: Portfolio.BalanceOperation) {
        val symbol = host.symbol(sold.coin)
        val price = KitFieldState(typed(sold.price))
        val error = KitLineText()
        val parts = listOf(
            KitForm.remark(said(R.string.estimate_went_note, of, sold.soldQuantity(), symbol), NOTE, FormTone.MUTED,
                false),
            KitForm.field(Texts.get(activity, R.string.price_per_one_usd, symbol), price, NO_WORDS,
                KitKeyboard.DECIMAL),
            KitForm.line(error, SMALL, FormTint(FormTone.NEGATIVE), false),
            KitForm.remark(text(R.string.estimate_kept_here), SMALL, FormTone.MUTED, false),
        )
        form(of, parts, error) { Correction(ViewKit.number(price.text)).also { it.of(sold) } }
    }

    /** What the app estimated: «Bybit · 2 ETH. Приложение впервые увидело эти монеты 05-03-2026 и …». */
    private fun said(note: Int, of: Subject, coins: Double, symbol: String) = Texts.get(activity, note,
        Exchanges.title(of.exchange), Formats.quantity(coins), symbol, Portfolio.displayDate(of.was.date),
        Formats.unitPriceIn(of.was.price, USD))

    /** [price] as it is typed in a field: all its digits, no exponent, no «.0» after a whole number. */
    private fun typed(price: Double) = BigDecimal.valueOf(price).stripTrailingZeros().toPlainString()

    private fun dateLimit(limit: String) =
        Texts.get(activity, R.string.estimate_date_limit, Portfolio.displayDate(limit))

    /**
     * The form of [parts]: «Сохранить» keeps the correction that [draft] reads from it, and it stays open, saying
     * what is wrong in [error], until one is kept; «Вернуть оценку», where the estimate is corrected, drops it.
     */
    private fun form(of: Subject, parts: List<FormPart>, error: KitLineText, draft: () -> Correction) {
        val builder = host.question().setTitle(text(R.string.estimate_correct))
            .setForm(DialogForm(activity, parts, look.get()))
            .setNegativeButton(text(R.string.cancel), null).setPositiveButton(text(R.string.save), null)
        if (of.corrected) builder.setNeutralButton(text(R.string.estimate_back), null)
        val dialog = builder.create()
        fun closeOrSay(problem: String?) = if (problem == null) dialog.dismiss() else error.setText(problem)
        dialog.setButtonAction(DialogInterface.BUTTON_POSITIVE) { closeOrSay(kept(of, draft)) }
        if (of.corrected) {
            dialog.setButtonAction(DialogInterface.BUTTON_NEUTRAL) {
                val dropped = ExchangeCorrections.drop(activity, of.exchange, of.id)
                closeOrSay(if (dropped) null else text(R.string.estimate_not_kept))
            }
        }
        host.showForm(dialog)
    }

    /** Keeps the correction that [draft] reads; what is wrong with it otherwise, in the app's words. */
    private fun kept(of: Subject, draft: () -> Correction): String? = try {
        if (ExchangeCorrections.keep(activity, of.exchange, of.id, draft())) null else text(R.string.estimate_not_kept)
    } catch (ignored: NumberFormatException) {
        text(R.string.estimate_price_wrong)
    } catch (refused: IllegalArgumentException) {
        refused.message
    }

    /** Opens the date picker on the date in [field] ([limit] if it does not parse), with no day after [limit]. */
    private fun pickDate(field: KitFieldState, limit: LocalDate) {
        val shown = try {
            LocalDate.parse(Portfolio.parseDisplayDate(field.text.trim()))
        } catch (ignored: IllegalArgumentException) {
            limit
        }
        val picker = DatePickerDialog(activity,
            { _, year, month, day -> field.fill(String.format(Locale.ROOT, "%02d-%02d-%04d", day, month + 1, year)) },
            shown.year, shown.monthValue - 1, shown.dayOfMonth)
        val last = limit.atTime(LocalTime.MAX).atZone(ZoneId.systemDefault())
        picker.datePicker.maxDate = last.toInstant().toEpochMilli()
        host.show(picker)
    }

    private fun text(id: Int) = Texts.get(activity, id)

    private companion object {
        val NO_WORDS = KitFieldWords("", "")
        const val USD = "USD"

        /** Text sizes of the form's notes, in sp. */
        const val NOTE = 13
        const val SMALL = 12
    }
}
