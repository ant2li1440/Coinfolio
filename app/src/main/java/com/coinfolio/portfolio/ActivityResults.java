package com.coinfolio.portfolio;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.net.Uri;

import androidx.activity.result.ActivityResult;
import androidx.activity.result.ActivityResultCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.RequiresApi;

/**
 * Screens the app starts for an answer — the backup folder picker, Google sign-in, the file pickers for export, import
 * and Excel — and the notification permission, through the Activity Result API. Each has its own launcher, and its
 * answer goes to the part that asked.
 *
 * The launchers are registered as the activity is made, always in the same order: an answer that comes after the
 * screen was recreated (or after the process was killed while the picker was open) is handed to the launcher
 * registered at the same place.
 */
final class ActivityResults {
    private final MainActivity a;
    private final ActivityResultLauncher<Intent> folder;
    private final ActivityResultLauncher<Intent> login;
    private final ActivityResultLauncher<Intent> export;
    private final ActivityResultLauncher<Intent> imports;
    private final ActivityResultLauncher<Intent> excel;
    private final ActivityResultLauncher<String> notifications;

    ActivityResults(MainActivity a) {
        this.a = a;
        folder = started(answer -> a.folder.answered(answer.getResultCode(), answer.getData()));
        login = started(answer -> a.signIn.answered(answer.getData()));
        export = file(FileRequests.EXPORT);
        imports = file(FileRequests.IMPORT);
        excel = file(FileRequests.EXCEL);
        notifications = a.registerForActivityResult(new ActivityResultContracts.RequestPermission(),
                granted -> a.pages.settingsPage().notificationsAnswered());
    }

    /** Opens the folder picker [intent]; its answer goes to [BackupFolder]. */
    void pickFolder(Intent intent) {
        folder.launch(intent);
    }

    /** Opens the Google account picker [intent]; its answer goes to [SignIn]. */
    void signIn(Intent intent) {
        login.launch(intent);
    }

    /**
     * Opens the file picker [intent] for [kind] (FileRequests.EXPORT, IMPORT or EXCEL); the answer goes to
     * [FileRequests].
     */
    void pickFile(int kind, Intent intent) {
        if (kind == FileRequests.EXPORT) export.launch(intent);
        else if (kind == FileRequests.IMPORT) imports.launch(intent);
        else if (kind == FileRequests.EXCEL) excel.launch(intent);
        else throw new IllegalArgumentException("Unknown file request " + kind);
    }

    /** Asks Android for the permission to show notifications; the answer goes to the settings page. */
    @RequiresApi(33) // Android asks for it from 13 on; before, notifications need no permission.
    void askNotifications() {
        notifications.launch(Manifest.permission.POST_NOTIFICATIONS);
    }

    /** The flags come from the result Intent, masked to the read/write grants it actually carries. */
    @SuppressLint("WrongConstant")
    void keepAccess(Uri uri, int readWriteFlags) {
        a.getContentResolver().takePersistableUriPermission(uri, readWriteFlags);
    }

    private ActivityResultLauncher<Intent> file(int kind) {
        return started(answer -> a.services.files().answered(kind, answer.getResultCode(), answer.getData()));
    }

    private ActivityResultLauncher<Intent> started(ActivityResultCallback<ActivityResult> callback) {
        return a.registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), callback);
    }
}
