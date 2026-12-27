package com.coinfolio.portfolio;

import com.coinfolio.portfolio.domain.*;

import android.app.DatePickerDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;

import androidx.compose.foundation.ScrollState;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

import static org.junit.Assert.*;

/**
 * A tab of Analytics is one scrolling page (on «Динамика», the fixture's: the history chart and the months);
 * it keeps its place.
 */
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
                    onMain(() -> choose("Период: ", period));
                    instrumentation.waitForIdleSync();
                    onMain(() -> assertTrue("Selected period " + period, isChosen("Период: ", period)));
                }
                awaitHistoricalChart();
                onMain(() -> {
                    tap("Выбрать дату");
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
                onMain(() -> tap("Аналитика"));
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
        });
        // The tabs are drawn under the portfolio in a frame to come: they are part of the page's view.
        onMain(() -> {
            tap("Аналитика");
            assertNotNull("The Compose analytics host is shown", get("analyticsHost"));
        });
        awaitHistoricalChart();
    }

    /** How far the page, drawn as one Compose view, is scrolled. */
    private ScrollState place() throws Exception {
        assertNotNull("The page shows its parts", get("column"));
        ScrollState current = (ScrollState) get("columnScroll");
        assertNotNull(current);
        return current;
    }

    private void assertAtBottom() throws Exception {
        ScrollState place = place();
        assertTrue("The page is longer than the screen", place.getMaxValue() > 0);
        assertEquals("The page has reached the bottom", place.getMaxValue(), place.getValue());
    }

    private void scrollToBottom() throws Exception {
        for (int step = 0; step < 40; step++) {
            onMain(() -> {
                ScrollState place = place();
                if (place.getCanScrollForward())
                    place.dispatchRawDelta(Math.max(1, movingPage().getHeight() * 3 / 4));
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
}
