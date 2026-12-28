package com.coinfolio.portfolio;

import com.coinfolio.portfolio.data.*;

import com.coinfolio.portfolio.domain.*;

import android.content.Context;
import android.net.Uri;
import androidx.documentfile.provider.DocumentFile;
import androidx.work.*;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

/** Private, independent per-account archives. Only the optional mirror uses a SAF grant. */
public final class LocalBackups implements BackupStager.Archive {
    static final int LIMIT = 5_000_000; // Same maximum as manual import.
    /** What a password's key is kept for ([keepKey]): the copies in the folder, or the export just asked for. */
    static final String FOLDER = "folderKey", EXPORT = "exportKey";
    private static final String KEYS_ALIAS = "coinfolio_backup_keys";
    private static final ExecutorService writer = Executors.newSingleThreadExecutor();
    private final Context app;
    final String account;
    private final File directory;

    LocalBackups(Context context, String uid) {
        this(context, hash(uid.getBytes(StandardCharsets.UTF_8)), true);
    }

    private LocalBackups(Context context, String account, boolean hashed) {
        if (!account.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("Invalid account");
        this.app = context.getApplicationContext();
        this.account = account;
        directory = new File(new File(app.getNoBackupFilesDir(), "portfolio-archives"), account);
    }

    private String text(int id) { return Texts.get(app, id); }

    private static String hash(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            char[] chars = new char[digest.length * 2];
            String hex = "0123456789abcdef";
            for (int i = 0; i < digest.length; i++) {
                chars[i*2] = hex.charAt((digest[i] & 255) >>> 4);
                chars[i*2+1] = hex.charAt(digest[i] & 15);
            }
            return new String(chars);
        } catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }

    void start() {
        writer.execute(this::schedulePeriodic);
    }

    private void schedulePeriodic() {
        PeriodicWorkRequest request = new PeriodicWorkRequest.Builder(ArchiveWorker.class, 1, TimeUnit.DAYS)
                .setInputData(input()).build();
        WorkManager.getInstance(app).enqueueUniquePeriodicWork("archive-periodic-" + account,
                ExistingPeriodicWorkPolicy.KEEP, request);
    }

    private Data input() { return new Data.Builder().putString("account", account).build(); }

    void schedule() {
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(ArchiveWorker.class)
                .setInitialDelay(4, TimeUnit.SECONDS).setInputData(input()).build();
        WorkManager.getInstance(app).enqueueUniqueWork("archive-edits-" + account,
                ExistingWorkPolicy.REPLACE, request);
    }

    @Override public void stage(BackupJson snapshot, Runnable onFailure) {
        writer.execute(() -> {
            try {
                if (stageIfChanged(snapshot)) schedule();
            } catch (Exception error) { setError(text(R.string.local_backup_write_failed)); onFailure.run(); }
        });
    }

    // A purchase edited offline after a process restart can be applied to the last
    // complete snapshot without treating a partial Firestore cache as a full portfolio.
    @Override public void stagePurchase(Portfolio.Purchase purchase, String id, BackupJson firstSnapshot) {
        writer.execute(() -> {
            try {
                synchronized (LocalBackups.class) {
                    File pending = new File(directory, "pending");
                    BackupJson snapshot = pending.isFile() ? BackupJson.decode(readPending()) : firstSnapshot;
                    snapshot.purchases.removeIf(item -> item.id.equals(id));
                    if (purchase != null) snapshot.purchases.add(purchase);
                    if (stageIfChanged(snapshot)) schedule();
                }
            } catch (Exception error) { setError(text(R.string.local_backup_change_failed)); }
        });
    }

    boolean stageIfChanged(BackupJson snapshot) throws Exception {
        synchronized (LocalBackups.class) {
            Files.createDirectories(directory.toPath());
            snapshot.purchases.sort(Comparator.comparing(p -> p.id));
            snapshot.assets.sort(Comparator.comparing(a -> a.id));
            snapshot.operations.sort(Comparator.comparing(o -> o.id));
            String canonical = snapshot.encode("").toString();
            File pending = new File(directory, "pending");
            if (pending.isFile()) {
                org.json.JSONObject previous = new org.json.JSONObject(readPending());
                previous.put("savedAt", "");
                if (canonical.equals(previous.toString())) return false;
            }
            String raw = snapshot.encode(Instant.now().toString()).toString();
            byte[] bytes = raw.getBytes(StandardCharsets.UTF_8);
            if (bytes.length > LIMIT) throw new IOException(text(R.string.backup_over_limit));
            BackupJson.decode(raw);
            writeVerified(pending, (hash(bytes) + "\n" + raw).getBytes(StandardCharsets.UTF_8));
            setError(null);
            return true;
        }
    }

    private String readPending() throws IOException {
        File pending = new File(directory, "pending");
        if (pending.length() > LIMIT + 65) throw new IOException(text(R.string.backup_size_damaged));
        String value = new String(Files.readAllBytes(pending.toPath()), StandardCharsets.UTF_8);
        int offset = value.indexOf('\n');
        if (offset != 64 || !hash(value.substring(offset + 1).getBytes(StandardCharsets.UTF_8))
                .equals(value.substring(0, offset))) {
            throw new IOException(text(R.string.backup_integrity_failed));
        }
        return value.substring(offset+1);
    }

    private void writeVerified(File target, byte[] bytes) throws IOException {
        File temp = File.createTempFile("writing-", ".tmp", target.getParentFile());
        try {
            try (FileOutputStream stream = new FileOutputStream(temp)) {
                stream.write(bytes);
                stream.getFD().sync();
            }
            if (!Arrays.equals(bytes, Files.readAllBytes(temp.toPath()))) {
                throw new IOException(text(R.string.write_check_failed));
            }
            Files.move(temp.toPath(), target.toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(temp.toPath()); }
    }

    File archive() throws Exception {
        synchronized (LocalBackups.class) {
            if (!new File(directory, "pending").exists()) return null;
            String raw = readPending();
            BackupJson.decode(raw);
            byte[] bytes = raw.getBytes(StandardCharsets.UTF_8);
            long time = Instant.parse(new org.json.JSONObject(raw).getString("savedAt")).toEpochMilli();
            File file = new File(directory, time + "-" + hash(bytes) + ".json");
            if (!file.exists()) writeVerified(file, bytes);
            verify(file);
            return file;
        }
    }

    void verify(File file) throws IOException {
        if (!directory.equals(file.getParentFile()) || !file.getName().matches("[0-9]+-[0-9a-f]{64}\\.json")
                || file.length() > LIMIT
                || !file.getName().endsWith("-" + hash(Files.readAllBytes(file.toPath())) + ".json")) {
            throw new IOException(text(R.string.file_damaged));
        }
    }

    File[] versions() {
        File[] files = directory.listFiles((dir, name) -> name.matches("[0-9]+-[0-9a-f]{64}\\.json"));
        if (files == null) return new File[0];
        Arrays.sort(files, Comparator.comparing(File::getName).reversed());
        return files;
    }

    private android.content.SharedPreferences prefs() {
        return app.getSharedPreferences("archive-settings-" + account, Context.MODE_PRIVATE);
    }

    void setFolder(Uri uri) {
        prefs().edit().putString("folder", uri == null ? null : uri.toString()).apply();
        schedule();
    }

    /**
     * Keeps the [key] of a password for [use] (FOLDER, EXPORT), encrypted by the phone's key store: never the password
     * itself. Null: no password from now on.
     */
    void keepKey(String use, SealedBackup.Key key) {
        prefs().edit().putBoolean(use + "Used", key != null).remove(use).commit();
        if (key != null) keys(use).write(key.kept());
    }

    /** The key kept for [use]; null when none is, or the phone lost its own that opened it. */
    SealedBackup.Key key(String use) {
        String kept = keys(use).read();
        return kept == null ? null : SealedBackup.Key.Companion.from(kept);
    }

    private SealedText keys(String use) {
        return new SealedText(new PreferenceText(app, "archive-settings-" + account, use),
                () -> SealedText.Companion.phoneKey(KEYS_ALIAS));
    }

    /** The key of the folder's copies, null when they have no password; one that is lost stops them. */
    SealedBackup.Key folderKey() throws KeyLost {
        SealedBackup.Key key = key(FOLDER);
        if (key == null && prefs().getBoolean(FOLDER + "Used", false)) throw new KeyLost();
        return key;
    }

    /** The copies in the folder are under a password whose key the phone no longer has. */
    static final class KeyLost extends IOException { }

    boolean hasFolder() { return prefs().getString("folder", null) != null; }
    String error() { return prefs().getString("error", null); }
    void setError(String message) { prefs().edit().putString("error", message).apply(); }

    private boolean mirrorAllowed(String folder) {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        return user != null && account.equals(hash(user.getUid().getBytes(StandardCharsets.UTF_8)))
                && folder.equals(prefs().getString("folder", null));
    }

    /** A copy's name in the folder. One under another password, or none, is another file: neither is overwritten. */
    static String folderName(File file, SealedBackup.Key key) {
        return "Coinfolio-" + (key == null ? "" : "protected-" + key.getName() + "-") + file.getName();
    }

    /** What the folder gets of the [copy]: itself, or it under the password of [key]. */
    static byte[] folderBytes(byte[] copy, SealedBackup.Key key) {
        if (key == null) return copy;
        String text = new String(copy, StandardCharsets.UTF_8);
        return SealedBackup.INSTANCE.seal(text, key).getBytes(StandardCharsets.UTF_8);
    }

    /** The copy in what was [read] from the folder. */
    static byte[] copyIn(byte[] read, SealedBackup.Key key) throws IOException {
        if (key == null) return read;
        String text = new String(read, StandardCharsets.UTF_8);
        return SealedBackup.INSTANCE.open(text, key).getBytes(StandardCharsets.UTF_8);
    }

    private static final Object MIRROR_LOCK = new Object();

    private void mirror(File file) throws Exception {
        String folder = prefs().getString("folder", null);
        if (folder == null || !mirrorAllowed(folder)) return;
        SealedBackup.Key key = folderKey();
        byte[] copied = Files.readAllBytes(file.toPath());
        String name = folderName(file, key);
        DocumentFile tree = DocumentFile.fromTreeUri(app, Uri.parse(folder));
        if (tree == null || !tree.canWrite()) throw new IOException(text(R.string.check_folder_access));
        DocumentFile target = tree.findFile(name);
        if (target == null) {
            if (!mirrorAllowed(folder)) return;
            target = tree.createFile("application/json", name);
            if (target == null) throw new IOException(text(R.string.backup_not_created));
            try (OutputStream out = app.getContentResolver().openOutputStream(target.getUri(), "w")) {
                if (out == null) throw new IOException(text(R.string.folder_unavailable));
                out.write(folderBytes(copied, key));
            } catch (IOException e) { target.delete(); throw e; }
        }
        try (InputStream in = app.getContentResolver().openInputStream(target.getUri())) {
            if (in == null) throw new IOException(text(R.string.backup_check_unavailable));
            ByteArrayOutputStream found = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) != -1) {
                if (found.size() + n > SealedBackup.LIMIT) throw new IOException(text(R.string.folder_file_changed));
                found.write(buffer, 0, n);
            }
            if (!Arrays.equals(copied, copyIn(found.toByteArray(), key))) {
                throw new IOException(text(R.string.folder_backup_check_failed));
            }
        }
    }

    public static final class ArchiveWorker extends Worker {
        public ArchiveWorker(Context context, WorkerParameters params) { super(context, params); }
        @Override public Result doWork() {
            String key = getInputData().getString("account");
            if (key == null || !key.matches("[0-9a-f]{64}")) return Result.failure();
            LocalBackups backups = new LocalBackups(getApplicationContext(), key, true);
            try {
                File file = backups.archive();
                if (file != null) synchronized (MIRROR_LOCK) { backups.mirror(file); }
                backups.setError(null);
                return Result.success();
            } catch (Exception e) {
                backups.setError(backups.text(e instanceof KeyLost ? R.string.folder_password_lost
                        : R.string.check_space_and_folder));
                return getRunAttemptCount() < 3 ? Result.retry() : Result.failure();
            }
        }
    }
}
