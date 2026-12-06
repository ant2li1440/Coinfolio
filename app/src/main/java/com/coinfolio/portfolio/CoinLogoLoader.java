package com.coinfolio.portfolio;

import com.coinfolio.portfolio.data.*;

import com.coinfolio.portfolio.domain.*;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.LruCache;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Iterator;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.RejectedExecutionException;

/** Derived public logos only; neither Firebase records nor signing/auth data are changed. */
public final class CoinLogoLoader implements AutoCloseable {
    private static final int MAX_BYTES = 1024 * 1024;
    private static final int DISPLAY_PIXELS = 256;
    private static final long FAILURE_COOLDOWN = 300_000L;
    private static final long DISK_TTL = 30L * 24 * 60 * 60 * 1000;
    private static final long ATTACH_GRACE = 500L;
    private static final int MAX_PENDING = 100;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService workers = new ThreadPoolExecutor(2, 2, 0L, TimeUnit.MILLISECONDS,
        new ArrayBlockingQueue<>(48), new ThreadPoolExecutor.AbortPolicy());
    private final LruCache<String, Bitmap> memory = new LruCache<String, Bitmap>(4 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) { return value.getByteCount(); }
    };
    // Accessed on the main thread only; targets never hold an Activity strongly.
    private final Map<String, Request> pending = new HashMap<>();
    private final Map<String, Long> failedUntil = new HashMap<>();
    private final File directory;
    private final SharedPreferences urls;
    private volatile boolean closed;

    public CoinLogoLoader(Context context) {
        Context app = context.getApplicationContext();
        directory = new File(app.getCacheDir(), "coinfolio-logos-v1");
        urls = app.getSharedPreferences("coinfolio-public-logo-urls-v1", Context.MODE_PRIVATE);
    }

    /** Bind only these private ImageViews: their ordinary tag is the expected coin ID. */
    public void bind(ImageView image, TextView fallback, String id, String glyph) {
        image.setTag(id);
        image.setImageDrawable(null);
        image.setVisibility(View.GONE);
        fallback.setText(glyph == null || glyph.isEmpty() ? "◈" : glyph);
        fallback.setVisibility(View.VISIBLE);
        if (closed || !Portfolio.validCoinId(id)) return;
        Bitmap cached = memory.get(id);
        if (cached != null) { apply(new Target(image, fallback), id, cached); return; }
        Long retryAt = failedUntil.get(id);
        if (retryAt != null && retryAt > SystemClock.elapsedRealtime()) return;
        Target target = new Target(image, fallback);
        Request request = pending.get(id);
        if (request != null) {
            targetState(request);
            if (request.targets.size() >= 64) request.targets.remove(0);
            request.targets.add(target);
            return;
        }
        if (pending.size() >= MAX_PENDING) return;
        request = new Request(id, target);
        pending.put(id, request);
        final Request queued = request;
        // Rows are bound before addView()/dialog.show(); wait for the UI turn to finish.
        main.post(() -> schedule(queued));
    }

    /** A logo already in memory, or null. Main thread. */
    public Bitmap cached(String id) { return Portfolio.validCoinId(id) ? memory.get(id) : null; }

    private final java.util.Map<String, java.util.List<java.util.function.Consumer<Bitmap>>> waiting =
            new java.util.HashMap<>();

    /**
     * Loads a logo without any view (for Compose rows); [done] runs on the main thread with
     * the bitmap, and is not called when the logo cannot be loaded.
     */
    public void load(String id, java.util.function.Consumer<Bitmap> done) {
        if (closed || !Portfolio.validCoinId(id)) return;
        Bitmap cached = memory.get(id);
        if (cached != null) { done.accept(cached); return; }
        Long retryAt = failedUntil.get(id);
        if (retryAt != null && retryAt > SystemClock.elapsedRealtime()) return;
        java.util.List<java.util.function.Consumer<Bitmap>> list = waiting.get(id);
        if (list != null) { list.add(done); return; }
        list = new java.util.ArrayList<>(); list.add(done); waiting.put(id, list);
        try {
            workers.execute(() -> {
                Bitmap result = null;
                try { if (!closed) result = load(id); } catch (IOException | RuntimeException ignored) { }
                final Bitmap bitmap = result;
                main.post(() -> {
                    java.util.List<java.util.function.Consumer<Bitmap>> callbacks = waiting.remove(id);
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
        } catch (RejectedExecutionException busy) { waiting.remove(id); }
    }

    private boolean current(Request request) {
        return !closed && pending.get(request.id) == request;
    }

    /** Main thread only: 1=attached target, 2=fresh target awaiting layout, 0=unused. */
    private int targetState(Request request) {
        boolean attached = false, fresh = false;
        long now = SystemClock.elapsedRealtime();
        Iterator<Target> iterator = request.targets.iterator();
        while (iterator.hasNext()) {
            Target target = iterator.next();
            ImageView image = target.image.get();
            if (image == null || target.fallback.get() == null || !request.id.equals(image.getTag())) {
                iterator.remove();
            } else if (image.isAttachedToWindow()) {
                attached = true;
            } else if (now - target.boundAt < ATTACH_GRACE) {
                fresh = true;
            } else {
                iterator.remove();
            }
        }
        return attached ? 1 : fresh ? 2 : 0;
    }

    private void schedule(Request request) {
        if (!current(request)) return;
        int state = targetState(request);
        if (state == 0) { pending.remove(request.id); return; }
        if (state == 2) { main.postDelayed(() -> schedule(request), 60L); return; }
        try { workers.execute(() -> run(request)); }
        catch (RejectedExecutionException ignored) {
            // Queue saturation is not a failed network request. A later bind may retry.
            if (current(request)) pending.remove(request.id);
        }
    }

    private void run(Request request) {
        AtomicInteger state = new AtomicInteger();
        CountDownLatch checked = new CountDownLatch(1);
        // A queued row may have disappeared since submission; inspect views on the UI thread.
        main.post(() -> {
            try { if (current(request)) state.set(targetState(request)); }
            finally { checked.countDown(); }
        });
        try {
            if (!checked.await(1500L, TimeUnit.MILLISECONDS) || state.get() != 1) {
                if (!closed) main.post(() -> schedule(request));
                return;
            }
        } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); return; }
        Bitmap result = null;
        try { if (!closed) result = load(request.id); }
        catch (IOException | RuntimeException ignored) { /* Keep the ID's placeholder. */ }
        final Bitmap bitmap = result;
        if (!closed) main.post(() -> finish(request, bitmap));
    }

    private void finish(Request request, Bitmap bitmap) {
        if (!current(request)) return;
        pending.remove(request.id);
        if (bitmap == null) {
            if (failedUntil.size() >= 512) failedUntil.clear();
            failedUntil.put(request.id, SystemClock.elapsedRealtime() + FAILURE_COOLDOWN);
            return;
        }
        failedUntil.remove(request.id);
        memory.put(request.id, bitmap);
        for (Target target : request.targets) apply(target, request.id, bitmap);
    }

    private void apply(Target target, String id, Bitmap bitmap) {
        ImageView image = target.image.get();
        TextView fallback = target.fallback.get();
        if (closed || image == null || fallback == null || !id.equals(image.getTag())) return;
        image.setImageBitmap(bitmap);
        image.setVisibility(View.VISIBLE);
        fallback.setVisibility(View.GONE);
    }

    private Bitmap load(String id) throws IOException {
        if (closed || Thread.currentThread().isInterrupted()) throw new IOException("closed");
        File cached = new File(directory, id + ".img");
        if (cached.isFile()) {
            // lastModified is the write/creation time, never changed by reads.
            long age = System.currentTimeMillis() - cached.lastModified();
            if (age >= 0 && age < DISK_TTL) {
                try (InputStream input = new FileInputStream(cached)) {
                    return decode(readBounded(input));
                } catch (IOException | RuntimeException invalidCache) { cached.delete(); }
            } else { cached.delete(); }
        }
        String url = CoinGeckoClient.cachedLogoUrl(id);
        if (url == null) {
            try { url = urls.getString(id, null); } catch (ClassCastException ignored) { }
        }
        if (!CoinGeckoClient.validLogoUrl(url)) url = CoinGeckoClient.logoUrl(id);
        if (url == null) throw new IOException("No logo for exact coin ID");
        byte[] bytes;
        try { bytes = fetch(url); }
        catch (IOException firstFailure) {
            if (closed) throw firstFailure;
            // At most one exact-ID refresh for an outdated seed/cache URL.
            String fresh = CoinGeckoClient.refreshLogoUrl(id);
            if (fresh == null || fresh.equals(url)) throw firstFailure;
            url = fresh;
            bytes = fetch(url);
        }
        Bitmap bitmap = decode(bytes);
        if (!closed) {
            if (urls.getAll().size() > 512) urls.edit().clear().apply();
            urls.edit().putString(id, url).apply();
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
        main.removeCallbacksAndMessages(null);
        pending.clear();
        failedUntil.clear();
        memory.evictAll();
    }

    private static final class Request {
        final String id;
        final List<Target> targets = new ArrayList<>();
        Request(String id, Target first) { this.id = id; targets.add(first); }
    }

    private static final class Target {
        final long boundAt = SystemClock.elapsedRealtime();
        final WeakReference<ImageView> image;
        final WeakReference<TextView> fallback;
        Target(ImageView image, TextView fallback) {
            this.image = new WeakReference<>(image);
            this.fallback = new WeakReference<>(fallback);
        }
    }
}
