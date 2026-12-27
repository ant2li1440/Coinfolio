package com.coinfolio.portfolio;

import com.coinfolio.portfolio.data.HeldRecords;
import com.coinfolio.portfolio.data.HeldRecordsRepository;
import com.coinfolio.portfolio.domain.Portfolio;
import java.util.Objects;
import kotlinx.coroutines.Job;

/**
 * Keeps what the exchanges add to the open portfolio's records (OpenLedger.setHeld) up to date while its session
 * lasts: worked out off the main thread once the ledger is loaded, and again when an exchange is read, moved to
 * another portfolio or disconnected, when a price of a past day is found, and when the coins the user keeps
 * change (an exchange's ticker is such a coin before any other). What comes changes the figures of every page.
 */
final class HeldWatch {
    /** The page is not drawn for a loaded ledger longer than this without what its exchanges add. */
    static final long WAIT_MS = 250;

    private final MainActivity a;
    /** What the last working-out was asked for: the portfolio and its coins; null when it was not loaded. */
    private String asked;
    /** What the exchanges add was asked for a ledger that came, and has not come yet. */
    private boolean waiting;
    /** The session's following of its exchanges; null when no session follows any. */
    private Job following;

    HeldWatch(MainActivity a) {
        this.a = a;
    }

    /** A session started: its portfolio's exchanges are followed until it ends. */
    void start() {
        asked = null;
        waiting = false;
        following = AppContainer.of(a).getHeldRecords().heldIn(a.account.scope(), this::open, this::got);
    }

    /** A session ended: nothing waits for it. */
    void stop() {
        asked = null;
        waiting = false;
        following = null;
    }

    /**
     * The open portfolio's ledger came or changed: with other coins kept, or just loaded, what the exchanges add
     * is worked out again.
     */
    void ledgerChanged() {
        if (following == null) return;
        String now = key();
        if (Objects.equals(now, asked)) return;
        asked = now;
        waiting = true;
        AppContainer.of(a).getHeldRecords().again();
    }

    /**
     * How long a redraw for a changed ledger waits: a moment as ever, and up to [WAIT_MS] while what the exchanges
     * add is on its way, so that the page is not drawn without it first and with it right after.
     */
    long redrawDelay() {
        return waiting ? WAIT_MS : 16;
    }

    private HeldRecordsRepository.Open open() {
        asked = key();
        return asked == null ? null : new HeldRecordsRepository.Open(a.account.activeBook, a.records.ownAssets());
    }

    /** The open portfolio and the coins kept in it, as one text; null while its ledger is not loaded. */
    private String key() {
        if (!a.services.sync().ready()) return null;
        StringBuilder key = new StringBuilder(String.valueOf(a.account.activeBook));
        for (Portfolio.Asset asset : a.records.ownAssets())
            key.append('|').append(asset.id).append(':').append(asset.symbol);
        return key.toString();
    }

    private void got(HeldRecords held) {
        boolean waited = waiting;
        waiting = false;
        boolean changed = a.records.setHeld(held);
        if (changed) {
            a.screen.historicalInputsDirty = true;
            // A purchase on an exchange may be earlier than any record: it needs the rates of earlier days.
            a.currency.refreshDayRates();
        }
        if (changed || waited) a.events.ledgerChanged.schedule(16);
    }
}
