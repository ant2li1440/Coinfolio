package com.coinfolio.portfolio.domain;

import java.time.LocalDate;
import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;

/** Portfolio arithmetic and validation without Android or Firebase dependencies. */
public final class Portfolio {
    private Portfolio() {}

    public static final double MAX_INPUT = 1e15;
    public static final double MAX_INVESTED = 1e30;
    private static final DateTimeFormatter DISPLAY_DATE = DateTimeFormatter
        .ofPattern("dd-MM-uuuu", Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);

    public static final class Asset {
        public final String id;
        public final String symbol;
        public final String name;
        public final String glyph;

        public Asset(String id, String symbol, String name, String glyph) {
            this.id = id;
            this.symbol = symbol;
            this.name = name;
            this.glyph = glyph;
        }

        @Override public String toString() { return name + " (" + symbol + ")"; }
    }

    public static final List<Asset> ASSETS = Collections.unmodifiableList(Arrays.asList(
        new Asset("bitcoin", "BTC", "Bitcoin", "₿"),
        new Asset("ethereum", "ETH", "Ethereum", "Ξ"),
        new Asset("solana", "SOL", "Solana", "◎"),
        new Asset("tether", "USDT", "Tether", "₮"),
        new Asset("binancecoin", "BNB", "BNB", "B"),
        new Asset("ripple", "XRP", "XRP", "X"),
        new Asset("usd-coin", "USDC", "USD Coin", "$"),
        new Asset("dogecoin", "DOGE", "Dogecoin", "Ð"),
        new Asset("cardano", "ADA", "Cardano", "A"),
        new Asset("tron", "TRX", "TRON", "T"),
        new Asset("avalanche-2", "AVAX", "Avalanche", "A"),
        new Asset("chainlink", "LINK", "Chainlink", "⬡"),
        new Asset("polkadot", "DOT", "Polkadot", "●"),
        new Asset("the-open-network", "TON", "Toncoin", "T"),
        new Asset("sui", "SUI", "Sui", "S"),
        new Asset("litecoin", "LTC", "Litecoin", "Ł"),
        new Asset("shiba-inu", "SHIB", "Shiba Inu", "S"),
        new Asset("uniswap", "UNI", "Uniswap", "U"),
        new Asset("near", "NEAR", "NEAR Protocol", "N"),
        new Asset("aptos", "APT", "Aptos", "A")
    ));

    /** CoinGecko IDs are safe path components, independent of the default catalog. */
    public static boolean validCoinId(String id) {
        return id != null && id.matches("[a-z0-9][a-z0-9._-]{0,127}");
    }

    /** Returns a default definition or a safe display fallback for a dynamic ID. */
    public static Asset asset(String id) {
        if (!validCoinId(id)) return null;
        for (Asset a : ASSETS) if (a.id.equals(id)) return a;
        return new Asset(id, id.toUpperCase(Locale.ROOT), id, "◈");
    }

    /** Validates the metadata chosen for a custom asset. */
    public static void validateAsset(Asset asset) {
        if (asset == null || !validCoinId(asset.id))
            throw new IllegalArgumentException("Укажите корректный идентификатор CoinGecko.");
        if (asset.name == null || asset.name.trim().isEmpty() || asset.name.trim().length() > 100)
            throw new IllegalArgumentException("Название актива должно содержать от 1 до 100 символов.");
        if (asset.symbol == null || asset.symbol.trim().isEmpty() || asset.symbol.trim().length() > 24)
            throw new IllegalArgumentException("Тикер актива должен содержать от 1 до 24 символов.");
    }

    /** Convert the stored ISO date to the day-first format shown in the app. */
    public static String displayDate(String iso) {
        return parseIsoDate(iso).format(DISPLAY_DATE);
    }

    /** Strictly converts day-first entry to the ISO date used in storage. */
    public static String parseDisplayDate(String displayed) {
        if (displayed == null || !displayed.matches("\\d{2}-\\d{2}-\\d{4}"))
            throw new IllegalArgumentException("Укажите дату в формате ДД-ММ-ГГГГ.");
        try {
            LocalDate date = LocalDate.parse(displayed, DISPLAY_DATE);
            if (date.getYear() < 1) throw new DateTimeParseException("Year", displayed, 6);
            return date.toString();
        } catch (DateTimeParseException error) {
            throw new IllegalArgumentException("Укажите существующую календарную дату.");
        }
    }

    private static LocalDate parseIsoDate(String iso) {
        if (iso == null || !iso.matches("\\d{4}-\\d{2}-\\d{2}"))
            throw new IllegalArgumentException("Укажите дату в формате ГГГГ-ММ-ДД.");
        try {
            LocalDate date = LocalDate.parse(iso);
            if (date.getYear() < 1) throw new DateTimeParseException("Year", iso, 0);
            return date;
        } catch (DateTimeParseException error) {
            throw new IllegalArgumentException("Укажите существующую календарную дату.");
        }
    }

    public static final class Purchase {
        public final String id;
        public final String coin;
        public final double quantity;
        public final double price;
        public final String date;
        public final double invested;

        /** Compatibility for records created before an explicit amount was stored. */
        public Purchase(String id, String coin, double quantity, double price, String date) {
            this(id, coin, quantity, price, date, quantity * price);
        }

        public Purchase(String id, String coin, double quantity, double price, String date,
                        double invested) {
            this.id = id;
            this.coin = coin;
            this.quantity = quantity;
            this.price = price;
            this.date = date;
            this.invested = invested;
        }
    }

    public static final String FEE = "fee", ADJUSTMENT = "adjustment", SALE = "sale", INCOME = "income";

    /**
     * Balance changes. Fees are negative, adjustments may have either sign; both are
     * quantity-only. A sale is negative too and also carries its price and the USD
     * actually received (after the exchange fee); price and proceeds are NaN otherwise.
     */
    public static final class BalanceOperation {
        public final String id;
        public final String coin;
        public final String type;
        public final double quantity;
        public final String date;
        public final String note;
        public final double price;
        public final double proceeds;

        public BalanceOperation(String id, String coin, String type, double quantity,
                                String date, String note) {
            this(id, coin, type, quantity, date, note, Double.NaN, Double.NaN);
        }

        public BalanceOperation(String id, String coin, String type, double quantity,
                                String date, String note, double price, double proceeds) {
            this.id = id;
            this.coin = coin;
            this.type = type;
            this.quantity = quantity;
            this.date = date;
            this.note = note;
            this.price = price;
            this.proceeds = proceeds;
        }

        public boolean isSale() { return SALE.equals(type); }

        /** Staking, earn, airdrops: coins received; their market value at receipt is income. */
        public boolean isIncome() { return INCOME.equals(type); }

        /** Price and USD amount are recorded for sales and income. */
        public boolean isPriced() { return isSale() || isIncome(); }

        public static BalanceOperation income(String id, String coin, double quantity, double price,
                                              double value, String date, String note) {
            return new BalanceOperation(id, coin, INCOME, quantity, date, note, price, value);
        }

        /** Coins sold, as a positive number; 0 for other operations. */
        public double soldQuantity() { return isSale() ? -quantity : 0; }

        public static BalanceOperation sale(String id, String coin, double quantity, double price,
                                            double proceeds, String date, String note) {
            return new BalanceOperation(id, coin, SALE, -quantity, date, note, price, proceeds);
        }
    }

    /** Something outside crypto (cash, deposit, gold, property): a name, a value and its currency. */
    public static final class OtherAsset {
        public final String id;
        public final String name;
        public final double value;
        public final String currency;

        public OtherAsset(String id, String name, double value, String currency) {
            this.id = id; this.name = name; this.value = value; this.currency = currency;
        }
    }

    public static void validate(OtherAsset asset) {
        if (asset == null || asset.id == null || !asset.id.matches("[A-Za-z0-9_-]{1,128}"))
            throw new IllegalArgumentException("Некорректный идентификатор актива.");
        if (asset.name == null || asset.name.trim().isEmpty() || asset.name.trim().length() > 100)
            throw new IllegalArgumentException("Название должно содержать от 1 до 100 символов.");
        if (!Double.isFinite(asset.value) || asset.value < 0 || asset.value > MAX_INVESTED)
            throw new IllegalArgumentException("Стоимость должна быть неотрицательным числом.");
        if (!"USD".equals(asset.currency) && !"EUR".equals(asset.currency) && !"RUB".equals(asset.currency))
            throw new IllegalArgumentException("Валюта: USD, EUR или RUB.");
    }

    public static final class Holding {
        public final String coin;
        /** Quantity originally received in purchase records, before balance operations. */
        public final double purchasedQuantity;
        /** Total quantity paid as fees, represented as a positive number. */
        public final double feeQuantity;
        /** Signed total of manual balance adjustments. */
        public final double adjustmentQuantity;
        /** Current net quantity; a genuine negative balance is retained for error display. */
        public final double quantity;
        public final boolean balanceValid;
        public final double cost;
        /** Break-even based on actual investment and current net quantity; NaN at <= 0. */
        public final double average;
        /** Weighted recorded trade price, based on purchased quantity, not net quantity. */
        public final double tradeAverage;
        /** Profit already taken by sales: proceeds minus the average cost of the coins sold. */
        public final double realized;
        /** Coins sold, as a positive number. */
        public final double soldQuantity;
        /** All money ever put into this coin by purchases; the base of its total return. */
        public final double grossCost;

        public Holding(String coin, double quantity, double cost) {
            this(coin, quantity, cost, cost);
        }

        public Holding(String coin, double quantity, double cost, double tradeCost) {
            this(coin, quantity, cost, tradeCost, 0, 0);
        }

        public Holding(String coin, double purchasedQuantity, double cost, double tradeCost,
                       double feeQuantity, double adjustmentQuantity) {
            this(coin, purchasedQuantity, cost, tradeCost, feeQuantity, adjustmentQuantity,
                 exactNet(purchasedQuantity, feeQuantity, adjustmentQuantity));
        }

        private Holding(String coin, double purchasedQuantity, double cost, double tradeCost,
                        double feeQuantity, double adjustmentQuantity, BigDecimal exactNetQuantity) {
            this(coin, purchasedQuantity, cost, tradeCost, feeQuantity, adjustmentQuantity, exactNetQuantity,
                 0, 0, cost);
        }

        private Holding(String coin, double purchasedQuantity, double cost, double tradeCost,
                        double feeQuantity, double adjustmentQuantity, BigDecimal exactNetQuantity,
                        double realized, double soldQuantity, double grossCost) {
            if (!Double.isFinite(purchasedQuantity) || purchasedQuantity < 0
                    || !Double.isFinite(cost) || cost < 0
                    || !Double.isFinite(tradeCost) || tradeCost < 0
                    || !Double.isFinite(feeQuantity) || feeQuantity < 0
                    || !Double.isFinite(adjustmentQuantity) || exactNetQuantity == null)
                throw new IllegalArgumentException("Суммарный размер портфеля слишком велик или некорректен.");
            this.coin = coin;
            this.purchasedQuantity = purchasedQuantity;
            this.feeQuantity = feeQuantity;
            this.adjustmentQuantity = adjustmentQuantity;
            // Sum canonical decimal representations of the original input quantities
            // before this one conversion. A tolerance must not erase a real remainder
            // just because the history contains large, canceling balance changes.
            final double net = finiteQuantity(exactNetQuantity);
            this.quantity = net == 0 ? 0 : net;
            this.balanceValid = exactNetQuantity.signum() >= 0;
            this.cost = cost;
            this.average = finiteRatio(cost, this.quantity);
            this.tradeAverage = finiteRatio(tradeCost, purchasedQuantity);
            if (!Double.isFinite(realized) || !Double.isFinite(soldQuantity) || soldQuantity < 0
                    || !Double.isFinite(grossCost) || grossCost < 0)
                throw new IllegalArgumentException("Суммарный размер портфеля слишком велик или некорректен.");
            this.realized = realized;
            this.soldQuantity = soldQuantity;
            this.grossCost = grossCost;
        }

        /** Total profit: unrealised at {@code value} plus realised; null without a value. */
        public Double totalProfit(Double value) {
            if (value == null) return null;
            double profit = value - cost + realized;
            return Double.isFinite(profit) ? profit : null;
        }
    }

    private static BigDecimal exactNet(double purchased, double fees, double adjustments) {
        if (!Double.isFinite(purchased) || !Double.isFinite(fees) || !Double.isFinite(adjustments))
            throw new IllegalArgumentException("Некорректное количество монет.");
        return BigDecimal.valueOf(purchased).subtract(BigDecimal.valueOf(fees))
            .add(BigDecimal.valueOf(adjustments));
    }

    /** Exact decimal difference for a target-balance correction, without binary dust. */
    public static double quantityDifference(double target, double current) {
        if (!Double.isFinite(target) || !Double.isFinite(current))
            throw new IllegalArgumentException("Укажите корректное количество монет.");
        return finiteQuantity(BigDecimal.valueOf(target).subtract(BigDecimal.valueOf(current)));
    }

    private static double finiteQuantity(BigDecimal exactQuantity) {
        final double quantity = exactQuantity.doubleValue();
        if (!Double.isFinite(quantity))
            throw new IllegalArgumentException("Суммарное количество монет слишком велико.");
        if (quantity == 0 && exactQuantity.signum() != 0)
            throw new IllegalArgumentException("Остаток монет слишком мал для точного представления.");
        return quantity == 0 ? 0 : quantity;
    }

    private static double finiteRatio(double numerator, double denominator) {
        if (!(denominator > 0)) return Double.NaN;
        final double ratio = numerator / denominator;
        return Double.isFinite(ratio) ? ratio : Double.NaN;
    }

    public static void validate(Purchase purchase) {
        if (purchase == null) throw new IllegalArgumentException("Покупка не указана.");
        if (!validCoinId(purchase.coin))
            throw new IllegalArgumentException("Укажите корректный идентификатор CoinGecko.");
        if (!Double.isFinite(purchase.quantity) || purchase.quantity <= 0 || purchase.quantity > MAX_INPUT)
            throw new IllegalArgumentException("Количество должно быть больше нуля и не превышать 10¹⁵.");
        if (!Double.isFinite(purchase.price) || purchase.price < 0 || purchase.price > MAX_INPUT)
            throw new IllegalArgumentException("Цена должна быть неотрицательной и не превышать 10¹⁵ USD.");
        if (!Double.isFinite(purchase.quantity * purchase.price))
            throw new IllegalArgumentException("Сумма покупки слишком велика.");
        if (!Double.isFinite(purchase.invested) || purchase.invested < 0 || purchase.invested > MAX_INVESTED)
            throw new IllegalArgumentException("Вложенная сумма должна быть неотрицательной и не превышать 10³⁰ USD.");
        final LocalDate date = parseIsoDate(purchase.date);
        if (date.isAfter(LocalDate.now()))
            throw new IllegalArgumentException("Дата покупки должна быть не позднее сегодняшнего дня.");
    }

    public static void validate(BalanceOperation operation) {
        if (operation == null) throw new IllegalArgumentException("Операция с балансом не указана.");
        if (!validCoinId(operation.coin))
            throw new IllegalArgumentException("Укажите корректный идентификатор CoinGecko.");
        if (!FEE.equals(operation.type) && !ADJUSTMENT.equals(operation.type) && !SALE.equals(operation.type)
                && !INCOME.equals(operation.type))
            throw new IllegalArgumentException(
                    "Укажите тип операции: комиссия, корректировка, продажа или начисление.");
        if (!Double.isFinite(operation.quantity) || operation.quantity == 0
                || Math.abs(operation.quantity) > MAX_INPUT)
            throw new IllegalArgumentException(
                    "Количество операции должно быть ненулевым и не превышать 10¹⁵ по модулю.");
        if (FEE.equals(operation.type) && operation.quantity >= 0)
            throw new IllegalArgumentException("Количество списанной комиссии должно быть отрицательным.");
        if (operation.isIncome() && operation.quantity <= 0)
            throw new IllegalArgumentException("Количество начисленных монет должно быть больше нуля.");
        if (operation.isPriced()) {
            if (operation.isSale() && operation.quantity >= 0)
                throw new IllegalArgumentException("Количество проданных монет должно быть больше нуля.");
            if (!Double.isFinite(operation.price) || operation.price < 0 || operation.price > MAX_INPUT)
                throw new IllegalArgumentException("Цена продажи должна быть неотрицательной и не превышать 10¹⁵ USD.");
            if (!Double.isFinite(operation.proceeds) || operation.proceeds < 0 || operation.proceeds > MAX_INVESTED)
                throw new IllegalArgumentException("Полученная сумма должна быть неотрицательной.");
        } else if (!Double.isNaN(operation.price) || !Double.isNaN(operation.proceeds)) {
            throw new IllegalArgumentException("Цена и сумма указываются только для продажи или начисления.");
        }
        if (operation.note == null || operation.note.length() > 500)
            throw new IllegalArgumentException("Примечание должно содержать не более 500 символов.");
        final LocalDate date = parseIsoDate(operation.date);
        if (date.isAfter(LocalDate.now()))
            throw new IllegalArgumentException("Дата операции должна быть не позднее сегодняшнего дня.");
    }

    /** Existing purchase-only callers keep their behavior without a migration. */
    public static List<Holding> holdings(List<Purchase> purchases) {
        return holdings(purchases, Collections.emptyList());
    }

    /**
     * Quantity-only operations never change invested cost or purchased trade prices.
     * Zero and negative holdings remain present, including sunk investments.
     */
    public static List<Holding> holdings(List<Purchase> purchases,
                                         List<BalanceOperation> operations) {
        if (purchases == null) throw new IllegalArgumentException("Список покупок не указан.");
        if (operations == null) throw new IllegalArgumentException("Список операций не указан.");
        final Map<String, Totals> totals = new LinkedHashMap<>();
        for (Purchase p : purchases) {
            validate(p);
            totals.computeIfAbsent(p.coin, ignored -> new Totals());
        }
        for (BalanceOperation operation : operations) {
            validate(operation);
            totals.computeIfAbsent(operation.coin, ignored -> new Totals());
        }
        // Average cost depends on order: a sale removes cost at the average of that moment.
        // Same date: purchases, then fees and adjustments, then sales.
        final List<Object> events = new ArrayList<>(purchases);
        events.addAll(operations);
        events.sort((a, b) -> {
            int order = eventDate(a).compareTo(eventDate(b));
            return order != 0 ? order : Integer.compare(eventRank(a), eventRank(b));
        });
        for (Object event : events) {
            if (event instanceof Purchase) totals.get(((Purchase) event).coin).add((Purchase) event);
            else totals.get(((BalanceOperation) event).coin).add((BalanceOperation) event);
        }
        final List<Holding> result = new ArrayList<>();
        for (Map.Entry<String, Totals> entry : totals.entrySet()) {
            final Totals total = entry.getValue();
            result.add(total.holding(entry.getKey()));
        }
        return result;
    }

    private static String eventDate(Object event) {
        return event instanceof Purchase ? ((Purchase) event).date : ((BalanceOperation) event).date;
    }

    private static int eventRank(Object event) {
        if (event instanceof Purchase) return 0;
        BalanceOperation operation = (BalanceOperation) event;
        return operation.isSale() ? 2 : operation.isIncome() ? 0 : 1;
    }

    /** Throws for real overdraw; callers may use it before saving a proposed edit. */
    public static void requireNonNegativeBalances(List<Purchase> purchases,
                                                   List<BalanceOperation> operations) {
        for (Holding holding : holdings(purchases, operations)) {
            if (!holding.balanceValid)
                throw new IllegalArgumentException("Баланс монеты " + holding.coin
                    + " станет отрицательным. Проверьте покупки, комиссии и корректировки.");
        }
    }

    /** Neumaier compensated sums reduce loss of small entries in a large category. */
    private static final class Sum {
        private double sum;
        private double correction;

        public void add(double value) {
            final double next = sum + value;
            if (!Double.isFinite(next))
                throw new IllegalArgumentException("Суммарный размер портфеля слишком велик.");
            final double delta = Math.abs(sum) >= Math.abs(value)
                ? (sum - next) + value : (value - next) + sum;
            correction += delta;
            if (!Double.isFinite(correction))
                throw new IllegalArgumentException("Суммарный размер портфеля слишком велик.");
            sum = next;
        }

        public double value() {
            final double result = sum + correction;
            if (!Double.isFinite(result))
                throw new IllegalArgumentException("Суммарный размер портфеля слишком велик.");
            return result;
        }
    }

    /** Running totals of one coin; events must arrive in date order (see holdings). */
    public static final class Totals {
        public final Sum purchased = new Sum();
        public final Sum cost = new Sum();
        public final Sum grossCost = new Sum();
        public final Sum tradeCost = new Sum();
        public final Sum fees = new Sum();
        public final Sum adjustments = new Sum();
        public final Sum sold = new Sum();
        public final Sum received = new Sum();
        public final Sum realized = new Sum();
        public BigDecimal net = BigDecimal.ZERO;

        public void add(Purchase purchase) {
            purchased.add(purchase.quantity);
            net = net.add(BigDecimal.valueOf(purchase.quantity));
            cost.add(purchase.invested);
            grossCost.add(purchase.invested);
            tradeCost.add(purchase.quantity * purchase.price);
        }

        public void add(BalanceOperation operation) {
            if (operation.isSale()) {
                // Average cost: the coins sold take their proportional share of the cost basis.
                final double held = net.doubleValue();
                final double basis = Math.max(0, cost.value());
                final double sell = operation.soldQuantity();
                final double removed = held > 0 ? basis * Math.min(1, sell / held) : 0;
                cost.add(-removed);
                realized.add(operation.proceeds - removed);
                sold.add(sell);
            } else if (operation.isIncome()) {
                // Received coins: their value at receipt is both their cost basis and income.
                cost.add(operation.proceeds);
                realized.add(operation.proceeds);
                received.add(operation.quantity);
            } else if (FEE.equals(operation.type)) {
                fees.add(-operation.quantity);
            } else {
                adjustments.add(operation.quantity);
            }
            net = net.add(BigDecimal.valueOf(operation.quantity));
        }

        public Holding holding(String coin) {
            double basis = cost.value();
            if (basis < 0 && basis > -1e-6) basis = 0;   // rounding left by removing the whole basis
            return new Holding(coin, purchased.value(), basis, tradeCost.value(),
                    fees.value(), adjustments.value(), net, realized.value(), sold.value(), grossCost.value());
        }
    }
}
