package com.coinfolio.portfolio;

import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;
import android.os.Bundle;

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

import kotlinx.coroutines.CoroutineScope;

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
        /** Where the open account's work runs (the rate of a purchase looked up); cancelled when another opens. */
        CoroutineScope sessionScope();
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
        /**
         * Chooses a coin for what [kept] says (FormMemory): the choice is kept across a recreation and opens again
         * ([reopenChoice]). By default it is not kept.
         */
        default void chooseAsset(Bundle kept, Consumer<Portfolio.Asset> picked) {
            chooseAsset(picked);
        }
        /** Opens the choice of a coin [kind] kept before a recreation again, for what [args] says. */
        default void reopenChoice(String kind, Bundle args, Consumer<Portfolio.Asset> picked) {
        }
        /**
         * As [chooseAsset] and [reopenChoice] for a new purchase: the page of coins also offers to add what is not a
         * coin, which runs [other]. By default the page offers coins alone.
         */
        default void chooseAsset(Bundle kept, Consumer<Portfolio.Asset> picked, Runnable other) {
            chooseAsset(kept, picked);
        }
        default void reopenChoice(String kind, Bundle args, Consumer<Portfolio.Asset> picked, Runnable other) {
            reopenChoice(kind, args, picked);
        }
        /** Opens the form of a new other asset (cash, a deposit, gold); by default nothing. */
        default void addOtherAsset() {
        }
        /** A question, a message or a form, drawn by Compose (AccountDialogs.question). */
        KitDialog.Builder question();
        /** Shows the form [dialog] as wide as the screen, above the keyboard (AccountDialogs.showForm). */
        void showForm(Dialog dialog);
        void show(Dialog dialog);
        void toast(String message);
        /** The open form and what is typed in it, kept across a recreation. */
        FormMemory forms();
    }

    /** The form of a coin's balance in FormMemory: a fee, the actual balance or an adjustment. */
    static final String BALANCE = "balance";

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

    private String text(int id) {
        return Texts.get(activity, id);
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

    /** Opens the form [kind] kept before a recreation (FormMemory) again, for what [args] says. */
    void reopen(String kind, Bundle args) {
        if (PurchaseForm.KIND.equals(kind)) purchaseForm.reopen(args);
        else if (CoinPicker.kept(kind)) purchaseForm.reopenChoice(kind, args);
        else if (BALANCE.equals(kind)) reopenBalance(args);
        else trade.reopen(kind, args);
    }

    /** Opens the balance form kept before a recreation again: of the operation it edited (still held) or a new one. */
    private void reopenBalance(Bundle args) {
        String coinId = args.getString("coin"), id = args.getString("operation");
        Portfolio.BalanceOperation existing = parts.operation(id);
        if (coinId != null && (id == null || existing != null))
            showBalanceOperation(existing, coinId, args.getBoolean("fee"));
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
                .setItems(new String[]{text(R.string.edit_purchase), text(R.string.delete_purchase)}, (d, index) -> {
                    if (!session.getAsBoolean()) return;
                    if (index == 0) purchaseForm.showPurchase(purchase);
                    else purchaseForm.confirmDelete(purchase);
                }).setNegativeButton(text(R.string.close), null).show();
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
                .setItems(new String[]{text(R.string.edit_operation), text(R.string.delete_operation)}, (d, index) -> {
                    if (!session.getAsBoolean()) return;
                    if (index == 0) {
                        if (o.isSale()) trade.showSale(o, o.coin);
                        else if (o.isIncome()) trade.showIncome(o, o.coin);
                        else showBalanceOperation(o, o.coin, "fee".equals(o.type));
                    } else confirmDeleteOperation(o);
                }).setNegativeButton(text(R.string.close), null).show();
    }

    private void confirmDeleteOperation(Portfolio.BalanceOperation o) {
        if (!host.requireRevealed() || !host.requireLedgerReady()) return;
        BooleanSupplier session = host.session();
        host.question().setTitle(text(R.string.delete_operation_question))
                .setMessage(Texts.get(activity, R.string.delete_operation_message, parts.signedQuantity(o.quantity),
                        host.asset(o.coin).symbol))
                .setNegativeButton(text(R.string.cancel), null).setPositiveButton(text(R.string.delete), (d, w) -> {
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
        Bundle args = new Bundle();
        args.putString("coin", coinId);
        args.putBoolean("fee", fee);
        if (existing != null) args.putString("operation", existing.id);
        FormMemory.Form kept = host.forms().open(BALANCE, args);
        KitFieldState date = kept.field("date",
                Portfolio.displayDate(existing == null ? LocalDate.now().toString() : existing.date));
        int labelText = fee ? R.string.coins_to_deduct : actualBalance ? R.string.actual_balance_of
                : R.string.signed_change_of;
        String label = Texts.get(activity, labelText, definition.symbol);
        String value = existing != null ? Double.toString(fee ? -existing.quantity : existing.quantity)
                : actualBalance ? Double.toString(parts.currentQuantity(coinId)) : "";
        KitFieldState amount = kept.field("quantity", value);
        KitKeyboard keyboard = fee || actualBalance ? KitKeyboard.DECIMAL : KitKeyboard.SIGNED;
        KitFieldState note = kept.field("note", existing == null ? "" : existing.note);
        KitLineText preview = new KitLineText();
        KitLineText error = new KitLineText();
        List<FormPart> form = Arrays.asList(parts.coin(definition, 17),
                parts.field(text(R.string.date_field), date, KitKeyboard.TEXT),
                parts.button(text(R.string.choose_date), () -> parts.pickDate(date)),
                parts.field(label, amount, keyboard),
                parts.field(text(R.string.comment), note, KitKeyboard.TEXT), parts.preview(preview),
                parts.error(error));
        Runnable updatePreview = () -> {
            try {
                double entered = FormParts.number(amount);
                if (!Double.isFinite(entered)) throw new IllegalArgumentException();
                double current = parts.currentQuantity(coinId);
                double delta = actualBalance ? Portfolio.quantityDifference(entered, current)
                        : fee ? -entered : entered;
                double after = existing == null ? current + delta : current - existing.quantity + delta;
                preview.setText(Texts.get(activity, R.string.balance_preview, parts.quantity(current),
                        definition.symbol, parts.signedQuantity(delta), parts.quantity(after)));
            } catch (IllegalArgumentException ex) {
                preview.setText(text(R.string.enter_coin_count));
            }
        };
        amount.hear(typed -> updatePreview.run());
        updatePreview.run();
        KitDialog dialog = host.question()
                .setTitle(text(fee ? (existing == null ? R.string.deduct_fee : R.string.edit_fee)
                        : actualBalance ? R.string.set_actual_balance : R.string.edit_adjustment))
                .setForm(parts.column(form)).setNegativeButton(text(R.string.cancel), null)
                .setPositiveButton(text(actualBalance ? R.string.check_difference : R.string.save), null).create();
        // The button checks the form first: the form stays open, saying what is wrong, until it is right.
        dialog.setButtonAction(DialogInterface.BUTTON_POSITIVE, () -> {
            if (!session.getAsBoolean()) {
                dialog.dismiss();
                return;
            }
            if (!host.requireLedgerReady()) return;
            try {
                double entered = FormParts.number(amount);
                if (!Double.isFinite(entered)) throw new IllegalArgumentException(text(R.string.enter_finite_coins));
                if (fee && entered <= 0) throw new IllegalArgumentException(text(R.string.fee_above_zero));
                if (actualBalance && (entered < 0 || entered > Portfolio.MAX_INPUT))
                    throw new IllegalArgumentException(text(R.string.actual_balance_range));
                double before = parts.currentQuantity(coinId);
                double delta = actualBalance ? Portfolio.quantityDifference(entered, before)
                        : fee ? -entered : entered;
                if (actualBalance && delta == 0) throw new IllegalArgumentException(
                        text(R.string.balance_already_matches));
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
                        ? text(R.string.enter_valid_coins) : ex.getMessage());
            }
        });
        host.showForm(dialog);
        kept.shown(dialog);
    }

    /** The actual balance is written only after its difference is confirmed, and only if the balance is unchanged. */
    private void confirmAdjustment(Portfolio.BalanceOperation o, double before, double entered, double delta,
                                   Dialog form, KitLineText error, BooleanSupplier session) {
        String symbol = host.asset(o.coin).symbol;
        host.question().setTitle(text(R.string.apply_adjustment_question))
                .setMessage(Texts.get(activity, R.string.adjustment_message, parts.quantity(before), symbol,
                        parts.quantity(entered), parts.signedQuantity(delta)))
                .setNegativeButton(text(R.string.back), null)
                .setPositiveButton(text(R.string.apply), (confirmation, which) -> {
                    if (!session.getAsBoolean() || !host.requireLedgerReady()) return;
                    try {
                        if (Double.compare(parts.currentQuantity(o.coin), before) != 0)
                            throw new IllegalArgumentException(text(R.string.balance_changed));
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
        host.question().setTitle(text(R.string.swap))
                .setMessage(text(R.string.swap_message))
                .setNegativeButton(text(R.string.close), null).setPositiveButton(text(R.string.delete_swap), (d, w) -> {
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
