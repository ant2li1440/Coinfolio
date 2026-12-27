package com.coinfolio.portfolio;

import android.app.Activity;
import android.app.Dialog;
import android.os.Bundle;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;

import com.coinfolio.portfolio.domain.Deal;
import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.ui.kit.KitFieldState;
import com.coinfolio.portfolio.ui.kit.KitKeyboard;
import com.coinfolio.portfolio.ui.kit.KitLineText;
import com.coinfolio.portfolio.ui.purchases.PurchaseButton;
import com.coinfolio.portfolio.ui.purchases.PurchaseChoice;
import com.coinfolio.portfolio.ui.purchases.PurchaseDateRow;
import com.coinfolio.portfolio.ui.purchases.PurchaseEnd;
import com.coinfolio.portfolio.ui.purchases.PurchaseIcon;
import com.coinfolio.portfolio.ui.purchases.PurchaseNote;
import com.coinfolio.portfolio.ui.purchases.PurchaseFormLine;
import com.coinfolio.portfolio.ui.purchases.PurchasePageView;
import com.coinfolio.portfolio.ui.purchases.PurchaseParts;
import com.coinfolio.portfolio.ui.purchases.PurchaseRow;
import com.coinfolio.portfolio.ui.purchases.PurchaseShown;
import com.coinfolio.portfolio.ui.purchases.PurchaseShownRow;
import com.coinfolio.portfolio.ui.purchases.PurchaseTop;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Currency;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** The full-screen purchase form and the confirmation that deletes a purchase. */
final class PurchaseForm {
    /** The purchase form in FormMemory; the choice of the coin of a new purchase is kept for it too. */
    static final String KIND = "purchase";
    /** What the choice of a coin is kept for: [KIND]. */
    private static final String FOR = "for";
    /** A purchase in US dollars: no deal, its price and amount as typed. */
    static final String USD = "USD";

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

    /**
     * A new purchase of the coin on screen, or of one chosen first, on a page that also offers to add what is not a
     * coin (another asset); [existing] opens for editing.
     */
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
        host.chooseAsset(kept, a -> showPurchaseFor(null, a.id), host::addOtherAsset);
    }

    /** Opens the choice of the coin of a new purchase [kind] kept before a recreation (FormMemory) again. */
    void reopenChoice(String kind, Bundle args) {
        if (KIND.equals(args.getString(FOR)) && parts.canEdit())
            host.reopenChoice(kind, args, a -> showPurchaseFor(null, a.id), host::addOtherAsset);
    }

    /**
     * The full-screen purchase form, drawn by Compose (PurchasePageView): the coin, then the date, the currency the
     * purchase is paid in (USD unless chosen otherwise), the price, the quantity, the amount paid with fees and, for a
     * purchase not in USD, the rate (USD for one unit of its currency on the purchase date), each a row of an icon, a
     * label and a field (or what is chosen). The price and the amount are in the purchase's currency; one not in USD is
     * written as a deal, which the ledger counts in USD at its rate.
     */
    void showPurchaseFor(Portfolio.Purchase existing, String coinId) {
        if (!parts.canEdit()) return;
        BooleanSupplier session = host.session();
        Bundle args = new Bundle();
        args.putString("coin", coinId);
        if (existing != null) args.putString("purchase", existing.id);
        FormMemory.Form form = host.forms().open(KIND, args);
        // What the usage statistics hear: the form opening, saved, or closed without it, and where it stopped.
        PurchaseFormStats stats = new PurchaseFormStats(AppContainer.of(activity).getUsage(),
                existing == null ? PurchaseFormStats.NEW : PurchaseFormStats.EDIT);
        if (!form.reopened()) stats.opened();
        final boolean[] triedSave = form.flag("triedSave", false);
        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        Portfolio.Asset definition = host.asset(coinId);
        Deal deal = existing == null ? null : existing.deal;
        KitFieldState date = form.field("date",
                Portfolio.displayDate(existing == null ? LocalDate.now().toString() : existing.date));
        KitFieldState price = form.field("price", existing == null ? ""
                : Double.toString(deal != null ? deal.price : existing.price));
        KitFieldState qty = form.field("quantity", existing == null ? "" : Double.toString(existing.quantity));
        KitFieldState amount = form.field("paid", existing == null ? ""
                : Double.toString(deal != null ? deal.amount : existing.invested));
        KitFieldState rate = form.field("rate", deal == null ? "" : Double.toString(deal.usdRate));
        // The rate follows CoinGecko's for the currency and the date until it is typed over.
        PurchaseRate rates = new PurchaseRate(activity, host, form, rate, deal != null);
        // The currency the purchase is paid in, kept with the form.
        String[] currency = form.words("currency", 1);
        if (currency[0] == null) currency[0] = deal != null ? deal.currency : USD;
        KitLineText chosen = new KitLineText(), priceLabel = new KitLineText(), paidLabel = new KitLineText();
        KitLineText rateLabel = new KitLineText();
        PurchaseShown rateShown = new PurchaseShown(false);
        // The labels say the currency chosen; the rate's row is there only for one other than USD.
        Runnable relabel = () -> {
            String code = currency[0];
            chosen.setText(code);
            priceLabel.setText(Texts.get(activity, R.string.price_per_one, definition.symbol, code));
            paidLabel.setText(Texts.get(activity, R.string.invested_with_fee, code));
            rateLabel.setText(Texts.get(activity, R.string.deal_rate, code));
            rateShown.show(!USD.equals(code));
        };
        relabel.run();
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
                calculation.setText(sums(currency[0], nominal, FormParts.number(amount), rate));
            } catch (IllegalArgumentException ignored) {
                calculation.setText("");
            }
        };
        price.hear(typed -> recalculate.run());
        qty.hear(typed -> recalculate.run());
        rate.hear(typed -> recalculate.run());
        amount.hear(typed -> {
            if (!programmatic[0]) {
                manual[0] = true;
                recalculate.run();
            }
        });
        PurchaseIcon currencyList = new PurchaseIcon("chevron", text(R.string.choose_deal_currency),
                () -> chooseCurrency(currency[0], code -> {
                    currency[0] = code;
                    relabel.run();
                    rates.follow(code, date);
                    recalculate.run();
                }));
        date.hear(typed -> rates.update(currency[0], date));
        PurchaseIcon fetchRate = new PurchaseIcon("download", text(R.string.fetch_deal_rate),
                () -> rates.follow(currency[0], date));
        List<PurchaseFormLine> rows = Arrays.asList(
                new PurchaseDateRow("calendar", text(R.string.purchase_date),
                        DateFields.boxes(activity, date, LocalDate.now()),
                        new PurchaseIcon("calendar", text(R.string.choose_date), () -> parts.pickDate(date))),
                new PurchaseChoice("globe", text(R.string.deal_currency), chosen, currencyList),
                row("currency", priceLabel, "", price, KitKeyboard.DECIMAL, null),
                row("coins", said(Texts.get(activity, R.string.quantity_of, definition.symbol)), "", qty,
                        KitKeyboard.DECIMAL, null),
                row("fee", paidLabel, "", amount, KitKeyboard.DECIMAL, null),
                new PurchaseShownRow(row("exchange", rateLabel, "", rate, KitKeyboard.DECIMAL, fetchRate),
                        rateShown),
                new PurchaseNote(rates.note, rateShown));
        PurchaseButton follow = new PurchaseButton(text(R.string.use_price_times_quantity), () -> {
            manual[0] = false;
            recalculate.run();
        });
        if (existing != null || form.reopened()) recalculate.run();
        rates.update(currency[0], date);
        KitLineText error = new KitLineText();
        int saveLabel = existing == null ? R.string.add_check : R.string.save_check;
        PurchaseButton save = new PurchaseButton(text(saveLabel), () -> {
            if (!dialog.isShowing()) return;
            if (!session.getAsBoolean()) {
                dialog.dismiss();
                return;
            }
            triedSave[0] = true;
            try {
                String id = existing == null ? FormParts.newId() : existing.id;
                Portfolio.Purchase purchase = typed(id, coinId, currency[0], qty, price, date, amount, rate);
                Portfolio.validate(purchase);
                if (!host.requireLedgerReady()) return;
                host.checkBalances(parts.changedPurchases(purchase, null), host.operations());
                host.savePurchase(purchase);
                stats.saved();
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
        // Closed (not by a recreation: the window then goes without closing the form, which opens again as it was).
        dialog.setOnDismissListener(closed -> {
            Map<String, KitFieldState> fields = new LinkedHashMap<>();
            fields.put(PurchaseFormStats.DATE, date);
            fields.put("price", price);
            fields.put("quantity", qty);
            fields.put("paid", amount);
            if (!USD.equals(currency[0])) fields.put("rate", rate);
            stats.closed(fields, triedSave[0]);
        });
        host.show(dialog);
        form.shown(dialog);
        rates.shownIn(dialog);
        if (window != null) window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    /**
     * The purchase typed, under [id]: in USD as typed, or in [code] as a deal at the rate typed. The numbers are read
     * as the form had them read: the coins, the price, the date, what was paid, then the rate.
     */
    private Portfolio.Purchase typed(String id, String coinId, String code, KitFieldState qty, KitFieldState price,
            KitFieldState date, KitFieldState amount, KitFieldState rate) {
        double coins = FormParts.number(qty), each = FormParts.number(price);
        String day = FormParts.date(date);
        double paid = FormParts.number(amount);
        if (USD.equals(code)) return new Portfolio.Purchase(id, coinId, coins, each, day, paid);
        double usdRate;
        try {
            usdRate = FormParts.number(rate);
        } catch (NumberFormatException noRate) {
            throw new IllegalArgumentException(Texts.get(activity, R.string.enter_deal_rate, code), noRate);
        }
        return new Portfolio.Purchase(id, coinId, coins, day, new Deal(code, each, paid, usdRate));
    }

    /**
     * What the form says under its rows: the price times the coins and the difference from what was paid, in [code];
     * for a currency other than USD, with a rate typed, also what was paid in US dollars at that rate.
     */
    private String sums(String code, double nominal, double actual, KitFieldState rate) {
        if (USD.equals(code)) return Texts.get(activity, R.string.price_times_quantity, parts.money(nominal),
                parts.money(actual - nominal));
        String sums = Texts.get(activity, R.string.price_times_quantity, parts.moneyIn(nominal, code),
                parts.moneyIn(actual - nominal, code));
        double usdRate;
        try {
            usdRate = FormParts.number(rate);
        } catch (NumberFormatException noRate) {
            return sums;
        }
        double usd = actual * usdRate;
        if (!(usdRate > 0) || !Double.isFinite(usd)) return sums;
        return sums + "\n" + Texts.get(activity, R.string.deal_in_usd, parts.moneyIn(usd, USD));
    }

    /**
     * The list of the currencies a purchase can be paid in, [code] checked (none, for a currency not in it): the one
     * tapped is handed to [chosen], and the list closes.
     */
    private void chooseCurrency(String code, Consumer<String> chosen) {
        List<String> codes = currencies(LocalCurrency.of(activity));
        String[] rows = new String[codes.size()];
        for (int i = 0; i < rows.length; i++) rows[i] = currencyRow(codes.get(i));
        host.question().setTitle(text(R.string.deal_currency))
                .setSingleChoiceItems(rows, codes.indexOf(code), (list, which) -> {
                    list.dismiss();
                    chosen.accept(codes.get(which));
                })
                .setNegativeButton(text(R.string.cancel), null).show();
    }

    /**
     * The currencies a purchase can be paid in: USD first, then [local], the currency of the country the phone is in
     * (LocalCurrency; none when null), then the others by code (Deal.CURRENCIES).
     */
    static List<String> currencies(String local) {
        List<String> codes = new ArrayList<>();
        codes.add(USD);
        codes.addAll(Deal.CURRENCIES);
        return LocalCurrency.offered(codes, 1, local);
    }

    /** A currency in the list: «EUR — евро», its code and its name in the app's language, or the code alone. */
    static String currencyRow(String code) {
        String name;
        try {
            name = Currency.getInstance(code).getDisplayName(Texts.locale());
        } catch (IllegalArgumentException unknown) {
            return code;
        }
        return name.equals(code) ? code : code + " — " + name;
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
    private static PurchaseRow row(String icon, KitLineText title, String hint, KitFieldState state,
            KitKeyboard keyboard, PurchaseIcon beside) {
        return new PurchaseRow(icon, title, hint, state, keyboard, beside);
    }

    /** A label that says [text] and never changes. */
    private static KitLineText said(String text) {
        KitLineText label = new KitLineText();
        label.setText(text);
        return label;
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
