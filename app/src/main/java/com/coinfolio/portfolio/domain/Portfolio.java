package com.coinfolio.portfolio.domain;

import com.coinfolio.portfolio.R;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;

/**
 * Portfolio records and arithmetic without Android or Firebase dependencies. The rules a record must meet
 * and the date formats are in LedgerRules; the methods here hand over to it under their old names.
 */
public final class Portfolio {
    private Portfolio() {}

    public static final double MAX_INPUT = 1e15;
    public static final double MAX_INVESTED = 1e30;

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
        Asset listed = listed(id);
        return listed != null ? listed : new Asset(id, id.toUpperCase(Locale.ROOT), id, "◈");
    }

    /** The coin of the app's own list under [id]; null when the list has none. */
    public static Asset listed(String id) {
        for (Asset a : ASSETS) if (a.id.equals(id)) return a;
        return null;
    }

    /** Validates the metadata chosen for a custom asset. */
    public static void validateAsset(Asset asset) { LedgerRules.validateAsset(asset); }

    /** Convert the stored ISO date to the day-first format shown in the app. */
    public static String displayDate(String iso) { return LedgerRules.displayDate(iso); }

    /** Strictly converts day-first entry to the ISO date used in storage. */
    public static String parseDisplayDate(String displayed) { return LedgerRules.parseDisplayDate(displayed); }

    /**
     * A purchase. [price] (of one coin) and [invested] (the amount paid) are in USD, and every calculation uses
     * them. A purchase paid in another currency also keeps its [deal] as made; its USD price and amount are the
     * deal's at the deal's rate. A purchase made in USD has no deal.
     */
    public static final class Purchase {
        public final String id;
        public final String coin;
        public final double quantity;
        public final double price;
        public final String date;
        public final double invested;
        public final Deal deal;

        /** Compatibility for records created before an explicit amount was stored. */
        public Purchase(String id, String coin, double quantity, double price, String date) {
            this(id, coin, quantity, price, date, quantity * price);
        }

        public Purchase(String id, String coin, double quantity, double price, String date,
                        double invested) {
            this(id, coin, quantity, price, date, invested, null);
        }

        /** A purchase paid in another currency: [deal] as made, counted in USD at its rate. */
        public Purchase(String id, String coin, double quantity, String date, Deal deal) {
            this(id, coin, quantity, deal.usdPrice(), date, deal.usdAmount(), deal);
        }

        private Purchase(String id, String coin, double quantity, double price, String date,
                         double invested, Deal deal) {
            this.id = id;
            this.coin = coin;
            this.quantity = quantity;
            this.price = price;
            this.date = date;
            this.invested = invested;
            this.deal = deal;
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

    /** Throws with a reason the user can read when [asset] may not be stored. */
    public static void validate(OtherAsset asset) { LedgerRules.validate(asset); }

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

        Holding(String coin, double purchasedQuantity, double cost, double tradeCost,
                double feeQuantity, double adjustmentQuantity, BigDecimal exactNetQuantity,
                double realized, double soldQuantity, double grossCost) {
            if (!Double.isFinite(purchasedQuantity) || purchasedQuantity < 0
                    || !Double.isFinite(cost) || cost < 0
                    || !Double.isFinite(tradeCost) || tradeCost < 0
                    || !Double.isFinite(feeQuantity) || feeQuantity < 0
                    || !Double.isFinite(adjustmentQuantity) || exactNetQuantity == null)
                throw new IllegalArgumentException(UserTexts.get(R.string.portfolio_size_invalid));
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
                throw new IllegalArgumentException(UserTexts.get(R.string.portfolio_size_invalid));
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
            throw new IllegalArgumentException(UserTexts.get(R.string.invalid_coin_quantity));
        return BigDecimal.valueOf(purchased).subtract(BigDecimal.valueOf(fees))
            .add(BigDecimal.valueOf(adjustments));
    }

    /** Exact decimal difference for a target-balance correction, without binary dust. */
    public static double quantityDifference(double target, double current) {
        if (!Double.isFinite(target) || !Double.isFinite(current))
            throw new IllegalArgumentException(UserTexts.get(R.string.enter_valid_coins));
        return finiteQuantity(BigDecimal.valueOf(target).subtract(BigDecimal.valueOf(current)));
    }

    private static double finiteQuantity(BigDecimal exactQuantity) {
        final double quantity = exactQuantity.doubleValue();
        if (!Double.isFinite(quantity))
            throw new IllegalArgumentException(UserTexts.get(R.string.total_quantity_too_large));
        if (quantity == 0 && exactQuantity.signum() != 0)
            throw new IllegalArgumentException(UserTexts.get(R.string.balance_too_small));
        return quantity == 0 ? 0 : quantity;
    }

    private static double finiteRatio(double numerator, double denominator) {
        if (!(denominator > 0)) return Double.NaN;
        final double ratio = numerator / denominator;
        return Double.isFinite(ratio) ? ratio : Double.NaN;
    }

    /** Throws with a reason the user can read when [purchase] may not be stored or counted. */
    public static void validate(Purchase purchase) { LedgerRules.validate(purchase); }

    /** Throws with a reason the user can read when [operation] may not be stored or counted. */
    public static void validate(BalanceOperation operation) { LedgerRules.validate(operation); }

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
        if (purchases == null) throw new IllegalArgumentException(UserTexts.get(R.string.no_purchase_list));
        if (operations == null) throw new IllegalArgumentException(UserTexts.get(R.string.no_operation_list));
        final Map<String, CoinTotals> totals = new LinkedHashMap<>();
        for (Purchase p : purchases) {
            validate(p);
            totals.computeIfAbsent(p.coin, ignored -> new CoinTotals());
        }
        for (BalanceOperation operation : operations) {
            validate(operation);
            totals.computeIfAbsent(operation.coin, ignored -> new CoinTotals());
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
        for (Map.Entry<String, CoinTotals> entry : totals.entrySet()) {
            final CoinTotals total = entry.getValue();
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
                throw new IllegalArgumentException(UserTexts.get(R.string.balance_would_be_negative, holding.coin));
        }
    }
}
