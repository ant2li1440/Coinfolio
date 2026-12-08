package com.coinfolio.portfolio;

import android.app.Activity;
import android.app.DatePickerDialog;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.ui.kit.KitFieldState;
import com.coinfolio.portfolio.ui.kit.KitFieldWords;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * What the operation forms share: amounts that follow «hide amounts», number and date fields,
 * the date picker, the form's box, preview and error lines, and the candidate ledger a form
 * checks before it saves.
 */
final class FormParts {
    static final String PRIVATE_VALUE = "••••";
    static final int DECIMAL = InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL;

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

    static double number(EditText field) {
        return ViewKit.number(field);
    }

    static double number(KitFieldState field) {
        return ViewKit.number(field.getText());
    }

    static TextWatcher watch(Runnable after) {
        return new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int afterCount) {}

            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override public void afterTextChanged(Editable e) {
                after.run();
            }
        };
    }

    static String newId() {
        return UUID.randomUUID().toString();
    }

    /** The price an edited operation had, otherwise today's quote, otherwise empty. */
    static String defaultPrice(Portfolio.BalanceOperation existing, Double quote) {
        return existing != null ? Double.toString(existing.price) : quote != null ? Double.toString(quote) : "";
    }

    static String date(EditText field) {
        return date(field.getText().toString());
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

    /** Opens the date picker on the date in [field] (today if it does not parse); writes the choice back. */
    void pickDate(EditText field) {
        pickDate(field.getText().toString(), field::setText);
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

    TextView preview(LinearLayout box) {
        TextView preview = kit.text("", 13, kit.ink, true);
        box.addView(preview);
        return preview;
    }

    TextView error(LinearLayout box) {
        TextView error = kit.text("", 12, kit.negative, false);
        box.addView(error);
        return error;
    }
}
