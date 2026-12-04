package com.coinfolio.portfolio;

import android.app.AlertDialog;
import android.widget.LinearLayout;

import com.coinfolio.portfolio.data.BalanceHistoryStore;
import com.coinfolio.portfolio.domain.Portfolio;

import java.util.function.BooleanSupplier;

/**
 * «История портфеля» and a coin's history page: the value chart, the refresh button and, when the
 * history on the device is damaged, the way to start it again after the user confirms.
 */
final class HistoryPage {
    /** What the page needs from the activity. */
    interface Host {
        BalanceRecorder recorder();
        Portfolio.Asset asset(String coin);
        /** True while the account that opened a dialog is still the signed-in one. */
        BooleanSupplier session();
        /** The value chart of the portfolio ([coin] null) or of one coin. */
        void addChart(LinearLayout panel, String coin);
        /** The quote status line and «Обновить цены и историю». */
        void addRefresh(LinearLayout panel);
        AlertDialog.Builder dialog();
    }

    private static final String CLEAR_MESSAGE =
            "Локальная история будет удалена безвозвратно. Покупки, комиссии и облачные данные сохранятся.";

    private final ViewKit kit;
    private final Host host;

    HistoryPage(ViewKit kit, Host host) {
        this.kit = kit;
        this.host = host;
    }

    /** The history of the portfolio when [coin] is null, otherwise of the coin. */
    void render(LinearLayout content, String coin) {
        BalanceRecorder recorder = host.recorder();
        BalanceRecorder.AssetHistoryState saved = coin == null ? null : recorder.forAsset(coin);
        if (coin != null && saved == null) return;
        LinearLayout panel = kit.card(content);
        host.addChart(panel, coin);
        if (coin == null && recorder.warning() != null) {
            kit.addText(panel, "Ошибка локальной истории. Запись приостановлена.", 14, kit.negative, false);
            panel.addView(kit.styledButton("Начать историю заново", this::confirmClear, 0, false));
        } else if (saved != null && saved.warning != null) {
            kit.addText(panel, "Ошибка истории актива. Запись приостановлена.", 14, kit.negative, false);
            panel.addView(kit.styledButton("Начать историю актива заново", () -> confirmClear(coin), 0, false));
        }
        host.addRefresh(panel);
    }

    /** Deletes the portfolio's history on the device after the user confirms. */
    private void confirmClear() {
        BooleanSupplier session = host.session();
        BalanceRecorder recorder = host.recorder();
        BalanceHistoryStore store = recorder.portfolioStore();
        if (store == null) return;
        host.dialog().setTitle("Начать историю заново?")
                .setMessage(CLEAR_MESSAGE)
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Начать заново", (d, w) -> {
                    if (session.getAsBoolean()) recorder.clearPortfolio(store);
                }).show();
    }

    /** Deletes the coin's history on the device after the user confirms. */
    private void confirmClear(String coin) {
        BooleanSupplier session = host.session();
        BalanceRecorder recorder = host.recorder();
        BalanceRecorder.AssetHistoryState saved = recorder.forAsset(coin);
        if (saved == null) return;
        Portfolio.Asset definition = host.asset(coin);
        host.dialog().setTitle("Начать историю актива заново?")
                .setMessage("История " + definition.name + " (" + definition.symbol
                        + ") будет удалена безвозвратно. Покупки, комиссии и остальные истории сохранятся.")
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Начать заново", (d, w) -> {
                    if (session.getAsBoolean()) recorder.clearAsset(coin, saved);
                }).show();
    }
}
