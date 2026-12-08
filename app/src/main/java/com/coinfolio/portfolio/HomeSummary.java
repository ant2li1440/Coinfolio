package com.coinfolio.portfolio;

import android.app.Activity;
import android.view.View;
import android.widget.LinearLayout;

import com.coinfolio.portfolio.data.CoinGeckoClient;
import com.coinfolio.portfolio.domain.PerformanceSeries;
import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.domain.PortfolioAnalytics;
import com.coinfolio.portfolio.ui.kit.HeadingEye;
import com.coinfolio.portfolio.ui.kit.KitColors;
import com.coinfolio.portfolio.ui.kit.KitResultLook;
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
        /** True when purchases, assets and operations are loaded without errors. */
        boolean ledgerReady();
        /** The portfolio figures; throws IllegalArgumentException when they cannot be calculated. */
        PortfolioAnalytics.Snapshot snapshot();
        Map<String, Double> quotes();
        /** When the quotes were fetched; 0 when unknown. */
        long quoteTime();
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
        void setDisplayCurrency(String code);
        void openHistory();
        void openToday();
        void openInsights();
    }

    static final String PRIVATE_VALUE = "••••";
    /** After the open portfolio's name: it opens the list of portfolios. */
    private static final String ARROW = " ▾";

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

    private int dp(int n) {
        return kit.dp(n);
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
        return hidden() ? PRIVATE_VALUE : value == null ? "—" : Formats.signedPercent(value);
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
        // Translated and in capitals as a whole, as ViewKit.overline did, then the arrow is set apart.
        String shown = I18n.tr(name + ARROW).toUpperCase(new java.util.Locale("ru"));
        if (shown.endsWith(ARROW)) shown = shown.substring(0, shown.length() - ARROW.length());
        String spoken = I18n.t("Портфель: ", "Portfolio: ") + name + I18n.t(". Сменить", ". Change");
        return new BrandLook(shown, spoken, kit.palette.dark, host::showBooks, host::toggleTheme);
    }

    /**
     * In [hero], one view: the brand row, then the portfolio's value and result, over the picture [art] (none when
     * null), which reaches over [hero]'s margins; then three figures between rules in [content].
     */
    void addTop(LinearLayout hero, LinearLayout content, HeroArt.Hero art) {
        PortfolioAnalytics.Snapshot snapshot = null;
        if (host.ledgerReady()) try {
            snapshot = host.snapshot();
        } catch (IllegalArgumentException ignored) {}
        Double pnl = snapshot == null ? null : snapshot.totalProfit;
        Double change = snapshot != null && snapshot.complete && snapshot.invested > 0
                ? pnl / snapshot.invested * 100 : null;
        int resultColor = pnl == null ? kit.muted : pnl < 0 ? kit.negative : kit.positive;
        String amount = hidden() ? PRIVATE_VALUE : snapshot == null ? "Загрузка…"
                : snapshot.complete ? money(snapshot.totalValue) : "Нет полной оценки";

        CurrencyLook currency = new CurrencyLook(Formats.getCurrency(), this::nextCurrency);
        boolean partial = snapshot != null && !snapshot.complete && !hidden();
        AmountLook shown = new AmountLook(amount, partial, kit.tone(kit.ink));
        String spoken = hidden() ? "Стоимость портфеля скрыта. Открыть историю стоимости"
                : amount + ". Открыть историю стоимости";
        String arrow = pnl == null ? "" : pnl < 0 ? "↘ " : "↗ ";
        Integer surface = pnl == null || hidden() ? null
                : pnl < 0 ? kit.palette.dangerBackground : kit.palette.successBackground;
        KitResultLook result = new KitResultLook(arrow + signedPercent(change), signedMoney(pnl) + " за всё время",
                kit.tone(resultColor), kit.tone(kit.muted), surface);
        String warning = snapshot != null && !snapshot.invalidBalances.isEmpty()
                ? "Отрицательный остаток. Проверьте операции." : null;
        BalanceLook look = new BalanceLook(currency, shown, spoken, result, warning, kit.tone(kit.negative));
        AmountMotion moving = amountMotion(amount, !hidden() && snapshot != null && snapshot.complete);
        BalanceActions actions = new BalanceActions(host::openHistory, moving, host.eye());
        HomeTopArt picture = art == null ? null : new HomeTopArt(art, kit.palette.background,
                hero.getPaddingLeft(), hero.getPaddingRight(), hero.getPaddingTop());
        HomeTopLook top = new HomeTopLook(brand(), look, picture);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        if (picture != null) {
            // Edge to edge: over the column's margins; the brand and the value keep within them.
            size.leftMargin = -picture.getLeft();
            size.rightMargin = -picture.getRight();
            size.topMargin = -picture.getTop();
        }
        hero.addView(HomeTop.view(activity, top, actions, KitColors.from(kit.palette), motion::enabled), size);

        List<HomeFigure> figures = java.util.Arrays.asList(
                new HomeFigure("Инвестировано", snapshot == null ? "—" : money(snapshot.invested), kit.tone(kit.ink)),
                new HomeFigure("Результат", signedMoney(pnl), kit.tone(resultColor)),
                new HomeFigure("Доходность", signedPercent(change), kit.tone(resultColor)));
        content.addView(HomeFigures.view(activity, figures, KitColors.from(kit.palette)),
                new LinearLayout.LayoutParams(-1, -2));
    }

    /** Shows amounts in the display currency after the current one. */
    private void nextCurrency() {
        List<String> all = java.util.Arrays.asList(Formats.CURRENCIES);
        int next = (all.indexOf(Formats.getCurrency()) + 1) % Formats.CURRENCIES.length;
        host.setDisplayCurrency(Formats.CURRENCIES[next]);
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

    /** Snapshot for the widget and the daily summary, kept only on this phone. */
    private void publish(PortfolioAnalytics.Snapshot data, List<Insights.Coin> coins) {
        String uid = host.uid();
        if (uid == null || !data.complete || !data.invalidBalances.isEmpty()) return;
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
        DailySummary.save(activity, uid, held, changes, hidden(), time > 0 ? time : System.currentTimeMillis());
    }

    /** Home: «Что произошло сегодня» card and the entry to «Анализ портфеля». */
    void addToday(LinearLayout content) {
        PortfolioAnalytics.Snapshot data;
        try {
            data = host.snapshot();
        } catch (IllegalArgumentException ex) {
            return;
        }
        if (data.rows.isEmpty()) return;
        List<Insights.Coin> coins = coins(data);
        publish(data, coins);
        Insights.Today today = Insights.today(coins);
        LivingArt.Art art = LivingArt.pick(activity, "today", null, kit.palette.dark);
        int artWidth = Math.round(activity.getResources().getDisplayMetrics().widthPixels * .42f);
        String spoken = "Что произошло сегодня"
                + (today == null || hidden() ? "" : ". " + Insights.todayLine(today)) + ". Открыть подробности";
        TodayFrame frame = new TodayFrame(kit.lightSurface(kit.palette.card, kit.line, 1, 14), art, artWidth, spoken,
                host::openToday);
        View card = TodayCard.view(activity, todayLook(today), frame, motion::enabled);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
        cp.topMargin = dp(18);
        content.addView(card, cp);
        View analysis = kit.pageButton("✦  Анализ портфеля",
                "Анализ портфеля: структура, риск и главные факторы результата", host::openInsights, 0);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(-1, -2);
        ap.topMargin = dp(10);
        content.addView(analysis, ap);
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
}
