package com.coinfolio.portfolio;

import android.content.Context;

import com.coinfolio.portfolio.data.CoinGeckoClient;
import com.coinfolio.portfolio.data.PriceSource;
import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.domain.QuoteRefreshPolicy;
import com.coinfolio.portfolio.ui.UiText;
import com.coinfolio.portfolio.ui.kit.ButtonLabel;
import com.coinfolio.portfolio.ui.kit.DialogForm;
import com.coinfolio.portfolio.ui.kit.FormButton;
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

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
        /** New prices are on screen; [changed]: they, or where or when they were quoted, differ from the last. */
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
            Map<String, PriceSource> sourcesBefore = q.getSources();
            Map<String, Long> quotedBefore = q.getQuotedAt();
            String problemBefore = problem();
            boolean changed = q.apply(result);
            if (changed) host.quotesChanged();
            // The same prices from another source or at a later time: only the lines that say so are new.
            boolean origins = !sourcesBefore.equals(q.getSources()) || !quotedBefore.equals(q.getQuotedAt());
            CoinGeckoClient.MarketSnapshot loaded = result.getSnapshot();
            if (loaded != null && !loaded.prices.isEmpty()) {
                List<String> missing = host.missingQuotes();
                List<String> kept = kept(ids);
                if (!missing.isEmpty()) q.setError(new UiText.Resource(
                        missing.size() == 1 ? R.string.no_quotes_for_coin : R.string.no_quotes_for_coins,
                        Collections.<Object>singletonList(host.symbols(missing))));
                else if (!kept.isEmpty()) q.setError(new UiText.Made(keptSaid(result.getFailure(), kept)));
                // With an error set, the day's total is not recorded: a kept price is not today's.
                if (result.getFailure() == null) host.saveFresh(loaded.prices, ids, q.getTime());
            }
            updateStatus();
            if (priceLines != null) priceLines.usable(true);
            // What went wrong is on the home page too: it is drawn anew when that changes.
            host.shown(changed || origins || !Objects.equals(problemBefore, problem()));
        });
        if (started) {
            updateStatus();
            if (priceLines != null) priceLines.usable(false);
        } else if (!ids.isEmpty()) updateStatus();
    }

    /** The coins of [ids] the last refresh did not price, whose earlier prices are still shown. */
    private List<String> kept(Set<String> ids) {
        List<String> kept = new ArrayList<>();
        Map<String, Long> since = host.model().getKept();
        for (String id : ids) if (since.containsKey(id)) kept.add(id);
        return kept;
    }

    /**
     * «Не обновились цены: USDT, W и ещё 3. Показаны последние известные, от 25.12 15:30.»: the coins [kept] (the
     * first few by name) and the oldest of their prices, after what the main source said went wrong ([failure]).
     */
    private String keptSaid(String failure, List<String> kept) {
        Map<String, Long> since = host.model().getKept();
        long oldest = Long.MAX_VALUE;
        for (String id : kept) oldest = Math.min(oldest, since.get(id));
        String from = Texts.date(context, R.string.date_day_time, oldest, ZoneId.systemDefault());
        int more = kept.size() - KEPT_NAMED;
        String said = more > 0
                ? Texts.get(context, R.string.prices_kept_and_more, host.symbols(kept.subList(0, KEPT_NAMED)), more,
                        from)
                : Texts.get(context, R.string.prices_kept, host.symbols(kept), from);
        return failure == null ? said : failure + " " + said;
    }

    /** How many coins with kept prices are named before «и ещё N». */
    private static final int KEPT_NAMED = 5;

    /** The status line under a chart and in the dialog: busy, error, stale or the time of the prices. */
    void updateStatus() {
        if (priceLines == null && dialogPriceStatus == null) return;
        String message = status();
        if (priceLines != null) priceLines.showProgress(message);
        if (dialogPriceStatus != null) dialogPriceStatus.setText(message);
    }

    String status() {
        QuotesViewModel q = host.model();
        if (q.getBusy()) return text(R.string.updating_prices);
        String problem = problem();
        if (problem != null) return problem;
        long quoteTime = q.getTime();
        return quoteTime > 0 ? Texts.get(context,
                stale(quoteTime, q.getMinutes()) ? R.string.prices_stale_at : R.string.prices_at, when(q))
                : text(R.string.prices_not_loaded);
    }

    /**
     * What went wrong with the last refresh, then the time of the prices still shown («… · Цены: 25.12 15:30»);
     * null when nothing did. The home page says it under its figures, so prices that are not fresh (no connection,
     * a source's limit) are not taken for fresh ones.
     */
    String problem() {
        QuotesViewModel q = host.model();
        if (q.getError() == null) return null;
        String message = host.amountsHidden() ? text(R.string.prices_not_updated) : q.getError().said(context);
        return q.getTime() > 0 ? Texts.get(context, R.string.then_prices_at, message, when(q)) : message;
    }

    /** When the prices on screen were fetched and from where; nothing before any were. */
    private String when(QuotesViewModel q) {
        long quoteTime = q.getTime();
        return quoteTime > 0 ? Texts.date(context, R.string.date_day_time, quoteTime, ZoneId.systemDefault())
                + sourcesSaid(q.getSources().values()) : "";
    }

    /**
     * « · CoinGecko, Binance»: the sources of the prices on screen, in the order they are asked in, after the time
     * of the prices; nothing when no source is known (prices from earlier versions' cache).
     */
    static String sourcesSaid(Collection<PriceSource> sources) {
        StringBuilder said = new StringBuilder();
        for (PriceSource source : PriceSource.values()) {
            if (sources.contains(source)) said.append(said.length() == 0 ? " · " : ", ").append(source.getTitle());
        }
        return said.toString();
    }

    private static boolean stale(long quoteTime, int minutes) {
        return QuoteRefreshPolicy.remaining(System.currentTimeMillis(), quoteTime, minutes) == 0;
    }

    /** The status line and «↻ Обновить цены и историю» at the end of the history panel (HistoryStatus). */
    HistoryStatus refreshLines() {
        priceLines = new HistoryStatus(kit.motion());
        // Told before it is on the page: Compose would show it only from the next frame, a line shorter until then.
        priceLines.progress(status(), 12, kit.tone(kit.muted));
        ButtonLabel label = new ButtonLabel(text(R.string.refresh_prices_and_history_button), null);
        priceLines.button(new PageAction(label, kit.pageButtonLook(2), true, () -> {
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
        String every = Texts.get(context, R.string.every_minutes, minutes);
        FormButton interval = new FormButton(every, false, () -> {});
        int[] choices = {5, 15, 30, 60};
        String[] said = new String[choices.length];
        for (int i = 0; i < choices.length; i++) {
            said[i] = Texts.plural(context, R.plurals.minutes_count, choices[i], choices[i]);
        }
        interval.setAction(() -> host.question().setTitle(text(R.string.refresh_interval))
                .setItems(said, (dialog, index) -> {
                    int chosen = choices[index];
                    q.setMinutes(chosen);
                    host.saveMinutes(chosen);
                    interval.setTitle(Texts.get(context, R.string.every_minutes, chosen));
                    load();
                }).show());
        interval.setUsable(q.getAuto());
        FormSwitch auto = new FormSwitch(text(R.string.auto_refresh), q.getAuto(), enabled -> {
            q.setAuto(enabled);
            host.saveAuto(enabled);
            interval.setUsable(enabled);
            q.stopTimer();
            if (enabled) load();
        });
        dialogPriceStatus = new KitLineText();
        updateStatus();
        List<FormPart> form = Arrays.asList(
                KitForm.note(text(R.string.current_quotes_coingecko), 14, FormTone.INK),
                KitFormControls.toggle(auto),
                KitForm.button(interval),
                KitForm.line(dialogPriceStatus, 12, new FormTint(FormTone.MUTED), false),
                KitForm.button(new FormButton(text(R.string.refresh_quotes), false, () -> refresh(true))));
        DialogForm sources = new DialogForm(context, form, kit.formLook(), new FormEdges(18, 0, 8));
        host.question().setTitle(text(R.string.data_and_sources)).setForm(sources)
                .setNegativeButton(text(R.string.close), null)
                .setPositiveButton(text(R.string.price_history), (d, w) -> host.openHistory())
                .setOnDismissListener(d -> dialogPriceStatus = null).show();
    }

    private String text(int id) {
        return Texts.get(context, id);
    }
}
