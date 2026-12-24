package com.coinfolio.portfolio.domain;

import static com.coinfolio.portfolio.domain.MarketQuotes.dailyQuote;
import static com.coinfolio.portfolio.domain.MarketQuotes.hourlyQuote;
import static com.coinfolio.portfolio.domain.MarketQuotes.nowQuote;
import static com.coinfolio.portfolio.domain.PerformanceSeries.DAY_MS;
import static com.coinfolio.portfolio.domain.PerformanceSeries.HOUR_MS;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import com.coinfolio.portfolio.domain.MarketQuotes.Quote;
import com.coinfolio.portfolio.domain.PerformanceSeries.Point;

/**
 * The price history of a coin that is watched, not recorded: one the portfolio has no purchases or operations of
 * (a coin an exchange holds alone), so PerformanceSeries.build has nothing to count.
 *
 * <p>Its points say the coin's market price and nothing else: no value, nothing invested, no return. The days run
 * from the first day a close is known for to yesterday, each at its close, then now at the price of now; the hours
 * are the closes of the last 24. A missing close is carried forward as PerformanceSeries carries it (the coin is
 * then reported as estimated); with none to carry the point has no price and reports the coin as excluded.
 */
public final class WatchSeries {
    private WatchSeries() {}

    /**
     * @param daily  ISO date -> USD close of that UTC day, of {@code coin}
     * @param hourly epoch second of the hourly close -> USD, of {@code coin}
     * @param live   the latest USD quote of {@code coin}, taken at {@code quoteTime}; null without one
     */
    public static PerformanceSeries build(Map<String, Double> daily, Map<Long, Double> hourly, Double live,
                                          long quoteTime, long now, String coin) {
        LocalDate today = LocalDate.ofEpochDay(Math.floorDiv(now, DAY_MS));
        List<Point> days = new ArrayList<>();
        LocalDate first = firstClose(daily, today);
        for (LocalDate day = first; day != null && day.isBefore(today); day = day.plusDays(1)) {
            days.add(point((day.toEpochDay() + 1) * DAY_MS - 1, dailyQuote(daily, day), coin, false));
        }
        Quote current = nowQuote(live, quoteTime, now, hourly, daily);
        days.add(point(now, current, coin, true));

        List<Point> hours = new ArrayList<>();
        long lastClose = Math.floorDiv(now, HOUR_MS) * HOUR_MS;
        for (long close = lastClose - 23 * HOUR_MS; close <= lastClose; close += HOUR_MS) {
            hours.add(point(close, hourlyQuote(hourly, close / 1000), coin, false));
        }
        if (lastClose < now) hours.add(point(now, current, coin, true));
        return new PerformanceSeries(Collections.unmodifiableList(days), Collections.unmodifiableList(hours), now);
    }

    /** The first day before [today] that [daily] has a usable close of; null without one. */
    private static LocalDate firstClose(Map<String, Double> daily, LocalDate today) {
        LocalDate first = null;
        if (daily == null) return null;
        for (Map.Entry<String, Double> close : daily.entrySet()) {
            Double price = close.getValue();
            if (price == null || !(price > 0) || !Double.isFinite(price)) continue;
            LocalDate day;
            try {
                day = LocalDate.parse(close.getKey());
            } catch (DateTimeParseException unreadable) {
                continue;
            }
            if (day.isBefore(today) && (first == null || day.isBefore(first))) first = day;
        }
        return first;
    }

    /** A point of prices alone at [at]: the price of [quote], or none. */
    private static Point point(long at, Quote quote, String coin, boolean live) {
        List<String> none = Collections.emptyList(), it = Collections.singletonList(coin);
        return new Point(at, null, 0, 0, 0, 1, quote == null ? null : quote.price, null, null, null,
                quote == null ? it : none, quote != null && quote.estimated ? it : none, live);
    }
}
