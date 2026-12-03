package com.coinfolio.portfolio;

import com.coinfolio.portfolio.domain.*;

import android.app.DatePickerDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

import static org.junit.Assert.*;

/** Analytics is one scrolling page (Compose sections and the history chart); it keeps its place. */
@RunWith(AndroidJUnit4.class)
public final class AnalyticsScrollRegressionTest extends AuroraScreenshotTest {
    @Test public void rebuildsAnalyticsAtTheBottomWithoutJumping() throws Exception {
        startAnalytics("light");
        try {
            scrollToBottom();
            onMain(() -> invoke("render", new Class<?>[0]));
            instrumentation.waitForIdleSync();
            onMain(this::assertAtBottom);
        } finally {
            onMain(() -> activity.finish());
        }
    }

    @Test public void reachesTheBottomAndReturnsThereFromACoinInBothThemes() throws Exception {
        for (String theme : new String[]{"light", "dark"}) {
            startAnalytics(theme);
            try {
                for (String period : new String[]{"24ч", "7д", "1м", "1г", "Всё"}) {
                    onMain(() -> click(v -> hasLabel(v, period)));
                    instrumentation.waitForIdleSync();
                    onMain(() -> {
                        View control = findView(activity.getWindow().getDecorView(), view -> hasLabel(view, period));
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
                onMain(() -> invoke("render", new Class<?>[0]));
                instrumentation.waitForIdleSync();
                onMain(() -> {
                    assertAtBottom();
                    @SuppressWarnings("unchecked")
                    List<Portfolio.Purchase> buys = (List<Portfolio.Purchase>) get("purchases");
                    invoke("openAsset", new Class<?>[]{String.class}, buys.get(0).coin);
                    assertNotNull(get("selectedCoinId"));
                });
                instrumentation.waitForIdleSync();
                onMain(() -> activity.onBackPressed());
                instrumentation.waitForIdleSync();
                onMain(() -> click(v -> description(v).equals("Аналитика")));
                instrumentation.waitForIdleSync();
                onMain(this::assertAtBottom);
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
            assertNotNull("The Compose analytics host is shown", get("analyticsHost"));
        });
        awaitHistoricalChart();
    }

    private ScrollView page() throws Exception {
        ScrollView current = (ScrollView) get("scroll");
        assertNotNull(current);
        return current;
    }

    private void assertAtBottom() throws Exception {
        assertFalse("The page has reached the bottom", page().canScrollVertically(1));
    }

    private void scrollToBottom() throws Exception {
        for (int step = 0; step < 40; step++) {
            onMain(() -> {
                ScrollView page = page();
                if (page.canScrollVertically(1)) page.scrollBy(0, Math.max(1, page.getHeight() * 3 / 4));
            });
            instrumentation.waitForIdleSync();
        }
        onMain(this::assertAtBottom);
    }

    private DatePickerDialog openDatePicker() throws Exception {
        for (Object dialog : (java.util.List<?>) get("accountDialogs")) {
            if (dialog instanceof DatePickerDialog && ((Dialog) dialog).isShowing())
                return (DatePickerDialog) dialog;
        }
        throw new AssertionError("The date picker did not open");
    }

    private static boolean hasLabel(View view, String text) {
        return view instanceof TextView && text.contentEquals(((TextView) view).getText());
    }
}
