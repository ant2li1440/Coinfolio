package com.coinfolio.portfolio;

import android.content.Context;
import android.view.View;

import com.coinfolio.portfolio.data.CoinGeckoClient;
import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.domain.QuoteRefreshPolicy;
import com.coinfolio.portfolio.ui.kit.ButtonLabel;
import com.coinfolio.portfolio.ui.kit.FormButton;
import com.coinfolio.portfolio.ui.kit.FormColumnView;
import com.coinfolio.portfolio.ui.kit.FormEdges;
import com.coinfolio.portfolio.ui.kit.FormPart;
import com.coinfolio.portfolio.ui.kit.FormSwitch;
import com.coinfolio.portfolio.ui.kit.FormTint;
import com.coinfolio.portfolio.ui.kit.FormTone;
import com.coinfolio.portfolio.ui.kit.KitForm;
import com.coinfolio.portfolio.ui.kit.KitFormControls;
import com.coinfolio.portfolio.ui.kit.KitLineText;
import com.coinfolio.portfolio.ui.kit.PageAction;
import com.coinfolio.portfolio.ui.quotes.QuotesViewModel;

import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * Current quotes as the screens use them: the refresh of the coins in the ledger, the status line
 * («Цены: …», «Цены устарели», an error), the refresh button and the «Данные и источники» dialog
 * with automatic refresh and its interval. The prices themselves live in [QuotesViewModel].
 */
final class QuoteControls {
    /** What the quote controls need from the activity. */
    interface Host {
        QuotesViewModel model();
        /** The activity is in the foreground and not destroyed. */
        boolean active();
        /** True when purchases, assets and operations are loaded without errors. */
        boolean ledgerReady();
        boolean amountsHidden();
        List<Portfolio.Purchase> purchases();
        List<Portfolio.BalanceOperation> operations();
        /** True while the account that started a refresh is still the signed-in one. */
        BooleanSupplier session();
        /** Fiat rates arrived with the quotes. */
        void saveFiat(Map<String, Double> rates);
        /** The quotes changed: the figures must be calculated anew. */
        void quotesChanged();
        /** Coins of the ledger without a quote, after the new quotes. */
        List<String> missingQuotes();
        String symbols(List<String> ids);
        /** Records the values just priced in the local history. */
        void saveFresh(Map<String, Double> prices, Set<String> requested, long at);
        /** New prices are on screen; [changed]: they differ from the previous ones. */
        void shown(boolean changed);
        /** The cached quotes were taken: redraw. */
        void render();
        /** Retries the price history download after a manual refresh. */
        void retryHistory();
        void openHistory();
        void saveAuto(boolean on);
        void saveMinutes(int minutes);
        KitDialog.Builder question();
    }

    private final Context context;
    private final ViewKit kit;
    private final Host host;
    /** The status line and its button at the end of the history panel; null without one on screen. */
    private HistoryStatus priceLines;
    private KitLineText dialogPriceStatus;

    QuoteControls(Context context, ViewKit kit, Host host) {
        this.context = context;
        this.kit = kit;
        this.host = host;
    }

    /** The screen is rebuilt: the previous status line and button are gone. */
    void forget() {
        priceLines = null;
    }

    /** The coins of the ledger, in the order they first appear. */
    private Set<String> ids() {
        Set<String> ids = new LinkedHashSet<>();
        for (Portfolio.Purchase p : host.purchases()) ids.add(p.coin);
        for (Portfolio.BalanceOperation o : host.operations()) ids.add(o.coin);
        return ids;
    }

    /** Reads the quotes saved on the device, then asks for fresh ones. */
    void loadCache() {
        host.model().loadCache(host.session(), taken -> {
            if (taken) {
                host.quotesChanged();
                host.render();
            }
            load();
        });
    }

    /** A refresh the user did not ask for: it respects the automatic interval. */
    void load() {
        refresh(false);
    }

    /** Asks for the quotes of the ledger's coins; [manual] when the user asked. */
    void refresh(boolean manual) {
        if (!host.active() || !host.ledgerReady()) return;
        QuotesViewModel q = host.model();
        if (q.getBusy() || q.getCachePending()) return;
        Set<String> ids = ids();
        BooleanSupplier session = host.session();
        boolean started = q.refresh(manual, ids, this::load, result -> {
            if (result.getFiat() != null) host.saveFiat(result.getFiat());
            if (!session.getAsBoolean()) return;
            q.markIdle();
            if (!ids.equals(ids())) {
                load();
                return;
            }
            boolean changed = q.apply(result);
            if (changed) host.quotesChanged();
            CoinGeckoClient.MarketSnapshot loaded = result.getSnapshot();
            if (loaded != null && !loaded.prices.isEmpty()) {
                List<String> missing = host.missingQuotes();
                if (!missing.isEmpty()) q.setError(I18n.t(
                        "Нет котировок: " + host.symbols(missing)  // ru-only: the English half follows
                                + ". Ни CoinGecko, ни Binance, ни OKX сейчас не дают цену "  // ru-only
                                + (missing.size() == 1 ? "этой монеты" : "этих монет")  // ru-only
                                + " (делистинг, неверный ID CoinGecko или сбой источника)."  // ru-only
                                + " Пока цены нет, монета не входит в стоимость портфеля.",  // ru-only
                        "No quotes: " + host.symbols(missing)
                                + ". Neither CoinGecko nor Binance nor OKX gives a price for "
                                + (missing.size() == 1 ? "this coin" : "these coins")
                                + " right now (delisting, a wrong CoinGecko ID or a source outage)."
                                + " Until a price appears, the coin is left out of the portfolio value."));
                if (result.getFailure() == null) host.saveFresh(loaded.prices, ids, q.getTime());
            }
            updateStatus();
            if (priceLines != null) priceLines.usable(true);
            host.shown(changed);
        });
        if (started) {
            updateStatus();
            if (priceLines != null) priceLines.usable(false);
        } else if (!ids.isEmpty()) updateStatus();
    }

    /** The status line under a chart and in the dialog: busy, error, stale or the time of the prices. */
    void updateStatus() {
        if (priceLines == null && dialogPriceStatus == null) return;
        String message = status();
        if (priceLines != null) priceLines.showProgress(message);
        if (dialogPriceStatus != null) dialogPriceStatus.setText(message);
    }

    String status() {
        QuotesViewModel q = host.model();
        long quoteTime = q.getTime();
        String priceError = q.getError();
        boolean priceBusy = q.getBusy();
        boolean english = I18n.getEnglish();
        String when = quoteTime > 0 ? new java.text.SimpleDateFormat(english ? "d MMM HH:mm" : "dd.MM HH:mm",
                english ? Locale.ENGLISH : Locale.getDefault()).format(new Date(quoteTime)) : "";
        String message = priceBusy ? "Обновляем цены…"
                : priceError != null ? (host.amountsHidden() ? "Не удалось обновить цены." : priceError)
                : quoteTime > 0 ? (stale(quoteTime, q.getMinutes()) ? "Цены устарели · " : "Цены: ") + when
                : "Цены не загружены";
        if (!priceBusy && priceError != null && quoteTime > 0) message += " · Цены: " + when;
        return message;
    }

    private static boolean stale(long quoteTime, int minutes) {
        return QuoteRefreshPolicy.remaining(System.currentTimeMillis(), quoteTime, minutes) == 0;
    }

    /** The status line and «↻ Обновить цены и историю» at the end of the history panel (HistoryStatus). */
    HistoryStatus refreshLines() {
        priceLines = new HistoryStatus(kit.motion());
        // Told before it is on the page: Compose would show it only from the next frame, a line shorter until then.
        priceLines.progress(status(), 12, kit.tone(kit.muted));
        priceLines.button(new PageAction(new ButtonLabel("↻ Обновить цены и историю", null), kit.pageButtonLook(2),
                true, () -> {
                    refresh(true);
                    host.retryHistory();
                }));
        priceLines.usable(!host.model().getBusy());
        return priceLines;
    }

    /** «Данные и источники»: automatic refresh, its interval, the status and a manual refresh. */
    void showSettings() {
        QuotesViewModel q = host.model();
        int minutes = q.getMinutes();
        String every = I18n.t("Каждые " + minutes + " мин", "Every " + minutes + " min");
        FormButton interval = new FormButton(every, false, () -> {});
        interval.setAction(() -> host.question().setTitle("Интервал обновления")
                .setItems(new String[]{"5 минут", "15 минут", "30 минут", "60 минут"}, (dialog, index) -> {
                    int chosen = new int[]{5, 15, 30, 60}[index];
                    q.setMinutes(chosen);
                    host.saveMinutes(chosen);
                    interval.setTitle(I18n.t("Каждые " + chosen + " мин", "Every " + chosen + " min"));
                    load();
                }).show());
        interval.setUsable(q.getAuto());
        FormSwitch auto = new FormSwitch("Автоматическое обновление", q.getAuto(), enabled -> {
            q.setAuto(enabled);
            host.saveAuto(enabled);
            interval.setUsable(enabled);
            q.stopTimer();
            if (enabled) load();
        });
        dialogPriceStatus = new KitLineText();
        updateStatus();
        List<FormPart> form = Arrays.asList(
                KitForm.note("Текущие котировки · CoinGecko", 14, FormTone.INK),
                KitFormControls.toggle(auto),
                KitForm.button(interval),
                KitForm.line(dialogPriceStatus, 12, new FormTint(FormTone.MUTED), false),
                KitForm.button(new FormButton("Обновить котировки", false, () -> refresh(true))));
        View sources = new FormColumnView(context, form, kit.formLook(), kit.motion(), new FormEdges(18, 0, 8));
        host.question().setTitle("Данные и источники").setView(sources)
                .setNegativeButton("Закрыть", null)
                .setPositiveButton("История цен", (d, w) -> host.openHistory())
                .setOnDismissListener(d -> dialogPriceStatus = null).show();
    }
}
