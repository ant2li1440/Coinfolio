package com.coinfolio.portfolio;

import com.coinfolio.portfolio.domain.*;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.coinfolio.portfolio.ui.portfolio.HomeTop;
import com.coinfolio.portfolio.ui.portfolio.PortfolioViewModel;
import static org.robolectric.Shadows.shadowOf;

import android.app.Dialog;
import android.content.Context;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;

import com.google.firebase.FirebaseApp;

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
import org.robolectric.shadows.ShadowDialog;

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
        AppLanguage.use(false);
        AuroraTheme.setMode(RuntimeEnvironment.getApplication(), "light");
        OfflineQuotes.install(RuntimeEnvironment.getApplication());
        controller = Robolectric.buildActivity(MainActivity.class).setup();
        fixture.activity = controller.get();
    }

    @After public void stop() {
        AppLanguage.use(false);
        controller.pause().stop().destroy();
    }

    private View root() { return fixture.activity.getWindow().getDecorView(); }

    private void idle() { shadowOf(Looper.getMainLooper()).idle(); }

    /** Taps the control a screen reader calls [description], whether it is a View or a Compose node. */
    private void tap(String description) {
        UiNodes.Node node = UiNodes.find(root(), description);
        assertNotNull("Expected control is present: " + description, node);
        assertTrue("Its click handler ran", node.click());
    }

    private static View find(View v, Predicate<View> match) {
        if (match.test(v)) return v;
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
            View f = find(((ViewGroup) v).getChildAt(i), match);
            if (f != null) return f;
        }
        return null;
    }

    @Test public void signedOutShowsGoogleSignIn() throws Exception {
        idle();
        // The sign-in card is Compose: LoginScreenTest checks its texts and button.
        assertNotNull("sign-in card", fixture.get("loginHost"));
        assertNotNull("the page shows its parts", fixture.get("column"));
        assertFalse("The Google button", UiNodes.tagged(root(), "login.google").isEmpty());
    }

    @Test public void portfolioShowsBalanceAndAssets() throws Exception {
        fixture.seed();
        fixture.set("selectedSection", "portfolio");
        fixture.invoke("render");
        idle();
        // «Активы» over the coins is drawn by Compose: a text on screen, not a TextView.
        assertTrue("«Активы» over the coins",
                UiNodes.texts(root()).stream().anyMatch(t -> t.getValue().equals("Активы")));
        // Fixture: 0.4496 BTC·68 400 + 4.5 ETH·3 140 + 45 SOL·152 + 540 TON·4.85 + 150 LINK·18.7.
        // The portfolio's value is drawn by Compose: it is a node on screen, not a View.
        assertTrue("balance with its exact value",
                UiNodes.all(root()).stream().anyMatch(n -> n.getDescription().startsWith("$57 146,64")));
        assertTrue("first asset row",
                UiNodes.all(root()).stream().anyMatch(n -> n.getDescription().startsWith("Позиция 1.")));
    }

    @Test public void theHomeHeaderIsAsTallAsItsTextNotItsPicture() throws Exception {
        fixture.seed();
        fixture.set("selectedSection", "portfolio");
        fixture.invoke("render");
        idle();
        // The header is one Compose view: the picture behind the brand row and the value.
        List<android.graphics.Rect> pictures = UiNodes.tagged(root(), HeroArt.TAG);
        assertEquals("the home header picture", 1, pictures.size());
        android.graphics.Rect picture = pictures.get(0);
        android.graphics.Rect brand = UiNodes.tagged(root(), HomeTop.BRAND_TAG).get(0);
        android.graphics.Rect value = UiNodes.tagged(root(), HomeTop.BALANCE_TAG).get(0);
        assertTrue("The header has its text", value.bottom > brand.top);
        assertEquals("The picture ends where the text ends", value.bottom, picture.bottom);
        assertTrue("The picture covers the header: " + picture + ", " + brand, picture.top < brand.top);
        assertTrue("The picture reaches over the page's margins: " + picture + ", " + brand,
                picture.left < brand.left && picture.right > brand.right);
    }

    @Test public void addPurchaseFormHasItsFourFields() throws Exception {
        fixture.seed();
        fixture.invoke("render");
        fixture.activity.services.forms().showPurchaseFor(null, "ethereum");
        idle();
        @SuppressWarnings("unchecked")
        List<Dialog> dialogs = (List<Dialog>) fixture.get("accountDialogs");
        Dialog form = null;
        for (Dialog d : dialogs) if (d.isShowing()) form = d;
        assertNotNull("purchase form", form);
        // Its text fields, EditTexts or fields drawn by Compose alike.
        List<UiFields.Field> inputs = UiDates.fields(form.getWindow().getDecorView());
        assertEquals("date, price, quantity, invested", 4, inputs.size());
        form.dismiss();
    }

    @Test public void coinScreenShowsItsFigures() throws Exception {
        fixture.seed();
        fixture.invoke("openAsset", new Class<?>[]{String.class}, "bitcoin");
        idle();
        // The ticker at the top, whether a TextView or Compose shows it.
        assertTrue(UiNodes.texts(root()).stream().anyMatch(t -> t.getValue().equals("BTC")));
        // The value of the position (0.4496 BTC · 68 400), whether a TextView or Compose shows it.
        assertTrue(UiNodes.texts(root()).stream().anyMatch(t -> t.getValue().equals("$30 752,64")));
        // The figures under the hero are Compose: AssetScreenTest checks them.
        assertNotNull(fixture.get("assetHost"));
        assertNotNull("the page shows its parts", fixture.get("column"));
    }

    @Test public void coinTabsOperationMenuAndBack() throws Exception {
        fixture.seed();
        fixture.invoke("openAsset", new Class<?>[]{String.class}, "bitcoin");
        idle();
        tap("Вкладка: Операции");
        idle();
        assertNotNull("the ledger tab is selected", UiNodes.find(root(), "Вкладка: Операции, выбрано"));
        tap("Операция");
        idle();
        Dialog menu = ShadowDialog.getLatestDialog();
        assertNotNull("operation menu", menu);
        assertEquals("drawn by Compose", "KitDialog", menu.getClass().getSimpleName());
        assertEquals("BTC · Операция", UiDialogs.title(menu));
        assertEquals("sale, swap, income, fee, actual balance, price alert, staking", java.util.Arrays.asList("Продать",
                "Обменять на другую монету", "Начисление (стейкинг, аирдроп)", "Списать комиссию",
                "Указать фактический остаток", "Уведомить о цене", "Отметить стейкинг"), UiDialogs.items(menu));
        assertEquals("Закрыть", UiDialogs.negative(menu).getText());
        assertTrue(UiDialogs.negative(menu).press());
        idle();
        assertFalse("«Закрыть» closes the menu", menu.isShowing());
        tap("К портфелю");
        idle();
        assertEquals(null, fixture.get("selectedCoinId"));
    }

    @Test public void theEyeHidesAmountsRemembersItAndShowsThemAgain() throws Exception {
        fixture.seed();
        fixture.set("selectedSection", "analytics");
        fixture.invoke("render");
        idle();
        tap("Скрыть все суммы");
        idle();
        assertEquals(true, fixture.get("balancesHidden"));
        assertEquals(true, fixture.activity.getPreferences(android.content.Context.MODE_PRIVATE)
                .getBoolean("balancesHidden", false));
        tap("Показать все суммы");
        idle();
        assertEquals(false, fixture.get("balancesHidden"));
    }

    @Test public void analyticsBuildsTheComposeScreen() throws Exception {
        fixture.seed();
        fixture.set("selectedSection", "analytics");
        fixture.invoke("render");
        idle();
        // The page's title, on the page drawn as one Compose view.
        View page = (View) fixture.get("pageView");
        assertTrue(UiNodes.texts(page).stream().anyMatch(t -> t.getValue().equals("Аналитика")));
        assertNotNull(find(root(), v -> v instanceof androidx.compose.ui.platform.AbstractComposeView));
        assertNotNull(fixture.get("analyticsHost"));
    }

    private void showHome() throws Exception {
        fixture.seed();
        fixture.set("selectedSection", "portfolio");
        fixture.invoke("render");
        idle();
    }

    /** The home search, an EditText or a field drawn by Compose alike; null while it is closed. */
    private UiFields.Field search() {
        return UiFields.all(root()).stream()
                .filter(field -> field.getDescription().equals("Поиск по названию или тикеру актива"))
                .findFirst().orElse(null);
    }

    @Test public void homeSearchRemembersTheQueryAndKeepsFocusWhenTheScreenIsRebuilt() throws Exception {
        showHome();
        tap("Поиск в портфеле");
        idle();
        UiFields.Field field = search();
        assertNotNull("The search opens under «Активы»", field);
        assertTrue("The opened search takes the cursor", field.getFocused());
        field.type("sol");
        idle();
        assertEquals("sol", ((PortfolioViewModel) fixture.invoke("portfolioModel")).getQuery());
        fixture.invoke("render");
        idle();
        UiFields.Field rebuilt = search();
        assertNotNull("The search is there after the rebuild", rebuilt);
        assertEquals("sol", rebuilt.getText());
        assertTrue("The rebuilt search keeps the cursor", rebuilt.getFocused());
    }

    @Test public void homeSortOffersShareAndRank() throws Exception {
        showHome();
        tap("Сортировка активов");
        idle();
        Dialog dialog = ShadowDialog.getLatestDialog();
        assertEquals("drawn by Compose", "KitDialog", dialog.getClass().getSimpleName());
        assertEquals("Сортировка активов", UiDialogs.title(dialog));
        assertEquals(java.util.Arrays.asList("По доле ↓", "По рейтингу ↑"), UiDialogs.items(dialog));
        assertEquals("By share is checked", 0, UiDialogs.chosen(dialog));
        assertEquals("Закрыть", UiDialogs.negative(dialog).getText());
        assertTrue(UiDialogs.choose(dialog, 1));
        idle();
        assertFalse("A choice closes the list", dialog.isShowing());
        assertEquals(PortfolioAnalytics.SORT_RANK, ((PortfolioViewModel) fixture.invoke("portfolioModel")).getSort());
    }

    @Test public void homeSortIsOfferedInEnglishAndClosingItKeepsTheSort() throws Exception {
        AppLanguage.use(true);
        showHome();
        tap("Sort assets");
        idle();
        Dialog dialog = ShadowDialog.getLatestDialog();
        assertEquals("Sort assets", UiDialogs.title(dialog));
        assertEquals(java.util.Arrays.asList("By share ↓", "By rank ↑"), UiDialogs.items(dialog));
        assertEquals("Close", UiDialogs.negative(dialog).getText());
        assertTrue(UiDialogs.negative(dialog).press());
        idle();
        assertFalse("«Close» closes the list", dialog.isShowing());
        assertEquals(PortfolioAnalytics.SORT_SHARE, ((PortfolioViewModel) fixture.invoke("portfolioModel")).getSort());
    }

    @Test public void aConnectedExchangeIsListedUnderItsTabAndOpensItsPage() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences("coinfolio_exchange_keys_v1", Context.MODE_PRIVATE).edit()
                .putString("binance", "sealed").commit();
        showHome();
        tap("Биржи");
        idle();
        // A View or a Compose row alike (HomeExchanges draws it).
        UiNodes.Node row = UiNodes.all(root()).stream()
                .filter(node -> node.getDescription().startsWith("Binance: ")).findFirst().orElse(null);
        assertNotNull("The exchange row is under the tab «Биржи»", row);
        assertTrue(row.click());
        idle();
        assertEquals("exchange/binance", fixture.get("selectedSection"));
    }

    @Test public void eachPageIsBuiltOnceAndKeptAcrossRebuilds() throws Exception {
        showHome();
        Object home = fixture.invoke("homePage");
        Object header = fixture.invoke("header");
        fixture.set("selectedSection", "settings");
        fixture.invoke("render");
        idle();
        Object settings = fixture.invoke("settingsPage");
        fixture.set("selectedSection", "portfolio");
        fixture.invoke("render");
        idle();
        assertTrue("The home page survives a rebuild", home == fixture.invoke("homePage"));
        assertTrue("The page header survives a rebuild", header == fixture.invoke("header"));
        assertTrue("The settings page is kept after leaving it", settings == fixture.invoke("settingsPage"));
    }
}
