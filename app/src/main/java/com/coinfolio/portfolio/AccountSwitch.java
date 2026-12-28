package com.coinfolio.portfolio;

import com.coinfolio.portfolio.data.*;
import com.coinfolio.portfolio.data.LedgerState;
import com.coinfolio.portfolio.ui.asset.AssetTab;
import com.coinfolio.portfolio.domain.*;
import com.google.firebase.auth.*;
import java.util.*;

/**
 * Opens an account or another portfolio of it: closes everything that belonged to the previous one,
 * restores the screen saved before a recreation, and starts listening to the new ledger; once it
 * has loaded, opens again the form that was open before the recreation (FormMemory). Signed out
 * before the recreation and still, the sign-in form that was open opens again at once.
 */
final class AccountSwitch {
    private final MainActivity a;
    /** The screen saved before a recreation, restored when the same account opens again. */
    String restoredUiUid;
    String restoredCoin;
    boolean restoreUiPending = false;

    AccountSwitch(MainActivity a) {
        this.a = a;
    }

    void switchAccount(FirebaseUser user) {
        AccountSession account = a.account;
        Navigator nav = a.nav;
        String uid = user == null ? null : user.getUid();
        if (Objects.equals(uid, account.activeUid) && a.screen.drawn) return;
        if (uid == null || (account.activeUid != null && !uid.equals(account.activeUid))) {
            DailySummary.clear(a);
            Exchanges.clearAll(a);
            AppContainer.of(a).getWalletRepository().forgetAll();
            AppContainer.of(a).getWalletMoves().forgetAll();
            AppContainer.of(a).getNfts().forgetAll();
            AppContainer.of(a).getNftPictures().forgetAll();
            AppContainer.of(a).getWalletConnector().cancel();
            AppContainer.of(a).forgetWalletsKey();
            AppContainer.of(a).forgetOwnStakes();
            AppContainer.of(a).getRewards().forgetAll();
            AppContainer.of(a).getAlerts().forgetAll();
            UnlockWork.forget(a);
            PriceAlertWork.schedule(a);
            WalletWork.schedule(a);
        }
        a.motion.settle();
        // The screen was saved for this account and is made again: what was chosen on it is kept.
        final boolean same = restoreUiPending && uid != null && uid.equals(restoredUiUid);
        a.tabs.reset(same);
        a.pages.homeSummary().reset();
        a.pages.portfolioRows().reset();
        final long generation = account.next();
        a.pages.analyticsPage().reset(same);
        a.records.otherAssets.clear();
        a.services.history().resetAccount();
        a.dialogs().dismissAll();
        if (account.activeUid != null && !Objects.equals(account.activeUid, uid)) a.services.files().forget();
        account.close();
        if (account.activeUid != null || uid == null) nav.open("portfolio");
        a.events.ledgerChanged.cancel();
        a.held.stop();
        a.records.setHeld(HeldRecords.NONE);
        a.records.forgetFigures();
        a.screen.historicalInputsDirty = true;
        account.activeBook = uid == null ? null
                : a.getPreferences(android.content.Context.MODE_PRIVATE).getString("book/" + uid, null);
        account.books.clear();
        account.backups = uid == null ? null : new LocalBackups(a, account.storeKey(uid));
        a.services.backupStager().open(account.backups);
        if (account.backups != null) account.backups.start();
        a.models.quotesModel().forgetAttempts();
        account.activeUid = uid;
        a.services.sync().reset();
        nav.selectedCoinId = null;
        nav.assetHistoryCoin = null;
        a.models.quotesModel().markIdle();
        a.models.quotesModel().setError(null);
        if (same) {
            nav.selectedCoinId = Portfolio.validCoinId(restoredCoin) ? restoredCoin : null;
        } else {
            // A form of the signed-out screen is kept while the screen is still signed out; any other form goes.
            if (!(restoreUiPending && uid == null && restoredUiUid == null)) a.formMemory.forget();
            if (restoreUiPending) nav.open("portfolio");
            a.models.portfolioModel().reset();
            a.models.assetModel().setTab(AssetTab.OVERVIEW);
            a.assetDetailsExpanded = false;
            a.models.purchasesModel().setNewestFirst(true);
            a.pages.purchasesPage().reset();
        }
        restoreUiPending = false;
        restoredCoin = null;
        restoredUiUid = null;
        a.services.recorder().reset();
        if (uid != null) {
            if (a.models.quotesModel().getTime() == 0) a.services.quoteControls().loadCache();
            a.services.recorder().open(uid);
        }
        a.render();
        if (uid == null && a.formMemory.waiting()) a.formMemory.reopen(this::reopenSignedOut);
        if (user != null) {
            account.repository = new CloudRepository(uid, account.activeBook);
            account.ledger = new LedgerRepository(uid, account.activeBook, account.repository);
            account.ledgerJob = account.ledger.observe(a, (was, now) -> {
                if (account.sameSession(uid, generation)) applyLedger(was, now);
            });
            account.ledger.start();
            a.held.start();
            // An answer of a wallet's app may have come while this one was closed.
            a.pages.wallets().getConnection().resumed();
        }
    }

    void applyLedger(LedgerState was, LedgerState now) {
        a.services.sync().apply(was, now);
        // The form kept before a recreation opens again once the portfolio it writes to has loaded.
        if (a.formMemory.waiting() && a.services.sync().ready()) a.formMemory.reopen(this::reopenForm);
    }

    /** Opens the form [kind] kept before the recreation (FormMemory) again, for what [args] says. */
    private void reopenForm(String kind, android.os.Bundle args) {
        if (OtherAssetsScreen.KIND.equals(kind)) a.pages.others().reopen(args);
        else if (BooksScreen.KIND.equals(kind)) a.pages.booksScreen().reopen(args);
        else if (ExchangesScreen.KIND.equals(kind)) a.pages.exchanges().reopen(args);
        else if (WalletForms.KIND.equals(kind)) a.pages.wallets().getPages().reopen(args);
        else if (OwnStakeForm.KIND.equals(kind)) a.pages.ownStakes().reopen(args);
        else a.services.forms().reopen(kind, args);
    }

    /** Opens the form of the signed-out screen [kind] kept before the recreation (FormMemory) again. */
    private void reopenSignedOut(String kind, android.os.Bundle args) {
        if (SignIn.EMAIL.equals(kind)) a.signIn.askEmail();
    }

    /** Opens another portfolio: the whole app switches to its records, like a separate account. */
    void openBook(String id) {
        FirebaseUser user = a.auth.getCurrentUser();
        if (user == null) return;
        android.content.SharedPreferences.Editor edit = a.getPreferences(android.content.Context.MODE_PRIVATE).edit();
        if (id == null) edit.remove("book/" + user.getUid());
        else edit.putString("book/" + user.getUid(), id);
        edit.apply();
        a.nav.selectedSection = "portfolio";
        a.nav.selectedCoinId = null;
        a.nav.assetHistoryCoin = null;
        a.account.activeUid = null;  // forces a full reload of the ledger for the chosen portfolio
        switchAccount(user);
    }
}
