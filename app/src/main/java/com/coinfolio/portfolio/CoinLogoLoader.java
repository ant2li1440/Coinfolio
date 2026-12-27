package com.coinfolio.portfolio;

import com.coinfolio.portfolio.data.*;

import com.coinfolio.portfolio.domain.*;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.SystemClock;
import android.util.LruCache;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.RejectedExecutionException;

/** Derived public logos only; neither Firebase records nor signing/auth data are changed. */
public final class CoinLogoLoader implements AutoCloseable {
    private static final int MAX_BYTES = 1024 * 1024;
    private static final int DISPLAY_PIXELS = 256;
    private static final long FAILURE_COOLDOWN = 300_000L;
    private static final long DISK_TTL = 30L * 24 * 60 * 60 * 1000;
    private final MainTimers main = new MainTimers();
    private final ExecutorService workers = new ThreadPoolExecutor(2, 2, 0L, TimeUnit.MILLISECONDS,
        new ArrayBlockingQueue<>(48), new ThreadPoolExecutor.AbortPolicy());
    private final LruCache<String, Bitmap> memory = new LruCache<String, Bitmap>(4 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) { return value.getByteCount(); }
    };
    // Accessed on the main thread only.
    private final Map<String, Long> failedUntil = new HashMap<>();
    private final File directory;
    private final LogoAddresses addresses;
    private final LogoWeb web;
    private volatile boolean closed;

    public CoinLogoLoader(Context context) {
        this(context, AppContainer.of(context).getLogoWeb(), LogoAddresses.GATHER_MILLIS);
    }

    /** A loader that asks [web] for the addresses of logos, [gather] ms after the first sign asked. */
    CoinLogoLoader(Context context, LogoWeb web, long gather) {
        Context app = context.getApplicationContext();
        directory = new File(app.getCacheDir(), "coinfolio-logos-v1");
        SharedPreferences urls = app.getSharedPreferences("coinfolio-public-logo-urls-v1", Context.MODE_PRIVATE);
        addresses = new LogoAddresses(web, urls, gather, SystemClock::elapsedRealtime);
        this.web = web;
    }

    /** A logo already in memory, or null. Main thread. */
    public Bitmap cached(String id) { return LogoAddresses.loadable(id) ? memory.get(id) : null; }

    /**
     * An exchange prices the asset of [key] (a ticker's key) at [price] USD, null when at nothing: by it the coin
     * whose logo the ticker gets is told from the others under that ticker.
     */
    public void priced(String key, Double price) { addresses.priced(key, price); }

    private final java.util.Map<String, java.util.List<java.util.function.Consumer<Bitmap>>> waiting =
            new java.util.HashMap<>();

    /**
     * Loads a logo without any view (for Compose rows); [done] runs on the main thread with
     * the bitmap, and is not called when the logo cannot be loaded. [id] is a coin's id, or the key of an asset an
     * exchange holds that is no coin the app knows (LogoAddresses).
     */
    public void load(String id, java.util.function.Consumer<Bitmap> done) {
        if (closed || !LogoAddresses.loadable(id)) return;
        Bitmap cached = memory.get(id);
        if (cached != null) { done.accept(cached); return; }
        Long retryAt = failedUntil.get(id);
        if (retryAt != null && retryAt > SystemClock.elapsedRealtime()) return;
        java.util.List<java.util.function.Consumer<Bitmap>> list = waiting.get(id);
        if (list != null) { list.add(done); return; }
        list = new java.util.ArrayList<>(); list.add(done); waiting.put(id, list);
        addresses.want(id);
        try {
            workers.execute(() -> {
                Bitmap result = null;
                try { if (!closed) result = load(id); } catch (IOException | RuntimeException ignored) { }
                final Bitmap bitmap = result;
                main.post(() -> {
                    java.util.List<java.util.function.Consumer<Bitmap>> callbacks = waiting.remove(id);
                    addresses.done(id);
                    if (bitmap == null) {
                        failedUntil.put(id, SystemClock.elapsedRealtime() + FAILURE_COOLDOWN);
                        return;
                    }
                    memory.put(id, bitmap);
                    if (callbacks != null && !closed) {
                        for (java.util.function.Consumer<Bitmap> c : callbacks) c.accept(bitmap);
                    }
                });
            });
        } catch (RejectedExecutionException busy) { waiting.remove(id); addresses.done(id); }
    }

    private Bitmap load(String id) throws IOException {
        if (closed || Thread.currentThread().isInterrupted()) throw new IOException("closed");
        File cached = new File(directory, LogoAddresses.fileOf(id));
        if (cached.isFile()) {
            // lastModified is the write/creation time, never changed by reads.
            long age = System.currentTimeMillis() - cached.lastModified();
            if (age >= 0 && age < DISK_TTL) {
                try (InputStream input = new FileInputStream(cached)) {
                    return decode(readBounded(input));
                } catch (IOException | RuntimeException invalidCache) { cached.delete(); }
            } else { cached.delete(); }
        }
        String url = addresses.of(id);
        if (url == null) throw new IOException("No logo for exact coin ID");
        byte[] bytes;
        try { bytes = fetch(url); }
        catch (IOException firstFailure) {
            if (closed || !Portfolio.validCoinId(id)) throw firstFailure;
            // At most one exact-ID refresh for an outdated seed/cache URL.
            String fresh = web.anew(id);
            if (fresh == null || fresh.equals(url)) throw firstFailure;
            url = fresh;
            bytes = fetch(url);
        }
        Bitmap bitmap = decode(bytes);
        if (!closed) {
            addresses.keep(id, url);
            save(cached, bytes);
        }
        return bitmap;
    }

    private void save(File target, byte[] bytes) {
        File temporary = null;
        try {
            if (!directory.isDirectory() && !directory.mkdirs()) return;
            temporary = new File(directory, UUID.randomUUID() + ".tmp");
            try (FileOutputStream output = new FileOutputStream(temporary)) { output.write(bytes); }
            if (!temporary.renameTo(target)) return;
            File[] files = directory.listFiles((folder, name) -> name.endsWith(".img"));
            if (files == null) return;
            Arrays.sort(files, Comparator.comparingLong(File::lastModified));
            long total = 0;
            for (File file : files) total += file.length();
            for (int i = 0; i < files.length && (total > 30L * 1024 * 1024 || files.length - i > 200); i++) {
                long size = files[i].length();
                if (files[i].delete()) total -= size;
            }
        } catch (IOException | SecurityException ignored) { /* A missing cache does not break UI. */ }
        finally { if (temporary != null) temporary.delete(); }
    }

    private byte[] fetch(String value) throws IOException {
        long deadline = SystemClock.elapsedRealtime() + 20_000L;
        String current = value;
        for (int redirects = 0; redirects <= 3; redirects++) {
            if (closed || Thread.currentThread().isInterrupted()
                    || SystemClock.elapsedRealtime() >= deadline) throw new IOException("Logo request stopped");
            if (!CoinGeckoClient.validLogoUrl(current)) throw new IOException("Untrusted logo host");
            HttpURLConnection connection = (HttpURLConnection) new URL(current).openConnection();
            try {
                int timeout = (int) Math.max(1, Math.min(8000, deadline - SystemClock.elapsedRealtime()));
                connection.setConnectTimeout(timeout);
                connection.setReadTimeout(timeout);
                connection.setInstanceFollowRedirects(false);
                connection.setRequestProperty("Accept", "image/png,image/webp,image/jpeg,image/*");
                connection.setRequestProperty("Accept-Encoding", "identity");
                int status = connection.getResponseCode();
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    String location = connection.getHeaderField("Location");
                    if (location == null || redirects == 3) throw new IOException("Invalid logo redirect");
                    current = new URL(new URL(current), location).toString();
                    continue;
                }
                if (status != 200) {
                    try (InputStream error = connection.getErrorStream()) { }
                    throw new IOException("Logo HTTP " + status);
                }
                if (connection.getContentLengthLong() > MAX_BYTES) throw new IOException("Logo too large");
                String type = connection.getContentType();
                if (type != null && !type.toLowerCase(java.util.Locale.ROOT).startsWith("image/"))
                    throw new IOException("Logo is not an image");
                try (InputStream input = connection.getInputStream();
                        ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                    byte[] buffer = new byte[8192];
                    int count;
                    while ((count = input.read(buffer)) != -1) {
                        if (closed || SystemClock.elapsedRealtime() >= deadline || count > MAX_BYTES - output.size())
                            throw new IOException("Logo exceeds request limits");
                        long left = deadline - SystemClock.elapsedRealtime();
                        connection.setReadTimeout((int) Math.max(1, Math.min(8000, left)));
                        output.write(buffer, 0, count);
                    }
                    return output.toByteArray();
                }
            } finally { connection.disconnect(); }
        }
        throw new IOException("Too many logo redirects");
    }

    private static byte[] readBounded(InputStream input) throws IOException {
        try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (count > MAX_BYTES - output.size()) throw new IOException("Cached logo too large");
                output.write(buffer, 0, count);
            }
            return output.toByteArray();
        }
    }

    private static Bitmap decode(byte[] bytes) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || bounds.outWidth > 8192 || bounds.outHeight > 8192
                || (long) bounds.outWidth * bounds.outHeight > 16_777_216L)
            throw new IOException("Invalid logo dimensions");
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        options.inSampleSize = 1;
        while (bounds.outWidth / options.inSampleSize > DISPLAY_PIXELS
                || bounds.outHeight / options.inSampleSize > DISPLAY_PIXELS) options.inSampleSize *= 2;
        Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        if (bitmap == null) throw new IOException("Invalid logo bitmap");
        return bitmap;
    }

    @Override public void close() {
        closed = true;
        workers.shutdownNow();
        main.close();
        failedUntil.clear();
        memory.evictAll();
    }
}
