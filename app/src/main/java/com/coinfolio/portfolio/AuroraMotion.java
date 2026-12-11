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

import com.coinfolio.portfolio.ui.kit.PageSlide;
import com.coinfolio.portfolio.ui.kit.PageView;
import com.coinfolio.portfolio.ui.kit.RevealsTop;
import com.coinfolio.portfolio.ui.kit.Settles;
import com.coinfolio.portfolio.ui.kit.ThemeReveal;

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
    /** What Compose moves: the page, its top row, coin rows, charts; put at rest when the screen is replaced. */
    private final Map<Settles, Boolean> drawn = new WeakHashMap<>();
    private final Map<Window, Boolean> windows = new WeakHashMap<>();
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

    /**
     * A page comes on screen: it slides in from [offsetDp] below its place (above, if negative) and its first part
     * (the top row, [top]) is revealed apart.
     */
    void navigateCompose(PageView page, RevealsTop top, int offsetDp) {
        if (!enabled()) return;
        float density = activity.getResources().getDisplayMetrics().density;
        PageSlide slide = page.getSlide();
        slide.slide(offsetDp * density, 245, EASE);
        moving(slide);
        // As the page is first drawn, its top row is revealed if it is no higher than a row and the page still slides.
        beforeDraw(page, () -> {
            top.reveal(Math.round(72 * density), slide::getMoving, .76f, 245, EASE);
            moving(top);
        });
    }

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
    void finishTheme() { if (revealing != null) revealing.finish(); }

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

    /**
     * Draws the old screen over [host] with a circular hole growing from the button over 380 ms, until it is past the
     * farthest corner: the new theme spreads from the button (PageView.themeReveal).
     */
    void revealTheme(PageView host, Reveal reveal) {
        android.graphics.Bitmap shot = reveal.take();
        if (shot == null) return;
        finishTheme();
        revealing = host.getThemeReveal();
        revealing.start(shot, reveal.x, reveal.y, REVEAL_MS, EASE);
    }

    private static final int REVEAL_MS = 380;

    /** The reveal of the theme started last, or null. */
    private ThemeReveal revealing;

    /** True while the old screen is still drawn over the new theme. */
    boolean revealingTheme() { return revealing != null && revealing.getRunning(); }

    /** [row], drawn by Compose, moves: motion puts it at rest when the screen is replaced. */
    void moving(Settles row) { drawn.put(row, Boolean.TRUE); }

    void beforeReplace() {
        chartRevision++;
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
        finishTheme();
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
}
