package com.coinfolio.portfolio;

import android.app.Activity;
import android.content.DialogInterface;
import android.widget.LinearLayout;

import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.ui.kit.FormPart;
import com.coinfolio.portfolio.ui.kit.KitFieldState;
import com.coinfolio.portfolio.ui.kit.KitFieldWords;
import com.coinfolio.portfolio.ui.kit.KitFormFieldView;
import com.coinfolio.portfolio.ui.kit.KitKeyboard;
import com.coinfolio.portfolio.ui.kit.KitLineText;
import com.coinfolio.portfolio.ui.kit.PageButtonView;
import com.coinfolio.portfolio.ui.kit.KitFormLineView;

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
    private final Activity activity;
    private final ViewKit kit;
    private final OperationForms.Host host;
    private final FormParts parts;

    TradeForms(FormParts parts) {
        this.parts = parts;
        this.activity = parts.activity;
        this.kit = parts.kit;
        this.host = parts.host;
    }

    /** Swap A → B: a sale of A at the deal value and a purchase of B for the same value, saved together. */
    void showSwap(String coinId) {
        if (!parts.canEdit()) return;
        BooleanSupplier session = host.session();
        Portfolio.Asset from = host.asset(coinId);
        Portfolio.Asset[] to = {null};
        LinearLayout box = parts.box();
        kit.addFormNote(box, "Отдаёте " + from.symbol, 19, kit.ink);
        KitFieldState date = new KitFieldState(Portfolio.displayDate(LocalDate.now().toString()));
        kit.field(box, "Дата, ДД-ММ-ГГГГ", date, FormParts.NO_WORDS, KitKeyboard.TEXT);
        KitFieldState given = new KitFieldState("");
        kit.field(box, "Отдано, " + from.symbol, given, FormParts.NO_WORDS, KitKeyboard.DECIMAL);
        PageButtonView target = kit.dialogButton("Выбрать монету, которую получаете", () -> {});
        box.addView(target);
        KitFieldState received = new KitFieldState("");
        KitFormFieldView receivedField = kit.field(box, "Получено монет", received, FormParts.NO_WORDS,
                KitKeyboard.DECIMAL);
        KitFieldState value = new KitFieldState("");
        kit.field(box, "Стоимость сделки, USD", value, FormParts.NO_WORDS, KitKeyboard.DECIMAL);
        KitFormLineView preview = parts.preview(box);
        KitFormLineView error = parts.error(box);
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
                preview.setText("Остаток " + from.symbol + ": " + parts.quantity(h == null ? 0 : h.quantity) + " → "
                        + parts.quantity((h == null ? 0 : h.quantity) - give)
                        + "\nПрибыль по " + from.symbol + " при обмене: " + parts.signedMoney(deal - cost)
                        + (to[0] == null ? "" : "\nСебестоимость " + to[0].symbol + ": " + parts.money(deal)));
            } catch (IllegalArgumentException ex) {
                preview.setText("Укажите количества и стоимость сделки.");
            }
        };
        target.setAction(() -> host.chooseAsset(picked -> {
            to[0] = picked;
            // Set after the form was translated (AccountDialogs), so translated here; the field translates its hint.
            target.setTitle(I18n.tr("Получаете: " + picked.symbol));
            receivedField.reword(new KitFieldWords("Получено, " + picked.symbol, ""));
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
        KitDialog dialog = host.question().setTitle("Обмен " + from.symbol).setView(parts.scroll(box))
                .setNegativeButton("Отмена", null).setPositiveButton("Сохранить", null).create();
        // «Сохранить» checks the form first: the form stays open, saying what is wrong, until it is right.
        dialog.setButtonAction(DialogInterface.BUTTON_POSITIVE, () -> {
            if (!session.getAsBoolean()) {
                dialog.dismiss();
                return;
            }
            if (!host.requireLedgerReady()) return;
            try {
                if (to[0] == null) throw new IllegalArgumentException("Выберите монету, которую получаете.");
                if (to[0].id.equals(coinId)) throw new IllegalArgumentException("Выберите другую монету.");
                double give = FormParts.number(given), get = FormParts.number(received), deal = FormParts.number(value);
                if (!(give > 0) || !(get > 0))
                    throw new IllegalArgumentException("Количества должны быть больше нуля.");
                if (!(deal >= 0)) throw new IllegalArgumentException("Укажите стоимость сделки.");
                String id = "swap_" + FormParts.newId().replace("-", "");
                String when = FormParts.date(date);
                Portfolio.BalanceOperation out = Portfolio.BalanceOperation.sale(id, coinId, give, deal / give, deal,
                        when, "на " + to[0].symbol);
                Portfolio.Purchase in = new Portfolio.Purchase(id, to[0].id, get, deal / get, when, deal);
                Portfolio.validate(out);
                Portfolio.validate(in);
                host.checkBalances(parts.changedPurchases(in, null), parts.changedOperations(out, null));
                host.saveSwap(in, out);
                dialog.dismiss();
            } catch (IllegalArgumentException ex) {
                error.setText(ex instanceof NumberFormatException ? "Проверьте числа." : ex.getMessage());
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
                parts.field("Дата, ДД-ММ-ГГГГ", date, KitKeyboard.TEXT),
                parts.field("Получено, " + definition.symbol, amount, KitKeyboard.DECIMAL),
                parts.field("Цена за 1 " + definition.symbol + " в день начисления, USD", price, KitKeyboard.DECIMAL),
                parts.field("Источник (стейкинг, Earn, аирдроп)", note, KitKeyboard.TEXT),
                parts.preview(preview), parts.error(error));
        Runnable update = () -> {
            try {
                preview.setText("Доход: " + parts.money(FormParts.number(amount) * FormParts.number(price))
                        + "\nЭто же — себестоимость полученных монет.");
            } catch (IllegalArgumentException ex) {
                preview.setText("Укажите количество и цену.");
            }
        };
        amount.hear(typed -> update.run());
        price.hear(typed -> update.run());
        update.run();
        KitDialog dialog = host.question()
                .setTitle(existing == null ? "Начисление " + definition.symbol : "Изменить начисление")
                .setView(parts.column(form)).setNegativeButton("Отмена", null)
                .setPositiveButton("Сохранить", null).create();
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
                error.setText(ex instanceof NumberFormatException ? "Проверьте количество и цену." : ex.getMessage());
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
                parts.field("Дата, ДД-ММ-ГГГГ", date, KitKeyboard.TEXT),
                parts.button("Выбрать дату", () -> parts.pickDate(date)),
                parts.field("Продано, " + definition.symbol, amount, KitKeyboard.DECIMAL),
                parts.field("Цена за 1 " + definition.symbol + ", USD", price, KitKeyboard.DECIMAL),
                parts.field("Получено на счёт, USD (после комиссии биржи)", received, KitKeyboard.DECIMAL),
                parts.field("Комментарий", note, KitKeyboard.TEXT), parts.preview(preview), parts.error(error));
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
                preview.setText("Остаток: " + parts.quantity(held) + " → " + parts.quantity(held - sold) + " "
                        + definition.symbol
                        + "\nСебестоимость проданного: " + parts.money(cost) + " (по средней цене)"
                        + "\nПрибыль по сделке: " + parts.signedMoney(proceeds - cost));
            } catch (IllegalArgumentException ex) {
                preview.setText("Укажите количество, цену и полученную сумму.");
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
                .setTitle(existing == null ? "Продажа " + definition.symbol : "Изменить продажу")
                .setView(parts.column(form)).setNegativeButton("Отмена", null)
                .setPositiveButton("Сохранить", null).create();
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
                    throw new IllegalArgumentException("Количество проданных монет должно быть больше нуля.");
                String id = existing == null ? FormParts.newId() : existing.id;
                Portfolio.BalanceOperation o = Portfolio.BalanceOperation.sale(id, coinId, sold, unit, proceeds,
                        FormParts.date(date), note.getText().trim());
                Portfolio.validate(o);
                host.checkBalances(host.purchases(), parts.changedOperations(o, null));
                host.saveOperation(o);
                dialog.dismiss();
            } catch (IllegalArgumentException ex) {
                error.setText(ex instanceof NumberFormatException
                        ? "Проверьте числа: количество, цену и сумму." : ex.getMessage());
            }
        });
        host.showForm(dialog);
    }
}
