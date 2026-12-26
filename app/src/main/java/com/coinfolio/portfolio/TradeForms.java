package com.coinfolio.portfolio;

import android.content.DialogInterface;
import android.os.Bundle;

import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.ui.kit.FormButton;
import com.coinfolio.portfolio.ui.kit.FormPart;
import com.coinfolio.portfolio.ui.kit.FormWords;
import com.coinfolio.portfolio.ui.kit.KitFieldState;
import com.coinfolio.portfolio.ui.kit.KitFieldWords;
import com.coinfolio.portfolio.ui.kit.KitKeyboard;
import com.coinfolio.portfolio.ui.kit.KitLineText;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * The forms for coins leaving or arriving without a purchase: sale (with the average-cost
 * result), swap (a sale and a purchase sharing one id) and income (staking, earn, airdrop).
 */
final class TradeForms {
    /**
     * What a swap's sale keeps as its note before the received coin's ticker ("на ETH"): written to the cloud, so
     * the same in every language.
     */
    private static final String SWAP_NOTE = "на ";

    /** The sale form in FormMemory. */
    static final String SALE = "sale";
    /** The income form in FormMemory. */
    static final String INCOME = "income";
    /** The swap form in FormMemory. */
    static final String SWAP = "swap";

    private final OperationForms.Host host;
    private final FormParts parts;

    TradeForms(FormParts parts) {
        this.parts = parts;
        this.host = parts.host;
    }

    private String text(int id) {
        return Texts.get(parts.activity, id);
    }

    private String text(int id, Object... args) {
        return Texts.get(parts.activity, id, args);
    }

    /** Swap A → B: a sale of A at the deal value and a purchase of B for the same value, saved together. */
    void showSwap(String coinId) {
        if (!parts.canEdit()) return;
        BooleanSupplier session = host.session();
        Portfolio.Asset from = host.asset(coinId);
        Portfolio.Asset[] to = {null};
        FormMemory.Form kept = host.forms().open(SWAP, args(coinId, null));
        KitFieldState date = kept.field("date", Portfolio.displayDate(LocalDate.now().toString()));
        KitFieldState given = kept.field("given", "");
        FormButton target = new FormButton(text(R.string.choose_received_coin), false, () -> {});
        KitFieldState price = kept.field("price", "");
        SwapPrice prices = new SwapPrice(parts.activity, host);
        KitFieldState received = kept.field("received", "");
        FormWords receivedWords = new FormWords(FormParts.NO_WORDS);
        KitFieldState value = kept.field("value", "");
        KitLineText preview = new KitLineText();
        KitLineText error = new KitLineText();
        List<FormPart> form = Arrays.asList(parts.note(text(R.string.you_give, from.symbol), 19),
                parts.field(text(R.string.date_field), date, KitKeyboard.DATE),
                parts.field(text(R.string.given_of, from.symbol), given, KitKeyboard.DECIMAL), parts.button(target),
                parts.field(text(R.string.swap_price), price, KitKeyboard.DECIMAL), parts.hint(prices.note),
                parts.field(text(R.string.coins_received), received, receivedWords, KitKeyboard.DECIMAL),
                parts.field(text(R.string.trade_value), value, KitKeyboard.DECIMAL), parts.preview(preview),
                parts.error(error));
        // Whether the deal's value is typed over, and no longer follows the coins given at today's price.
        boolean[] valueEdited = kept.flag("valueTypedOver", false), filling = {false};
        // Which of the received coin's price and quantity is typed: the other is worked out from it and the value.
        boolean[] priceEdited = kept.flag("priceTypedOver", false);
        boolean[] receivedEdited = kept.flag("receivedTypedOver", false);
        // The coin received: its id, ticker, name and sign, kept with the form.
        String[] chosen = kept.words("receivedCoin", 4);
        // Fills a field in the form's name (not an edit); says whether that changed what it holds.
        BiPredicate<KitFieldState, String> put = (field, filled) -> {
            if (field.getText().equals(filled)) return false;
            filling[0] = true;
            try {
                field.fill(filled);
            } finally {
                filling[0] = false;
            }
            return true;
        };
        Runnable[] update = {null};
        // The received coin's price and quantity: the one not typed follows the other and the deal's value.
        Runnable link = () -> {
            double deal = SwapPrice.number(value);
            if (receivedEdited[0]) {
                prices.ofDeal();
                put.test(price, SwapPrice.digits(deal / SwapPrice.number(received)));
                return;
            }
            if (priceEdited[0]) prices.typed();
            else if (to[0] == null) prices.needsCoin();
            else prices.follow(to[0], date, found -> {
                if (put.test(price, found)) update[0].run();
            });
            put.test(received, SwapPrice.coins(deal, SwapPrice.number(price)));
        };
        update[0] = () -> {
            double typedGive = SwapPrice.number(given);
            Double quote = host.quote(coinId);
            if (!valueEdited[0] && quote != null && Double.isFinite(typedGive * quote)) {
                filling[0] = true;
                value.fill(String.format(Locale.ROOT, "%.2f", typedGive * quote));
                filling[0] = false;
            }
            link.run();
            try {
                double give = FormParts.number(given);
                double deal = FormParts.number(value);
                Portfolio.Holding h = host.holding(coinId);
                double cost = h == null || !(h.quantity > 0) ? 0 : h.cost * Math.min(1, give / h.quantity);
                double held = h == null ? 0 : h.quantity;
                preview.setText(text(R.string.swap_preview, from.symbol, parts.quantity(held),
                        parts.quantity(held - give), parts.signedMoney(deal - cost))
                        + (to[0] == null ? "" : text(R.string.swap_preview_cost, to[0].symbol, parts.money(deal))));
            } catch (IllegalArgumentException ex) {
                preview.setText(text(R.string.enter_quantities_and_value));
            }
        };
        Consumer<Portfolio.Asset> receive = picked -> {
            to[0] = picked;
            chosen[0] = picked.id;
            chosen[1] = picked.symbol;
            chosen[2] = picked.name;
            chosen[3] = picked.glyph;
            target.setTitle(text(R.string.you_receive, picked.symbol));
            receivedWords.reword(new KitFieldWords(text(R.string.received_of, picked.symbol), ""));
            update[0].run();
        };
        target.setAction(() -> host.chooseAsset(receive));
        // Chosen before a recreation: the form opens again with it.
        if (Portfolio.validCoinId(chosen[0])) {
            receive.accept(new Portfolio.Asset(chosen[0], chosen[1], chosen[2], chosen[3]));
        }
        date.hear(typed -> update[0].run());
        given.hear(typed -> update[0].run());
        // What the form fills itself is not an edit, and re-running the preview from it would loop.
        price.hear(typed -> {
            if (filling[0]) return;
            priceEdited[0] = !typed.isEmpty();
            if (priceEdited[0]) receivedEdited[0] = false;
            update[0].run();
        });
        received.hear(typed -> {
            if (filling[0]) return;
            receivedEdited[0] = !typed.isEmpty();
            if (receivedEdited[0]) priceEdited[0] = false;
            update[0].run();
        });
        value.hear(typed -> {
            if (filling[0]) return;
            valueEdited[0] = true;
            update[0].run();
        });
        update[0].run();
        KitDialog dialog = host.question().setTitle(text(R.string.swap_of, from.symbol)).setForm(parts.column(form))
                .setNegativeButton(text(R.string.cancel), null).setPositiveButton(text(R.string.save), null).create();
        // «Сохранить» checks the form first: the form stays open, saying what is wrong, until it is right.
        dialog.setButtonAction(DialogInterface.BUTTON_POSITIVE, () -> {
            if (!session.getAsBoolean()) {
                dialog.dismiss();
                return;
            }
            if (!host.requireLedgerReady()) return;
            try {
                if (to[0] == null) throw new IllegalArgumentException(text(R.string.choose_received_coin_error));
                if (to[0].id.equals(coinId)) throw new IllegalArgumentException(text(R.string.choose_other_coin));
                double give = parts.need(given, text(R.string.enter_given_of, from.symbol));
                double get = parts.need(received, text(R.string.enter_received_of, to[0].symbol));
                double deal = parts.need(value, text(R.string.enter_trade_value));
                if (!(give > 0) || !(get > 0))
                    throw new IllegalArgumentException(text(R.string.quantities_above_zero));
                if (!(deal >= 0)) throw new IllegalArgumentException(text(R.string.enter_trade_value));
                String id = "swap_" + FormParts.newId().replace("-", "");
                String when = FormParts.date(date);
                Portfolio.BalanceOperation out = Portfolio.BalanceOperation.sale(id, coinId, give, deal / give, deal,
                        when, SWAP_NOTE + to[0].symbol);
                Portfolio.Purchase in = new Portfolio.Purchase(id, to[0].id, get, deal / get, when, deal);
                Portfolio.validate(out);
                Portfolio.validate(in);
                host.checkBalances(parts.changedPurchases(in, null), parts.changedOperations(out, null));
                host.saveSwap(in, out);
                dialog.dismiss();
            } catch (IllegalArgumentException ex) {
                error.setText(ex instanceof NumberFormatException ? text(R.string.check_numbers) : ex.getMessage());
            }
        });
        prices.shownIn(dialog);
        host.showForm(dialog);
        kept.shown(dialog);
    }

    /** Income: staking, earn, airdrop. The coins' value at receipt is their cost basis and is income. */
    void showIncome(Portfolio.BalanceOperation existing, String coinId) {
        if (!parts.canEdit()) return;
        BooleanSupplier session = host.session();
        Portfolio.Asset definition = host.asset(coinId);
        Double quote = host.quote(coinId);
        FormMemory.Form kept = host.forms().open(INCOME, args(coinId, existing));
        KitFieldState date = kept.field("date",
                Portfolio.displayDate(existing == null ? LocalDate.now().toString() : existing.date));
        KitFieldState amount = kept.field("quantity", existing == null ? "" : Double.toString(existing.quantity));
        KitFieldState price = kept.field("price", FormParts.defaultPrice(existing, quote));
        KitFieldState note = kept.field("note", existing == null ? "" : existing.note);
        KitLineText preview = new KitLineText();
        KitLineText error = new KitLineText();
        List<FormPart> form = Arrays.asList(parts.coin(definition, 17),
                parts.field(text(R.string.date_field), date, KitKeyboard.DATE),
                parts.field(text(R.string.received_of, definition.symbol), amount, KitKeyboard.DECIMAL),
                parts.field(text(R.string.price_on_income_day, definition.symbol), price, KitKeyboard.DECIMAL),
                parts.field(text(R.string.income_source), note, KitKeyboard.TEXT),
                parts.preview(preview), parts.error(error));
        Runnable update = () -> {
            try {
                preview.setText(text(R.string.income_preview,
                        parts.money(FormParts.number(amount) * FormParts.number(price))));
            } catch (IllegalArgumentException ex) {
                preview.setText(text(R.string.enter_quantity_and_price));
            }
        };
        amount.hear(typed -> update.run());
        price.hear(typed -> update.run());
        update.run();
        KitDialog dialog = host.question()
                .setTitle(existing == null ? text(R.string.income_of, definition.symbol) : text(R.string.edit_income))
                .setForm(parts.column(form)).setNegativeButton(text(R.string.cancel), null)
                .setPositiveButton(text(R.string.save), null).create();
        // «Сохранить» checks the form first: the form stays open, saying what is wrong, until it is right.
        dialog.setButtonAction(DialogInterface.BUTTON_POSITIVE, () -> {
            if (!session.getAsBoolean()) {
                dialog.dismiss();
                return;
            }
            if (!host.requireLedgerReady()) return;
            try {
                double q = FormParts.number(amount), unit = FormParts.number(price);
                String id = existing == null ? FormParts.newId() : existing.id;
                Portfolio.BalanceOperation o = Portfolio.BalanceOperation.income(id, coinId, q, unit, q * unit,
                        FormParts.date(date), note.getText().trim());
                Portfolio.validate(o);
                host.checkBalances(host.purchases(), parts.changedOperations(o, null));
                host.saveOperation(o);
                dialog.dismiss();
            } catch (IllegalArgumentException ex) {
                error.setText(ex instanceof NumberFormatException ? text(R.string.check_quantity_and_price)
                        : ex.getMessage());
            }
        });
        host.showForm(dialog);
        kept.shown(dialog);
    }

    /** Sale form: quantity, price, USD actually received (after the exchange fee), date and note. */
    void showSale(Portfolio.BalanceOperation existing, String coinId) {
        if (!parts.canEdit()) return;
        BooleanSupplier session = host.session();
        Portfolio.Asset definition = host.asset(coinId);
        FormMemory.Form kept = host.forms().open(SALE, args(coinId, existing));
        KitFieldState date = kept.field("date",
                Portfolio.displayDate(existing == null ? LocalDate.now().toString() : existing.date));
        Double quote = host.quote(coinId);
        KitFieldState amount = kept.field("quantity", existing == null ? "" : Double.toString(existing.soldQuantity()));
        KitFieldState price = kept.field("price", FormParts.defaultPrice(existing, quote));
        KitFieldState received = kept.field("received", existing == null ? "" : Double.toString(existing.proceeds));
        KitFieldState note = kept.field("note", existing == null ? "" : existing.note);
        KitLineText preview = new KitLineText();
        KitLineText error = new KitLineText();
        List<FormPart> form = Arrays.asList(parts.coin(definition, 17),
                parts.field(text(R.string.date_field), date, KitKeyboard.DATE),
                parts.button(text(R.string.choose_date), () -> parts.pickDate(date)),
                parts.field(text(R.string.sold_of, definition.symbol), amount, KitKeyboard.DECIMAL),
                parts.field(text(R.string.price_per_one_usd, definition.symbol), price, KitKeyboard.DECIMAL),
                parts.field(text(R.string.received_to_account), received, KitKeyboard.DECIMAL),
                parts.field(text(R.string.comment), note, KitKeyboard.TEXT), parts.preview(preview),
                parts.error(error));
        // Whether what was received is typed over, and no longer follows the coins sold times the price.
        boolean[] receivedEdited = kept.flag("receivedTypedOver", existing != null);
        boolean[] filling = {false};
        Runnable updatePreview = () -> {
            try {
                double sold = FormParts.number(amount), unit = FormParts.number(price);
                if (!receivedEdited[0] && Double.isFinite(sold * unit)) {
                    filling[0] = true;
                    received.fill(Formats.getRounded() ? String.format(Locale.ROOT, "%.0f", sold * unit)
                            : String.format(Locale.ROOT, "%.2f", sold * unit));
                    filling[0] = false;
                }
                double proceeds = FormParts.number(received);
                Portfolio.Holding before = host.holding(coinId);
                double held = before == null ? 0 : before.quantity + (existing == null ? 0 : existing.soldQuantity());
                double basis = before == null ? 0 : before.cost;
                if (existing != null && held > 0) {
                    // Editing: approximate the basis before this sale.
                    double average = before.quantity > 0 ? before.cost / before.quantity : 0;
                    basis = before.cost + existing.soldQuantity() * average;
                }
                double cost = held > 0 ? basis * Math.min(1, sold / held) : 0;
                preview.setText(text(R.string.sale_preview, parts.quantity(held), parts.quantity(held - sold),
                        definition.symbol, parts.money(cost), parts.signedMoney(proceeds - cost)));
            } catch (IllegalArgumentException ex) {
                preview.setText(text(R.string.enter_quantity_price_received));
            }
        };
        amount.hear(typed -> updatePreview.run());
        price.hear(typed -> updatePreview.run());
        // A value the form fills itself is not an edit, and re-running the preview from it would loop.
        received.hear(typed -> {
            if (filling[0]) return;
            receivedEdited[0] = true;
            updatePreview.run();
        });
        updatePreview.run();
        KitDialog dialog = host.question()
                .setTitle(existing == null ? text(R.string.sale_of, definition.symbol) : text(R.string.edit_sale))
                .setForm(parts.column(form)).setNegativeButton(text(R.string.cancel), null)
                .setPositiveButton(text(R.string.save), null).create();
        // «Сохранить» checks the form first: the form stays open, saying what is wrong, until it is right.
        dialog.setButtonAction(DialogInterface.BUTTON_POSITIVE, () -> {
            if (!session.getAsBoolean()) {
                dialog.dismiss();
                return;
            }
            if (!host.requireLedgerReady()) return;
            try {
                double sold = FormParts.number(amount), unit = FormParts.number(price);
                double proceeds = FormParts.number(received);
                if (!(sold > 0))
                    throw new IllegalArgumentException(text(R.string.sold_above_zero));
                String id = existing == null ? FormParts.newId() : existing.id;
                Portfolio.BalanceOperation o = Portfolio.BalanceOperation.sale(id, coinId, sold, unit, proceeds,
                        FormParts.date(date), note.getText().trim());
                Portfolio.validate(o);
                host.checkBalances(host.purchases(), parts.changedOperations(o, null));
                host.saveOperation(o);
                dialog.dismiss();
            } catch (IllegalArgumentException ex) {
                error.setText(ex instanceof NumberFormatException
                        ? text(R.string.check_sale_numbers) : ex.getMessage());
            }
        });
        host.showForm(dialog);
        kept.shown(dialog);
    }

    /** What opens a form of [coinId] again (FormMemory): the coin, and the operation it edits if any. */
    private static Bundle args(String coinId, Portfolio.BalanceOperation existing) {
        Bundle args = new Bundle();
        args.putString("coin", coinId);
        if (existing != null) args.putString("operation", existing.id);
        return args;
    }

    /**
     * Opens the form [kind] kept before a recreation (FormMemory) again, for what [args] says: the sale or income it
     * edited (none if it was deleted since, on another device), or a new one, or a swap, of the coin.
     */
    void reopen(String kind, Bundle args) {
        String coinId = args.getString("coin"), id = args.getString("operation");
        if (coinId == null) return;
        Portfolio.BalanceOperation existing = parts.operation(id);
        if (id != null && existing == null) return;
        if (SALE.equals(kind)) showSale(existing, coinId);
        else if (INCOME.equals(kind)) showIncome(existing, coinId);
        else if (SWAP.equals(kind)) showSwap(coinId);
    }
}
