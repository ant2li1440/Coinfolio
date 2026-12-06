package com.coinfolio.portfolio;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.net.Uri;

/**
 * Answers from screens the app started for a result: the backup folder picker, Google sign-in
 * and the file pickers for export, import and Excel. Each answer goes to the part that asked.
 */
final class ActivityResults {
    /** Request code of the Google sign-in screen. */
    static final int LOGIN = 10;

    private final MainActivity a;

    ActivityResults(MainActivity a) {
        this.a = a;
    }

    void answered(int request, int result, Intent data) {
        if (request == BackupFolder.REQUEST) {
            a.folder.answered(result, data);
            return;
        }
        if (request == LOGIN) {
            a.signIn.answered(data);
            return;
        }
        a.services.files().answered(request, result, data);
    }

    /** The flags come from the result Intent, masked to the read/write grants it actually carries. */
    @SuppressLint("WrongConstant")
    void keepAccess(Uri uri, int readWriteFlags) {
        a.getContentResolver().takePersistableUriPermission(uri, readWriteFlags);
    }
}
