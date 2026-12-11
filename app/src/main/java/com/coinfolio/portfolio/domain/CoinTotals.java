package com.coinfolio.portfolio.domain;

import static com.coinfolio.portfolio.domain.Portfolio.FEE;

import com.coinfolio.portfolio.R;
import com.coinfolio.portfolio.domain.Portfolio.BalanceOperation;
import com.coinfolio.portfolio.domain.Portfolio.Holding;
import com.coinfolio.portfolio.domain.Portfolio.Purchase;

import java.math.BigDecimal;

/** Running totals of one coin; events must arrive in date order (see holdings). */
public final class CoinTotals {
    /** Neumaier compensated sums reduce loss of small entries in a large category. */
    private static final class Sum {
        private double sum;
        private double correction;

        public void add(double value) {
            final double next = sum + value;
            if (!Double.isFinite(next))
                throw new IllegalArgumentException(UserTexts.get(R.string.portfolio_size_too_large));
            final double delta = Math.abs(sum) >= Math.abs(value)
                ? (sum - next) + value : (value - next) + sum;
            correction += delta;
            if (!Double.isFinite(correction))
                throw new IllegalArgumentException(UserTexts.get(R.string.portfolio_size_too_large));
            sum = next;
        }

        public double value() {
            final double result = sum + correction;
            if (!Double.isFinite(result))
                throw new IllegalArgumentException(UserTexts.get(R.string.portfolio_size_too_large));
            return result;
        }
    }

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
