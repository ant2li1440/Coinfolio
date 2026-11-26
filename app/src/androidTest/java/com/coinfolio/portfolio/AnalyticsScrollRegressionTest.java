package com.coinfolio.portfolio;

import android.app.DatePickerDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.AbsListView;
import android.widget.FrameLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;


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
                onMain(() -> {
                    click(v -> description(v).equals("Выбрать дату"));
                    DatePickerDialog picker = openDatePicker();
                    assertTrue(picker.getButton(android.content.DialogInterface.BUTTON_NEGATIVE).performClick());
                });
                instrumentation.waitForIdleSync();

                scrollToBottom();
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
                instrumentation.waitForIdleSync();
                onMain(() -> {
                    assertAtBottom();
                    list().setSelectionFromTop(0,0);
                });
                awaitHistoricalChart();
                scrollToBottom();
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

    private DatePickerDialog openDatePicker() throws Exception {
        for (Object dialog : (java.util.List<?>) get("accountDialogs")) {
            if (dialog instanceof DatePickerDialog && ((Dialog) dialog).isShowing())
                return (DatePickerDialog) dialog;
        }
        throw new AssertionError("The date picker did not open");
    }

    private void scrollToBottom() throws Exception {
        for (int page = 0; page < 24; page++) {
            onMain(() -> {
                ListView list = list();
                if (list.canScrollVertically(1)) {
                    // Exercise AbsListView's real scrolling and recycling, in viewport-sized steps.
                    list.scrollListBy(Math.max(1, list.getHeight() * 3 / 4));
                }
            });
            instrumentation.waitForIdleSync();
        }
        onMain(this::assertAtBottom);
    }

    private static boolean hasLabel(View view, String text) {
        return view instanceof TextView && text.contentEquals(((TextView) view).getText());
    }
}
