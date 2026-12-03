package com.coinfolio.portfolio.domain;

public final class QuoteRefreshPolicy {
    public static int minutes(int preference) {
        return preference == 15 || preference == 30 || preference == 60 ? preference : 5;
    }

    public static long remaining(long now, long lastSuccess, int preference) {
        if (lastSuccess <= 0 || lastSuccess > now) return 0;
        return Math.max(0, minutes(preference) * 60_000L - (now - lastSuccess));
    }

    public static boolean shouldFetch(boolean manual, boolean automatic, boolean covered,
                               long now, long lastSuccess, int interval, long sinceAttempt) {
        if (manual) return true;
        return automatic && sinceAttempt >= minutes(interval) * 60_000L
                && (!covered || remaining(now, lastSuccess, interval) == 0);
    }
}
