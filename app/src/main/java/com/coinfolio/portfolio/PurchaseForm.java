package com.coinfolio.portfolio;

import android.app.Activity;
import android.app.Dialog;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.ui.kit.KitFieldState;
import com.coinfolio.portfolio.ui.kit.KitFieldWords;
import com.coinfolio.portfolio.ui.kit.KitKeyboard;

import java.time.LocalDate;
import java.util.function.BooleanSupplier;

/** The full-screen purchase form and the confirmation that deletes a purchase. */
final class PurchaseForm {
    private final Activity activity;
    private final ViewKit kit;
    private final OperationForms.Host host;
    private final FormParts parts;

    PurchaseForm(FormParts parts) {
        this.parts = parts;
        this.activity = parts.activity;
        this.kit = parts.kit;
        this.host = parts.host;
    }

    /** A new purchase of the coin on screen, or of one chosen first; [existing] opens for editing. */
    void showPurchase(Portfolio.Purchase existing) {
        if (!parts.canEdit()) return;
        if (existing != null) {
            showPurchaseFor(existing, existing.coin);
            return;
        }
        String selected = host.selectedCoin();
        if (selected != null) {
            showPurchaseFor(null, selected);
            return;
        }
        host.chooseAsset(a -> showPurchaseFor(null, a.id));
    }

    /** The full-screen purchase form: date, price, quantity and the amount paid with fees. */
    void showPurchaseFor(Portfolio.Purchase existing, String coinId) {
        if (!parts.canEdit()) return;
        BooleanSupplier session = host.session();
        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(kit.dp(12), kit.dp(6), kit.dp(12), kit.dp(8));
        box.setTag("aurora.purchasePage");
        box.setFocusableInTouchMode(true);
        LinearLayout heading = kit.horizontal();
        kit.addIcon(heading, "back", "Закрыть форму", dialog::dismiss);
        heading.addView(kit.text(existing == null ? "Добавить покупку" : "Изменить покупку", 21, kit.ink, true),
                new LinearLayout.LayoutParams(0, -2, 1));
        box.addView(heading);
        Portfolio.Asset definition = host.asset(coinId);
        LinearLayout selection = formRow(box);
        selection.addView(kit.coinIcon(definition, 38));
        TextView coin = kit.text(definition.name + " · " + definition.symbol, 15, kit.ink, true);
        coin.setPadding(kit.dp(11), 0, 0, 0);
        selection.addView(coin, new LinearLayout.LayoutParams(0, -2, 1));

        LinearLayout dateRow = formRow(box);
        KitFieldState date = formField(dateRow, "calendar", "Дата покупки", "ДД-ММ-ГГГГ",
                Portfolio.displayDate(existing == null ? LocalDate.now().toString() : existing.date),
                KitKeyboard.TEXT);
        kit.addIcon(dateRow, "calendar", "Выбрать дату", () -> parts.pickDate(date));
        KitFieldState price = formField(formRow(box), "currency", "Цена за 1 " + definition.symbol + " (USD)", "",
                existing == null ? "" : Double.toString(existing.price), KitKeyboard.DECIMAL);
        KitFieldState qty = formField(formRow(box), "coins", "Количество (" + definition.symbol + ")", "",
                existing == null ? "" : Double.toString(existing.quantity), KitKeyboard.DECIMAL);
        KitFieldState amount = formField(formRow(box), "fee", "Вложено с комиссией (USD)", "",
                existing == null ? "" : Double.toString(existing.invested), KitKeyboard.DECIMAL);
        TextView calculation = kit.text("", 12, kit.muted, false);
        box.addView(calculation);
        final boolean[] manual = {existing != null}, programmatic = {false};
        Runnable recalculate = () -> {
            try {
                double nominal = FormParts.number(price) * FormParts.number(qty);
                if (!Double.isFinite(nominal)) return;
                if (!manual[0]) {
                    programmatic[0] = true;
                    amount.fill(Double.toString(nominal));
                    programmatic[0] = false;
                }
                double actual = FormParts.number(amount);
                calculation.setText("Цена × количество: " + parts.money(nominal) + "\nРазница с вложенной суммой: "
                        + parts.money(actual - nominal));
            } catch (IllegalArgumentException ignored) {
                calculation.setText("");
            }
        };
        price.hear(typed -> recalculate.run());
        qty.hear(typed -> recalculate.run());
        amount.hear(typed -> {
            if (!programmatic[0]) {
                manual[0] = true;
                recalculate.run();
            }
        });
        box.addView(kit.styledButton("Подставить цену × количество", () -> {
            manual[0] = false;
            recalculate.run();
        }, 0, false));
        if (existing != null) recalculate.run();
        TextView error = kit.text("", 12, kit.negative, false);
        error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        box.addView(error);
        LinearLayout actions = kit.horizontal();
        actions.addView(kit.styledButton("Отмена", dialog::dismiss, 0, false), new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams saveParams = new LinearLayout.LayoutParams(0, -2, 1.25f);
        saveParams.leftMargin = kit.dp(8);
        actions.addView(kit.styledButton(existing == null ? "✓  Добавить" : "✓  Сохранить", () -> {
            if (!dialog.isShowing()) return;
            if (!session.getAsBoolean()) {
                dialog.dismiss();
                return;
            }
            try {
                String id = existing == null ? FormParts.newId() : existing.id;
                Portfolio.Purchase purchase = new Portfolio.Purchase(id, coinId, FormParts.number(qty),
                        FormParts.number(price), FormParts.date(date), FormParts.number(amount));
                Portfolio.validate(purchase);
                if (!host.requireLedgerReady()) return;
                host.checkBalances(parts.changedPurchases(purchase, null), host.operations());
                host.savePurchase(purchase);
                dialog.dismiss();
            } catch (IllegalArgumentException ex) {
                error.setText(ex instanceof NumberFormatException
                        ? "Укажите корректную цену, количество и вложенную сумму." : ex.getMessage());
            }
        }, 1, false), saveParams);
        box.addView(actions);
        box.addView(new View(activity), new LinearLayout.LayoutParams(-1, 0, 1));

        ScrollView formScroll = new ScrollView(activity);
        formScroll.setFillViewport(true);
        formScroll.addView(box);
        dialog.setContentView(formScroll);
        Window window = dialog.getWindow();
        if (window != null) window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        box.requestFocus();
        host.show(dialog);
        if (window != null) window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    private LinearLayout formRow(LinearLayout box) {
        LinearLayout row = kit.horizontal();
        row.setMinimumHeight(kit.dp(52));
        row.setPadding(kit.dp(10), kit.dp(2), kit.dp(10), kit.dp(2));
        row.setTag("aurora.purchaseRow");
        row.setBackground(kit.lightSurface(kit.palette.card, kit.palette.card, kit.line, 12));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = kit.dp(6);
        box.addView(row, params);
        return row;
    }

    /**
     * A row's icon, its label [title] and its value drawn by Compose (ViewKit.rowField): [value] typed in it, [hint]
     * shown while it is empty, the [keyboard] asked for, a screen reader calling it by its label. Returns what it
     * holds.
     */
    private KitFieldState formField(LinearLayout row, String icon, String title, String hint, String value,
            KitKeyboard keyboard) {
        View glyph = kit.glyph(icon, kit.accent);
        glyph.setTag("aurora.purchaseGlyph");
        row.addView(glyph, new LinearLayout.LayoutParams(kit.dp(30), kit.dp(30)));
        TextView label = kit.text(title, 13, kit.ink, false);
        label.setPadding(kit.dp(7), 0, kit.dp(3), 0);
        row.addView(label, new LinearLayout.LayoutParams(0, -2, 1.15f));
        KitFieldState state = new KitFieldState(value);
        View field = kit.rowField(state, new KitFieldWords(hint, title), keyboard);
        row.addView(field, new LinearLayout.LayoutParams(0, -2, 1.3f));
        // A tap anywhere on the row edits the value, with the cursor after the last digit.
        View.OnClickListener edit = v -> {
            state.takeCursorAtEnd();
            View typing = field.findFocus();
            InputMethodManager keys = activity.getSystemService(InputMethodManager.class);
            if (keys != null && typing != null) keys.showSoftInput(typing, 0);
        };
        label.setOnClickListener(edit);
        row.setOnClickListener(edit);
        return state;
    }

    void confirmDelete(Portfolio.Purchase p) {
        if (!host.requireRevealed() || !host.requireLedgerReady()) return;
        BooleanSupplier session = host.session();
        host.dialog().setTitle("Удалить покупку?")
                .setMessage("Покупка будет удалена с телефона и из облака. Восстановление — из JSON-копии.")
                .setNegativeButton("Отмена", null).setPositiveButton("Удалить", (d, w) -> {
                    if (session.getAsBoolean() && host.requireLedgerReady()) try {
                        host.checkBalances(parts.changedPurchases(null, p.id), host.operations());
                        host.deletePurchase(p.id);
                    } catch (IllegalArgumentException ex) {
                        host.toast(ex.getMessage());
                    }
                }).show();
    }
}
