package com.coinfolio.portfolio

import android.Manifest
import android.app.Activity
import android.app.Dialog
import android.content.DialogInterface
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.RequiresApi
import com.coinfolio.portfolio.data.alerts.AlertBook
import com.coinfolio.portfolio.data.alerts.AlertKind
import com.coinfolio.portfolio.data.alerts.PriceAlert
import com.coinfolio.portfolio.ui.kit.DialogForm
import com.coinfolio.portfolio.ui.kit.FormButton
import com.coinfolio.portfolio.ui.kit.FormChoice
import com.coinfolio.portfolio.ui.kit.FormEdges
import com.coinfolio.portfolio.ui.kit.FormLook
import com.coinfolio.portfolio.ui.kit.FormPart
import com.coinfolio.portfolio.ui.kit.FormTint
import com.coinfolio.portfolio.ui.kit.FormTone
import com.coinfolio.portfolio.ui.kit.KitFieldState
import com.coinfolio.portfolio.ui.kit.KitFieldWords
import com.coinfolio.portfolio.ui.kit.KitForm
import com.coinfolio.portfolio.ui.kit.KitKeyboard
import com.coinfolio.portfolio.ui.kit.KitLineText
import java.util.function.Supplier

/**
 * The forms of the alerts, which are kept and checked on this phone ([PriceAlertWork]): a coin's alert, set from its
 * «Операция» menu, and the list of the alerts set with the portfolio's drawdown alert, opened from «Уведомления». The
 * forms are drawn with the app's [look] at the time.
 */
class AlertForms(private val activity: Activity, private val look: Supplier<FormLook>, private val host: Host) {
    interface Host {
        fun question(): KitDialog.Builder

        /** Shows a form with fields, as the app shows its forms. */
        fun showForm(dialog: Dialog)

        /** Asks Android for the permission to notify. */
        @RequiresApi(Build.VERSION_CODES.TIRAMISU)
        fun askNotifications()
    }

    private val book get() = AppContainer.of(activity).alerts

    /**
     * «Уведомить о цене»: an alert on [coin]'s price in the display currency, above or below a level, or on its move
     * in 24 hours either way; [symbol] names the coin in the notification, [quote] (USD) is shown as its price now.
     */
    fun showCoin(coin: String, symbol: String, quote: Double?) {
        val kinds = listOf(AlertKind.PRICE_ABOVE, AlertKind.PRICE_BELOW, AlertKind.DAY_MOVE)
        val labels = listOf(R.string.alert_kind_above, R.string.alert_kind_below, R.string.alert_kind_move).map(::text)
        var kind = kinds[0]
        val choice = FormChoice(labels, 0, text(R.string.alert_condition)) { kind = kinds[it] }
        val level = KitFieldState("")
        val error = KitLineText()
        val parts = mutableListOf(KitForm.options(choice))
        if (quote != null) parts += KitForm.note(Texts.get(activity, R.string.alert_price_now,
            Formats.unitPrice(quote)), NOTE, FormTone.MUTED)
        parts += KitForm.field(text(R.string.alert_level), level, NO_WORDS, KitKeyboard.DECIMAL)
        parts += KitForm.line(error, SMALL, FormTint(FormTone.NEGATIVE), false)
        parts += KitForm.remark(Texts.get(activity, R.string.alert_level_note, Formats.currency), SMALL,
            FormTone.MUTED, false)
        form(Texts.get(activity, R.string.alert_on_coin, symbol), parts, error, null) {
            AlertBook.Draft(kind, coin, ViewKit.number(level.text), Formats.currency, symbol)
        }
    }

    /** The alerts set, each removed by a tap, and the portfolio's drawdown alert to add. */
    fun showList() {
        val parts = mutableListOf<FormPart>()
        if (!DailySummary.permitted(activity)) {
            parts += KitForm.remark(text(R.string.alerts_not_permitted), SMALL, FormTone.NEGATIVE, false)
        }
        val alerts = book.alerts()
        if (alerts.isEmpty()) parts += KitForm.remark(text(R.string.alerts_none), NOTE, FormTone.MUTED, false)
        var list: KitDialog? = null
        for (alert in alerts) {
            parts += KitForm.button(FormButton(describe(alert), false) {
                list?.dismiss()
                askRemove(alert)
            })
        }
        parts += KitForm.button(FormButton(text(R.string.alert_drawdown_add), true) {
            list?.dismiss()
            showDrawdown()
        })
        parts += KitForm.remark(text(R.string.alerts_note), SMALL, FormTone.MUTED, false)
        list = host.question().setTitle(text(R.string.alerts_channel))
            .setForm(DialogForm(activity, parts, look.get(), FormEdges(SIDE, ENDS)))
            .setPositiveButton(text(R.string.done), null).show()
    }

    /** What an alert says in the list: «BTC выше $65 000», «Портфель: −15% от пика». */
    fun describe(a: PriceAlert): String {
        val coin = a.symbol.ifEmpty { a.coin.orEmpty() }
        return when (a.kind) {
            AlertKind.PRICE_ABOVE ->
                Texts.get(activity, R.string.alert_price_above, coin, Formats.unitPriceIn(a.threshold, a.currency))
            AlertKind.PRICE_BELOW ->
                Texts.get(activity, R.string.alert_price_below, coin, Formats.unitPriceIn(a.threshold, a.currency))
            AlertKind.DAY_MOVE -> Texts.get(activity, R.string.alert_move_row, coin, Formats.percent(a.threshold))
            AlertKind.DRAWDOWN -> Texts.get(activity, R.string.alert_drawdown_row, Formats.percent(a.threshold))
        }
    }

    /** The portfolio falls a share below its highest value since the alert was set; back to the list once set. */
    private fun showDrawdown() {
        val level = KitFieldState("")
        val error = KitLineText()
        val parts = listOf(
            KitForm.field(text(R.string.alert_drawdown_level), level, NO_WORDS, KitKeyboard.DECIMAL),
            KitForm.line(error, SMALL, FormTint(FormTone.NEGATIVE), false),
            KitForm.remark(text(R.string.alert_drawdown_note), SMALL, FormTone.MUTED, false),
        )
        // The peak starts from the value the app last showed; without one, from the first check.
        form(text(R.string.alert_drawdown_add), parts, error, DailySummary.held(activity)) {
            AlertBook.Draft(AlertKind.DRAWDOWN, null, ViewKit.number(level.text), AlertBook.USD)
        }
    }

    /**
     * A form that sets the alert [draft] reads when «Поставить» is pressed, with the coins [held] in the portfolio for
     * a drawdown; it stays open, saying what is wrong, until an alert is set.
     */
    private fun form(
        title: String,
        parts: List<FormPart>,
        error: KitLineText,
        held: DailySummary.Held?,
        draft: () -> AlertBook.Draft,
    ) {
        val dialog = host.question().setTitle(title).setForm(DialogForm(activity, parts, look.get()))
            .setNegativeButton(text(R.string.cancel), null).setPositiveButton(text(R.string.alert_set), null).create()
        dialog.setButtonAction(DialogInterface.BUTTON_POSITIVE) {
            val read = try { draft() } catch (ignored: NumberFormatException) { null }
            val now = System.currentTimeMillis()
            when (read?.let { book.add(it, now, held?.valueAt(emptyMap()), held?.quantities) }) {
                is AlertBook.Add.Added -> {
                    dialog.dismiss()
                    PriceAlertWork.schedule(activity)
                    askToNotify()
                }
                AlertBook.Add.TooMany -> error.setText(text(R.string.alerts_too_many))
                else -> error.setText(text(R.string.alert_level_wrong))
            }
        }
        host.showForm(dialog)
    }

    private fun askRemove(alert: PriceAlert) {
        host.question().setTitle(text(R.string.alert_remove)).setMessage(describe(alert))
            .setNegativeButton(text(R.string.cancel)) { _, _ -> showList() }
            .setPositiveButton(text(R.string.delete)) { _, _ ->
                book.remove(alert.id)
                PriceAlertWork.schedule(activity)
                showList()
            }.show()
    }

    /** An alert is checked only while the app may notify: from Android 13 the permission is asked for. */
    private fun askToNotify() {
        val asked = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (asked) host.askNotifications()
    }

    private fun text(id: Int) = Texts.get(activity, id)

    private companion object {
        val NO_WORDS = KitFieldWords("", "")
        const val SIDE = 20
        const val ENDS = 6

        /** Text sizes of the forms' notes, in sp. */
        const val NOTE = 13
        const val SMALL = 12
    }
}
