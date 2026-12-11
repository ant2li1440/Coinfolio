package com.coinfolio.portfolio;

import android.content.Context;

import com.coinfolio.portfolio.data.BalanceHistoryStore;
import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.ui.kit.ButtonLabel;
import com.coinfolio.portfolio.ui.kit.PageAction;
import com.coinfolio.portfolio.ui.kit.PagePart;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * «История портфеля» and a coin's history page: the value chart, the refresh button and, when the
 * history on the device is damaged, the way to start it again after the user confirms; all of it in the history
 * panel (HistoryPanel), a part of the page drawn as one Compose view.
 */
final class HistoryPage {
    /** What the page needs from the activity. */
    interface Host {
        BalanceRecorder recorder();
        Portfolio.Asset asset(String coin);
        /** True while the account that opened a dialog is still the signed-in one. */
        BooleanSupplier session();
        /**
         * The value chart of the portfolio ([coin] null) or of one coin in its card, with the lines [after] it in
         * the card (HistoryCharts.card), as a part of the page [top] dp under what is over it.
         */
        PagePart history(String coin, List<HistoryStatus> after, int top);
        /** The quote status line and «Обновить цены и историю». */
        HistoryStatus refresh();
        /** A question (a title, a text and buttons), drawn by Compose (AccountDialogs.question). */
        KitDialog.Builder question();
    }

    private final Context context;
    private final ViewKit kit;
    private final Host host;

    HistoryPage(Context context, ViewKit kit, Host host) {
        this.context = context;
        this.kit = kit;
        this.host = host;
    }

    private String text(int id) {
        return Texts.get(context, id);
    }

    /**
     * The history of the portfolio when [coin] is null, otherwise of the coin, as a part of the page under its
     * heading; null for a coin without a history on the device (nothing is shown under the heading).
     */
    PagePart part(String coin) {
        BalanceRecorder recorder = host.recorder();
        BalanceRecorder.AssetHistoryState saved = coin == null ? null : recorder.forAsset(coin);
        if (coin != null && saved == null) return null;
        List<HistoryStatus> after = new ArrayList<>();
        if (coin == null && recorder.warning() != null) {
            after.add(warning(text(R.string.local_history_error), text(R.string.restart_history),
                    this::confirmClear));
        } else if (saved != null && saved.warning != null) {
            after.add(warning(text(R.string.asset_history_error), text(R.string.restart_asset_history),
                    () -> confirmClear(coin)));
        }
        after.add(host.refresh());
        return host.history(coin, after, 12);
    }

    /** The warning that the history on the device is damaged, and the button that starts it again. */
    private HistoryStatus warning(String text, String button, Runnable start) {
        HistoryStatus lines = new HistoryStatus(kit.motion());
        lines.note(text, 14, kit.tone(kit.negative));
        lines.button(new PageAction(new ButtonLabel(button, null), kit.pageButtonLook(0), true, start));
        return lines;
    }

    /** Deletes the portfolio's history on the device after the user confirms. */
    private void confirmClear() {
        BooleanSupplier session = host.session();
        BalanceRecorder recorder = host.recorder();
        BalanceHistoryStore store = recorder.portfolioStore();
        if (store == null) return;
        host.question().setTitle(text(R.string.restart_history_question))
                .setMessage(text(R.string.restart_history_message))
                .setNegativeButton(text(R.string.cancel), null)
                .setPositiveButton(text(R.string.restart), (d, w) -> {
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
        host.question().setTitle(text(R.string.restart_asset_history_question))
                .setMessage(Texts.get(context, R.string.restart_asset_history_message, definition.name,
                        definition.symbol))
                .setNegativeButton(text(R.string.cancel), null)
                .setPositiveButton(text(R.string.restart), (d, w) -> {
                    if (session.getAsBoolean()) recorder.clearAsset(coin, saved);
                }).show();
    }
}
