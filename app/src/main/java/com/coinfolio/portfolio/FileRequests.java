package com.coinfolio.portfolio;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

/**
 * A JSON export, a JSON import, an Excel export, a trades file or a gains report (CSV or Excel) asked of the system
 * file picker. The request remembers the account that asked, and what was chosen before (a gains report's year and
 * method, a copy under a password); the chosen file waits until that account's ledger is fully
 * loaded, because the picker can return after the screen was recreated and before Firebase has
 * delivered a complete snapshot. Both survive recreation in the saved state.
 */
final class FileRequests {
    static final int EXPORT = BackupActions.EXPORT;
    static final int IMPORT = BackupActions.IMPORT;
    static final int EXCEL = BackupActions.EXCEL;
    static final int TRADES = BackupActions.TRADES;
    static final int GAINS_CSV = BackupActions.GAINS_CSV;
    static final int GAINS_XLSX = BackupActions.GAINS_XLSX;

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
        /** Writes the JSON copy, under a password when [detail] says so (BackupActions.SEALED). */
        void writeExport(Uri uri, String detail);
        void readImport(Uri uri);
        void writeExcel(Uri uri);
        void readTrades(Uri uri);
        /** Writes the gains report of [choice] (its year and method) as [kind]: GAINS_CSV or GAINS_XLSX. */
        void writeGains(Uri uri, int kind, String choice);
        /** Keeps access to [uri] with the read/write grants in [flags]. */
        void keepAccess(Uri uri, int flags);
        void toast(String message);
    }

    private final Context context;
    private final Host host;
    /** The picker is open for this account and kind. */
    String fileRequestUid;
    int fileRequestKind;
    /** What the request is for besides its kind (a gains report's year and method, BackupActions.SEALED), or null. */
    String fileRequestDetail;
    /** A file was chosen and waits for this account's ledger. */
    String deferredFileUid;
    int deferredFileKind;
    Uri deferredFileUri;
    String deferredFileDetail;

    FileRequests(Context context, Host host) {
        this.context = context;
        this.host = host;
    }

    /** The picker for [kind] is about to open for the open account. */
    void asked(int kind) {
        asked(kind, null);
    }

    /** The picker for [kind] is about to open for the open account, for [detail] (see fileRequestDetail). */
    void asked(int kind, String detail) {
        fileRequestUid = host.openUid();
        fileRequestKind = kind;
        fileRequestDetail = detail;
    }

    /** Another account: nothing asked or chosen before still applies. */
    void forget() {
        fileRequestUid = null;
        fileRequestKind = 0;
        fileRequestDetail = null;
        forgetChosen();
    }

    /** The picker answered [request]; false when it is not a file request. */
    boolean answered(int request, int result, Intent data) {
        if (!isFile(request)) return false;
        String uid = fileRequestUid;
        int kind = fileRequestKind;
        String detail = fileRequestDetail;
        fileRequestUid = null;
        fileRequestKind = 0;
        fileRequestDetail = null;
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
        deferredFileDetail = detail;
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
        String detail = deferredFileDetail;
        forgetChosen();
        if (kind == EXPORT) {
            if (!host.exportReady()) {
                host.toast(text(R.string.file_request_save_failed));
                return;
            }
            host.writeExport(uri, detail);
        } else if (kind == IMPORT) {
            host.readImport(uri);
        } else if (kind == EXCEL) {
            host.writeExcel(uri);
        } else if (kind == TRADES) {
            host.readTrades(uri);
        } else if (kind == GAINS_CSV || kind == GAINS_XLSX) {
            host.writeGains(uri, kind, detail);
        }
    }

    void save(Bundle state) {
        state.putString("fileRequestUid", fileRequestUid);
        state.putInt("fileRequestKind", fileRequestKind);
        state.putString("fileRequestDetail", fileRequestDetail);
        state.putString("deferredFileUid", deferredFileUid);
        state.putInt("deferredFileKind", deferredFileKind);
        if (deferredFileUri != null) state.putString("deferredFileUri", deferredFileUri.toString());
        state.putString("deferredFileDetail", deferredFileDetail);
    }

    void restore(Bundle state) {
        fileRequestUid = state.getString("fileRequestUid");
        fileRequestKind = state.getInt("fileRequestKind", 0);
        fileRequestDetail = state.getString("fileRequestDetail");
        deferredFileUid = state.getString("deferredFileUid");
        deferredFileKind = state.getInt("deferredFileKind", 0);
        String uri = state.getString("deferredFileUri");
        if (uri != null) deferredFileUri = Uri.parse(uri);
        deferredFileDetail = state.getString("deferredFileDetail");
    }

    /** [request] is one of the file kinds above. */
    private static boolean isFile(int request) {
        return request == EXPORT || request == IMPORT || request == EXCEL || request == TRADES
                || request == GAINS_CSV || request == GAINS_XLSX;
    }

    private String text(int id) {
        return Texts.get(context, id);
    }

    private void forgetChosen() {
        deferredFileUid = null;
        deferredFileKind = 0;
        deferredFileUri = null;
        deferredFileDetail = null;
    }
}
