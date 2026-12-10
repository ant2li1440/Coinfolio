package com.coinfolio.portfolio;

import com.coinfolio.portfolio.ui.quotes.QuotesViewModel;
import com.coinfolio.portfolio.data.*;

import com.coinfolio.portfolio.domain.*;

import static org.mockito.Mockito.*;
import static org.robolectric.Shadows.shadowOf;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.View;

import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;

import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/**
 * Renders the real screens with a fixed in-memory ledger to PNG files (no network, no account).
 * Runs only when SCREENS_OUT is set, so the normal test task stays fast.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ScreensVisualTest {
    MainActivity activity;

    @Test public void renderScreens() throws Exception {
        String out = System.getenv("SCREENS_OUT");
        Assume.assumeTrue(out != null && !out.isEmpty());
        new File(out).mkdirs();
        if (FirebaseApp.getApps(RuntimeEnvironment.getApplication()).isEmpty())
            FirebaseApp.initializeApp(RuntimeEnvironment.getApplication());
        OfflineQuotes.install(RuntimeEnvironment.getApplication());
        for (String run : new String[]{"light", "dark", "en-light", "en-dark"}) {
            String theme = run.replace("en-", "");
            I18n.use(run.startsWith("en-"));
            AuroraTheme.setMode(RuntimeEnvironment.getApplication(), theme);
            ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
            activity = controller.get();
            seed();
            for (String section : new String[]{"portfolio", "analytics", "purchases", "settings", "today", "insights", "exchanges", "other"}) {
                set("selectedSection", section);
                set("selectedCoinId", null);
                invoke("render");
                capture(out + "/" + run + "-" + section + ".png");
            }
            // Home-screen widget, from the snapshot the portfolio screen just published.
            android.widget.FrameLayout host = new android.widget.FrameLayout(activity);
            View widget = DailySummary.widgetViews(activity).apply(activity, host);
            host.setPadding(0, 0, (int) (32 * activity.getResources().getDisplayMetrics().density), (int) (32 * activity.getResources().getDisplayMetrics().density));
            host.addView(widget, new android.widget.FrameLayout.LayoutParams(-1, -1));
            captureView(host, out + "/" + run + "-widget.png");
            invoke("openAsset", new Class<?>[]{String.class}, "bitcoin");
            capture(out + "/" + run + "-coin.png");
            new androidx.lifecycle.ViewModelProvider(activity)
                    .get(com.coinfolio.portfolio.ui.asset.AssetViewModel.class)
                    .setTab(com.coinfolio.portfolio.ui.asset.AssetTab.OPERATIONS);
            invoke("render");
            capture(out + "/" + run + "-coinops.png");
            controller.pause().stop().destroy();
        }
        I18n.use(false);
    }

    private void captureView(View view, String path) throws Exception {
        float d = activity.getResources().getDisplayMetrics().density;
        int w = (int) (282 * d), h = (int) (162 * d);
        view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, w, h);
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(AuroraTheme.palette(activity).dark ? 0xff3a3d44 : 0xffc9d3dc);  // a plain wallpaper
        canvas.translate(16 * d, 16 * d);
        view.draw(canvas);
        try (FileOutputStream f = new FileOutputStream(path)) { bitmap.compress(Bitmap.CompressFormat.PNG, 100, f); }
    }

    private void capture(String path) throws Exception {
        // Charts are prepared on a background executor; give it time, then let the UI rebuild.
        for (int i = 0; i < 40; i++) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(50); }
        View root = activity.getWindow().getDecorView();
        int w = root.getWidth() > 0 ? root.getWidth() : 1179, h = root.getHeight() > 0 ? root.getHeight() : 2556;
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, w, h);
        shadowOf(Looper.getMainLooper()).idle();
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(bitmap));
        try (FileOutputStream f = new FileOutputStream(path)) { bitmap.compress(Bitmap.CompressFormat.PNG, 100, f); }
        // The whole scrolling page, not only the viewport.
        View page = (View) get("content");
        if (page != null && page.getWidth() > 0) {
            page.measure(View.MeasureSpec.makeMeasureSpec(page.getWidth(), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            int full = Math.min(page.getMeasuredHeight(), 12000);
            page.layout(page.getLeft(), page.getTop(), page.getLeft() + page.getWidth(), page.getTop() + full);
            Bitmap tall = Bitmap.createBitmap(page.getWidth(), full, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(tall);
            canvas.drawColor(AuroraTheme.palette(activity).background);
            page.draw(canvas);
            try (FileOutputStream f = new FileOutputStream(path.replace(".png", "-full.png"))) { tall.compress(Bitmap.CompressFormat.PNG, 100, f); }
        }
    }

    /** The fixture's portfolio, with its coins' daily prices up to yesterday. */
    void seed() throws Exception {
        seed(java.time.LocalDate.now());
    }

    /** The fixture's portfolio, with its coins' daily prices up to the day before [today]. */
    @SuppressWarnings("unchecked")
    void seed(java.time.LocalDate today) throws Exception {
        FirebaseAuth real = (FirebaseAuth) get("auth");
        FirebaseAuth.AuthStateListener listener = (FirebaseAuth.AuthStateListener) get("authListener");
        if (listener != null) real.removeAuthStateListener(listener);
        set("authListener", null);
        ((MainTimers) get("timers")).cancelAll();
        FirebaseUser user = mock(FirebaseUser.class);
        when(user.getUid()).thenReturn("visual-fixture");
        when(user.getEmail()).thenReturn("visual@example.invalid");
        FirebaseAuth auth = mock(FirebaseAuth.class);
        when(auth.getCurrentUser()).thenReturn(user);
        set("auth", auth);
        set("activeUid", "visual-fixture");
        set("repository", new CloudRepository("visual-fixture"));   // constructor only: no listeners, no writes
        set("accountGeneration", 100L);
        for (String f : new String[]{"purchasesLoaded", "assetsLoaded", "operationsLoaded"}) set(f, true);
        for (String f : new String[]{"fromCache", "assetsFromCache", "operationsFromCache", "pendingWrites",
                "assetsPendingWrites", "operationsPendingWrites", "balancesHidden"}) set(f, false);
        QuotesViewModel prices = (QuotesViewModel) invoke("quotesModel");
        prices.markIdle();
        long quoteTime = System.currentTimeMillis() - 60_000;
        List<Portfolio.Purchase> buys = (List<Portfolio.Purchase>) get("purchases");
        buys.clear();
        buys.add(new Portfolio.Purchase("v1", "bitcoin", .42, 58000, "2025-10-01", 24400));
        buys.add(new Portfolio.Purchase("v2", "bitcoin", .08, 62500, "2026-04-01", 5020));
        buys.add(new Portfolio.Purchase("v3", "ethereum", 4.5, 2800, "2025-10-07", 12620));
        buys.add(new Portfolio.Purchase("v4", "solana", 45, 130, "2026-01-11", 5880));
        buys.add(new Portfolio.Purchase("v5", "the-open-network", 540, 5.4, "2025-12-15", 2930));
        buys.add(new Portfolio.Purchase("v6", "chainlink", 150, 17, "2026-02-18", 2560));
        buys.add(new Portfolio.Purchase("v7", "dogecoin", 12000, .085, "2025-11-03", 1020));
        List<Portfolio.BalanceOperation> ops = (List<Portfolio.BalanceOperation>) get("balanceOperations");
        ops.clear();
        ops.add(Portfolio.BalanceOperation.sale("s1", "bitcoin", .05, 71000, 3540, "2026-05-20", ""));
        ops.add(Portfolio.BalanceOperation.sale("s2", "dogecoin", 12000, .12, 1440, "2026-03-02", ""));  // sold out
        ops.add(new Portfolio.BalanceOperation("f1", "bitcoin", "fee", -.0004, "2026-06-02", "вывод на Ledger"));
        List<Portfolio.OtherAsset> others = (List<Portfolio.OtherAsset>) get("otherAssets");
        others.clear();
        others.add(new Portfolio.OtherAsset("o1", "Вклад в банке", 850000, "RUB"));
        others.add(new Portfolio.OtherAsset("o2", "Золото", 4200, "USD"));
        Map<String, Double> fx = new HashMap<>(); fx.put("RUB", 92.5); fx.put("EUR", 0.93); fx.put("BTC", 1 / 68400.0);
        Formats.setRates(fx);
        Map<String, Double> quotes = new HashMap<>();
        quotes.put("bitcoin", 68400.0); quotes.put("ethereum", 3140.0);
        quotes.put("solana", 152.0); quotes.put("the-open-network", 4.85); quotes.put("chainlink", 18.7);
        prices.replace(quotes, prices.getRanks(), quoteTime);
        Map<String, Map<String, Double>> daily = new HashMap<>();
        Random random = new Random(7);
        double[] base = {58000, 2800, 130, 5.4, 17};
        String[] ids = {"bitcoin", "ethereum", "solana", "the-open-network", "chainlink"};
        for (int c = 0; c < ids.length; c++) {
            Map<String, Double> series = new HashMap<>();
            double p = base[c];
            for (java.time.LocalDate d = java.time.LocalDate.parse("2025-10-01"); d.isBefore(today); d = d.plusDays(1)) {
                p *= 1 + random.nextGaussian() * 0.025 + 0.0006;
                series.put(d.toString(), p);
            }
            // End the walk next to today's quote, so the 24-hour move is realistic.
            java.time.LocalDate yesterday = today.minusDays(1);
            double[] moves = {-.012, .021, .064, -.038, .009};
            double scale = quotes.get(ids[c]) / (1 + moves[c]) / series.get(yesterday.toString());
            for (Map.Entry<String, Double> e : series.entrySet()) e.setValue(e.getValue() * scale);
            daily.put(ids[c], series);
        }
        set("dailyHistory", daily);
        set("historyGatewayOverride", null);  // no network loader: keep the seeded daily prices
        set("calculatedAnalytics", null);
        ((OtherAssetsScreen) invoke("others")).setClosedExpanded(true);
        // A connected Binance with fresh balances (no key material, no network in the harness).
        android.content.Context app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences("coinfolio_exchange_keys_v1", 0).edit().putString("binance", "fixture").commit();
        app.getSharedPreferences("coinfolio_exchanges_v1", 0).edit().putString("snapshot/binance",
                "{\"at\":" + System.currentTimeMillis() + ",\"balances\":[{\"asset\":\"BTC\",\"quantity\":0.31,\"price\":68400},"
                + "{\"asset\":\"SOL\",\"quantity\":45,\"price\":152},{\"asset\":\"USDT\",\"quantity\":1250.4,\"price\":1},"
                + "{\"asset\":\"BNB\",\"quantity\":1.2,\"price\":612.5},{\"asset\":\"NEWT\",\"quantity\":300,\"price\":null}]}").commit();
    }

    Object get(String name) throws Exception { Field f = field(name); return f.get(holder(f)); }
    void set(String name, Object value) throws Exception { Field f = field(name); f.set(holder(f), value); }
    /**
     * State moved out of the activity (navigation, the screen frame, dialogs, the account, history,
     * ledger sync, balance records, the coin, analytics and settings pages) is reached in its new holder
     * under the same names.
     */
    private Field field(String name) throws Exception {
        for (Class<?> c : new Class<?>[]{MainActivity.class, Navigator.class, ScreenFrame.class, AccountDialogs.class,
                AccountSession.class, HistoryCharts.class, HistoryDownloads.class, LedgerSync.class,
                BalanceRecorder.class, CoinPage.class, AnalyticsPage.class, SettingsPage.class, PageGraph.class,
                ServiceGraph.class, OpenLedger.class, ScreenRenderer.class,
                AccountSwitch.class, AmountPrivacy.class, ViewModels.class,
                LedgerEvents.class, PageActions.class}) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException elsewhere) {
                // the next holder
            }
        }
        throw new NoSuchFieldException(name);
    }
    private Object holder(Field f) throws Exception {
        if (f.getDeclaringClass() == MainActivity.class) return activity;
        Class<?> owner = f.getDeclaringClass();
        if (owner == PageGraph.class || owner == ServiceGraph.class || owner == OpenLedger.class
                || owner == ScreenRenderer.class || owner == AccountSwitch.class
                || owner == AmountPrivacy.class || owner == ViewModels.class
                || owner == LedgerEvents.class || owner == PageActions.class) {
            String holder = owner == PageGraph.class ? "pages" : owner == ServiceGraph.class ? "services"
                    : owner == OpenLedger.class ? "records" : owner == ScreenRenderer.class ? "screen"
                    : owner == AccountSwitch.class ? "switcher" : owner == AmountPrivacy.class ? "amounts"
                    : owner == ViewModels.class ? "models" : owner == LedgerEvents.class ? "events" : "go";
            Field graph = MainActivity.class.getDeclaredField(holder);
            graph.setAccessible(true);
            return graph.get(activity);
        }
        if (f.getDeclaringClass() == Navigator.class) return invoke("nav");
        if (f.getDeclaringClass() == ScreenFrame.class) return invoke("frame");
        if (f.getDeclaringClass() == AccountDialogs.class) return invoke("dialogs");
        if (f.getDeclaringClass() == CoinPage.class) return invoke("coinPage");
        if (f.getDeclaringClass() == AnalyticsPage.class) return invoke("analyticsPage");
        if (f.getDeclaringClass() == SettingsPage.class) return invoke("settingsPage");
        if (f.getDeclaringClass() == AccountSession.class) return invoke("account");
        if (f.getDeclaringClass() == BalanceRecorder.class) return invoke("recorder");
        if (f.getDeclaringClass() == LedgerSync.class) return invoke("sync");
        HistoryCharts history = (HistoryCharts) invoke("history");
        return f.getDeclaringClass() == HistoryCharts.class ? history : history.downloads();
    }
    Object invoke(String name) throws Exception { return invoke(name, new Class<?>[0]); }
    Object invoke(String name, Class<?>[] types, Object... args) throws Exception {
        Object target = activity;
        Method m;
        try {
            m = MainActivity.class.getDeclaredMethod(name, types);
        } catch (NoSuchMethodException moved) {
            // Pages are built in PageGraph, the parts behind them in ServiceGraph, and the open
            // portfolio's figures live in OpenLedger, the drawing in ScreenRenderer; the tests still reach them
            // by their old names.
            m = null;
            for (String holder : new String[]{"pages", "services", "records", "screen", "switcher", "amounts",
                    "models", "events", "go"}) {
                Field graph = MainActivity.class.getDeclaredField(holder);
                try {
                    m = graph.getType().getDeclaredMethod(name, types);
                } catch (NoSuchMethodException elsewhere) {
                    continue;
                }
                graph.setAccessible(true);
                target = graph.get(activity);
                break;
            }
            if (m == null) throw moved;
        }
        m.setAccessible(true); return m.invoke(target, args);
    }
}
