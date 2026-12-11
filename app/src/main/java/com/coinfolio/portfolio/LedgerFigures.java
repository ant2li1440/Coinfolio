package com.coinfolio.portfolio;

import java.util.Map;

/** What the open ledger needs from the screen: prices, ranks, how a quantity reads and its texts. */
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

    @Override public String text(int id, Object... args) {
        return Texts.get(a, id, args);
    }
}
