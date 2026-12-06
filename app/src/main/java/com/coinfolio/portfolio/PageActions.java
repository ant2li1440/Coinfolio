package com.coinfolio.portfolio;

import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.ui.asset.AssetTab;

/**
 * Moves between pages: tells the navigator where to go and draws the page. The navigator keeps
 * the state; this is what a tap on a tab, a coin or the back arrow does.
 */
final class PageActions {
    private final MainActivity a;

    PageActions(MainActivity a) {
        this.a = a;
    }

    /** A bottom tab; drawn only when the tab changes. */
    void navigate(String section) {
        if (a.nav.tab(section)) a.render();
    }

    void openHistory() {
        a.nav.open("history");
        a.render();
    }

    /** A coin's page, opened on its overview with the details folded. */
    void openAsset(String coin) {
        if (a.nav.openCoin(coin)) {
            a.models.assetModel().setTab(AssetTab.OVERVIEW);
            a.assetDetailsExpanded = false;
        }
        a.render();
    }

    /** A coin's page from a history link; ignored for a broken id or without an account. */
    void openAssetHistory(String coin) {
        if (Portfolio.validCoinId(coin) && a.account.activeUid != null) openAsset(coin);
    }

    void returnToPreviousScreen() {
        a.nav.back();
        a.render();
    }

    /** The «+» in the bottom bar; ignored while a dialog is open. */
    void addPurchaseFromNavigation() {
        if (!a.dialogs().anyShowing()) a.services.forms().showPurchase(null);
    }
}
