package com.coinfolio.portfolio;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Display-only completed UTC day windows. Never changes the reconstructed ledger. */
public final class HistoricalChartRange {
    public static final String HORIZON_DAY = "1d";
    public static final String HORIZON_WEEK = "7d";
    public static final String HORIZON_MONTH = "1m";
    public static final String HORIZON_QUARTER = "3m";
    public static final String HORIZON_YEAR = "1y";
    public static final String HORIZON_ALL = "all";

    private HistoricalChartRange() {}

    public static final class Selection {
        public final List<HistoricalReconstruction.Record> records;
        public final String firstDate;
        public final String endDate;
        public final int completeDays;
        public final int totalDays;

        private Selection(List<HistoricalReconstruction.Record> records, String endDate, int completeDays) {
            this.records = Collections.unmodifiableList(new ArrayList<>(records));
            this.firstDate = records.isEmpty() ? null : records.get(0).date;
            this.endDate = endDate;
            this.completeDays = completeDays;
            this.totalDays = records.size();
        }
    }

    public static boolean isSupported(String horizon) {
        return HORIZON_DAY.equals(horizon) || HORIZON_WEEK.equals(horizon) || HORIZON_MONTH.equals(horizon) || HORIZON_QUARTER.equals(horizon)
            || HORIZON_YEAR.equals(horizon) || HORIZON_ALL.equals(horizon);
    }

    static int days(String horizon) {
        switch(horizon) {
            case HORIZON_DAY:return 1;
            case HORIZON_WEEK:return 7;
            case HORIZON_MONTH:return 30;
            case HORIZON_QUARTER:return 90;
            case HORIZON_YEAR:return 365;
            case HORIZON_ALL:return Integer.MAX_VALUE;
            default:throw new IllegalArgumentException("Неизвестный период");
        }
    }

    static List<BalanceHistory.Record> observations(List<BalanceHistory.Record> records,String horizon,long now) {
        long start=HORIZON_ALL.equals(horizon)?Long.MIN_VALUE:now-days(horizon)*86_400_000L;
        List<BalanceHistory.Record> selected=new ArrayList<>();
        for(BalanceHistory.Record record:records)if(record.at>=start&&record.at<=now)selected.add(record);
        return selected;
    }

    /** Select BEFORE week/month aggregation so an earlier bucket cannot leak into the window. */
    public static Selection select(List<HistoricalReconstruction.Record> records, String horizon, String endDate) {
        if (records == null || records.size() > HistoricalReconstruction.MAX_DAYS || !isSupported(horizon))
            throw new IllegalArgumentException("Некорректный горизонт исторического графика.");
        LocalDate end = date(endDate);
        int days = days(horizon);
        LocalDate start = HORIZON_ALL.equals(horizon) ? null : end.minusDays(days - 1L);
        List<HistoricalReconstruction.Record> selected = new ArrayList<>();
        int complete = 0;
        String previous = null;
        for (HistoricalReconstruction.Record record : records) {
            if (record == null) throw new IllegalArgumentException("Некорректная запись исторического графика.");
            LocalDate day = date(record.date);
            if (previous != null && previous.compareTo(record.date) >= 0)
                throw new IllegalArgumentException("Даты исторического графика должны идти по возрастанию.");
            previous = record.date;
            if (day.isAfter(end) || (start != null && day.isBefore(start))) continue;
            selected.add(record);
            if (record.totalValue != null) complete++;
        }
        return new Selection(selected, endDate, complete);
    }

    private static LocalDate date(String value) {
        if (value == null || !value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"))
            throw new IllegalArgumentException("Некорректная дата исторического графика.");
        try {
            LocalDate parsed = LocalDate.parse(value);
            if (parsed.getYear() < 1) throw new DateTimeException("Year is outside supported range");
            return parsed;
        } catch (DateTimeException error) {
            throw new IllegalArgumentException("Некорректная дата исторического графика.", error);
        }
    }
}
