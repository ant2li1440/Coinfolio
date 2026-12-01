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

import java.util.ArrayList;
import java.util.Map;
import java.util.WeakHashMap;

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
    private final Map<Window, Boolean> windows = new WeakHashMap<>();
    private final Layer theme = new Layer();
    private final Layer chart = new Layer();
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

    void enter(View view, int offsetDp, long millis) {
        reveal(view, .72f, offsetDp, millis, 0);
    }

    void updateAmount(View view) { reveal(view, .62f, 0, 320, 0); }

    void row(View view, int index) { reveal(view, .72f, 5, 220, index * 12L); }

    void moveRow(View view, int fromPixels) {
        if (!enabled() || fromPixels == 0) return;
        settle(view);
        view.setTranslationY(fromPixels);
        animate(view, 235, 0);
    }

    void showChart(ViewGroup host,PerformanceChartView fresh,PerformanceChartView previous) {
        chart.clear();
        int revision=++chartRevision;
        if (!enabled()) return;
        beforeDraw(activity.getWindow().getDecorView(),()->{
            if(revision!=chartRevision||!enabled()||!fresh.getGlobalVisibleRect(new android.graphics.Rect()))return;
            if(previous==null){
                reveal(fresh,.28f,0,290,0);
            }else if(previous.hasDrawn()){
                previous.layout(fresh.getLeft(),fresh.getTop(),fresh.getRight(),fresh.getBottom());
                chart.show(host,previous,300);
            }
        });
    }

    void finishChart(View fresh) { chartRevision++; chart.clear(); settle(fresh); }
    void switchTheme(ViewGroup host, View old) {
        if (enabled() && old != null && old.getWidth() > 0) theme.show(host, old, 420);
    }
    void finishTheme() { theme.clear(); }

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

    void beforeReplace() {
        chartRevision++;
        chart.clear();
        for (View view : new ArrayList<>(moving.keySet())) settle(view);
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
