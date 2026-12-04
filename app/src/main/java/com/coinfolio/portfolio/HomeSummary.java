package com.coinfolio.portfolio;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.coinfolio.portfolio.data.CoinGeckoClient;
import com.coinfolio.portfolio.domain.PerformanceSeries;
import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.domain.PortfolioAnalytics;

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
        /** The control that shows or hides all amounts. */
        View eye(boolean compact);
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
    void addBrand(LinearLayout hero) {
        LinearLayout toolbar = kit.horizontal();
        toolbar.setPadding(0, dp(2), 0, dp(2));
        TextView title = kit.text("Coinfolio", 27, kit.ink, false);
        title.setTypeface(VogueTheme.logo(activity));
        title.setTextSize(28);
        toolbar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        String name = host.bookName();
        TextView book = kit.overline(name + " ▾");
        book.setTextColor(kit.accent);
        book.setPadding(dp(10), dp(12), dp(6), dp(12));
        book.setFocusable(true);
        book.setContentDescription(I18n.t("Портфель: ", "Portfolio: ") + name + I18n.t(". Сменить", ". Change"));
        motion.press(book);
        book.setOnClickListener(v -> host.showBooks());
        toolbar.addView(book);
        boolean dark = kit.palette.dark;
        kit.addIcon(toolbar, dark ? "sun" : "moon", dark ? "Включить светлую тему" : "Включить тёмную тему",
                host::toggleTheme);
        hero.addView(toolbar);
    }

    /** The portfolio's value and result in [hero], then three figures between rules in [content]. */
    void addBalance(LinearLayout hero, LinearLayout content) {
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

        LinearLayout balancePanel = new LinearLayout(activity);
        balancePanel.setOrientation(LinearLayout.VERTICAL);
        balancePanel.setPadding(0, dp(4), 0, dp(4));
        hero.addView(balancePanel, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout balanceRow = kit.horizontal();
        LinearLayout values = new LinearLayout(activity);
        values.setOrientation(LinearLayout.VERTICAL);
        values.addView(valueLabel());
        boolean partial = snapshot != null && !snapshot.complete && !hidden();
        TextView balance = kit.text(amount, partial ? 19 : 37, kit.ink, false);
        balance.setMinHeight(dp(60));
        balance.setGravity(Gravity.CENTER_VERTICAL);
        balance.setFocusable(true);
        balance.setContentDescription(hidden() ? "Стоимость портфеля скрыта. Открыть историю стоимости"
                : amount + ". Открыть историю стоимости");
        motion.press(balance);
        balance.setOnClickListener(v -> host.openHistory());
        animateAmount(balance, amount, !hidden() && snapshot != null && snapshot.complete);
        LinearLayout amountLine = kit.horizontal();
        balance.setAutoSizeTextTypeUniformWithConfiguration(20, 46, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        balance.setSingleLine(true);
        amountLine.addView(balance, new LinearLayout.LayoutParams(0, dp(62), 1));
        amountLine.addView(host.eye(true), new LinearLayout.LayoutParams(dp(48), dp(48)));
        values.addView(amountLine);
        LinearLayout resultLine = kit.horizontal();
        String arrow = pnl == null ? "" : pnl < 0 ? "↘ " : "↗ ";
        TextView pill = kit.text(arrow + signedPercent(change), 13, resultColor, true);
        pill.setPadding(dp(10), dp(4), dp(10), dp(4));
        if (pnl != null && !hidden()) {
            int surface = pnl < 0 ? kit.palette.dangerBackground : kit.palette.successBackground;
            pill.setBackground(kit.lightSurface(surface, surface, 0, 14));
        }
        resultLine.addView(pill);
        TextView absolute = kit.text(signedMoney(pnl) + " за всё время", 13, kit.muted, false);
        absolute.setPadding(dp(10), 0, 0, 0);
        resultLine.addView(absolute);
        values.addView(resultLine);
        balanceRow.addView(values, new LinearLayout.LayoutParams(0, -2, 1));
        balancePanel.addView(balanceRow);
        if (snapshot != null && !snapshot.invalidBalances.isEmpty())
            kit.addText(balancePanel, "Отрицательный остаток. Проверьте операции.", 12, kit.negative, false);

        LinearLayout metrics = kit.horizontal();
        metrics.setBaselineAligned(false);
        metrics.setGravity(Gravity.FILL_VERTICAL);
        addMetric(metrics, "Инвестировано", snapshot == null ? "—" : money(snapshot.invested), kit.ink);
        addMetric(metrics, "Результат", signedMoney(pnl), resultColor);
        addMetric(metrics, "Доходность", signedPercent(change), resultColor);
        LinearLayout.LayoutParams metricsParams = new LinearLayout.LayoutParams(-1, -2);
        metricsParams.topMargin = dp(14);
        kit.hairline(content);
        content.addView(metrics, metricsParams);
        kit.hairline(content);
    }

    /** «Стоимость портфеля» and the display currency, which switches to the next one on a tap. */
    private LinearLayout valueLabel() {
        LinearLayout label = kit.horizontal();
        label.addView(kit.overline("Стоимость портфеля"));
        TextView unit = kit.overline(Formats.getCurrency() + " ▾");
        unit.setTextColor(kit.accent);
        unit.setPadding(dp(10), dp(6), dp(10), dp(6));
        unit.setContentDescription("Валюта отображения: " + Formats.getCurrency() + ". Сменить");
        unit.setFocusable(true);
        motion.press(unit);
        unit.setOnClickListener(v -> {
            List<String> all = java.util.Arrays.asList(Formats.CURRENCIES);
            int next = (all.indexOf(Formats.getCurrency()) + 1) % Formats.CURRENCIES.length;
            v.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
            host.setDisplayCurrency(Formats.CURRENCIES[next]);
        });
        label.addView(unit);
        return label;
    }

    /** The first amount enters; a changed one later pulses, at most every 400 ms. */
    private void animateAmount(TextView balance, String amount, boolean shown) {
        if (!shown) {
            lastPortfolioAmount = null;
            return;
        }
        long now = android.os.SystemClock.uptimeMillis();
        if (firstHomeAmount) {
            firstHomeAmount = false;
            motion.enter(balance, 4, 255);
        } else if (lastPortfolioAmount != null && !amount.equals(lastPortfolioAmount)
                && now - lastAmountEffect >= 400) {
            motion.updateAmount(balance);
            lastAmountEffect = now;
        }
        lastPortfolioAmount = amount;
    }

    /** One figure of the home summary: small-caps label over the value, thin rules between figures. */
    private void addMetric(LinearLayout metrics, String label, String value, int color) {
        if (metrics.getChildCount() > 0) {
            View rule = new View(activity);
            rule.setBackgroundColor(kit.line);
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(Math.max(1, dp(1) * 3 / 4), dp(34));
            rp.gravity = Gravity.CENTER_VERTICAL;
            metrics.addView(rule, rp);
        }
        LinearLayout cell = new LinearLayout(activity);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER);
        cell.setPadding(dp(4), dp(10), dp(4), dp(10));
        TextView caption = kit.overline(label);
        caption.setGravity(Gravity.CENTER);
        // One line on narrow phones: shrink the small caps instead of breaking a word.
        caption.setMaxLines(1);
        caption.setAutoSizeTextTypeUniformWithConfiguration(7, 10, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        cell.addView(caption);
        TextView number = kit.text(value, 15, color, true);
        number.setGravity(Gravity.CENTER);
        number.setPadding(0, dp(4), 0, 0);
        cell.addView(number);
        metrics.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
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
        LinearLayout body = new LinearLayout(activity);
        FrameLayout card = new ArtFrame(activity, body);
        card.setBackground(kit.lightSurface(kit.palette.card, kit.line, 1, 14));
        LivingArt.Art art = LivingArt.pick(activity, "today", null, kit.palette.dark);
        if (art != null) {
            int width = Math.round(activity.getResources().getDisplayMetrics().widthPixels * .42f);
            card.addView(new LivingArtView(activity, art, true), new FrameLayout.LayoutParams(width, -1, Gravity.END));
        }
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.addView(body, new FrameLayout.LayoutParams(-1, -2));
        body.addView(kit.overline("За 24 часа"));
        TextView title = kit.text("Что произошло сегодня", 20, kit.ink, false);
        title.setPadding(0, dp(2), 0, dp(6));
        body.addView(title);
        if (today == null) {
            kit.addText(body, "Ждём вчерашние котировки — сводка появится, как только загрузится история цен.",
                    13, kit.muted, false);
        } else {
            addMoves(body, today);
        }
        card.setFocusable(true);
        card.setClickable(true);
        card.setContentDescription("Что произошло сегодня"
                + (today == null || hidden() ? "" : ". " + Insights.todayLine(today)) + ". Открыть подробности");
        motion.press(card);
        card.setOnClickListener(v -> host.openToday());
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
        cp.topMargin = dp(18);
        content.addView(card, cp);
        Button analysis = kit.styledButton("✦  Анализ портфеля", host::openInsights, 0, false);
        analysis.setContentDescription("Анализ портфеля: структура, риск и главные факторы результата");
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(-1, -2);
        ap.topMargin = dp(10);
        content.addView(analysis, ap);
    }

    /** The day's change, then up to three coins that moved most. */
    private void addMoves(LinearLayout body, Insights.Today today) {
        int color = today.getChange() < 0 ? kit.negative : kit.positive;
        LinearLayout line = kit.horizontal();
        line.addView(kit.text(hidden() ? PRIVATE_VALUE : signedMoney(today.getChange()), 17, color, true));
        if (today.getPercent() != null)
            line.addView(kit.text("  " + signedPercent(today.getPercent()), 13, color, true));
        body.addView(line);
        int shown = 0;
        for (Insights.Coin c : today.getMovers()) {
            if (shown++ == 3) break;
            LinearLayout row = kit.horizontal();
            row.setPadding(0, dp(6), 0, 0);
            row.addView(kit.text(c.getSymbol(), 13, kit.ink, true), new LinearLayout.LayoutParams(dp(64), -2));
            double pc = c.getChangeTodayPercent() == null ? 0 : c.getChangeTodayPercent();
            row.addView(kit.text(signedPercent(pc), 13, pc < 0 ? kit.negative : kit.positive, false),
                    new LinearLayout.LayoutParams(dp(72), -2));
            row.addView(kit.text(hidden() ? PRIVATE_VALUE : signedMoney(c.getChangeToday()), 13, kit.muted, false));
            body.addView(row);
        }
    }
}
