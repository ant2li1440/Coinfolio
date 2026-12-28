package com.coinfolio.portfolio;

import android.os.Bundle;

/**
 * What the screen keeps across recreation and process death: tab positions, the open section
 * and coin, an unanswered folder or file request, the history horizon, the open form and what is
 * typed in it (FormMemory). The keys are part of the saved state of installed apps and must not
 * change.
 */
final class SavedScreen {
    private final MainActivity a;

    SavedScreen(MainActivity a) {
        this.a = a;
    }

    /** Restores what [save] kept; [state] is null on a fresh start. */
    void restore(Bundle state) {
        if (state == null) return;
        Bundle positions = state.getBundle("tabPositions");
        if (positions != null) a.tabs.positions.putAll(positions);
        a.folder.requestUid = state.getString("folderRequestUid");
        a.nav.restore(state.getString("selectedSection"), state.getStringArrayList("sectionsUnder"));
        a.switcher.restoredUiUid = state.getString("uiUid");
        a.switcher.restoredCoin = state.getString("selectedCoin");
        a.assetDetailsExpanded = state.getBoolean("assetDetailsExpanded", false);
        a.pages.connectionsMemory().restore(state.getInt("connectionsTab", 0), state.getString("connectionsQuery"));
        a.pages.nftMemory().setItem(state.getString("nftOpened"));
        a.pages.unlockMemory().restore(state.getString("unlockOpened"), state.getBoolean("unlocksAll"),
                state.getInt("unlocksMonths"));
        a.switcher.restoreUiPending = true;
        a.services.files().restore(state);
        a.formMemory.restore(state);
    }

    void save(Bundle state) {
        a.screen.rememberTabPosition();
        state.putBundle("tabPositions", new Bundle(a.tabs.positions));
        state.putString("folderRequestUid", a.folder.requestUid);
        state.putString("uiUid", a.account.activeUid);
        state.putString("selectedCoin", a.nav.selectedCoinId);
        state.putBoolean("assetDetailsExpanded", a.assetDetailsExpanded);
        state.putString("selectedSection", a.nav.selectedSection);
        state.putStringArrayList("sectionsUnder", a.nav.under());
        state.putString("historicalHorizon", a.services.history().horizon());
        state.putInt("historicalWindow", a.services.history().window());
        state.putInt("historicalBack", a.services.history().back());
        state.putInt("connectionsTab", a.pages.connectionsMemory().getTab());
        state.putString("connectionsQuery", a.pages.connectionsMemory().getQuery());
        state.putString("nftOpened", a.pages.nftMemory().getItem());
        state.putString("unlockOpened", a.pages.unlockMemory().getCoin());
        state.putBoolean("unlocksAll", a.pages.unlockMemory().getAll());
        state.putInt("unlocksMonths", a.pages.unlockMemory().getMonths());
        a.services.files().save(state);
        a.formMemory.save(state);
    }
}
