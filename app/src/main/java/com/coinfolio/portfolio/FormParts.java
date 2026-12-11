package com.coinfolio.portfolio;

import android.app.Activity;
import android.app.DatePickerDialog;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.ui.kit.FormButton;
import com.coinfolio.portfolio.ui.kit.FormColumnView;
import com.coinfolio.portfolio.ui.kit.FormPart;
import com.coinfolio.portfolio.ui.kit.FormTone;
import com.coinfolio.portfolio.ui.kit.KitFieldState;
import com.coinfolio.portfolio.ui.kit.KitFieldWords;
import com.coinfolio.portfolio.ui.kit.KitForm;
import com.coinfolio.portfolio.ui.kit.KitFormLineView;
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
 * the date picker, the form's parts (or its box of Views), preview and error lines, and the
 * candidate ledger a form checks before it saves.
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

    /** A form of [parts] drawn as one Compose view, in the theme's look ([FormColumnView]). */
    FormColumnView column(List<FormPart> parts) {
        return new FormColumnView(activity, parts, kit.formLook(), kit.motion());
    }

    /** The coin's row at the top of a form: its sign, and «name · symbol» at [size] sp (ViewKit.assetRow). */
    FormPart coin(Portfolio.Asset asset, int size) {
        return KitForm.asset(kit.coinSign(asset), ViewKit.assetTitle(asset, false), size);
    }

    /** A field of a form with [label] above it, holding what [state] holds, asking for [keyboard] (ViewKit.field). */
    FormPart field(String label, KitFieldState state, KitKeyboard keyboard) {
        return KitForm.field(label, state, NO_WORDS, keyboard);
    }

    /** A button of a form saying [title], a tap on it running [action] (ViewKit.dialogButton). */
    FormPart button(String title, Runnable action) {
        return KitForm.button(new FormButton(title, false, action));
    }

    /** What the form works out from what is typed, saying what [line] says: 13sp, semi-bold, in ink ([preview]). */
    FormPart preview(KitLineText line) {
        return KitForm.line(line, 13, FormTone.INK, true);
    }

    /** What is wrong with what is typed, saying what [line] says: 12sp in the loss colour ([error]). */
    FormPart error(KitLineText line) {
        return KitForm.line(line, 12, FormTone.NEGATIVE, false);
    }

    LinearLayout box() {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(kit.dp(20), kit.dp(8), kit.dp(20), kit.dp(8));
        return box;
    }

    ScrollView scroll(LinearLayout box) {
        ScrollView container = new ScrollView(activity);
        container.addView(box);
        return container;
    }

    KitFormLineView preview(LinearLayout box) {
        KitFormLineView preview = kit.formLine(13, kit.ink, true);
        box.addView(preview);
        return preview;
    }

    KitFormLineView error(LinearLayout box) {
        KitFormLineView error = kit.formLine(12, kit.negative, false);
        box.addView(error);
        return error;
    }
}
