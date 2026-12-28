package com.coinfolio.portfolio;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.os.Bundle;

import com.google.firebase.FirebaseApp;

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
 * The saved screen state keeps its key names: a state written by an installed version must
 * still be read after an update. Save writes every key; restore reads them back.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, qualifiers = "w393dp-h852dp-xxhdpi")
public class SavedScreenTest {
    private ActivityController<MainActivity> controller;
    private MainActivity activity;

    @Before public void start() {
        if (FirebaseApp.getApps(RuntimeEnvironment.getApplication()).isEmpty())
            FirebaseApp.initializeApp(RuntimeEnvironment.getApplication());
        AppLanguage.use(false);
        AuroraTheme.setMode(RuntimeEnvironment.getApplication(), "light");
        OfflineQuotes.install(RuntimeEnvironment.getApplication());
        controller = Robolectric.buildActivity(MainActivity.class).setup();
        activity = controller.get();
    }

    @After public void stop() {
        controller.pause().stop().destroy();
    }

    @Test public void saveWritesEveryKey() {
        activity.nav.selectedSection = "history";
        activity.nav.selectedCoinId = "bitcoin";
        activity.assetDetailsExpanded = true;
        activity.folder.requestUid = "folder-user";
        activity.account.activeUid = "screen-user";
        activity.tabs.positions.putIntArray("analytics", new int[]{3, -40, 0});
        activity.services.history().setHorizon(com.coinfolio.portfolio.domain.PerformanceSeries.H_YEAR);
        activity.services.history().setWindow(45);
        activity.services.history().setBack(120);
        Bundle state = new Bundle();

        activity.saved.save(state);

        assertEquals("history", state.getString("selectedSection"));
        assertEquals("bitcoin", state.getString("selectedCoin"));
        assertTrue(state.getBoolean("assetDetailsExpanded"));
        assertEquals("folder-user", state.getString("folderRequestUid"));
        assertEquals("screen-user", state.getString("uiUid"));
        assertEquals(com.coinfolio.portfolio.domain.PerformanceSeries.H_YEAR, state.getString("historicalHorizon"));
        assertEquals("The days a chart is stretched to", 45, state.getInt("historicalWindow"));
        assertEquals("And how long before today they end", 120, state.getInt("historicalBack"));
        assertArrayEquals(new int[]{3, -40, 0}, state.getBundle("tabPositions").getIntArray("analytics"));
    }

    /**
     * A chart stretched to days of the past comes back with the screen (turned, or brought back by the system): the
     * new activity reads the period, the days and how long before today they end, as the old one saved them.
     */
    @Test public void theDaysOfAStretchedChartComeBackWithTheScreen() {
        activity.services.history().setHorizon(com.coinfolio.portfolio.domain.PerformanceSeries.H_YEAR);
        activity.services.history().setWindow(45);
        activity.services.history().setBack(120);

        controller.recreate();

        MainActivity again = controller.get();
        assertNotSame(activity, again);
        assertEquals(com.coinfolio.portfolio.domain.PerformanceSeries.H_YEAR, again.services.history().horizon());
        assertEquals(45, again.services.history().window());
        assertEquals(120, again.services.history().back());
    }

    @Test public void restoreReadsTheSameKeys() {
        Bundle positions = new Bundle();
        positions.putIntArray("purchases", new int[]{7, -12, 0});
        Bundle state = new Bundle();
        state.putBundle("tabPositions", positions);
        state.putString("folderRequestUid", "folder-user");
        state.putString("selectedSection", "settings");
        state.putString("uiUid", "screen-user");
        state.putString("selectedCoin", "ethereum");
        state.putBoolean("assetDetailsExpanded", true);

        activity.saved.restore(state);

        assertArrayEquals(new int[]{7, -12, 0}, activity.tabs.positions.getIntArray("purchases"));
        assertEquals("folder-user", activity.folder.requestUid);
        assertEquals("settings", activity.nav.selectedSection);
        assertEquals("screen-user", activity.switcher.restoredUiUid);
        assertEquals("ethereum", activity.switcher.restoredCoin);
        assertTrue(activity.assetDetailsExpanded);
        assertTrue(activity.switcher.restoreUiPending);
    }

    /** Those of the day's news and the like show what was loaded since; a name of no page is no page. */
    @Test public void restoreLeavesOutThePagesThatWouldBeEmpty() {
        for (String page : new String[]{"today", "insights", "other", "wallet/", "wallet/x", "connect/none", "gone",
                null}) {
            Bundle state = new Bundle();
            state.putString("selectedSection", page);

            activity.saved.restore(state);

            assertEquals(page, "portfolio", activity.nav.selectedSection);
        }
    }

    /** Back skips such a page too: it goes to the one under it. */
    @Test public void backLeadsToNoPageThatWouldBeEmpty() {
        Bundle state = new Bundle();
        state.putString("selectedSection", "wallet/3");
        state.putStringArrayList("sectionsUnder",
                new java.util.ArrayList<>(java.util.List.of("settings", "today", "gone")));

        activity.saved.restore(state);

        assertEquals(java.util.List.of("settings"), activity.nav.under());
        activity.nav.back();
        assertEquals("settings", activity.nav.selectedSection);
    }

    /** The user went to the wallet's app from the page that connects it, and the system ended this one meanwhile. */
    @Test public void thePagesOfWalletsAndExchangesComeBackWithWhatIsUnderThem() {
        for (String page : new String[]{"exchanges", "exchange/binance", "wallet/12", "connect/metamask",
            "security"}) {
            activity.nav.open("settings");
            activity.nav.openOver("exchanges");
            activity.nav.openOver(page);
            Bundle state = new Bundle();
            activity.saved.save(state);
            activity.nav.open("portfolio");

            activity.saved.restore(state);

            assertEquals(page, activity.nav.selectedSection);
            if (!page.equals("exchanges")) {
                activity.nav.back();
                assertEquals(page, "exchanges", activity.nav.selectedSection);
            }
            activity.nav.back();
            assertEquals(page, "settings", activity.nav.selectedSection);
            activity.nav.back();
            assertTrue(page, activity.nav.home());
        }
    }

    /** A coin opened from the page of a wallet is over it still. */
    @Test public void aCoinIsStillOverThePageItWasOpenedFrom() {
        activity.nav.open("wallet/3");
        activity.nav.openCoin("bitcoin");
        Bundle state = new Bundle();
        activity.saved.save(state);
        activity.nav.open("portfolio");

        activity.saved.restore(state);

        activity.nav.selectedCoinId = activity.switcher.restoredCoin;
        assertEquals("bitcoin", activity.nav.selectedCoinId);
        activity.nav.back();
        assertEquals("wallet/3", activity.nav.selectedSection);
    }

    /** Nothing of the pages of one account is left under those of another. */
    @Test public void theScreenOfAnotherAccountStartsAtHome() {
        Bundle state = new Bundle();
        state.putString("uiUid", "screen-user");
        state.putString("selectedSection", "wallet/3");
        state.putStringArrayList("sectionsUnder", new java.util.ArrayList<>(java.util.List.of("exchanges")));
        activity.saved.restore(state);
        assertEquals("wallet/3", activity.nav.selectedSection);

        activity.account.activeUid = "screen-user";
        activity.switcher.switchAccount(null);

        assertTrue(activity.nav.home());
        assertTrue(activity.nav.under().isEmpty());
    }

    /** Nor when the user signs out of the app that was open all along. */
    @Test public void signingOutLeavesNoPageUnderHome() {
        activity.account.activeUid = "screen-user";
        activity.switcher.restoreUiPending = false;
        activity.nav.open("exchanges");
        activity.nav.openOver("wallet/3");

        activity.switcher.switchAccount(null);

        assertTrue(activity.nav.home());
        assertTrue(activity.nav.under().isEmpty());
    }

    @Test public void theOpenFormIsSavedAndRestoredUnderItsKey() {
        android.app.Dialog dialog = new android.app.Dialog(activity);
        dialog.show();
        FormMemory.Form form = activity.formMemory.open("purchase", new Bundle());
        form.field("price", "60000");
        form.shown(dialog);
        Bundle state = new Bundle();

        activity.saved.save(state);
        dialog.dismiss();

        assertEquals("purchase", state.getBundle("openForm").getString("kind"));
        assertEquals("60000", state.getBundle("openForm").getBundle("fields").getString("price"));
        activity.saved.restore(state);
        assertTrue(activity.formMemory.waiting());
    }

    /** The account restored is another (here: none, signed out since): the form kept does not open again. */
    @Test public void aFormKeptForAnotherAccountDoesNotOpenAgain() {
        Bundle form = new Bundle();
        form.putString("kind", "purchase");
        Bundle state = new Bundle();
        state.putString("uiUid", "screen-user");
        state.putBundle("openForm", form);
        activity.saved.restore(state);
        activity.account.activeUid = "screen-user";

        activity.switcher.switchAccount(null);

        assertFalse(activity.formMemory.waiting());
    }

    @Test public void aFreshStartRestoresNothing() {
        activity.switcher.restoreUiPending = false;

        activity.saved.restore(null);

        assertFalse(activity.switcher.restoreUiPending);
        assertNull(activity.switcher.restoredUiUid);
    }
}
