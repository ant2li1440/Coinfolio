package com.coinfolio.portfolio;

import android.app.Activity;
import android.app.Dialog;
import android.os.Bundle;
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
    /** The purchase form in FormMemory; the choice of the coin of a new purchase is kept for it too. */
    static final String KIND = "purchase";
    /** What the choice of a coin is kept for: [KIND]. */
    private static final String FOR = "for";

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

    private String text(int id) {
        return Texts.get(activity, id);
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
        Bundle kept = new Bundle();
        kept.putString(FOR, KIND);
        host.chooseAsset(kept, a -> showPurchaseFor(null, a.id));
    }

    /** Opens the choice of the coin of a new purchase [kind] kept before a recreation (FormMemory) again. */
    void reopenChoice(String kind, Bundle args) {
        if (KIND.equals(args.getString(FOR)) && parts.canEdit())
            host.reopenChoice(kind, args, a -> showPurchaseFor(null, a.id));
    }

    /**
     * The full-screen purchase form, drawn by Compose (PurchasePageView): the coin, then the date, the price, the
     * quantity and the amount paid with fees, each a row of an icon, a label and a field.
     */
    void showPurchaseFor(Portfolio.Purchase existing, String coinId) {
        if (!parts.canEdit()) return;
        BooleanSupplier session = host.session();
        Bundle args = new Bundle();
        args.putString("coin", coinId);
        if (existing != null) args.putString("purchase", existing.id);
        FormMemory.Form form = host.forms().open(KIND, args);
        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        Portfolio.Asset definition = host.asset(coinId);
        KitFieldState date = form.field("date",
                Portfolio.displayDate(existing == null ? LocalDate.now().toString() : existing.date));
        KitFieldState price = form.field("price", existing == null ? "" : Double.toString(existing.price));
        KitFieldState qty = form.field("quantity", existing == null ? "" : Double.toString(existing.quantity));
        KitFieldState amount = form.field("paid", existing == null ? "" : Double.toString(existing.invested));
        List<PurchaseRow> rows = Arrays.asList(
                row("calendar", text(R.string.purchase_date), text(R.string.date_hint), date, KitKeyboard.TEXT,
                        new PurchaseIcon("calendar", text(R.string.choose_date), () -> parts.pickDate(date))),
                row("currency", Texts.get(activity, R.string.price_per_one, definition.symbol), "", price,
                        KitKeyboard.DECIMAL, null),
                row("coins", Texts.get(activity, R.string.quantity_of, definition.symbol), "", qty,
                        KitKeyboard.DECIMAL, null),
                row("fee", text(R.string.invested_with_fee), "", amount, KitKeyboard.DECIMAL, null));
        KitLineText calculation = new KitLineText();
        // Whether what was paid is typed over, and no longer follows the price times the coins.
        final boolean[] manual = form.flag("typedOver", existing != null), programmatic = {false};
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
                calculation.setText(Texts.get(activity, R.string.price_times_quantity, parts.money(nominal),
                        parts.money(actual - nominal)));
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
        PurchaseButton follow = new PurchaseButton(text(R.string.use_price_times_quantity), () -> {
            manual[0] = false;
            recalculate.run();
        });
        if (existing != null || form.reopened()) recalculate.run();
        KitLineText error = new KitLineText();
        int saveLabel = existing == null ? R.string.add_check : R.string.save_check;
        PurchaseButton save = new PurchaseButton(text(saveLabel), () -> {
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
                        ? text(R.string.enter_valid_purchase) : ex.getMessage());
            }
        });
        PurchaseTop top = new PurchaseTop(text(existing == null ? R.string.add_purchase : R.string.edit_purchase),
                new PurchaseIcon("back", text(R.string.close_form), dialog::dismiss), kit.coinSign(definition),
                definition.name + " · " + definition.symbol);
        PurchaseEnd end = new PurchaseEnd(calculation, follow, error,
                new PurchaseButton(text(R.string.cancel), dialog::dismiss), save);
        dialog.setContentView(new PurchasePageView(activity, new PurchaseParts(top, rows, end),
                kit.purchasePageLook(), kit.motion()));
        Window window = dialog.getWindow();
        if (window != null) window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        host.show(dialog);
        form.shown(dialog);
        if (window != null) window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    /**
     * Opens the purchase form kept before a recreation (FormMemory) again, for what [args] says: the purchase it edited
     * (none if it was deleted since, on another device) or the coin of a new one.
     */
    void reopen(Bundle args) {
        String id = args.getString("purchase"), coinId = args.getString("coin");
        if (coinId == null) return;
        Portfolio.Purchase existing = null;
        for (Portfolio.Purchase p : host.purchases()) if (p.id.equals(id)) existing = p;
        if (id == null || existing != null) showPurchaseFor(existing, coinId);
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
        host.question().setTitle(text(R.string.delete_purchase_question))
                .setMessage(text(R.string.delete_purchase_message))
                .setNegativeButton(text(R.string.cancel), null).setPositiveButton(text(R.string.delete), (d, w) -> {
                    if (session.getAsBoolean() && host.requireLedgerReady()) try {
                        host.checkBalances(parts.changedPurchases(null, p.id), host.operations());
                        host.deletePurchase(p.id);
                    } catch (IllegalArgumentException ex) {
                        host.toast(ex.getMessage());
                    }
                }).show();
    }
}
