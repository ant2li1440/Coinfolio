package com.coinfolio.portfolio;

import android.app.Activity;
import android.graphics.Rect;

import com.coinfolio.portfolio.data.CoinGeckoClient;
import com.coinfolio.portfolio.data.wallets.ConnectedWallet;
import com.coinfolio.portfolio.data.wallets.WalletPlace;
import com.coinfolio.portfolio.domain.AssetList;
import com.coinfolio.portfolio.domain.PerformanceSeries;
import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.domain.PortfolioAnalytics;
import com.coinfolio.portfolio.ui.kit.ButtonLabel;
import com.coinfolio.portfolio.ui.kit.HeadingEye;
import com.coinfolio.portfolio.ui.kit.KitColors;
import com.coinfolio.portfolio.ui.kit.KitPages;
import com.coinfolio.portfolio.ui.kit.KitResultLook;
import com.coinfolio.portfolio.ui.kit.PageAction;
import com.coinfolio.portfolio.ui.kit.PagePart;
import com.coinfolio.portfolio.ui.portfolio.AmountLook;
import com.coinfolio.portfolio.ui.portfolio.AmountMotion;
import com.coinfolio.portfolio.ui.portfolio.BalanceActions;
import com.coinfolio.portfolio.ui.portfolio.BalanceLook;
import com.coinfolio.portfolio.ui.portfolio.BrandLook;
import com.coinfolio.portfolio.ui.portfolio.CurrencyLook;
import com.coinfolio.portfolio.ui.portfolio.HomeFigure;
import com.coinfolio.portfolio.ui.portfolio.HomeFigures;
import com.coinfolio.portfolio.ui.portfolio.HomeTop;
import com.coinfolio.portfolio.ui.portfolio.HomeTopArt;
import com.coinfolio.portfolio.ui.portfolio.HomeTopLook;
import com.coinfolio.portfolio.ui.portfolio.TodayCard;
import com.coinfolio.portfolio.ui.portfolio.TodayFrame;
import com.coinfolio.portfolio.ui.portfolio.TodayLook;
import com.coinfolio.portfolio.ui.portfolio.TodayMover;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The top of the home page: the brand bar with the portfolio switch, the portfolio's value with
 * its result and three figures, and the «Что произошло сегодня» card. Also prepares the coins'
 * 24-hour moves and the facts behind «Сегодня» and «Анализ портфеля».
 */
final class HomeSummary {
    /** What the summary needs from the activity. */
    interface Host {
        boolean amountsHidden();
        /** Whether percents are hidden with the amounts, or left (AmountPrivacy.percentsHidden). */
        default boolean percentsHidden() {
            return amountsHidden();
        }
        /** True when purchases, assets and operations are loaded without errors. */
        boolean ledgerReady();
        /**
         * The portfolio figures as shown, in the display currency at each day's rate (DisplayLedger), for the page,
         * the widget and the daily summary; throws IllegalArgumentException when they cannot be calculated.
         */
        PortfolioAnalytics.Snapshot snapshot();
        /**
         * The portfolio's assets with what its exchanges hold: [snapshot] and their balances; throws as [snapshot]
         * does. By default the figures alone: no exchange holds anything.
         */
        default AssetList assets() {
            return AssetList.of(snapshot(), java.util.Collections.emptyList(), ticker -> null,
                    java.util.Collections.emptyMap());
        }
        /** The open portfolio, when a wallet is counted in it; null when none is. */
        default WalletPlace walletsPlace() {
            return null;
        }
        /** How much of each coin of those wallets is among the records already, by coin id. */
        default Map<String, Double> walletsStored() {
            return java.util.Collections.emptyMap();
        }
        /** How many records [snapshot] counts at today's rate, as the rate of their day is not known. */
        default int atTodaysRate() {
            return 0;
        }
        Map<String, Double> quotes();
        /** When the quotes were fetched; 0 when unknown. */
        long quoteTime();
        /** What went wrong with the last price refresh and the time of the prices shown; null when nothing did. */
        default String priceProblem() {
            return null;
        }
        Portfolio.Asset asset(String coin);
        /** The signed-in account; null without one. */
        String uid();
        /** The current time of the history charts. */
        long now();
        /** The coin's price at [at] from the downloaded history; null when unknown. */
        Double priceAt(String coin, long at);
        /** The prepared all-time portfolio chart; null until calculated. */
        PerformanceSeries.Frame portfolioAllTime();
        /** The eye that shows or hides all amounts, the smaller one of the home page's value. */
        HeadingEye eye();
        /** The open portfolio's name. */
        String bookName();
        void showBooks();
        void toggleTheme();
        /** Opens the list of the display currencies (DisplayCurrencies); the one tapped is shown. */
        void chooseDisplayCurrency();
        void openHistory();
        void openToday();
        void openInsights();
    }

    static final String PRIVATE_VALUE = "••••";
    /** «Что произошло сегодня» is 18dp under the figures, the button to «Анализ портфеля» 10dp under it. */
    private static final int TODAY_TOP = 18;
    private static final int ANALYSIS_TOP = 10;

    private final Activity activity;
    private final ViewKit kit;
    private final AuroraMotion motion;
    private final Host host;
    private boolean firstHomeAmount = true;
    private String lastPortfolioAmount;
    private long lastAmountEffect;

    HomeSummary(Activity activity, ViewKit kit, AuroraMotion motion, Host host) {
        this.activity = activity;
        this.kit = kit;
        this.motion = motion;
        this.host = host;
    }

    private boolean hidden() {
        return host.amountsHidden();
    }

    private String money(double value) {
        return hidden() ? PRIVATE_VALUE : Formats.money(value);
    }

    private String signedMoney(Double value) {
        return hidden() ? PRIVATE_VALUE : value == null ? "—" : Formats.signedMoney(value);
    }

    private String signedPercent(Double value) {
        return host.percentsHidden() ? PRIVATE_VALUE : value == null ? "—" : Formats.signedPercent(value);
    }

    /** Another account: the next amount enters again instead of updating the previous one. */
    void reset() {
        lastPortfolioAmount = null;
        firstHomeAmount = true;
    }

    /** Amounts were shown or hidden: the next amount is not an update of the last one. */
    void forgetAmount() {
        lastPortfolioAmount = null;
    }

    /** «Coinfolio», the open portfolio's name (tap to switch) and the theme switch. */
    private BrandLook brand() {
        String name = host.bookName();
        // In capitals, as ViewKit.overline showed it.
        String shown = name.toUpperCase(Texts.locale());
        String spoken = Texts.get(activity, R.string.portfolio_change_said, name);
        return new BrandLook(shown, spoken, kit.palette.dark, host::showBooks, host::toggleTheme);
    }

    /**
     * In [parts], two parts: the brand row, then the portfolio's value and result, over the picture [art] (none when
     * null), which reaches over the [column]'s margins (its padding, in pixels); then three figures between rules;
     * then, when some records are counted at today's rate, a note that says how many; then, when the portfolio's
     * exchanges hold something, a note that says how much of the value is theirs.
     * The value is of the records and of what the exchanges hold; the result and the figures are of the records
     * alone, as what was paid for the exchanges' coins is not known.
     */
    void addTop(List<PagePart> parts, Rect column, HeroArt.Hero art) {
        AssetList assets = null;
        if (host.ledgerReady()) try {
            assets = host.assets();
        } catch (IllegalArgumentException ignored) {}
        PortfolioAnalytics.Snapshot snapshot = assets == null ? null : assets.getRecorded();
        Double pnl = snapshot == null ? null : snapshot.totalProfit;
        Double change = snapshot != null && snapshot.complete && snapshot.invested > 0
                ? pnl / snapshot.invested * 100 : null;
        int resultColor = pnl == null ? kit.muted : pnl < 0 ? kit.negative : kit.positive;
        String amount = hidden() ? PRIVATE_VALUE : snapshot == null ? text(R.string.loading)
                : assets.getValue() != null ? money(assets.getValue()) : text(R.string.no_full_valuation);

        CurrencyLook currency = new CurrencyLook(Formats.getCurrency(), host::chooseDisplayCurrency);
        boolean partial = snapshot != null && !snapshot.complete && !hidden();
        AmountLook shown = new AmountLook(amount, partial, kit.tone(kit.ink));
        String spoken = hidden() ? text(R.string.value_hidden_said) : Texts.get(activity, R.string.value_said, amount);
        String arrow = pnl == null ? "" : pnl < 0 ? "↘ " : "↗ ";
        Integer surface = pnl == null || host.percentsHidden() ? null
                : pnl < 0 ? kit.palette.dangerBackground : kit.palette.successBackground;
        KitResultLook result = new KitResultLook(arrow + signedPercent(change),
                Texts.get(activity, R.string.all_time, signedMoney(pnl)),
                kit.tone(resultColor), kit.tone(kit.muted), surface);
        String warning = snapshot != null && !snapshot.invalidBalances.isEmpty()
                ? text(R.string.negative_balance) : null;
        BalanceLook look = new BalanceLook(currency, shown, spoken, result, warning, kit.tone(kit.negative));
        AmountMotion moving = amountMotion(amount, !hidden() && snapshot != null && snapshot.complete);
        BalanceActions actions = new BalanceActions(host::openHistory, moving, host.eye());
        // Edge to edge: over the column's margins; the brand and the value keep within them.
        HomeTopArt picture = art == null ? null
                : new HomeTopArt(art, kit.palette.background, column.left, column.right, column.top);
        HomeTopLook top = new HomeTopLook(brand(), look, picture);
        parts.add(HomeTop.part(top, actions, KitColors.from(kit.palette), motion::enabled));

        List<HomeFigure> figures = java.util.Arrays.asList(
                new HomeFigure(text(R.string.invested), snapshot == null ? "—" : money(snapshot.invested),
                        kit.tone(kit.ink)),
                new HomeFigure(text(R.string.result), signedMoney(pnl), kit.tone(resultColor)),
                new HomeFigure(text(R.string.return_figure), signedPercent(change), kit.tone(resultColor)));
        parts.add(HomeFigures.part(figures, KitColors.from(kit.palette)));
        int atTodaysRate = snapshot == null ? 0 : host.atTodaysRate();
        if (atTodaysRate > 0) parts.add(kit.notePart(Texts.get(activity, R.string.at_todays_rate,
                Formats.getCurrency(), atTodaysRate), 12, kit.muted));
        if (assets != null && assets.getHeld()) parts.add(kit.notePart(heldNote(assets), 12, kit.muted));
        String priceProblem = host.priceProblem();
        if (priceProblem != null) parts.add(kit.notePart(priceProblem, 12, kit.muted));
    }

    /**
     * How much of the value the exchanges hold, and that it is in no figure of the result; then the assets they
     * hold without a price, which count as nothing.
     */
    private String heldNote(AssetList assets) {
        String note = Texts.get(activity, R.string.held_in_value, money(assets.getHeldValue()),
                Holders.where(activity, assets.getHolders()));
        if (assets.getUnpriced().isEmpty()) return note;
        return note + Texts.get(activity, R.string.held_unpriced, String.join(", ", assets.getUnpriced()));
    }

    /** The first amount enters; a changed one later pulses, at most every 400 ms. */
    private AmountMotion amountMotion(String amount, boolean shown) {
        if (!shown) {
            lastPortfolioAmount = null;
            return AmountMotion.STILL;
        }
        long now = android.os.SystemClock.uptimeMillis();
        AmountMotion moving = AmountMotion.STILL;
        if (firstHomeAmount) {
            firstHomeAmount = false;
            moving = AmountMotion.ENTERS;
        } else if (lastPortfolioAmount != null && !amount.equals(lastPortfolioAmount)
                && now - lastAmountEffect >= 400) {
            moving = AmountMotion.CHANGES;
            lastAmountEffect = now;
        }
        lastPortfolioAmount = amount;
        return moving;
    }

    /** Coins with their 24-hour move on the quantity held now (top-ups never count as a move). */
    List<Insights.Coin> coins(PortfolioAnalytics.Snapshot data) {
        long dayAgo = host.now() - PerformanceSeries.DAY_MS;
        List<Insights.Coin> out = new ArrayList<>();
        for (PortfolioAnalytics.Row row : data.rows) {
            Double change = null, percent = null;
            Double price = host.quotes().get(row.coin);
            // The market's own 24-hour change when known; otherwise the downloaded hourly history.
            Double market = CoinGeckoClient.CHANGE_24H.get(row.coin);
            Double before = market != null && price != null && market > -100
                    ? Double.valueOf(price / (1 + market / 100)) : host.priceAt(row.coin, dayAgo);
            if (price != null && price > 0 && before != null && before > 0 && row.holding != null
                    && row.holding.balanceValid && row.holding.quantity > 0) {
                change = row.holding.quantity * (price - before);
                percent = 100 * (price / before - 1);
            }
            out.add(new Insights.Coin(row.coin, host.asset(row.coin).symbol, row.value,
                    row.invested == null ? 0 : row.invested, row.profit, change, percent));
        }
        return out;
    }

    /** The facts behind «Анализ портфеля»: the coins, totals, time-weighted return and drawdown. */
    Insights.Facts facts(PortfolioAnalytics.Snapshot data) {
        Double twr = null;
        List<Double> returns = new ArrayList<>();
        Double drawdown = null;
        PerformanceSeries.Frame all = host.portfolioAllTime();
        if (all != null) {
            twr = all.twr(all.lastValued());
            List<Double> growth = new ArrayList<>();
            for (PerformanceSeries.Point p : all.points) if (p.valued() && !p.live) growth.add(p.growth);
            kotlin.Pair<List<Double>, Double> r = Insights.returnsOf(growth);
            returns = r.getFirst();
            drawdown = r.getSecond();
        }
        return new Insights.Facts(coins(data), data.complete ? data.totalValue : null, data.invested,
                data.complete ? data.totalProfit : null, twr, returns, drawdown);
    }

    /**
     * Snapshot for the widget and the daily summary, kept only on this phone: the figures of [data] as the pages show
     * them (what was put in and taken out at the rates of their days, in dollars at today's rate), which they show
     * with today's rate saved with them, so the summary's result is the home page's; the day's changes from [coins],
     * in percent, the same in any currency; and what the portfolio's exchanges and wallets hold ([assets]), which adds
     * to the value alone, as in the home page's own.
     */
    private void publish(PortfolioAnalytics.Snapshot data, List<Insights.Coin> coins, AssetList assets) {
        String uid = host.uid();
        if (uid == null) return;
        if (!data.complete || !data.invalidBalances.isEmpty()) return;
        List<DailySummary.Coin> held = new ArrayList<>();
        Map<String, Double> changes = new HashMap<>();
        for (PortfolioAnalytics.Row row : data.rows) {
            if (row.holding == null) continue;
            held.add(new DailySummary.Coin(row.coin, host.asset(row.coin).symbol, row.holding.quantity,
                    row.holding.cost, row.holding.realized, host.quotes().get(row.coin)));
        }
        for (Insights.Coin c : coins)
            if (c.getChangeTodayPercent() != null) changes.put(c.getId(), c.getChangeTodayPercent());
        long time = host.quoteTime();
        WalletPlace place = host.walletsPlace();
        DailySummary.Wallets wallets = place == null ? null
                : new DailySummary.Wallets(place.getBook(), assets.heldValue(ConnectedWallet.HOLDER),
                        host.walletsStored());
        DailySummary.save(activity, uid,
                new DailySummary.Counted(held, changes, assets.getHeldValue(), wallets), hidden(),
                time > 0 ? time : System.currentTimeMillis());
    }

    /**
     * A portfolio with no record: the widget and the daily summary are told what its exchanges hold, which is all it
     * is worth, and stop saying it once none of them holds anything. A portfolio with no record and no exchange
     * saves nothing, as before exchanges were counted.
     */
    void publishExchangesAlone() {
        PortfolioAnalytics.Snapshot data;
        AssetList assets;
        try {
            data = host.snapshot();
            assets = host.assets();
        } catch (IllegalArgumentException ex) {
            return;
        }
        if (!data.rows.isEmpty()) return;
        if (assets.getHeld() || DailySummary.exchanges(activity) > 0) {
            publish(data, java.util.Collections.emptyList(), assets);
        }
    }

    /**
     * Home: «Что произошло сегодня» card and the entry to «Анализ портфеля», in [parts]; the button [cut] at its edges
     * as the page's parts are.
     */
    void addToday(List<PagePart> parts, boolean cut) {
        PortfolioAnalytics.Snapshot data;
        AssetList assets;
        try {
            data = host.snapshot();
            assets = host.assets();
        } catch (IllegalArgumentException ex) {
            return;
        }
        if (data.rows.isEmpty()) return;
        List<Insights.Coin> coins = coins(data);
        publish(data, coins, assets);
        Insights.Today today = Insights.today(coins);
        LivingArt.Art art = LivingArt.pick(activity, "today", null, kit.palette.dark);
        int artWidth = Math.round(activity.getResources().getDisplayMetrics().widthPixels * .42f);
        String card = text(R.string.what_happened_today)
                + (today == null || hidden() ? "" : ". " + Insights.todayLine(activity, today));
        String spoken = Texts.get(activity, R.string.open_details_said, card);
        TodayFrame frame = new TodayFrame(kit.lightSurface(kit.palette.card, kit.line, 1, 14), art, artWidth, spoken,
                host::openToday);
        parts.add(KitPages.spaced(TodayCard.part(todayLook(today), frame, motion::enabled), TODAY_TOP, 0));
        PageAction analysis = new PageAction(new ButtonLabel(text(R.string.portfolio_analysis_button),
                text(R.string.portfolio_analysis_said)), kit.pageButtonLook(0), true, host::openInsights);
        parts.add(KitPages.spaced(KitPages.actionPart(analysis, motion::enabled, cut), ANALYSIS_TOP, 0));
    }

    /**
     * What the card says: the day's change, then up to three coins that moved most; or, with no change known yet
     * ([today] null), that yesterday's quotes are awaited.
     */
    private TodayLook todayLook(Insights.Today today) {
        if (today == null) return new TodayLook(kit.ink, kit.muted, null, null, kit.muted, new ArrayList<>());
        List<TodayMover> movers = new ArrayList<>();
        for (Insights.Coin c : today.getMovers()) {
            if (movers.size() == 3) break;
            double pc = c.getChangeTodayPercent() == null ? 0 : c.getChangeTodayPercent();
            movers.add(new TodayMover(c.getSymbol(), signedPercent(pc), kit.tone(pc < 0 ? kit.negative : kit.positive),
                    hidden() ? PRIVATE_VALUE : signedMoney(c.getChangeToday())));
        }
        String percent = today.getPercent() == null ? null : "  " + signedPercent(today.getPercent());
        return new TodayLook(kit.ink, kit.muted, hidden() ? PRIVATE_VALUE : signedMoney(today.getChange()), percent,
                kit.tone(today.getChange() < 0 ? kit.negative : kit.positive), movers);
    }

    /** The app's text [id] in the language it shows ([Texts]). */
    private String text(int id) {
        return Texts.get(activity, id);
    }
}
