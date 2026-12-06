package com.coinfolio.portfolio;

import java.util.Map;

/** What the open ledger needs from the screen: prices, ranks and how a quantity reads. */
final class LedgerFigures implements OpenLedger.Host {
    private final MainActivity a;

    LedgerFigures(MainActivity a) {
        this.a = a;
    }

    @Override public Map<String, Double> quotes() {
        return a.models.quotes();
    }

    @Override public Map<String, Integer> ranks() {
        return a.models.quotesModel().getRanks();
    }

    @Override public String quantity(double n) {
        return a.amounts.quantity(n);
    }
}
