package com.coinfolio.portfolio;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.SharedPreferences;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.animation.PathInterpolator;

import com.coinfolio.portfolio.ui.kit.RevealsTop;
import com.coinfolio.portfolio.ui.kit.Settles;

import java.util.ArrayList;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;

/** The activity's decorative motion policy and transient layers. All calls use the UI thread. */
final class AuroraMotion {
    static final String PREFERENCE = "interfaceMotion";
    private static final String[] SYSTEM_SCALES = {
            Settings.Global.ANIMATOR_DURATION_SCALE, Settings.Global.TRANSITION_ANIMATION_SCALE,
            Settings.Global.WINDOW_ANIMATION_SCALE
    };
    private static final PathInterpolator EASE = new PathInterpolator(.2f, 0f, 0f, 1f);
    private final Activity activity;
    private final SharedPreferences preferences;
    private final Map<View, ObjectAnimator> scaling = new WeakHashMap<>();
    private final View.OnTouchListener feedback = this::touchFeedback;
    private final Map<View, Boolean> moving = new WeakHashMap<>();
    /** What Compose moves, put at rest with the views. */
    private final Map<Settles, Boolean> drawn = new WeakHashMap<>();
    private final Map<Window, Boolean> windows = new WeakHashMap<>();
    private final Layer theme = new Layer();
    private boolean observing, allowed;
    private int chartRevision;
    private final ContentObserver observer = new ContentObserver(new Handler(Looper.getMainLooper())) {
        @Override public void onChange(boolean selfChange) { refreshPolicy(); }
    };

    AuroraMotion(Activity activity, SharedPreferences preferences) {
        this.activity = activity;
        this.preferences = preferences;
        refreshPolicy();
    }

    boolean preferenceEnabled() { return preferences.getBoolean(PREFERENCE, true); }
    boolean enabled() { return observing && allowed && ValueAnimator.areAnimatorsEnabled(); }

    void setEnabled(boolean selected) {
        preferences.edit().putBoolean(PREFERENCE, selected).apply();
        refreshPolicy();
    }

    void start() {
        if (observing) return;
        observing = true;
        for (String scale : SYSTEM_SCALES)
            activity.getContentResolver().registerContentObserver(Settings.Global.getUriFor(scale), false, observer);
        refreshPolicy();
    }

    void stop() {
        if (observing) activity.getContentResolver().unregisterContentObserver(observer);
        observing = false;
        settle();
    }

    private void refreshPolicy() {
        allowed = preferenceEnabled() && ValueAnimator.areAnimatorsEnabled();
        for (String scale : SYSTEM_SCALES)
            if (Settings.Global.getFloat(activity.getContentResolver(), scale, 1f) == 0f) allowed = false;
        if (!allowed) settle();
        for (Window window : new ArrayList<>(windows.keySet())) configure(window);
    }

    void configure(Window window) {
        if (window == null) return;
        windows.put(window, Boolean.TRUE);
        window.setWindowAnimations(enabled() ? R.style.AuroraMotionWindow : 0);
    }

    void press(View view) { view.setOnTouchListener(feedback); }

    private boolean touchFeedback(View view, MotionEvent event) {
        if (!enabled() || !view.isEnabled()) return false;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: scale(view, .97f, 120); break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: scale(view, 1f, 150); break;
            case MotionEvent.ACTION_MOVE:
                if (view.isPressed() && (event.getX()<0 || event.getX()>view.getWidth()
                        || event.getY()<0 || event.getY()>view.getHeight()))
                    scale(view, 1f, 150);
                break;
        }
        return false;
    }

    private void scale(View view, float target, long millis) {
        ObjectAnimator previous = scaling.remove(view);
        if (previous != null) previous.cancel();
        if (view.getScaleX()==target && view.getScaleY()==target) return;
        ObjectAnimator animator = ObjectAnimator.ofPropertyValuesHolder(view,
                PropertyValuesHolder.ofFloat(View.SCALE_X, view.getScaleX(), target),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, view.getScaleY(), target));
        animator.setDuration(millis);
        animator.setInterpolator(EASE);
        scaling.put(view,animator);
        animator.start();
    }

    void navigate(View viewport, View header, int offsetDp) {
        reveal(viewport, 1f, offsetDp, 245, 0);
        if(header!=null && enabled())beforeDraw(header, () -> {
            int max=Math.round(72*activity.getResources().getDisplayMetrics().density);
            if(header.getHeight()>0 && header.getHeight()<=max && moving.containsKey(viewport))
                reveal(header, .76f, 0, 245, 0);
        });
    }

    /**
     * A page drawn by Compose ([viewport]: one Compose view, or the purchases' list) comes on screen, as [navigate]
     * brings a page of Views: the page slides in and its first part (the top row, [top]) is revealed apart.
     */
    void navigateCompose(View viewport, RevealsTop top, int offsetDp) {
        reveal(viewport, 1f, offsetDp, 245, 0);
        if (enabled()) beforeDraw(viewport, () -> {
            int max = Math.round(72 * activity.getResources().getDisplayMetrics().density);
            int height = top.getFirstHeight();
            if (height > 0 && height <= max && moving.containsKey(viewport)) {
                top.reveal(.76f, 245, EASE);
                moving(top);
            }
        });
    }

    /** Paragraphs of a written analysis appear one after another, as if being composed. */
    void sequence(View view, int index) { reveal(view, 0f, 8, 300, 260 + index * 150L); }

    /**
     * A chart comes on screen: it is drawn faint from its first frame and becomes opaque; one beyond the screen's
     * edge when it is first drawn ([seen] says whether any of it is on screen then) is opaque at once.
     */
    void showChart(ChartState fresh, BooleanSupplier seen) {
        int revision=++chartRevision;
        if (!enabled()) return;
        fresh.startFaint(.28f);
        moving(fresh);
        beforeDraw(activity.getWindow().getDecorView(),()->{
            boolean onScreen = seen.getAsBoolean();
            if (revision == chartRevision && enabled() && onScreen) fresh.fadeIn(290);
            else fresh.settle();
        });
    }

    void finishChart(ChartState fresh) { chartRevision++; fresh.settle(); }
    void switchTheme(ViewGroup host, View old) {
        if (enabled() && old != null && old.getWidth() > 0) theme.show(host, old, 420);
    }
    void finishTheme() { theme.clear(); revealing.finish(); }

    /** A snapshot of the screen before a theme change and the point the new theme grows from. */
    static final class Reveal {
        private android.graphics.Bitmap snapshot;
        final float x, y;
        Reveal(android.graphics.Bitmap snapshot, float x, float y) { this.snapshot = snapshot; this.x = x; this.y = y; }
        android.graphics.Bitmap take() { android.graphics.Bitmap b = snapshot; snapshot = null; return b; }
        void release() { if (snapshot != null) { snapshot.recycle(); snapshot = null; } }
    }

    /**
     * Captures the current screen; null when motion is off or the screen is not laid out yet. The new theme grows from
     * the middle of [place] in [origin] (in its pixels), or of all [origin] when [place] is null.
     */
    Reveal captureTheme(ViewGroup host, View origin, android.graphics.Rect place) {
        if (!enabled() || host.getWidth() == 0 || host.getHeight() == 0) return null;
        try {
            android.graphics.Bitmap shot = android.graphics.Bitmap.createBitmap(host.getWidth(), host.getHeight(),
                    android.graphics.Bitmap.Config.ARGB_8888);
            host.draw(new android.graphics.Canvas(shot));
            float x = host.getWidth() / 2f, y = 0;
            if (origin != null && origin.isAttachedToWindow()) {
                android.graphics.Rect box = place != null ? place
                        : new android.graphics.Rect(0, 0, origin.getWidth(), origin.getHeight());
                int[] at = new int[2], base = new int[2];
                origin.getLocationInWindow(at);
                host.getLocationInWindow(base);
                x = at[0] - base[0] + box.exactCenterX();
                y = at[1] - base[1] + box.exactCenterY();
            }
            return new Reveal(shot, x, y);
        } catch (OutOfMemoryError tooLarge) {
            return null;
        }
    }

    /** Draws the old screen with a growing circular hole: the new theme spreads from the button. */
    void revealTheme(ViewGroup host, Reveal reveal) {
        android.graphics.Bitmap shot = reveal.take();
        if (shot == null) return;
        theme.clear();
        revealing.start(host, shot, reveal.x, reveal.y);
    }

    private final Hole revealing = new Hole();

    /** True while the old screen is still drawn over the new theme. */
    boolean revealingTheme() { return revealing.layer != null; }

    private final class Hole {
        private ViewGroup host;
        private View layer;
        private android.animation.ValueAnimator animator;

        void start(ViewGroup destination, android.graphics.Bitmap shot, float x, float y) {
            finish();
            host = destination;
            float w = destination.getWidth(), h = destination.getHeight();
            float radius = (float) Math.hypot(Math.max(x, w - x), Math.max(y, h - y));
            float[] current = {0};
            android.graphics.Path circle = new android.graphics.Path();
            layer = new View(activity) {
                @Override protected void onDraw(android.graphics.Canvas canvas) {
                    if (shot.isRecycled()) return;
                    circle.reset();
                    circle.addCircle(x, y, current[0], android.graphics.Path.Direction.CW);
                    canvas.save();
                    canvas.clipOutPath(circle);
                    canvas.drawBitmap(shot, 0, 0, null);
                    canvas.restore();
                }
            };
            layer.setTag(shot);
            layer.layout(0, 0, (int) w, (int) h);
            destination.getOverlay().add(layer);
            animator = android.animation.ValueAnimator.ofFloat(0, radius);
            animator.setDuration(380);
            animator.setInterpolator(EASE);
            animator.addUpdateListener(a -> { current[0] = (float) a.getAnimatedValue(); layer.invalidate(); });
            animator.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator a) { finish(); }
            });
            animator.start();
        }

        void finish() {
            if (animator != null) { android.animation.ValueAnimator a = animator; animator = null; a.cancel(); }
            if (layer != null && host != null) {
                host.getOverlay().remove(layer);
                Object shot = layer.getTag();
                if (shot instanceof android.graphics.Bitmap) ((android.graphics.Bitmap) shot).recycle();
            }
            layer = null;
            host = null;
        }
    }

    private void reveal(View view, float alpha, int y, long millis, long delay) {
        if (!enabled()) return;
        settle(view);
        view.setAlpha(alpha);
        view.setTranslationY(y * activity.getResources().getDisplayMetrics().density);
        animate(view, millis, delay);
    }

    private void animate(View view, long millis, long delay) {
        moving.put(view, Boolean.TRUE);
        view.animate().alpha(1f).translationY(0f).setStartDelay(delay).setDuration(millis)
                .setInterpolator(EASE).withEndAction(() -> moving.remove(view)).start();
    }

    private void settle(View view) {
        if (moving.remove(view) == null) return;
        view.animate().cancel();
        view.setAlpha(1f);
        view.setTranslationY(0f);
    }

    /** [row], drawn by Compose, moves: motion puts it at rest with the views it moves. */
    void moving(Settles row) { drawn.put(row, Boolean.TRUE); }

    void beforeReplace() {
        chartRevision++;
        for (View view : new ArrayList<>(moving.keySet())) settle(view);
        for (Settles row : new ArrayList<>(drawn.keySet())) row.settle();
        drawn.clear();
        for (var item : scaling.entrySet()) {
            item.getValue().cancel();
            View view=item.getKey();
            if(view!=null){view.setScaleX(1f);view.setScaleY(1f);}
        }
        scaling.clear();
    }

    void settle() {
        beforeReplace();
        theme.clear();
        revealing.finish();
    }

    static void beforeDraw(View view, Runnable action) {
        view.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                view.getViewTreeObserver().removeOnPreDrawListener(this);
                if (view.isAttachedToWindow()) action.run();
                return true;
            }
        });
    }

    private static final class Layer {
        private ViewGroup host;
        private View drawn;

        void show(ViewGroup destination, View old, long millis) {
            clear();
            host = destination;
            drawn = old;
            destination.getOverlay().add(old);
            old.setAlpha(1f);
            old.animate().alpha(0f).setStartDelay(0).setDuration(millis).setInterpolator(EASE)
                    .withEndAction(this::clear).start();
        }

        void clear() {
            if (drawn == null) return;
            View old = drawn;
            ViewGroup destination = host;
            drawn = null;
            host = null;
            old.animate().cancel();
            destination.getOverlay().remove(old);
            old.setAlpha(1f);
        }
    }
}
