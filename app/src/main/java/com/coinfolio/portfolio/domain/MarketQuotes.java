package com.coinfolio.portfolio.domain;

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
}
