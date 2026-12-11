package com.coinfolio.portfolio;

import android.app.Activity;
import android.content.Intent;

/**
 * The folder for automatic backups: asks the system folder picker for it, remembers which account
 * asked, and keeps lasting access to the folder the picker answers with, for that account only.
 */
final class BackupFolder {
    static final int REQUEST = 14;

    private final MainActivity a;
    /** The account that opened the folder picker; null when no picker is open. Saved with the screen. */
    String requestUid;

    BackupFolder(MainActivity a) {
        this.a = a;
    }

    void request(Intent intent) {
        requestUid = a.account.activeUid;
        a.startActivityForResult(intent, REQUEST);
    }

    /** The folder picker answered. The folder is kept only for the account that asked. */
    void answered(int result, Intent data) {
        String uid = requestUid;
        requestUid = null;
        if (result != Activity.RESULT_OK || data == null || data.getData() == null) return;
        if (!a.account.sameAccount(uid)) return;
        int flags = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
        try {
            a.getContentResolver().takePersistableUriPermission(data.getData(), flags);
            a.account.backups.setFolder(data.getData());
            a.toast(Texts.get(a, R.string.folder_connected));
        } catch (SecurityException denied) {
            a.toast(Texts.get(a, R.string.auto_backups_need_folder_access));
        }
    }
}
