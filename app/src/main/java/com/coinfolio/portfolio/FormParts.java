package com.coinfolio.portfolio;

import android.app.Activity;
import android.app.DatePickerDialog;

import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.ui.kit.DialogForm;
import com.coinfolio.portfolio.ui.kit.FormButton;
import com.coinfolio.portfolio.ui.kit.FormPart;
import com.coinfolio.portfolio.ui.kit.FormWords;
import com.coinfolio.portfolio.ui.kit.FormTint;
import com.coinfolio.portfolio.ui.kit.FormTone;
import com.coinfolio.portfolio.ui.kit.KitDates;
import com.coinfolio.portfolio.ui.kit.KitFieldState;
import com.coinfolio.portfolio.ui.kit.KitFieldWords;
import com.coinfolio.portfolio.ui.kit.KitForm;
import com.coinfolio.portfolio.ui.kit.KitKeyboard;
import com.coinfolio.portfolio.ui.kit.KitLineText;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * What the operation forms share: amounts that follow «hide amounts», number and date fields,
 * the date picker, the parts of a form drawn as one Compose view (its preview and error lines
 * among them), and the candidate ledger a form checks before it saves.
 */
final class FormParts {
    static final String PRIVATE_VALUE = "••••";

    /** What a form's fields say: no hint, and a screen reader reads each as it is, as it read their EditTexts. */
    static final KitFieldWords NO_WORDS = new KitFieldWords("", "");

    final Activity activity;
    final ViewKit kit;
    final OperationForms.Host host;

    FormParts(Activity activity, ViewKit kit, OperationForms.Host host) {
        this.activity = activity;
        this.kit = kit;
        this.host = host;
    }

    String money(double value) {
        return host.amountsHidden() ? PRIVATE_VALUE : Formats.money(value);
    }

    /** An amount already in [code] (a purchase in its own currency), hidden as the rest are. */
    String moneyIn(double value, String code) {
        return host.amountsHidden() ? PRIVATE_VALUE : Formats.moneyIn(value, code);
    }

    String signedMoney(double value) {
        return host.amountsHidden() ? PRIVATE_VALUE : Formats.signedMoney(value);
    }

    String quantity(double n) {
        return host.amountsHidden() ? PRIVATE_VALUE : Formats.quantity(n);
    }

    String signedQuantity(double n) {
        return host.amountsHidden() ? PRIVATE_VALUE : (n > 0 ? "+" : "") + quantity(n);
    }

    double currentQuantity(String coin) {
        Portfolio.Holding h = host.holding(coin);
        return h == null ? 0 : h.quantity;
    }

    static double number(KitFieldState field) {
        return ViewKit.number(field.getText());
    }

    /** The number typed in [field]; when it holds none, [missing] is what is wrong with the form. */
    double need(KitFieldState field, String missing) {
        try {
            return number(field);
        } catch (NumberFormatException none) {
            throw new IllegalArgumentException(missing);
        }
    }

    static String newId() {
        return UUID.randomUUID().toString();
    }

    /** The price an edited operation had, otherwise today's quote, otherwise empty. */
    static String defaultPrice(Portfolio.BalanceOperation existing, Double quote) {
        return existing != null ? Double.toString(existing.price) : quote != null ? Double.toString(quote) : "";
    }

    static String date(KitFieldState field) {
        return date(field.getText());
    }

    private static String date(String typed) {
        return Portfolio.parseDisplayDate(typed.trim());
    }

    /** The operation [id] of the portfolio: null if it holds none (deleted since, on another device) or [id] is. */
    Portfolio.BalanceOperation operation(String id) {
        for (Portfolio.BalanceOperation o : host.operations()) if (o.id.equals(id)) return o;
        return null;
    }

    boolean canEdit() {
        return host.requireRevealed() && host.signedIn() && host.requireLedgerReady();
    }

    /** The purchases with [replacement] in place of the record with its id, without [deletedId]. */
    List<Portfolio.Purchase> changedPurchases(Portfolio.Purchase replacement, String deletedId) {
        List<Portfolio.Purchase> result = new ArrayList<>();
        for (Portfolio.Purchase p : host.purchases())
            if (!p.id.equals(deletedId) && (replacement == null || !p.id.equals(replacement.id))) result.add(p);
        if (replacement != null) result.add(replacement);
        return result;
    }

    /** The operations with [replacement] in place of the record with its id, without [deletedId]. */
    List<Portfolio.BalanceOperation> changedOperations(Portfolio.BalanceOperation replacement, String deletedId) {
        List<Portfolio.BalanceOperation> result = new ArrayList<>();
        for (Portfolio.BalanceOperation o : host.operations())
            if (!o.id.equals(deletedId) && (replacement == null || !o.id.equals(replacement.id))) result.add(o);
        if (replacement != null) result.add(replacement);
        return result;
    }

    /** Opens the date picker on the date in [field] (today if it does not parse); fills the field with the choice. */
    void pickDate(KitFieldState field) {
        pickDate(field.getText(), field::fill);
    }

    /** Opens the date picker on the date [typed] (today if it does not parse); gives the choice to [picked]. */
    private void pickDate(String typed, Consumer<String> picked) {
        LocalDate selected = LocalDate.now();
        try {
            selected = LocalDate.parse(date(typed));
        } catch (IllegalArgumentException ignored) {
        }
        DatePickerDialog picker = new DatePickerDialog(activity,
                (view, y, m, day) -> picked.accept(String.format(Locale.ROOT, "%02d-%02d-%04d", day, m + 1, y)),
                selected.getYear(), selected.getMonthValue() - 1, selected.getDayOfMonth());
        picker.getDatePicker().setMaxDate(System.currentTimeMillis());
        host.show(picker);
    }

    /** A form of [parts] in the theme's look, for a dialog to show ([DialogForm]). */
    DialogForm column(List<FormPart> parts) {
        return new DialogForm(activity, parts, kit.formLook());
    }

    /** The coin's row at the top of a form: its sign, and «name · symbol» at [size] sp (KitAssetRow). */
    FormPart coin(Portfolio.Asset asset, int size) {
        return KitForm.asset(kit.coinSign(asset), ViewKit.assetTitle(asset, false), size);
    }

    /** A field of a form with [label] above it, holding what [state] holds, asking for [keyboard] (KitFormField). */
    FormPart field(String label, KitFieldState state, KitKeyboard keyboard) {
        return KitForm.field(label, state, NO_WORDS, keyboard);
    }

    /** A field as [field] makes it, saying what [words] says now: the form can change it while it is open. */
    FormPart field(String label, KitFieldState state, FormWords words, KitKeyboard keyboard) {
        return KitForm.field(label, state, words, keyboard);
    }

    /**
     * The date of a form with [label] above it, kept in [state]: three boxes, the day's, the month's and the year's,
     * none later than this year, and the button that opens the calendar on it (KitDates.part).
     */
    FormPart dateField(String label, KitFieldState state) {
        return KitDates.part(label, DateFields.boxes(activity, state, LocalDate.now()),
                DateFields.calendar(activity, () -> pickDate(state)));
    }

    /** A button of a form saying [title], a tap on it running [action] (KitForm.button). */
    FormPart button(String title, Runnable action) {
        return button(new FormButton(title, false, action));
    }

    /** The [button] of a form: what it says and does can change while the form is open (KitForm.button). */
    FormPart button(FormButton button) {
        return KitForm.button(button);
    }

    /** A note of a form: [text] at [size] sp in ink, only as wide as it needs (KitForm.note). */
    FormPart note(String text, int size) {
        return KitForm.note(text, size, FormTone.INK);
    }

    /** What the form works out from what is typed, saying what [line] says: 13sp, semi-bold, in ink ([preview]). */
    FormPart preview(KitLineText line) {
        return KitForm.line(line, 13, new FormTint(FormTone.INK), true);
    }

    /** What a field of the form follows, saying what [line] says under it: 12sp, muted ([error]). */
    FormPart hint(KitLineText line) {
        return KitForm.line(line, 12, new FormTint(FormTone.MUTED), false);
    }

    /** What is wrong with what is typed, saying what [line] says: 12sp in the loss colour ([error]). */
    FormPart error(KitLineText line) {
        return KitForm.line(line, 12, new FormTint(FormTone.NEGATIVE), false);
    }
}
