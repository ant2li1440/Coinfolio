package com.coinfolio.portfolio;

import android.app.Activity;
import android.app.Dialog;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;

import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.ui.kit.KitFieldState;
import com.coinfolio.portfolio.ui.kit.KitFieldWords;
import com.coinfolio.portfolio.ui.kit.KitKeyboard;
import com.coinfolio.portfolio.ui.kit.KitLineText;
import com.coinfolio.portfolio.ui.purchases.PurchaseButton;
import com.coinfolio.portfolio.ui.purchases.PurchaseEnd;
import com.coinfolio.portfolio.ui.purchases.PurchaseIcon;
import com.coinfolio.portfolio.ui.purchases.PurchasePageView;
import com.coinfolio.portfolio.ui.purchases.PurchaseParts;
import com.coinfolio.portfolio.ui.purchases.PurchaseRow;
import com.coinfolio.portfolio.ui.purchases.PurchaseTop;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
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

    /**
     * The full-screen purchase form, drawn by Compose (PurchasePageView): the coin, then the date, the price, the
     * quantity and the amount paid with fees, each a row of an icon, a label and a field.
     */
    void showPurchaseFor(Portfolio.Purchase existing, String coinId) {
        if (!parts.canEdit()) return;
        BooleanSupplier session = host.session();
        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        Portfolio.Asset definition = host.asset(coinId);
        KitFieldState date = new KitFieldState(
                Portfolio.displayDate(existing == null ? LocalDate.now().toString() : existing.date));
        KitFieldState price = new KitFieldState(existing == null ? "" : Double.toString(existing.price));
        KitFieldState qty = new KitFieldState(existing == null ? "" : Double.toString(existing.quantity));
        KitFieldState amount = new KitFieldState(existing == null ? "" : Double.toString(existing.invested));
        List<PurchaseRow> rows = Arrays.asList(
                row("calendar", "Дата покупки", "ДД-ММ-ГГГГ", date, KitKeyboard.TEXT,
                        new PurchaseIcon("calendar", "Выбрать дату", () -> parts.pickDate(date))),
                row("currency", "Цена за 1 " + definition.symbol + " (USD)", "", price, KitKeyboard.DECIMAL, null),
                row("coins", "Количество (" + definition.symbol + ")", "", qty, KitKeyboard.DECIMAL, null),
                row("fee", "Вложено с комиссией (USD)", "", amount, KitKeyboard.DECIMAL, null));
        KitLineText calculation = new KitLineText();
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
        PurchaseButton follow = new PurchaseButton("Подставить цену × количество", () -> {
            manual[0] = false;
            recalculate.run();
        });
        if (existing != null) recalculate.run();
        KitLineText error = new KitLineText();
        PurchaseButton save = new PurchaseButton(existing == null ? "✓  Добавить" : "✓  Сохранить", () -> {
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
        });
        PurchaseTop top = new PurchaseTop(existing == null ? "Добавить покупку" : "Изменить покупку",
                new PurchaseIcon("back", "Закрыть форму", dialog::dismiss), kit.coinSign(definition),
                definition.name + " · " + definition.symbol);
        PurchaseEnd end = new PurchaseEnd(calculation, follow, error,
                new PurchaseButton("Отмена", dialog::dismiss), save);
        dialog.setContentView(new PurchasePageView(activity, new PurchaseParts(top, rows, end),
                kit.purchasePageLook(), kit.motion()));
        Window window = dialog.getWindow();
        if (window != null) window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        host.show(dialog);
        if (window != null) window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    /**
     * A row of the form: icon [icon], its label [title] and its field holding [state], showing [hint] while it is
     * empty and called by its label by a screen reader, asking for [keyboard]; [beside] it, an icon button or none.
     */
    private static PurchaseRow row(String icon, String title, String hint, KitFieldState state, KitKeyboard keyboard,
            PurchaseIcon beside) {
        return new PurchaseRow(icon, title, state, new KitFieldWords(hint, title), keyboard, beside);
    }

    void confirmDelete(Portfolio.Purchase p) {
        if (!host.requireRevealed() || !host.requireLedgerReady()) return;
        BooleanSupplier session = host.session();
        host.question().setTitle("Удалить покупку?")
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
