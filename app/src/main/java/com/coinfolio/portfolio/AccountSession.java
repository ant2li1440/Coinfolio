package com.coinfolio.portfolio;

import android.app.Activity;

import androidx.lifecycle.LifecycleOwner;

import com.coinfolio.portfolio.data.CloudRepository;
import com.coinfolio.portfolio.data.LedgerRepository;
import com.google.firebase.auth.FirebaseUser;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import kotlinx.coroutines.CoroutineScope;

/**
 * The signed-in account and its open portfolio: the UID, a generation number that tells an
 * earlier session's callbacks apart (A → B → A), the portfolio and its cloud ledger, and the
 * local backups. Answers whether a callback still belongs to the session that started it, and
 * keeps the session's own work, which ends with it.
 */
final class AccountSession {
    private final Activity activity;
    private final Supplier<FirebaseUser> signedIn;

    /** The account whose ledger is open; null when signed out. */
    volatile String activeUid;
    /** UID alone cannot distinguish A → B → A callbacks from an earlier session. */
    volatile long accountGeneration;
    /** The open portfolio: null is the main one; others are listed in [books]. */
    String activeBook;
    final List<CloudRepository.Book> books = new ArrayList<>();
    /** Writes go here; null while signed out. */
    CloudRepository repository;
    /** The open portfolio's ledger as observable state; writes still go to [repository]. */
    LedgerRepository ledger;
    kotlinx.coroutines.Job ledgerJob;
    /** Daily local copies of the open portfolio; null while signed out. */
    LocalBackups backups;
    /** The open session's work; made when first asked for, ended with the session. */
    private CoroutineScope scope;

    AccountSession(Activity activity, Supplier<FirebaseUser> signedIn) {
        this.activity = activity;
        this.signedIn = signedIn;
    }

    /** [uid] is still the signed-in account with an open ledger, and the screen is alive. */
    boolean sameAccount(String uid) {
        FirebaseUser signed = signedIn.get();
        return !activity.isFinishing() && !activity.isDestroyed() && repository != null && uid != null
                && signed != null && uid.equals(signed.getUid()) && uid.equals(activeUid);
    }

    /** [sameAccount], and no other account was opened in between. */
    boolean sameSession(String uid, long generation) {
        return generation == accountGeneration && sameAccount(uid);
    }

    /** Whether a callback started now still belongs to this session when it runs. */
    BooleanSupplier session() {
        String uid = activeUid;
        long generation = accountGeneration;
        return () -> sameSession(uid, generation);
    }

    /** Local caches (history, backups) are kept per portfolio. */
    String storeKey(String uid) {
        return uid == null || activeBook == null ? uid : uid + "/" + activeBook;
    }

    /**
     * Where the open session's work runs, answering on the main thread: it is cancelled when another session
     * starts or the account is closed, so an answer for an earlier session never comes.
     */
    CoroutineScope scope() {
        if (scope == null) scope = Background.scope((LifecycleOwner) activity);
        return scope;
    }

    private void endScope() {
        Background.end(scope);
        scope = null;
    }

    /** Starts a new session: callbacks of every earlier one are ignored from now on, and its work is cancelled. */
    long next() {
        endScope();
        return ++accountGeneration;
    }

    /** Stops listening to the cloud ledger and cancels the session's work. */
    void close() {
        endScope();
        if (ledgerJob != null) {
            ledgerJob.cancel(null);
            ledgerJob = null;
        }
        if (ledger != null) {
            ledger.stop();
            ledger = null;
        }
        if (repository != null) {
            repository.stop();
            repository = null;
        }
    }
}
