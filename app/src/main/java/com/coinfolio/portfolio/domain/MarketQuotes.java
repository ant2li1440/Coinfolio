package com.coinfolio.portfolio.domain;

import static com.coinfolio.portfolio.domain.PerformanceSeries.DAY_MS;
import static com.coinfolio.portfolio.domain.PerformanceSeries.HOUR_MS;
import static com.coinfolio.portfolio.domain.PerformanceSeries.LIVE_FRESH_MS;
import static com.coinfolio.portfolio.domain.PerformanceSeries.MAX_CARRY_DAYS;
import static com.coinfolio.portfolio.domain.PerformanceSeries.MAX_CARRY_HOURS;

import java.time.LocalDate;
import java.util.Map;

/**
 * Finds the market price PerformanceSeries values a coin at: the daily close of a day or the hourly close of
 * an hour, carried forward for at most MAX_CARRY_DAYS days or MAX_CARRY_HOURS hours. A carried price is
 * marked estimated; a missing, zero, negative or non-finite one is never used.
 */
final class MarketQuotes {
    private MarketQuotes() {}

    static final class Quote {
        public final double price;
        public final boolean estimated;
        public Quote(double price, boolean estimated) { this.price = price; this.estimated = estimated; }
    }

    static Quote dailyQuote(Map<String, Double> series, LocalDate day) {
        if (series == null) return null;
        for (int back = 0; back <= MAX_CARRY_DAYS; back++) {
            Double price = series.get(day.minusDays(back).toString());
            if (price != null && price > 0 && Double.isFinite(price)) return new Quote(price, back > 0);
        }
        return null;
    }

    static Quote hourlyQuote(Map<Long, Double> series, long closeSecond) {
        if (series == null) return null;
        for (int back = 0; back <= MAX_CARRY_HOURS; back++) {
            Double price = series.get(closeSecond - back * 3600L);
            if (price != null && price > 0 && Double.isFinite(price)) return new Quote(price, back > 0);
        }
        return null;
    }

    /**
     * The price a coin is valued at {@code now}: its {@code live} quote taken at {@code quoteTime} while that is
     * fresh (LIVE_FRESH_MS); else the latest hourly close, unless the live quote is no older than that close may be
     * carried; else the stale live quote, estimated; else today's daily close, estimated. Null with none of them.
     */
    static Quote nowQuote(Double live, long quoteTime, long now, Map<Long, Double> hourly, Map<String, Double> daily) {
        boolean usable = live != null && live > 0 && Double.isFinite(live);
        if (usable && quoteTime > 0 && now - quoteTime <= LIVE_FRESH_MS) return new Quote(live, false);
        // A stale live quote must not override a newer market close.
        long latestHour = Math.floorDiv(now, HOUR_MS) * HOUR_MS;
        Quote hour = hourlyQuote(hourly, latestHour / 1000);
        if (hour != null && (!usable || quoteTime < latestHour - MAX_CARRY_HOURS * HOUR_MS)) return hour;
        if (usable) return new Quote(live, true);
        Quote day = dailyQuote(daily, LocalDate.ofEpochDay(Math.floorDiv(now, DAY_MS)));
        return day == null ? null : new Quote(day.price, true);
    }
}
