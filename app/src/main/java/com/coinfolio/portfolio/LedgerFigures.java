package com.coinfolio.portfolio;

import com.coinfolio.portfolio.data.wallets.WalletPlaces;
import com.coinfolio.portfolio.domain.DisplayLedger;

import java.util.Map;

/**
 * What the open ledger needs from the screen: prices, ranks, how a quantity reads, its texts and the
 * display currency.
 */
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

    @Override public String heldTicker(String id) {
        return WalletPlaces.ticker(AppContainer.of(a).getWalletRepository().getState().getValue(), id);
    }

    @Override public DisplayLedger.Display display() {
        return a.currency.display();
    }
}
