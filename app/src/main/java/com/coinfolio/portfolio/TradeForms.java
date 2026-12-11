package com.coinfolio.portfolio;

import android.content.DialogInterface;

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
import java.util.function.BooleanSupplier;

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
        KitFieldState date = new KitFieldState(Portfolio.displayDate(LocalDate.now().toString()));
        KitFieldState given = new KitFieldState("");
        FormButton target = new FormButton(text(R.string.choose_received_coin), false, () -> {});
        KitFieldState received = new KitFieldState("");
        FormWords receivedWords = new FormWords(FormParts.NO_WORDS);
        KitFieldState value = new KitFieldState("");
        KitLineText preview = new KitLineText();
        KitLineText error = new KitLineText();
        List<FormPart> form = Arrays.asList(parts.note(text(R.string.you_give, from.symbol), 19),
                parts.field(text(R.string.date_field), date, KitKeyboard.TEXT),
                parts.field(text(R.string.given_of, from.symbol), given, KitKeyboard.DECIMAL), parts.button(target),
                parts.field(text(R.string.coins_received), received, receivedWords, KitKeyboard.DECIMAL),
                parts.field(text(R.string.trade_value), value, KitKeyboard.DECIMAL), parts.preview(preview),
                parts.error(error));
        boolean[] valueEdited = {false}, filling = {false};
        Runnable update = () -> {
            try {
                double give = FormParts.number(given);
                Double quote = host.quote(coinId);
                if (!valueEdited[0] && quote != null && Double.isFinite(give * quote)) {
                    filling[0] = true;
                    value.fill(String.format(Locale.ROOT, "%.2f", give * quote));
                    filling[0] = false;
                }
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
        target.setAction(() -> host.chooseAsset(picked -> {
            to[0] = picked;
            // The button and the field translate what they say as they draw it.
            target.setTitle(text(R.string.you_receive, picked.symbol));
            receivedWords.reword(new KitFieldWords(text(R.string.received_of, picked.symbol), ""));
            update.run();
        }));
        given.hear(typed -> update.run());
        received.hear(typed -> update.run());
        // A value the form fills itself is not an edit, and re-running the preview from it would loop.
        value.hear(typed -> {
            if (filling[0]) return;
            valueEdited[0] = true;
            update.run();
        });
        update.run();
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
                double give = FormParts.number(given), get = FormParts.number(received), deal = FormParts.number(value);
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
        host.showForm(dialog);
    }

    /** Income: staking, earn, airdrop. The coins' value at receipt is their cost basis and is income. */
    void showIncome(Portfolio.BalanceOperation existing, String coinId) {
        if (!parts.canEdit()) return;
        BooleanSupplier session = host.session();
        Portfolio.Asset definition = host.asset(coinId);
        Double quote = host.quote(coinId);
        KitFieldState date = new KitFieldState(
                Portfolio.displayDate(existing == null ? LocalDate.now().toString() : existing.date));
        KitFieldState amount = new KitFieldState(existing == null ? "" : Double.toString(existing.quantity));
        KitFieldState price = new KitFieldState(FormParts.defaultPrice(existing, quote));
        KitFieldState note = new KitFieldState(existing == null ? "" : existing.note);
        KitLineText preview = new KitLineText();
        KitLineText error = new KitLineText();
        List<FormPart> form = Arrays.asList(parts.coin(definition, 17),
                parts.field(text(R.string.date_field), date, KitKeyboard.TEXT),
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
    }

    /** Sale form: quantity, price, USD actually received (after the exchange fee), date and note. */
    void showSale(Portfolio.BalanceOperation existing, String coinId) {
        if (!parts.canEdit()) return;
        BooleanSupplier session = host.session();
        Portfolio.Asset definition = host.asset(coinId);
        KitFieldState date = new KitFieldState(
                Portfolio.displayDate(existing == null ? LocalDate.now().toString() : existing.date));
        Double quote = host.quote(coinId);
        KitFieldState amount = new KitFieldState(existing == null ? "" : Double.toString(existing.soldQuantity()));
        KitFieldState price = new KitFieldState(FormParts.defaultPrice(existing, quote));
        KitFieldState received = new KitFieldState(existing == null ? "" : Double.toString(existing.proceeds));
        KitFieldState note = new KitFieldState(existing == null ? "" : existing.note);
        KitLineText preview = new KitLineText();
        KitLineText error = new KitLineText();
        List<FormPart> form = Arrays.asList(parts.coin(definition, 17),
                parts.field(text(R.string.date_field), date, KitKeyboard.TEXT),
                parts.button(text(R.string.choose_date), () -> parts.pickDate(date)),
                parts.field(text(R.string.sold_of, definition.symbol), amount, KitKeyboard.DECIMAL),
                parts.field(text(R.string.price_per_one_usd, definition.symbol), price, KitKeyboard.DECIMAL),
                parts.field(text(R.string.received_to_account), received, KitKeyboard.DECIMAL),
                parts.field(text(R.string.comment), note, KitKeyboard.TEXT), parts.preview(preview),
                parts.error(error));
        boolean[] receivedEdited = {existing != null};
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
    }
}
