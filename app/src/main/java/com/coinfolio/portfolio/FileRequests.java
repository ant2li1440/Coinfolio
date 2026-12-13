package com.coinfolio.portfolio;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

/**
 * A JSON export, a JSON import, an Excel export or a trades file asked of the system file picker. The request
 * remembers the account that asked; the chosen file waits until that account's ledger is fully
 * loaded, because the picker can return after the screen was recreated and before Firebase has
 * delivered a complete snapshot. Both survive recreation in the saved state.
 */
final class FileRequests {
    static final int EXPORT = BackupActions.EXPORT;
    static final int IMPORT = BackupActions.IMPORT;
    static final int EXCEL = BackupActions.EXCEL;
    static final int TRADES = BackupActions.TRADES;

    interface Host {
        /** The account whose ledger is open, or null. */
        String openUid();
        /** The account signed in to Firebase, or null. */
        String signedInUid();
        /** The screen can still act: not finishing or destroyed, Firebase ready. */
        boolean alive();
        /** The open account's ledger is attached (its cloud repository exists). */
        boolean ledgerOpen();
        boolean readFailed();
        boolean amountsHidden();
        boolean ledgerReady();
        /** The last write succeeded, so an export would not miss changes. */
        boolean exportReady();
        void writeExport(Uri uri);
        void readImport(Uri uri);
        void writeExcel(Uri uri);
        void readTrades(Uri uri);
        /** Keeps access to [uri] with the read/write grants in [flags]. */
        void keepAccess(Uri uri, int flags);
        void toast(String message);
    }

    private final Context context;
    private final Host host;
    /** The picker is open for this account and kind. */
    String fileRequestUid;
    int fileRequestKind;
    /** A file was chosen and waits for this account's ledger. */
    String deferredFileUid;
    int deferredFileKind;
    Uri deferredFileUri;

    FileRequests(Context context, Host host) {
        this.context = context;
        this.host = host;
    }

    /** The picker for [kind] is about to open for the open account. */
    void asked(int kind) {
        fileRequestUid = host.openUid();
        fileRequestKind = kind;
    }

    /** Another account: nothing asked or chosen before still applies. */
    void forget() {
        fileRequestUid = null;
        fileRequestKind = 0;
        forgetChosen();
    }

    /** The picker answered [request]; false when it is not a file request. */
    boolean answered(int request, int result, Intent data) {
        if (request != EXPORT && request != IMPORT && request != EXCEL && request != TRADES) return false;
        String uid = fileRequestUid;
        int kind = fileRequestKind;
        fileRequestUid = null;
        fileRequestKind = 0;
        if (result != Activity.RESULT_OK || data == null || data.getData() == null) return true;
        if (uid == null || kind != request) {
            host.toast(text(R.string.file_request_lost));
            return true;
        }
        Uri uri = data.getData();
        int grants = data.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        try {
            host.keepAccess(uri, grants);
        } catch (SecurityException ignored) {
            // A one-time grant still lets this request read or write the file.
        }
        deferredFileUid = uid;
        deferredFileKind = request;
        deferredFileUri = uri;
        resume();
        return true;
    }

    /** Runs the chosen file's export or import once its account's ledger is ready; drops it if it can't. */
    void resume() {
        if (deferredFileUri == null || !host.alive()) return;
        String signed = host.signedInUid();
        if (signed == null || !signed.equals(deferredFileUid)) {
            forgetChosen();
            host.toast(text(R.string.file_request_account_changed));
            return;
        }
        if (!deferredFileUid.equals(host.openUid()) || !host.ledgerOpen()) return;
        if (host.readFailed()) {
            forgetChosen();
            host.toast(text(R.string.file_request_read_failed));
            return;
        }
        if ((deferredFileKind == IMPORT || deferredFileKind == TRADES) && host.amountsHidden()) {
            forgetChosen();
            host.toast(text(R.string.file_request_amounts_hidden));
            return;
        }
        if (!host.ledgerReady()) return;
        Uri uri = deferredFileUri;
        int kind = deferredFileKind;
        forgetChosen();
        if (kind == EXPORT) {
            if (!host.exportReady()) {
                host.toast(text(R.string.file_request_save_failed));
                return;
            }
            host.writeExport(uri);
        } else if (kind == IMPORT) {
            host.readImport(uri);
        } else if (kind == EXCEL) {
            host.writeExcel(uri);
        } else if (kind == TRADES) {
            host.readTrades(uri);
        }
    }

    void save(Bundle state) {
        state.putString("fileRequestUid", fileRequestUid);
        state.putInt("fileRequestKind", fileRequestKind);
        state.putString("deferredFileUid", deferredFileUid);
        state.putInt("deferredFileKind", deferredFileKind);
        if (deferredFileUri != null) state.putString("deferredFileUri", deferredFileUri.toString());
    }

    void restore(Bundle state) {
        fileRequestUid = state.getString("fileRequestUid");
        fileRequestKind = state.getInt("fileRequestKind", 0);
        deferredFileUid = state.getString("deferredFileUid");
        deferredFileKind = state.getInt("deferredFileKind", 0);
        String uri = state.getString("deferredFileUri");
        if (uri != null) deferredFileUri = Uri.parse(uri);
    }

    private String text(int id) {
        return Texts.get(context, id);
    }

    private void forgetChosen() {
        deferredFileUid = null;
        deferredFileKind = 0;
        deferredFileUri = null;
    }
}
