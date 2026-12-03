package com.coinfolio.portfolio.data;

import com.coinfolio.portfolio.*;
import com.coinfolio.portfolio.domain.*;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

public final class HistoryRateLimit extends IOException {
    public final long retryAt;

    public HistoryRateLimit(long retryAt) {
        super("HTTP 429");
        this.retryAt = retryAt;
    }

    public static HistoryRateLimit from(HttpURLConnection connection) {
        long now = System.currentTimeMillis();
        long at = now + 60_000;
        String header = connection.getHeaderField("Retry-After");
        if (header != null) {
            try {
                long seconds = Math.max(0, Long.parseLong(header.trim()));
                at = Math.max(at, now + Math.min(seconds, (Long.MAX_VALUE - now) / 1000) * 1000);
            } catch (NumberFormatException invalidSeconds) {
                try {
                    at = Math.max(at, ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME)
                            .toInstant().toEpochMilli());
                } catch (java.time.DateTimeException invalidDate) { /* Use the minimum pause. */ }
            }
        }
        return new HistoryRateLimit(at);
    }
}
