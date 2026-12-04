package com.coinfolio.portfolio;

import com.coinfolio.portfolio.domain.*;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.robolectric.Shadows.shadowOf;

import android.app.Dialog;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import com.google.firebase.FirebaseApp;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

/**
 * The key screens of the real MainActivity, built with an in-memory ledger (no network, no
 * account): sign-in, portfolio, add purchase, coin, analytics. Runs with every unit test run.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, qualifiers = "w393dp-h852dp-xxhdpi")
public class ScreensTest {
    private ActivityController<MainActivity> controller;
    private final ScreensVisualTest fixture = new ScreensVisualTest();

    /** If a test hangs, print every thread's stack after a minute so the CI log shows where. */
    private Thread watchdog;

    @Before public void armWatchdog() {
        watchdog = new Thread(() -> {
            try { Thread.sleep(60_000); } catch (InterruptedException done) { return; }
            System.out.println("=== ScreensTest is still running after 60 s; thread dump:");
            for (java.util.Map.Entry<Thread, StackTraceElement[]> e : Thread.getAllStackTraces().entrySet()) {
                System.out.println("--- " + e.getKey().getName() + " (" + e.getKey().getState() + ")");
                for (StackTraceElement f : e.getValue()) System.out.println("    at " + f);
            }
        }, "screens-watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
    }

    @After public void disarmWatchdog() { watchdog.interrupt(); }

    @Before public void start() {
        if (FirebaseApp.getApps(RuntimeEnvironment.getApplication()).isEmpty())
            FirebaseApp.initializeApp(RuntimeEnvironment.getApplication());
        I18n.use(false);
        AuroraTheme.setMode(RuntimeEnvironment.getApplication(), "light");
        OfflineQuotes.install(RuntimeEnvironment.getApplication());
        controller = Robolectric.buildActivity(MainActivity.class).setup();
        fixture.activity = controller.get();
    }

    @After public void stop() { controller.pause().stop().destroy(); }

    private View root() { return fixture.activity.getWindow().getDecorView(); }

    private void idle() { shadowOf(Looper.getMainLooper()).idle(); }

    private static View find(View v, Predicate<View> match) {
        if (match.test(v)) return v;
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
            View f = find(((ViewGroup) v).getChildAt(i), match);
            if (f != null) return f;
        }
        return null;
    }

    private static Predicate<View> text(String value) {
        return v -> v instanceof TextView && value.contentEquals(((TextView) v).getText());
    }

    private static Predicate<View> description(String prefix) {
        return v -> v.getContentDescription() != null && v.getContentDescription().toString().startsWith(prefix);
    }

    @Test public void signedOutShowsGoogleSignIn() throws Exception {
        idle();
        // The sign-in card is Compose: LoginScreenTest checks its texts and button.
        assertNotNull("sign-in card", fixture.get("loginHost"));
    }

    @Test public void portfolioShowsBalanceAndAssets() throws Exception {
        fixture.seed();
        fixture.set("selectedSection", "portfolio");
        fixture.invoke("render");
        idle();
        assertNotNull(find(root(), text("Активы")));
        // Fixture: 0.4496 BTC·68 400 + 4.5 ETH·3 140 + 45 SOL·152 + 540 TON·4.85 + 150 LINK·18.7.
        View balance = find(root(), description("$57 146,64"));
        assertNotNull("balance with its exact value", balance);
        assertNotNull("first asset row", find(root(), description("Позиция 1.")));
    }

    @Test public void addPurchaseFormHasItsFourFields() throws Exception {
        fixture.seed();
        fixture.invoke("render");
        fixture.invoke("showPurchaseFor", new Class<?>[]{Portfolio.Purchase.class, String.class}, null, "ethereum");
        idle();
        @SuppressWarnings("unchecked")
        List<Dialog> dialogs = (List<Dialog>) fixture.get("accountDialogs");
        Dialog form = null;
        for (Dialog d : dialogs) if (d.isShowing()) form = d;
        assertNotNull("purchase form", form);
        List<EditText> inputs = new ArrayList<>();
        collect(form.getWindow().getDecorView(), inputs);
        assertEquals("date, price, quantity, invested", 4, inputs.size());
        form.dismiss();
    }

    private static void collect(View v, List<EditText> out) {
        if (v instanceof EditText) out.add((EditText) v);
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) collect(((ViewGroup) v).getChildAt(i), out);
    }

    @Test public void coinScreenShowsItsFigures() throws Exception {
        fixture.seed();
        fixture.invoke("openAsset", new Class<?>[]{String.class}, "bitcoin");
        idle();
        assertNotNull(find(root(), text("BTC")));
        assertNotNull(find(root(), text("$30 752,64")));           // 0.4496 BTC · 68 400
        // The figures under the hero are Compose: AssetScreenTest checks them.
        assertNotNull(fixture.get("assetHost"));
    }

    @Test public void coinTabsOperationMenuAndBack() throws Exception {
        fixture.seed();
        fixture.invoke("openAsset", new Class<?>[]{String.class}, "bitcoin");
        idle();
        find(root(), description("Вкладка: Операции")).performClick();
        idle();
        assertNotNull("the ledger tab is selected", find(root(), description("Вкладка: Операции, выбрано")));
        find(root(), text("Операция")).performClick();
        idle();
        android.app.AlertDialog menu =
                (android.app.AlertDialog) org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull("operation menu", menu);
        assertEquals("sale, swap, income, fee, actual balance", 5, menu.getListView().getAdapter().getCount());
        assertEquals("Продать", menu.getListView().getAdapter().getItem(0).toString());
        menu.dismiss();
        find(root(), description("К портфелю")).performClick();
        idle();
        assertEquals(null, fixture.get("selectedCoinId"));
    }

    @Test public void theEyeHidesAmountsRemembersItAndShowsThemAgain() throws Exception {
        fixture.seed();
        fixture.set("selectedSection", "analytics");
        fixture.invoke("render");
        idle();
        find(root(), description("Скрыть все суммы")).performClick();
        idle();
        assertEquals(true, fixture.get("balancesHidden"));
        assertEquals(true, fixture.activity.getPreferences(android.content.Context.MODE_PRIVATE)
                .getBoolean("balancesHidden", false));
        find(root(), description("Показать все суммы")).performClick();
        idle();
        assertEquals(false, fixture.get("balancesHidden"));
    }

    @Test public void analyticsBuildsTheComposeScreen() throws Exception {
        fixture.seed();
        fixture.set("selectedSection", "analytics");
        fixture.invoke("render");
        idle();
        assertNotNull(find(root(), text("Аналитика")));
        assertNotNull(find(root(), v -> v instanceof androidx.compose.ui.platform.ComposeView));
        assertNotNull(fixture.get("analyticsHost"));
    }
}
