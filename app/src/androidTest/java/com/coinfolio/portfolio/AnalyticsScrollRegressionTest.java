package com.coinfolio.portfolio;

import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.AbsListView;
import android.widget.FrameLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public final class AnalyticsScrollRegressionTest extends AuroraScreenshotTest {
    @Test public void rebuildsAnalyticsWhileItsHeaderIsOffscreen() throws Exception {
        startAnalytics("light");
        try {
            // Restore the last row deterministically. The first layout of the replacement list
            // must start below its freshly detached header, as it does after a chart/cache update.
            onMain(() -> list().setSelection(list().getCount() - 1));
            instrumentation.waitForIdleSync();
            onMain(() -> {
                assertAtBottom();
                assertTrue(list().getFirstVisiblePosition() > 0);
                invoke("render", new Class<?>[0]);
            });
            instrumentation.waitForIdleSync();
            onMain(() -> {
                assertAtBottom();
                View header = (View) get("content");
                assertNull("The fixed header never entered the replacement viewport", header.getParent());
                assertTrue(header.getLayoutParams() instanceof AbsListView.LayoutParams);
            });
        } finally {
            onMain(() -> activity.finish());
        }
    }

    @Test public void reachesTheLastAssetAndReopensChartsInBothThemes() throws Exception {
        for (String theme : new String[]{"light", "dark"}) {
            startAnalytics(theme);
            try {
                for (String period : new String[]{"24ч", "7д", "1м", "3м", "1г", "Всё"}) {
                    onMain(() -> click(v -> hasLabel(v, period)));
                    instrumentation.waitForIdleSync();
                    onMain(() -> {
                        View control = findView(activity.getWindow().getDecorView(),
                                view -> hasLabel(view, period));
                        assertNotNull(control);
                        assertTrue("Selected period " + period, control.isSelected());
                    });
                }
                awaitHistoricalChart();
                onMain(() -> click(v -> description(v).equals("Выбрать дату")));
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
                instrumentation.waitForIdleSync();

                scrollToBottomWithTouch();
                // A second rebuild simulates the UI receiving an update after the natural scroll.
                onMain(() -> invoke("render", new Class<?>[0]));
                instrumentation.waitForIdleSync();
                onMain(() -> {
                    assertAtBottom();
                    ListView list = list();
                    FrameLayout slot = (FrameLayout) list.getChildAt(list.getChildCount() - 1);
                    assertTrue(slot.getChildAt(0).performClick());
                    assertNotNull(get("selectedCoinId"));
                    click(v -> hasLabel(v, "История"));
                });
                awaitHistoricalChart();
                onMain(() -> activity.onBackPressed());
                instrumentation.waitForIdleSync();
                onMain(() -> click(v -> description(v).equals("Аналитика")));
                awaitHistoricalChart();
                scrollToBottomWithTouch();
            } finally {
                onMain(() -> activity.finish());
                instrumentation.waitForIdleSync();
            }
        }
    }

    private void startAnalytics(String theme) throws Exception {
        Context context = instrumentation.getTargetContext();
        AuroraTheme.setMode(context, theme);
        activity = (MainActivity) instrumentation.startActivitySync(new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        instrumentation.waitForIdleSync();
        onMain(() -> {
            seedInMemoryFixture();
            populateLargeLedger();
            click(v -> description(v).equals("Аналитика"));
            assertEquals("One fixed header and forty assets", 41, list().getCount());
        });
        awaitHistoricalChart();
    }

    private ListView list() throws Exception {
        ListView current = (ListView) get("rowsList");
        assertNotNull(current);
        return current;
    }

    private void assertAtBottom() throws Exception {
        ListView list = list();
        assertEquals("The last asset is visible", list.getCount() - 1, list.getLastVisiblePosition());
        assertFalse("The viewport has reached the bottom", list.canScrollVertically(1));
    }

    private void scrollToBottomWithTouch() throws Exception {
        for (int attempt = 0; attempt < 18; attempt++) {
            Rect rect = new Rect();
            AtomicBoolean canScroll = new AtomicBoolean();
            onMain(() -> {
                canScroll.set(list().canScrollVertically(1));
                assertTrue(list().getGlobalVisibleRect(rect));
            });
            if (!canScroll.get()) break;
            long down = SystemClock.uptimeMillis();
            float from = rect.top + rect.height() * .89f;
            float to = rect.top + rect.height() * .17f;
            for (int i = 0; i <= 10; i++) {
                int action = i == 0 ? MotionEvent.ACTION_DOWN
                        : i == 10 ? MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE;
                MotionEvent motion = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                        rect.centerX(), from + (to - from) * i / 10, 0);
                motion.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                try {
                    instrumentation.sendPointerSync(motion);
                } finally {
                    motion.recycle();
                }
                SystemClock.sleep(22);
            }
            SystemClock.sleep(220);
            instrumentation.waitForIdleSync();
        }
        onMain(this::assertAtBottom);
    }

    private static boolean hasLabel(View view, String text) {
        return view instanceof TextView && text.contentEquals(((TextView) view).getText());
    }
}
