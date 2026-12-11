package com.coinfolio.portfolio;

import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;

import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.ui.asset.AssetViewModel;
import com.coinfolio.portfolio.ui.kit.FormPart;
import com.coinfolio.portfolio.ui.kit.KitFieldState;
import com.coinfolio.portfolio.ui.kit.KitKeyboard;
import com.coinfolio.portfolio.ui.kit.KitLineText;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * The forms that record operations — purchase, sale, swap, income, fee and actual balance — and
 * the menus that edit or delete them. They check the input and the coin balances and pass the
 * finished record to the activity, which writes it to the cloud. OperationFormsTest pins what
 * each form writes.
 */
final class OperationForms {
    /** What the forms need from the activity that shows them. */
    interface Host {
        boolean amountsHidden();
        /** Says why when amounts are hidden. */
        boolean requireRevealed();
        /** Says why while the ledger is loading. */
        boolean requireLedgerReady();
        boolean signedIn();
        /** True while the account that opened a form is still the signed-in one. */
        BooleanSupplier session();
        Portfolio.Asset asset(String coin);
        /** The coin's current holding; null when the portfolio never had it. */
        Portfolio.Holding holding(String coin);
        /** Today's price; null when not loaded. */
        Double quote(String coin);
        /** The coin shown on screen, or null on the home page. */
        String selectedCoin();
        List<Portfolio.Purchase> purchases();
        List<Portfolio.BalanceOperation> operations();
        /** Throws when the candidate records would deepen a coin's deficit. */
        void checkBalances(List<Portfolio.Purchase> purchases, List<Portfolio.BalanceOperation> operations);
        void savePurchase(Portfolio.Purchase purchase);
        void deletePurchase(String id);
        void saveOperation(Portfolio.BalanceOperation operation);
        void deleteOperation(String id);
        /** A swap's purchase and sale share one id and are written together. */
        void saveSwap(Portfolio.Purchase in, Portfolio.BalanceOperation out);
        void deleteSwap(String id);
        void chooseAsset(Consumer<Portfolio.Asset> picked);
        /** A question, a message or a form, drawn by Compose (AccountDialogs.question). */
        KitDialog.Builder question();
        /** Shows the form [dialog] as wide as the screen, above the keyboard (AccountDialogs.showForm). */
        void showForm(Dialog dialog);
        void show(Dialog dialog);
        void toast(String message);
    }

    private final Activity activity;
    private final Host host;
    private final FormParts parts;
    private final PurchaseForm purchaseForm;
    private final TradeForms trade;

    OperationForms(Activity activity, ViewKit kit, Host host) {
        this.activity = activity;
        this.host = host;
        parts = new FormParts(activity, kit, host);
        purchaseForm = new PurchaseForm(parts);
        trade = new TradeForms(parts);
    }

    void showPurchase(Portfolio.Purchase existing) {
        purchaseForm.showPurchase(existing);
    }

    void showPurchaseFor(Portfolio.Purchase existing, String coinId) {
        purchaseForm.showPurchaseFor(existing, coinId);
    }

    void showSale(Portfolio.BalanceOperation existing, String coinId) {
        trade.showSale(existing, coinId);
    }

    void showIncome(Portfolio.BalanceOperation existing, String coinId) {
        trade.showIncome(existing, coinId);
    }

    void showSwap(String coinId) {
        trade.showSwap(coinId);
    }

    /** «Изменить покупку» / «Удалить покупку»; a swap's purchase opens the swap. */
    void purchaseActions(Portfolio.Purchase purchase) {
        if (!host.requireRevealed()) return;
        if (purchase.id.startsWith("swap_")) {
            swapActions(purchase.id);
            return;
        }
        BooleanSupplier session = host.session();
        host.question().setTitle(host.asset(purchase.coin).symbol + " · " + Portfolio.displayDate(purchase.date))
                .setItems(new String[]{"Изменить покупку", "Удалить покупку"}, (d, index) -> {
                    if (!session.getAsBoolean()) return;
                    if (index == 0) purchaseForm.showPurchase(purchase);
                    else purchaseForm.confirmDelete(purchase);
                }).setNegativeButton("Закрыть", null).show();
    }

    /** «Изменить операцию» / «Удалить операцию»; a swap's sale opens the swap. */
    void operationActions(Portfolio.BalanceOperation o) {
        if (o.id.startsWith("swap_")) {
            swapActions(o.id);
            return;
        }
        if (!host.requireRevealed()) return;
        BooleanSupplier session = host.session();
        host.question().setTitle(Texts.get(activity, AssetViewModel.title(o)) + " · " + Portfolio.displayDate(o.date))
                .setItems(new String[]{"Изменить операцию", "Удалить операцию"}, (d, index) -> {
                    if (!session.getAsBoolean()) return;
                    if (index == 0) {
                        if (o.isSale()) trade.showSale(o, o.coin);
                        else if (o.isIncome()) trade.showIncome(o, o.coin);
                        else showBalanceOperation(o, o.coin, "fee".equals(o.type));
                    } else confirmDeleteOperation(o);
                }).setNegativeButton("Закрыть", null).show();
    }

    private void confirmDeleteOperation(Portfolio.BalanceOperation o) {
        if (!host.requireRevealed() || !host.requireLedgerReady()) return;
        BooleanSupplier session = host.session();
        host.question().setTitle("Удалить операцию?")
                .setMessage("Изменение " + parts.signedQuantity(o.quantity) + " " + host.asset(o.coin).symbol
                        + " будет отменено. История покупок и вложенная сумма сохранятся.")
                .setNegativeButton("Отмена", null).setPositiveButton("Удалить", (d, w) -> {
                    if (session.getAsBoolean() && host.requireLedgerReady()) try {
                        host.checkBalances(host.purchases(), parts.changedOperations(null, o.id));
                        host.deleteOperation(o.id);
                    } catch (IllegalArgumentException ex) {
                        host.toast(ex.getMessage());
                    }
                }).show();
    }

    /**
     * A fee ([fee]), the actual balance (a new non-fee operation: the difference is written after a
     * confirmation) or an existing adjustment.
     */
    void showBalanceOperation(Portfolio.BalanceOperation existing, String coinId, boolean fee) {
        if (!parts.canEdit()) return;
        BooleanSupplier session = host.session();
        Portfolio.Asset definition = host.asset(coinId);
        boolean actualBalance = existing == null && !fee;
        KitFieldState date = new KitFieldState(
                Portfolio.displayDate(existing == null ? LocalDate.now().toString() : existing.date));
        String label = fee ? "Списать монет, " + definition.symbol : actualBalance
                ? "Фактический остаток, " + definition.symbol
                : "Изменение количества со знаком + или −, " + definition.symbol;
        String value = existing != null ? Double.toString(fee ? -existing.quantity : existing.quantity)
                : actualBalance ? Double.toString(parts.currentQuantity(coinId)) : "";
        KitFieldState amount = new KitFieldState(value);
        KitKeyboard keyboard = fee || actualBalance ? KitKeyboard.DECIMAL : KitKeyboard.SIGNED;
        KitFieldState note = new KitFieldState(existing == null ? "" : existing.note);
        KitLineText preview = new KitLineText();
        KitLineText error = new KitLineText();
        List<FormPart> form = Arrays.asList(parts.coin(definition, 17),
                parts.field("Дата, ДД-ММ-ГГГГ", date, KitKeyboard.TEXT),
                parts.button("Выбрать дату", () -> parts.pickDate(date)), parts.field(label, amount, keyboard),
                parts.field("Комментарий", note, KitKeyboard.TEXT), parts.preview(preview), parts.error(error));
        Runnable updatePreview = () -> {
            try {
                double entered = FormParts.number(amount);
                if (!Double.isFinite(entered)) throw new IllegalArgumentException();
                double current = parts.currentQuantity(coinId);
                double delta = actualBalance ? Portfolio.quantityDifference(entered, current)
                        : fee ? -entered : entered;
                double after = existing == null ? current + delta : current - existing.quantity + delta;
                preview.setText("Сейчас: " + parts.quantity(current) + " " + definition.symbol + "\nИзменение: "
                        + parts.signedQuantity(delta) + "\nПосле операции: " + parts.quantity(after));
            } catch (IllegalArgumentException ex) {
                preview.setText("Укажите количество монет.");
            }
        };
        amount.hear(typed -> updatePreview.run());
        updatePreview.run();
        KitDialog dialog = host.question()
                .setTitle(fee ? (existing == null ? "Списать комиссию" : "Изменить комиссию")
                        : actualBalance ? "Указать фактический остаток" : "Изменить корректировку")
                .setForm(parts.column(form)).setNegativeButton("Отмена", null)
                .setPositiveButton(actualBalance ? "Проверить разницу" : "Сохранить", null).create();
        // The button checks the form first: the form stays open, saying what is wrong, until it is right.
        dialog.setButtonAction(DialogInterface.BUTTON_POSITIVE, () -> {
            if (!session.getAsBoolean()) {
                dialog.dismiss();
                return;
            }
            if (!host.requireLedgerReady()) return;
            try {
                double entered = FormParts.number(amount);
                if (!Double.isFinite(entered)) throw new IllegalArgumentException("Укажите конечное число монет.");
                if (fee && entered <= 0) throw new IllegalArgumentException("Комиссия должна быть больше нуля.");
                if (actualBalance && (entered < 0 || entered > Portfolio.MAX_INPUT))
                    throw new IllegalArgumentException("Фактический остаток должен быть от 0 до 10¹⁵ монет.");
                double before = parts.currentQuantity(coinId);
                double delta = actualBalance ? Portfolio.quantityDifference(entered, before)
                        : fee ? -entered : entered;
                if (actualBalance && delta == 0) throw new IllegalArgumentException(
                        "Остаток уже соответствует указанному. Корректировка не требуется.");
                String id = existing == null ? FormParts.newId() : existing.id;
                Portfolio.BalanceOperation o = new Portfolio.BalanceOperation(id, coinId, fee ? "fee" : "adjustment",
                        delta, FormParts.date(date), note.getText().trim());
                Portfolio.validate(o);
                host.checkBalances(host.purchases(), parts.changedOperations(o, null));
                updatePreview.run();
                if (actualBalance) confirmAdjustment(o, before, entered, delta, dialog, error, session);
                else {
                    host.saveOperation(o);
                    dialog.dismiss();
                }
            } catch (IllegalArgumentException ex) {
                error.setText(ex instanceof NumberFormatException
                        ? "Укажите корректное количество монет." : ex.getMessage());
            }
        });
        host.showForm(dialog);
    }

    /** The actual balance is written only after its difference is confirmed, and only if the balance is unchanged. */
    private void confirmAdjustment(Portfolio.BalanceOperation o, double before, double entered, double delta,
                                   Dialog form, KitLineText error, BooleanSupplier session) {
        String symbol = host.asset(o.coin).symbol;
        host.question().setTitle("Применить корректировку?")
                .setMessage("Текущий остаток: " + parts.quantity(before) + " " + symbol + "\nФактический остаток: "
                        + parts.quantity(entered) + "\nЗапишем изменение: " + parts.signedQuantity(delta)
                        + "\nВложенная сумма останется прежней.")
                .setNegativeButton("Назад", null).setPositiveButton("Применить", (confirmation, which) -> {
                    if (!session.getAsBoolean() || !host.requireLedgerReady()) return;
                    try {
                        if (Double.compare(parts.currentQuantity(o.coin), before) != 0)
                            throw new IllegalArgumentException("Остаток изменился. Проверьте разницу ещё раз.");
                        host.checkBalances(host.purchases(), parts.changedOperations(o, null));
                        host.saveOperation(o);
                        form.dismiss();
                    } catch (IllegalArgumentException ex) {
                        error.setText(ex.getMessage());
                    }
                }).show();
    }

    /** A swap is one sale and one purchase sharing an id: it is shown and deleted as one. */
    void swapActions(String id) {
        BooleanSupplier session = host.session();
        host.question().setTitle("Обмен")
                .setMessage("Обмен хранится как продажа одной монеты и покупка другой на ту же сумму. "
                        + "Чтобы изменить его, удалите и запишите заново.")
                .setNegativeButton("Закрыть", null).setPositiveButton("Удалить обмен", (d, w) -> {
                    if (!session.getAsBoolean() || !host.requireLedgerReady()) return;
                    try {
                        List<Portfolio.Purchase> buys = parts.changedPurchases(null, id);
                        List<Portfolio.BalanceOperation> ops = parts.changedOperations(null, id);
                        host.checkBalances(buys, ops);
                        host.deleteSwap(id);
                    } catch (IllegalArgumentException ex) {
                        host.toast(ex.getMessage());
                    }
                }).show();
    }
}
