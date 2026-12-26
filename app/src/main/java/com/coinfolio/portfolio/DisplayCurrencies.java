package com.coinfolio.portfolio;

import android.content.Context;

import com.coinfolio.portfolio.domain.Deal;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The currencies amounts can be shown in, and the list to choose one from: USD, BTC and ETH first, then the currency
 * of the country the phone is in (LocalCurrency), then every other currency a purchase can be paid in, by code
 * (Deal.CURRENCIES); each row says the code and the currency's name.
 */
final class DisplayCurrencies {
    private DisplayCurrencies() {}

    /** USD and the two coins, which every list starts with whatever the country. */
    private static final List<String> FIRST = List.of("USD", "BTC", "ETH");

    /** USD, BTC, ETH, then [local] (none when null), then the other currencies of a deal by code. */
    static List<String> codes(String local) {
        List<String> codes = new ArrayList<>(FIRST);
        codes.addAll(Deal.CURRENCIES);
        return LocalCurrency.offered(codes, FIRST.size(), local);
    }

    /**
     * A row of the list: «BTC — биткоин», «ETH — эфириум», «EUR — евро» (the name in the app's language), or the
     * code alone.
     */
    static String row(Context context, String code) {
        if ("BTC".equals(code)) return code + " — " + Texts.get(context, R.string.bitcoin_name);
        if ("ETH".equals(code)) return code + " — " + Texts.get(context, R.string.ethereum_name);
        return PurchaseForm.currencyRow(code);
    }

    /**
     * Shows the list in a dialog made by [question], [current] checked (none, for a code not in it): the currency
     * tapped is handed to [chosen], and the list closes; «Отмена» closes it with nothing chosen.
     */
    static void choose(KitDialog.Builder question, Context context, String current, Consumer<String> chosen) {
        List<String> codes = codes(LocalCurrency.of(context));
        String[] rows = new String[codes.size()];
        for (int i = 0; i < rows.length; i++) rows[i] = row(context, codes.get(i));
        question.setTitle(Texts.get(context, R.string.display_currency))
                .setSingleChoiceItems(rows, codes.indexOf(current), (list, which) -> {
                    list.dismiss();
                    chosen.accept(codes.get(which));
                })
                .setNegativeButton(Texts.get(context, R.string.cancel), null).show();
    }
}
