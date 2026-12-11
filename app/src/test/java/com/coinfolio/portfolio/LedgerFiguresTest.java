package com.coinfolio.portfolio;

import com.coinfolio.portfolio.domain.*;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.google.firebase.FirebaseApp;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

/**
 * Golden figures of the open portfolio as the screens read them: holdings, values, the analytics
 * snapshot and its cache, coin names and the balance check before a write. Pinned to the cent on
 * the screen fixture's ledger, so moving this state out of the activity cannot change a number.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class LedgerFiguresTest {
    private ActivityController<MainActivity> controller;
    private final ScreensVisualTest fixture = new ScreensVisualTest();
    private static final double CENT = 0.005;

    @Before public void start() throws Exception {
        if (FirebaseApp.getApps(RuntimeEnvironment.getApplication()).isEmpty())
            FirebaseApp.initializeApp(RuntimeEnvironment.getApplication());
        AppLanguage.use(false);
        OfflineQuotes.install(RuntimeEnvironment.getApplication());
        controller = Robolectric.buildActivity(MainActivity.class).setup();
        fixture.activity = controller.get();
        fixture.seed();
    }

    @After public void stop() { controller.pause().stop().destroy(); }

    private PortfolioAnalytics.Snapshot snapshot() throws Exception {
        return (PortfolioAnalytics.Snapshot) fixture.invoke("analyticsSnapshot");
    }

    private Portfolio.Holding holding(String coin) throws Exception {
        return (Portfolio.Holding) fixture.invoke("holding", new Class<?>[]{String.class}, coin);
    }

    @SuppressWarnings("unchecked")
    private List<Portfolio.Purchase> purchases() throws Exception {
        return (List<Portfolio.Purchase>) fixture.get("purchases");
    }

    @Test public void theSnapshotTotalsAreTheGoldenOnes() throws Exception {
        PortfolioAnalytics.Snapshot s = snapshot();
        assertEquals(50468.00, s.invested, CENT);
        assertEquals(57146.64, s.totalValue, CENT);
        assertEquals(7696.64, s.totalProfit, CENT);
        assertEquals(6, s.rows.size());
        assertTrue(s.missingQuotes.isEmpty());
        assertTrue(s.invalidBalances.isEmpty());
        assertTrue(s.complete);
    }

    @Test public void holdingsAndTheirValuesAreTheGoldenOnes() throws Exception {
        // coin, quantity, cost, realized, sold, value
        Object[][] gold = {
                {"bitcoin", 0.4496, 26478.00, 598.00, 0.05, 30752.64},
                {"dogecoin", 0.0, 0.00, 420.00, 12000.0, 0.00},
                {"ethereum", 4.5, 12620.00, 0.00, 0.0, 14130.00},
        };
        for (Object[] row : gold) {
            String coin = (String) row[0];
            Portfolio.Holding h = holding(coin);
            assertEquals(coin, (double) row[1], h.quantity, 1e-9);
            assertEquals(coin, (double) row[2], h.cost, CENT);
            assertEquals(coin, (double) row[3], h.realized, CENT);
            assertEquals(coin, (double) row[4], h.soldQuantity, 1e-9);
            assertTrue(coin, h.balanceValid);
            Double value = (Double) fixture.invoke("holdingValue", new Class<?>[]{Portfolio.Holding.class}, h);
            assertEquals(coin, (double) row[5], value, CENT);
        }
        assertNull("No records, no holding", holding("cardano"));
    }

    @Test public void coinNamesComeFromTheLedgerOrTheCatalog() throws Exception {
        Portfolio.Asset btc = (Portfolio.Asset) fixture.invoke("asset", new Class<?>[]{String.class}, "bitcoin");
        Object symbols = fixture.invoke("symbols", new Class<?>[]{List.class}, Arrays.asList("bitcoin", "ethereum"));
        @SuppressWarnings("unchecked") List<Portfolio.Asset> all = (List<Portfolio.Asset>) fixture.invoke("allAssets");
        assertEquals("BTC", btc.symbol);
        assertEquals("BTC, ETH", symbols);
        assertEquals(20, all.size());
        assertEquals("bitcoin", all.get(0).id);
        assertEquals("aptos", all.get(all.size() - 1).id);
    }

    @Test public void aWriteThatDeepensADeficitIsRefused() throws Exception {
        List<Portfolio.BalanceOperation> ops = new ArrayList<>();
        ops.add(Portfolio.BalanceOperation.sale("x", "ethereum", 10, 3000, 30000, "2026-06-10", ""));
        try {
            fixture.invoke("validateBalances", new Class<?>[]{List.class, List.class}, purchases(), ops);
            fail("Selling 10 ETH out of 4.5 must be refused");
        } catch (java.lang.reflect.InvocationTargetException e) {
            assertEquals("Недостаточно ETH. После операции остаток: −5,5. Проверьте комиссии и покупки.",
                    e.getCause().getMessage());
        }
        ops.clear();
        ops.add(Portfolio.BalanceOperation.sale("y", "ethereum", 1, 3000, 3000, "2026-06-10", ""));
        fixture.invoke("validateBalances", new Class<?>[]{List.class, List.class}, purchases(), ops);
    }

    @Test public void theSnapshotIsKeptUntilTheLedgerChanges() throws Exception {
        PortfolioAnalytics.Snapshot first = snapshot();
        assertSame("Kept while nothing changed", first, snapshot());
        fixture.invoke("onLedgerSnapshot", new Class<?>[]{boolean.class, boolean.class}, false, true);
        assertSame("Sync metadata alone keeps the figures", first, snapshot());
        purchases().add(new Portfolio.Purchase("n1", "ethereum", 1, 3000, "2026-06-01", 3000));
        fixture.invoke("onLedgerSnapshot", new Class<?>[]{boolean.class, boolean.class}, true, true);
        PortfolioAnalytics.Snapshot second = snapshot();
        assertNotSame("New records are counted", first, second);
        assertEquals(53468.00, second.invested, CENT);
    }
}
