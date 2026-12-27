package com.coinfolio.portfolio;

import java.util.Map;
import java.util.Set;

/**
 * What the screen does when the cloud ledger or the recorded history changes: forgets the figures
 * worked out from old records, keeps the local backup in step, and redraws once per burst of
 * changes rather than on every snapshot.
 */
final class LedgerEvents {
    private final MainActivity a;
    /** A burst of ledger snapshots ends in one redraw and one price check. */
    final MainTimer ledgerChanged;
    private final MainTimer historyChanged;

    LedgerEvents(MainActivity a) {
        this.a = a;
        ledgerChanged = a.timers.timer(() -> {
            a.requestRender();
            a.services.quoteControls().load();
        });
        historyChanged = a.timers.timer(a::requestRender);
    }

    /**
     * A ledger snapshot arrived. [ledgerContents]: the records themselves changed; [anyChange]:
     * anything changed, including only the sync state.
     */
    void onLedgerSnapshot(boolean ledgerContents, boolean anyChange) {
        ServiceGraph services = a.services;
        if (anyChange) services.backupStager().changed();
        // With the ledger loaded, or other coins kept in it, what the exchanges add to it is worked out again.
        a.held.ledgerChanged();
        if (ledgerContents) {
            a.records.forgetFigures();
            a.screen.historicalInputsDirty = true;
            // An earlier purchase may need the rates of earlier days.
            a.currency.refreshDayRates();
        }
        services.backupStager().queue();
        if (!anyChange) {
            // Only sync metadata changed (from cache, pending writes): update the status line.
            if (a.screen.cloudStatus != null || a.pages.settingsPage().shown()) a.updateCloudStatus();
            else if (!services.sync().ready() || services.sync().pendingWrites()) a.requestRender();
            return;
        }
        ledgerChanged.schedule(a.held.redrawDelay());
    }

    /** New history observations were stored; redraw if a history chart is on screen. */
    void observationsChanged() {
        if (!a.services.history().inView()) return;
        historyChanged.schedule(32);
    }

    /** Records the values just priced, once the server has confirmed the ledger. */
    void saveFreshHistory(Map<String, Double> fresh, Set<String> requested, long at) {
        if (!a.services.sync().confirmed()) return;
        boolean pricesFresh = a.models.quotesModel().getError() == null;
        a.services.recorder().save(a.records.analyticsSnapshot(), fresh, requested, at, pricesFresh);
    }
}
