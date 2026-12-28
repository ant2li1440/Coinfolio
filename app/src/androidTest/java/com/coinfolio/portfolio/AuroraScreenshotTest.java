package com.coinfolio.portfolio;

import com.coinfolio.portfolio.ui.quotes.QuotesViewModel;
import com.coinfolio.portfolio.data.*;

import com.coinfolio.portfolio.domain.*;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

import android.app.Dialog;
import android.app.Instrumentation;
import android.content.Intent;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.TextView;
import androidx.compose.foundation.ScrollState;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.coinfolio.portfolio.ui.kit.KitPages;
import com.coinfolio.portfolio.ui.kit.PageColumn;
import com.coinfolio.portfolio.ui.kit.PagePart;
import com.coinfolio.portfolio.ui.kit.PageView;
import com.coinfolio.portfolio.ui.login.Onboarding;
import androidx.test.platform.app.InstrumentationRegistry;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Real emulator captures of production MainActivity views, with test-only in-memory data.
 * CI disables networking before this test. No sign-in, repository start, Save or backend write
 * is performed. Reflection deliberately keeps the production APK free of fixture entry points.
 */
@RunWith(AndroidJUnit4.class)
public class AuroraScreenshotTest {
    static final String FIXTURE_UID = "ci-native-visual-fixture";
    final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    MainActivity activity;
    File directory;

    @Test public void capturesNativeScreensInLightAndDark() throws Exception {
        directory = new File(instrumentation.getTargetContext().getFilesDir(), "aurora-screenshots");
        assertTrue(directory.isDirectory() || directory.mkdirs());
        // An app just installed shows its welcome cards in place of the sign-in card until they are seen once.
        instrumentation.getTargetContext().getSharedPreferences(Onboarding.PREFS, android.content.Context.MODE_PRIVATE)
                .edit().putBoolean("seen", true).commit();
        for (String mode : new String[]{"light", "dark"}) {
            AuroraTheme.setMode(instrumentation.getTargetContext(), mode);
            Intent launch = new Intent(instrumentation.getTargetContext(), MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            activity = (MainActivity) instrumentation.startActivitySync(launch);
            instrumentation.waitForIdleSync();
            try {
                onMain(() -> {
                    View root = activity.getWindow().getDecorView();
                    // The sign-in page is one Compose view; its card's button is on it (LoginScreenTest taps it).
                    assertNotNull("sign-in card", get("loginHost"));
                    assertNotNull("The sign-in page is one Compose view", get("column"));
                    assertFalse("The Google button", UiNodes.tagged(root, "login.google", true).isEmpty());
                    assertFalse("Sign-in by a link by email", UiNodes.tagged(root, "login.email", true).isEmpty());
                    assertNotNull("The sign-in page's artwork", artwork(root));
                });
                onMain(this::seedInMemoryFixture);
                onMain(() -> {
                    View root = activity.getWindow().getDecorView();
                    assertTrue("«Активы» on the home page", shows(root, "Активы"));
                    // «Что произошло сегодня» draws its artwork by Compose.
                    assertNotNull("The home page's artwork", artwork(root));
                });
                onMain(() -> {
                    View root = activity.getWindow().getDecorView();
                    assertNull(findView(root, v -> description(v).equals("История портфеля")));
                    assertNull(UiNodes.find(root, "Действия портфеля"));
                    assertNull(findView(root, v -> description(v).startsWith("Ваши активы")));
                    assertTrue("ETH's price", UiNodes.descriptions(root).stream()
                            .anyMatch(said -> said.startsWith("Цена одной ETH: $3\u202F140,00")));
                    UiNodes.Node balance = ending(root, ". Открыть историю стоимости");
                    assertNotNull("The portfolio's value is on the home page", balance);
                    // The eye sits on the value's line, at its end: within the amount's height, after it.
                    UiNodes.Node eye = UiNodes.find(root, "Скрыть все суммы");
                    assertNotNull("The eye is on the home page", eye);
                    android.graphics.Rect value = balance.getBounds(), at = eye.getBounds();
                    assertTrue("The eye is on the balance's line",
                            at.top >= value.top && at.bottom <= value.bottom && at.left >= value.right);
                    tap("Скрыть все суммы");
                });
                // The rows are built again; a row drawn by Compose has its texts once composed, by the next frame.
                instrumentation.waitForIdleSync();
                onMain(() -> {
                    assertTrue("ETH's price hidden", UiNodes.descriptions(activity.getWindow().getDecorView())
                            .contains("Цена одной ETH: ••••"));
                    tap("Показать все суммы");
                });
                instrumentation.waitForIdleSync();
                onMain(() -> {
                    View root=activity.getWindow().getDecorView();
                    View first=starting(root,"Позиция 1.").getHolder();
                    // 3.0: the chart and «Что произошло сегодня» come first; the asset scrolls into view.
                    first.requestRectangleOnScreen(new android.graphics.Rect(0,0,first.getWidth(),first.getHeight()),true);
                    android.graphics.Rect visible=new android.graphics.Rect();
                    int min=(int)(48*activity.getResources().getDisplayMetrics().density);
                    assertTrue("First asset is tappable once scrolled into view",first.getGlobalVisibleRect(visible) && visible.height()>=min-1);
                    assertTrue("The artwork fits the balance header",artwork(root).height() < root.getHeight()/2);
                });
                capture(mode + "-01-portfolio");
                onMain(() -> tap("Аналитика"));
                awaitHistoricalChart();
                onMain(() -> {
                    View root=activity.getWindow().getDecorView();
                    requireView(root,v -> v instanceof androidx.compose.ui.platform.AbstractComposeView && v.getHeight()>0);
                    assertTrue("«История портфеля» is on the page", shows(root, "История портфеля"));
                    assertNotNull(get("analyticsHost"));
                });
                capture(mode+"-08-analytics");
                onMain(() -> tap("Портфель"));

                onMain(() -> tapEnding(". Открыть историю стоимости"));
                instrumentation.waitForIdleSync();
                for (String range : new String[]{"24ч", "7д", "1м", "1г", "Всё"}) {
                    onMain(() -> choose("Период: ", range));
                    instrumentation.waitForIdleSync();
                }
                onMain(() -> {
                    HistoryPanel shown=historyPanel(activity.getWindow().getDecorView());
                    assertNotNull("The history panel is on the page",shown);
                    ChartBlock block=shown.getBlock();
                    assertNotNull("The history panel has its chart",block);
                    // The page drawn as one Compose view draws the panel.
                    View panel=(View)get("pageView");
                    // The chart's block (its readout, the chart and the explanation) all on screen.
                    showBlock(panel,block.getPlace());
                    // The chart as a screen reader meets it: what it hears says how to pick a date.
                    UiNodes.Node chart=UiNodes.all(panel).stream()
                            .filter(n -> n.getDescription().contains("выбрать дату")).findFirst().orElse(null);
                    assertNotNull(chart);
                    // The arrow keys reach the chart through Compose's focus, as from a keyboard; the screen stays in
                    // touch mode, so the picture shows no focus highlight.
                    assertTrue(chart.focus());
                    panel.dispatchKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.KEYCODE_DPAD_RIGHT));
                    panel.dispatchKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_UP,android.view.KeyEvent.KEYCODE_DPAD_RIGHT));
                });
                capture(mode+"-09-history");
                // Each step is its own: the page a step opens is drawn by Compose in a frame to come.
                onMain(() -> tap("Назад"));
                onMain(this::openEthereum);
                onMain(() -> {
                    // 3.0 editorial header: coin name overline and the ticker set large, whether a TextView or
                    // Compose shows it.
                    assertTrue("The ticker is on the coin's page", UiNodes.texts(activity.getWindow().getDecorView())
                            .stream().anyMatch(t -> t.getValue().equals("ETH")));
                });
                capture(mode + "-02-asset");
                // The tabs come back under the portfolio in a frame to come: they are part of the page's view.
                onMain(() -> tap("К портфелю"));
                onMain(() -> tap("Покупки"));
                // 3.0 ledger: a small-caps count line above the table. The page is a Compose list
                // that shows it in its next frame, so wait for it.
                awaitText("6 покупок");
                capture(mode + "-03-purchases");
                onMain(() -> tap("К портфелю"));
                onMain(() -> {
                    tap("Настройки");
                    // The settings list is Compose; its rows call openSettingsItem (tapped in SettingsScreenTest).
                    activity.openSettingsItem(com.coinfolio.portfolio.ui.settings.SettingsItem.BACKUP);
                });
                instrumentation.waitForIdleSync();
                // The list of the backup's actions is drawn by Compose, which shows it in the window's next frame.
                awaitDialogText("Экспорт JSON");
                awaitDialogText("Импорт JSON");
                onMain(this::dismissDialogs);
                capture(mode + "-04-settings");
                onMain(() -> activity.services.quoteControls().showSettings());
                // The form is put in the dialog as Compose lays it out, in the window's next frame.
                awaitDialogText("Автоматическое обновление");
                capture(mode+"-10-prices");
                onMain(this::dismissDialogs);
                onMain(() -> {
                    // «Настройки» are one Compose view that scrolls by itself.
                    ScrollState page = (ScrollState) get("columnScroll");
                    page.dispatchRawDelta(page.getMaxValue());
                });
                capture(mode + "-05-settings-bottom");
                onMain(() -> tap("К портфелю"));
                onMain(this::openEthereum);
                onMain(() -> tap("Купить"));
                // The form's fields are drawn by Compose, which shows them in the window's next frame.
                awaitDialogFields(4, "The real purchase form keeps its four editable fields");
                onMain(() -> {
                    Dialog dialog = latestDialog();
                    List<UiFields.Field> inputs = UiDates.fields(dialog.getWindow().getDecorView());
                    inputs.get(0).type("01-11-2026");
                    inputs.get(1).type("3140");
                    inputs.get(2).type("0.1");
                    inputs.get(3).type("315");
                });
                // The calculation line is drawn by Compose, which shows a new text in its next frame.
                awaitDialogText("Разница с вложенной суммой");
                onMain(() -> latestDialog().getWindow().getDecorView().clearFocus());
                capture(mode + "-06-purchase-form");
                onMain(() -> {
                    dismissDialogs();
                    activity.services.forms().showBalanceOperation(null, "bitcoin", true);
                });
                // The fee form is drawn by Compose (KitDialog): its fields join the window in its next frame.
                awaitDialogFields(3, "The fee form keeps its three editable fields");
                capture(mode + "-07-fee-form");
                onMain(()->{
                    dismissDialogs();
                    invoke("navigate",new Class<?>[]{String.class},"portfolio");
                    populateLargeLedger();
                });
                instrumentation.waitForIdleSync();
                revealRows();
                onMain(()->{
                    View root=activity.getWindow().getDecorView();
                    assertTrue("«Активы» over the coins",shows(root,"Активы"));
                    // 40 assets, the page header and the footer (sold coins, addresses).
                    assertEquals(42, ((RowsList)get("rowsList")).count());
                    // A row drawn in the list is a node of the list's Compose view: its own bounds are on screen.
                    android.graphics.Rect first=starting(root,"Позиция 1.").getBounds();
                    android.graphics.Rect window=new android.graphics.Rect();
                    root.getGlobalVisibleRect(window);
                    assertTrue("Large portfolio has visible asset rows",
                            first.height()>0 && android.graphics.Rect.intersects(first,window));
                });
                capture(mode+"-11-large-portfolio");
                onMain(()->tap("Аналитика"));
                awaitHistoricalChart();
                onMain(()->requireView(activity.getWindow().getDecorView(),v->v instanceof androidx.compose.ui.platform.AbstractComposeView && v.getHeight()>0));
                capture(mode+"-12-large-analytics");
            } finally {
                onMain(() -> { dismissDialogs(); activity.finish(); });
                instrumentation.waitForIdleSync();
            }
        }
        write(new File(directory, "README.txt"),
                "Native MainActivity, Android emulator API 34.\n"
                + "Artificial deterministic androidTest-only ledger and quotes; auth/user doubles.\n"
                + "No real account, sign-in, repository subscription, submitted form or backend write.\n"
                + "Network disabled by CI; logo glyph fallbacks are intentional.\n"
                + "PNG files are real UiAutomation screenshots, not HTML or Canvas mockups.\n");
        assertEquals("Twelve native screens in each of two themes", 24,
                directory.listFiles((dir, name) -> name.endsWith(".png")).length);
    }

    void awaitHistoricalChart() throws Exception {
        long deadline=SystemClock.elapsedRealtime()+30_000;
        AtomicReference<Boolean> ready=new AtomicReference<>(false);
        while(SystemClock.elapsedRealtime()<deadline){
            onMain(()->{
                ready.set(chartBlock(activity.getWindow().getDecorView())!=null);
            });
            if(ready.get())return;
            SystemClock.sleep(100);
        }
        AtomicReference<String> state=new AtomicReference<>();
        onMain(()->{
            View page=(View)get("pageView");
            ChartBlock chart=chartBlock(activity.getWindow().getDecorView());
            Object list=get("rowsList");
            state.set("section="+get("selectedSection")+" pending="+get("pendingChart")
                    +" scope="+get("scopeInView")+" chart="+(chart==null?"absent":chart.getPlace().height())
                    +" pageAttached="+(page!=null&&page.isAttachedToWindow())
                    +(list instanceof RowsList? " index="+((RowsList)list).firstShown():""));
        });
        fail("The historical graph did not finish rendering before the screenshot. "+state.get());
    }

    @Test public void narrowAnalytics() throws Exception {
        Context context=instrumentation.getTargetContext();
        directory=new File(context.getFilesDir(),"aurora-narrow");
        assertTrue(directory.isDirectory()||directory.mkdirs());
        for(String mode:new String[]{"light","dark"}) {
            AuroraTheme.setMode(context,mode);
            activity=(MainActivity)instrumentation.startActivitySync(new Intent(context,MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
            instrumentation.waitForIdleSync();
            try {
                onMain(this::seedInMemoryFixture);
                instrumentation.waitForIdleSync();
                onMain(this::assertAssetHeadingSpacing);
                onMain(()->tap("Аналитика"));
                instrumentation.waitForIdleSync();
                onMain(()->{
                    View root=activity.getWindow().getDecorView();
                    View panel=requireView(root,v->v instanceof androidx.compose.ui.platform.AbstractComposeView && v.getHeight()>0);
                    assertTrue(activity.getResources().getConfiguration().screenWidthDp<=345);
                    assertTrue(panel.getWidth()<=root.getWidth());
                });
                awaitHistoricalChart();
                capture(mode+"-analytics-narrow");
            } finally {onMain(()->activity.finish());instrumentation.waitForIdleSync();}
        }
    }

    /**
     * 3.0: a long portfolio's list header (balance, chart, today card) is taller than the
     * screen, so the first asset rows exist only once the list is scrolled to them. Keeps the
     * bottom third of the header (the «Активы» heading with search and sort) on screen.
     */
    void revealRows() throws Exception {
        onMain(() -> {
            Object list = get("rowsList");
            if (list instanceof RowsList) {
                RowsList rows = (RowsList) list;
                rows.showAt(1, pageHeight(rows.view()) / 3);
            }
        });
        instrumentation.waitForIdleSync();
    }

    void assertAssetHeadingSpacing() {
        View root=activity.getWindow().getDecorView();
        // Where the buttons are on the page, all of each, also below the screen's edge: a narrow screen shows the row
        // only once the page is scrolled to it, and a page drawn as one Compose view cuts off what it does not show.
        UiNodes.Node search=null,filter=null;
        for(UiNodes.Node node:UiNodes.all(root,true)){
            if(search==null&&"Поиск в портфеле".equals(node.getDescription()))search=node;
            if(filter==null&&"Сортировка активов".equals(node.getDescription()))filter=node;
        }
        assertNotNull("Поиск в портфеле",search);
        assertNotNull("Сортировка активов",filter);
        // The «Активы» row is a part of the page drawn as one Compose view: the title and both buttons are drawn in
        // it, the buttons centred on the row's height, which is theirs.
        assertSame("Both buttons are drawn in one view",search.getHolder(),filter.getHolder());
        assertTrue("«Активы» on the page",shows(search.getHolder(),"Активы"));
        java.util.List<android.graphics.Rect> parts=UiNodes.tagged(root,KitPages.PAGE_PART_TAG,true);
        int row=-1;
        for(int i=0;i<parts.size();i++) if(parts.get(i).contains(search.getBounds())) row=i;
        assertTrue("The row is a part of the page, under another",row>0);
        float density=activity.getResources().getDisplayMetrics().density;
        assertEquals(Math.round(8*density),filter.getBounds().left-search.getBounds().right);
        assertEquals(Math.round(12*density),search.getBounds().top-parts.get(row-1).bottom);
        assertEquals(Math.round(48*density),search.getBounds().width());
        assertEquals(search.getBounds().width(),filter.getBounds().width());
        assertEquals(search.getBounds().height(),filter.getBounds().height());
    }

    /**
     * Every source fails, as with no connection; the emulator's own network is not relied on. The
     * failure waits for [answer], as a real request takes a while: an instant one can finish inside
     * loadQuotes itself (withContext returns without suspending), before the test sees it running.
     */
    private static QuoteSources noConnection(java.util.concurrent.CountDownLatch answer) {
        return new QuoteSources() {
            @Override public List<PriceProvider> getProviders() {
                return java.util.Collections.singletonList(ids -> {
                    try {
                        answer.await(10, java.util.concurrent.TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    throw new java.io.IOException("offline");
                });
            }
            @Override public Map<String, Double> fiatRates() throws java.io.IOException {
                throw new java.io.IOException("offline");
            }
        };
    }

    /** Everything QuoteControls.refresh checks before it starts a refresh, for a failure message. */
    private String refreshState() throws Exception {
        QuotesViewModel q = quotesModel();
        return "foreground=" + activity.foregroundActive + " destroyed=" + activity.isDestroyed()
                + " ledgerReady=" + activity.services.sync().ready() + " busy=" + q.getBusy()
                + " cachePending=" + q.getCachePending() + " auto=" + q.getAuto() + " time=" + q.getTime()
                + " prices=" + q.getPrices().keySet() + " error=" + q.getError()
                + " purchases=" + ((List<?>) get("purchases")).size();
    }

    @Test public void offlineRefreshRetainsPersistedQuoteAndTimestamp() throws Exception {
        Context context = instrumentation.getTargetContext();
        java.util.concurrent.CountDownLatch answer = new java.util.concurrent.CountDownLatch(1);
        AppContainer.of(context).replaceQuoteSources(noConnection(answer));
        activity = (MainActivity) instrumentation.startActivitySync(new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        instrumentation.waitForIdleSync();
        android.content.SharedPreferences prefs = activity.getPreferences(Context.MODE_PRIVATE);
        String previous = prefs.getString("quotes", null);
        try {
            prefs.edit().putString("quotes", "{\"time\":12345678,\"values\":{\"ethereum\":1.2e-15},\"ranks\":{\"ethereum\":2}}").commit();
            // Automatic refresh is off before the fixture makes the ledger ready, in the same main-thread
            // turn: otherwise a pending tick could try (and, offline, at once fail) a refresh of these coins,
            // and the next automatic one would then wait out the interval instead of starting.
            onMain(() -> {
                quotesModel().setAuto(false);
                seedInMemoryFixture();
                setQuoteTime(0L);
                activity.services.quoteControls().loadCache();
            });
            long cacheDeadline = SystemClock.elapsedRealtime() + 5000;
            java.util.concurrent.atomic.AtomicBoolean ready = new java.util.concurrent.atomic.AtomicBoolean(false);
            while (!ready.get() && SystemClock.elapsedRealtime() < cacheDeadline) {
                SystemClock.sleep(40);
                onMain(() -> ready.set(quotesModel().getTime() == 12345678L));
            }
            assertTrue("Shared cache loaded without a network connection", ready.get());
            onMain(() -> {
                assertEquals(12345678L, quotesModel().getTime());
                assertFalse(quotesModel().getBusy());
                quotesModel().forgetAttempts(); // no earlier attempt may hold back the refresh under test
                quotesModel().setAuto(true);
                invoke("loadQuotes", new Class<?>[0]);
                assertTrue("The refresh did not start: " + refreshState(), quotesModel().getBusy());
                invoke("loadQuotes", new Class<?>[0]);
            });
            answer.countDown();
            long deadline = SystemClock.elapsedRealtime() + 30000;
            java.util.concurrent.atomic.AtomicBoolean busy = new java.util.concurrent.atomic.AtomicBoolean(true);
            while (busy.get() && SystemClock.elapsedRealtime() < deadline) {
                SystemClock.sleep(100);
                onMain(() -> busy.set(quotesModel().getBusy()));
            }
            onMain(() -> {
                assertFalse(busy.get());
                assertNotNull(quotesModel().getError());
                assertEquals(12345678L, quotesModel().getTime());
                assertEquals(1.2e-15, quotesModel().getPrices().get("ethereum"), 0);
                assertEquals(AppLanguage.getCurrent() == Language.EN ? "$1.2E-15" : "$1,2E-15",
                        invoke("unitPrice", new Class<?>[]{Double.class}, 1.2e-15));
                invoke("loadQuotes", new Class<?>[0]);
                assertFalse("Unchanged ledger notification must not start another request", quotesModel().getBusy());
            });
        } finally {
            prefs.edit().putString("quotes", previous).commit();
            onMain(() -> activity.finish());
            instrumentation.waitForIdleSync();
            answer.countDown();
            AppContainer.of(context).replaceQuoteSources(LiveQuoteSources.INSTANCE);
        }
    }

    // startActivitySync targets a fresh Activity after finish() in the same instrumentation process.
    // The registered frame-commit callback measures its first submitted frame.
    private void warmActivityLaunches(Context context) throws Exception {
        android.app.Application app=activity.getApplication();
        final java.util.concurrent.atomic.AtomicReference<java.util.concurrent.CountDownLatch> gate=new java.util.concurrent.atomic.AtomicReference<>();
        final java.util.concurrent.atomic.AtomicLong committed=new java.util.concurrent.atomic.AtomicLong();
        android.app.Application.ActivityLifecycleCallbacks listener=new android.app.Application.ActivityLifecycleCallbacks() {
            public void onActivityCreated(android.app.Activity a,android.os.Bundle b){}
            public void onActivityStarted(android.app.Activity a){}
            public void onActivityPaused(android.app.Activity a){}
            public void onActivityStopped(android.app.Activity a){}
            public void onActivitySaveInstanceState(android.app.Activity a,android.os.Bundle b){}
            public void onActivityDestroyed(android.app.Activity a){}
            public void onActivityResumed(android.app.Activity a){
                java.util.concurrent.CountDownLatch latch=gate.get();
                if(!(a instanceof MainActivity)||latch==null)return;
                a.getWindow().getDecorView().getViewTreeObserver().registerFrameCommitCallback(()->{
                    committed.set(SystemClock.elapsedRealtimeNanos());latch.countDown();
                });
            }
        };
        app.registerActivityLifecycleCallbacks(listener);
        try{
            for(int i=-1;i<5;i++){
                MainActivity old=activity;
                onMain(old::finish);
                instrumentation.waitForIdleSync();
                java.util.concurrent.CountDownLatch latch=new java.util.concurrent.CountDownLatch(1);
                gate.set(latch);
                long start=SystemClock.elapsedRealtimeNanos();
                activity=(MainActivity)instrumentation.startActivitySync(new Intent(context,MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
                assertNotSame(old,activity);
                assertTrue(latch.await(15,java.util.concurrent.TimeUnit.SECONDS));
                instrumentation.waitForIdleSync();
                if(i>=0)android.util.Log.i("AuroraPerf","warm_activity_ms="+(committed.get()-start)/1000000);
            }
        }finally{app.unregisterActivityLifecycleCallbacks(listener);}
    }

    /** Independent of production hooks so the same instrumentation measures both installed APKs. */
    @SuppressWarnings("unchecked")
    @Test public void profileNavigation() throws Exception {
        Context context = instrumentation.getTargetContext();
        AuroraTheme.setMode(context, "light");
        activity = (MainActivity) instrumentation.startActivitySync(new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        instrumentation.waitForIdleSync();
        try {
            warmActivityLaunches(context);
            onMain(this::seedInMemoryFixture);
            onMain(this::populateLargeLedger);
            instrumentation.waitForIdleSync();
            for (String route : new String[]{"portfolio", "analytics", "asset", "purchases", "settings"}) {
                long[] elapsed = new long[7];
                List<Long> frames = java.util.Collections.synchronizedList(new ArrayList<>());
                android.view.Window.OnFrameMetricsAvailableListener observer = (window,metrics,dropped) ->
                        frames.add(metrics.getMetric(android.view.FrameMetrics.TOTAL_DURATION)/1000);
                onMain(() -> activity.getWindow().addOnFrameMetricsAvailableListener(observer,new Handler(android.os.Looper.getMainLooper())));
                long[] ready = new long[7];
                long[] busy = new long[7];
                for (int iteration = -1; iteration < elapsed.length; iteration++) {
                    onMain(() -> invoke("navigate", new Class<?>[]{String.class},
                            route.equals("portfolio") ? "settings" : "portfolio"));
                    instrumentation.waitForIdleSync();
                    java.util.concurrent.CountDownLatch drawn = new java.util.concurrent.CountDownLatch(1);
                    long[] start = new long[1], finish = new long[1], cpu = new long[1];
                    onMain(() -> {
                        View decor = activity.getWindow().getDecorView();
                        start[0] = SystemClock.elapsedRealtimeNanos();
                        long before = android.os.Debug.threadCpuTimeNanos();
                        if (route.equals("asset")) invoke("openAsset",new Class<?>[]{String.class},"ethereum");
                        else invoke("navigate", new Class<?>[]{String.class}, route);
                        cpu[0] = android.os.Debug.threadCpuTimeNanos() - before;
                        decor.getViewTreeObserver().registerFrameCommitCallback(() -> {
                            finish[0] = SystemClock.elapsedRealtimeNanos();
                            drawn.countDown();
                        });
                        decor.invalidate();
                    });
                    assertTrue("Frame commit timed out", drawn.await(20, java.util.concurrent.TimeUnit.SECONDS));
                    instrumentation.waitForIdleSync();
                    if (iteration >= 0) {
                        ready[iteration]=(SystemClock.elapsedRealtimeNanos()-start[0])/1000;
                        elapsed[iteration] = (finish[0] - start[0]) / 1000;
                        busy[iteration] = cpu[0] / 1000;
                    }
                }
                onMain(() -> activity.getWindow().removeOnFrameMetricsAvailableListener(observer));
                java.util.Collections.sort(frames);
                java.util.Arrays.sort(ready);
                java.util.Arrays.sort(elapsed);
                java.util.Arrays.sort(busy);
                android.util.Log.i("AuroraPerf", route + " display_us=" + elapsed[3]
                        + " main_cpu_us=" + busy[3] + " ready_us=" + ready[3] + " frame_p95_us="
                        + (frames.isEmpty()?0:frames.get((frames.size()-1)*95/100))
                        + " frozen=" + frames.stream().filter(t->t>700000).count()
                        + " frames="+frames.size()+" pss_kb="+android.os.Debug.getPss()+" n=7");
            }
        } finally {
            onMain(() -> activity.finish());
            instrumentation.waitForIdleSync();
        }
    }

    @SuppressWarnings("unchecked")
    void populateLargeLedger() throws Exception {
        List<Portfolio.Purchase> ledger = (List<Portfolio.Purchase>)get("purchases");
        Map<String,Double> market = new java.util.HashMap<>(quotesModel().getPrices());
        for (int i=0;i<350;i++) {
            String id = "bench-" + i%35;
            String date=java.time.LocalDate.of(2021,10,30).plusDays(i*5L).toString();
            ledger.add(new Portfolio.Purchase("load-"+i,id,.05,8,date,.41));
            market.put(id,9.0);
        }
        putQuotes(market);
        set("calculatedHoldings",null);
        set("calculatedAnalytics",null);
        set("historicalInputsDirty",true);
        invoke("render",new Class<?>[0]);
    }

    /** Opens Ethereum by its row, as a screen reader finds it, a View or a Compose node alike. */
    private void openEthereum() {
        for (UiNodes.Node node : UiNodes.all(activity.getWindow().getDecorView()))
            if (node.getDescription().contains("Ethereum, ETH") && node.getDescription().endsWith("Открыть актив")) {
                assertTrue("The row's click handler ran", node.click());
                return;
            }
        throw new AssertionError("Expected Ethereum's row is present");
    }

    /** Taps the control a screen reader calls [description], whether it is a View or a Compose node. */
    void tap(String description) {
        UiNodes.Node node = UiNodes.find(activity.getWindow().getDecorView(), description);
        assertNotNull("Expected control is present: " + description, node);
        assertTrue("The production navigation listener handled the click", node.click());
    }

    /**
     * Taps option [label] in the row of options a screen reader announces with [prefix] (such as «Период: »),
     * chosen or not, whether the row is drawn by Views or by Compose.
     */
    void choose(String prefix, String label) {
        View root = activity.getWindow().getDecorView();
        UiNodes.Node node = UiNodes.find(root, prefix + label);
        if (node == null) node = UiNodes.find(root, prefix + label + ", выбрано");
        assertNotNull("Expected option is present: " + prefix + label, node);
        assertTrue("Its click handler ran", node.click());
    }

    /** Whether option [label] of the row announced with [prefix] is the chosen one. */
    boolean isChosen(String prefix, String label) {
        UiNodes.Node node = UiNodes.find(activity.getWindow().getDecorView(), prefix + label + ", выбрано");
        return node != null && node.getSelected();
    }

    /** Where the first artwork under [root] (LivingArtPicture, in a View or in Compose alike) is on screen; or null. */
    static android.graphics.Rect artwork(View root) {
        List<android.graphics.Rect> drawn = UiNodes.tagged(root, LivingArt.TAG);
        return drawn.isEmpty() ? null : drawn.get(0);
    }

    /** The control under [root] whose description ends with [end], a View or a Compose node alike; or null. */
    static UiNodes.Node ending(View root, String end) {
        for (UiNodes.Node node : UiNodes.all(root)) if (node.getDescription().endsWith(end)) return node;
        return null;
    }

    /** The first control under [root] whose description begins with [start], a View or a Compose node alike. */
    static UiNodes.Node starting(View root, String start) {
        for (UiNodes.Node node : UiNodes.all(root)) if (node.getDescription().startsWith(start)) return node;
        throw new AssertionError("Expected control is present: " + start + "…");
    }

    /** Taps the control whose description ends with [end], a View or a Compose node alike. */
    void tapEnding(String end) {
        UiNodes.Node node = ending(activity.getWindow().getDecorView(), end);
        assertNotNull("Expected control is present: …" + end, node);
        assertTrue("The production navigation listener handled the click", node.click());
    }

    void click(Predicate<View> selector) {
        View target = requireView(activity.getWindow().getDecorView(),
                v -> v.isClickable() && selector.test(v));
        assertTrue("The production navigation listener handled the click", target.performClick());
    }

    static String description(View view) {
        return view.getContentDescription() == null ? "" : view.getContentDescription().toString();
    }

    /** True when [text] is shown under [root], by a TextView or by Compose. */
    static boolean shows(View root, String text) {
        for (UiNodes.Text shown : UiNodes.texts(root)) if (text.equals(shown.getValue())) return true;
        return false;
    }

    private static boolean hasText(View view, String expected) {
        return view instanceof TextView && expected.contentEquals(((TextView) view).getText());
    }

    private static View requireView(View root, Predicate<View> selector) {
        View match = findView(root, selector);
        assertNotNull("Expected control is present in the production view hierarchy", match);
        return match;
    }

    /** The chart's block in the history panel under [root], once it is laid out there; null before. */
    static ChartBlock chartBlock(View root) {
        HistoryPanel panel = historyPanel(root);
        ChartBlock block = panel == null ? null : panel.getBlock();
        return block != null && block.getPlace() != null ? block : null;
    }

    /**
     * The history panel under [root]: a part of a page drawn as one Compose view (a coin's page, the «История» pages,
     * «Аналитика»); null without one.
     */
    static HistoryPanel historyPanel(View root) {
        View page = findView(root, v -> v instanceof PageView);
        if (page == null || !(((PageView) page).getContent() instanceof PageColumn)) return null;
        for (PagePart part : ((PageColumn) ((PageView) page).getContent()).getParts()) {
            if (part instanceof HistoryPanel) return (HistoryPanel) part;
        }
        return null;
    }

    /**
     * Shows [place] (where the chart's block is in [page], the page's Compose view that draws it) on screen. The page,
     * opened at its top, scrolls the block's top to its own top, unless all of the block is already in sight (a place
     * cut off by the page's end reaches it).
     */
    private void showBlock(View page, android.graphics.Rect place) throws Exception {
        if (place.bottom >= pageHeight(page)) {
            ((ScrollState) get("columnScroll")).dispatchRawDelta(place.top);
        }
    }

    /** How high the page is in [view], the page's Compose view: all of it but the tabs under the page. */
    static int pageHeight(View view) {
        java.util.List<android.graphics.Rect> places =
                UiNodes.tagged(view, com.coinfolio.portfolio.ui.kit.KitPageViewKt.PAGE_TAG);
        return places.isEmpty() ? view.getHeight() : places.get(0).height();
    }

    static View findView(View root, Predicate<View> selector) {
        if (root.getVisibility() != View.VISIBLE) return null;
        if (selector.test(root)) return root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View match = findView(group.getChildAt(i), selector);
                if (match != null) return match;
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked") void seedInMemoryFixture() throws Exception {
        FirebaseAuth realAuth = (FirebaseAuth) get("auth");
        assertNull("Use only a fresh emulator with no signed-in Firebase user", realAuth.getCurrentUser());
        FirebaseAuth.AuthStateListener listener = (FirebaseAuth.AuthStateListener) get("authListener");
        if (listener != null) realAuth.removeAuthStateListener(listener);
        set("authListener", null);
        ((MainTimers) get("timers")).cancelAll();
        ((CoinLogoLoader) get("logos")).close();

        FirebaseUser user = mock(FirebaseUser.class);
        when(user.getUid()).thenReturn(FIXTURE_UID);
        when(user.getEmail()).thenReturn("visual-fixture@example.invalid");
        FirebaseAuth auth = mock(FirebaseAuth.class);
        when(auth.getCurrentUser()).thenReturn(user);
        set("auth", auth);
        set("activeUid", FIXTURE_UID);
        // Constructor only: do not start listeners. Real auth stays signed out, so writes
        // would also fail the repository's own account guard if accidentally attempted.
        set("repository", new CloudRepository(FIXTURE_UID));
        set("accountGeneration", 100L);
        set("purchasesLoaded", true); set("assetsLoaded", true); set("operationsLoaded", true);
        set("fromCache", false); set("assetsFromCache", false); set("operationsFromCache", false);
        set("pendingWrites", false); set("assetsPendingWrites", false); set("operationsPendingWrites", false);
        set("outstanding", 0); quotesModel().markIdle(); set("balancesHidden", false);
        quotesModel().setError(null); set("cloudError", null); set("purchasesError", null);
        set("assetsError", null); set("balanceError", null);
        List<Portfolio.Purchase> buys = (List<Portfolio.Purchase>) get("purchases");
        buys.clear();
        buys.add(new Portfolio.Purchase("visual-btc-1", "bitcoin", .42, 58000, "2026-10-01", 24400));
        buys.add(new Portfolio.Purchase("visual-btc-2", "bitcoin", .08, 62500, "2026-11-01", 5020));
        buys.add(new Portfolio.Purchase("visual-eth", "ethereum", 4.5, 2800, "2026-10-07", 12620));
        buys.add(new Portfolio.Purchase("visual-sol", "solana", 45, 130, "2026-10-11", 5880));
        buys.add(new Portfolio.Purchase("visual-ton", "the-open-network", 540, 5.4, "2026-10-15", 2930));
        buys.add(new Portfolio.Purchase("visual-link", "chainlink", 150, 17, "2026-10-18", 2560));
        ((Collection<Portfolio.BalanceOperation>) get("balanceOperations")).clear();
        Map<String, Double> quotes = new java.util.LinkedHashMap<>();
        quotes.put("bitcoin", 68400.0); quotes.put("ethereum", 3140.0);
        quotes.put("solana", 152.0); quotes.put("the-open-network", 4.85); quotes.put("chainlink", 18.7);
        Map<String, Integer> ranks = new java.util.LinkedHashMap<>();
        ranks.put("bitcoin", 1); ranks.put("ethereum", 2); ranks.put("solana", 5);
        ranks.put("the-open-network", 17); ranks.put("chainlink", 14);
        quotesModel().replace(quotes, ranks, 1795006800000L);
        List<BalanceHistory.Record> records = new ArrayList<>();
        for (int day = 0; day < 12; day++) records.add(new BalanceHistory.Record(
                1794000000000L + day * 86400000L, 54000 + day * 700 + (day % 3) * 600, 53410));
        set("historyRecords", records);
        Object ethHistory = activity.services.recorder().forAsset("ethereum");
        List<BalanceHistory.Record> assetRecords = new ArrayList<>();
        for (int day = 0; day < 12; day++) assetRecords.add(new BalanceHistory.Record(
                1794000000000L + day * 86400000L, 12400 + day * 130 + (day % 3) * 160, 12620));
        Field assetRecordsField = ethHistory.getClass().getDeclaredField("records");
        assetRecordsField.setAccessible(true); assetRecordsField.set(ethHistory, assetRecords);
        set("selectedSection", "portfolio"); set("selectedCoinId", null); set("assetHistoryCoin", null);
        // «Аналитика» opens on the tab with the portfolio's history («Динамика»): these tests look at its chart.
        new androidx.lifecycle.ViewModelProvider(activity)
                .get(com.coinfolio.portfolio.ui.analytics.AnalyticsViewModel.class)
                .setTab(com.coinfolio.portfolio.ui.analytics.AnalyticsTabs.DYNAMICS);
        {
            java.time.LocalDate first=java.time.LocalDate.of(2026,10,1);
            java.util.Map<String,Map<String,Double>> diary=new java.util.LinkedHashMap<>();
            quotes.forEach((id,usd)->{
                Map<String,Double> series=new java.util.LinkedHashMap<>();
                for(int day=0;day<60;day++)if(day!=30)
                    series.put(first.plusDays(day).toString(),usd*(.78+day*.004+Math.sin(day/4.0)*.08));
                diary.put(id,series);
            });
            set("dailyHistory",diary);
        }
        invoke("render", new Class<?>[0]);
        assertNotNull(get("pageView"));
        assertEquals(5, Portfolio.holdings(buys, new ArrayList<>()).size());
    }

    void awaitCoinfolioWindow() throws Exception {
        long deadline = SystemClock.elapsedRealtime() + 12_000;
        var automation = instrumentation.getUiAutomation();
        AtomicReference<Boolean> focused = new AtomicReference<>(false);
        CharSequence activePackage = null;
        while (SystemClock.elapsedRealtime() < deadline) {
            var active = automation.getRootInActiveWindow();
            activePackage = active == null ? null : active.getPackageName();
            onMain(() -> focused.set(activity.hasWindowFocus()));
            if (focused.get() && (activePackage == null || activity.getPackageName().contentEquals(activePackage))) return;
            SystemClock.sleep(150);
        }
        fail("Coinfolio must own the focused window. Last accessibility package: " + activePackage);
    }

    void capture(String name) throws Exception {
        instrumentation.waitForIdleSync();
        onMain(() -> {
            List<Dialog> showing = dialogs();
            View root = showing.isEmpty() ? activity.getWindow().getDecorView()
                    : showing.get(showing.size() - 1).getWindow().getDecorView();
            InputMethodManager keyboard = (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (keyboard != null) keyboard.hideSoftInputFromWindow(root.getWindowToken(), 0);
        });
        SystemClock.sleep(350);
        instrumentation.waitForIdleSync();
        Bitmap screenshot = instrumentation.getUiAutomation().takeScreenshot();
        assertNotNull("UiAutomation must return a real device image", screenshot);
        File image = new File(directory, name + ".png");
        try (FileOutputStream out = new FileOutputStream(image)) {
            assertTrue(screenshot.compress(Bitmap.CompressFormat.PNG, 100, out));
        } finally { screenshot.recycle(); }
        assertTrue("Native screenshot must contain more than an empty frame", image.length() > 10000);
        AtomicReference<String> tree = new AtomicReference<>();
        onMain(() -> {
            List<Dialog> dialogs = dialogs();
            View root = dialogs.isEmpty() ? activity.getWindow().getDecorView()
                    : dialogs.get(dialogs.size() - 1).getWindow().getDecorView();
            assertTrue("The real native screen is measured", root.getWidth() > 0 && root.getHeight() > 0);
            StringBuilder text = new StringBuilder(); dump(root, text, ""); tree.set(text.toString());
        });
        write(new File(directory, name + ".txt"), tree.get());
    }

    /** Prices, ranks and the refresh state live in the activity's QuotesViewModel. */
    QuotesViewModel quotesModel() throws Exception { return (QuotesViewModel) invoke("quotesModel", new Class<?>[0]); }
    void setQuoteTime(long time) throws Exception {
        QuotesViewModel quotes = quotesModel();
        quotes.replace(quotes.getPrices(), quotes.getRanks(), time);
    }
    /** Adds or changes prices; the other prices, the ranks and the time stay. */
    void putQuotes(Map<String, Double> changed) throws Exception {
        QuotesViewModel quotes = quotesModel();
        Map<String, Double> prices = new java.util.HashMap<>(quotes.getPrices());
        prices.putAll(changed);
        quotes.replace(prices, quotes.getRanks(), quotes.getTime());
    }
    /** What moves when the page changes: the page's Compose view. */
    PageView movingPage() throws Exception {
        return (PageView) get("pageView");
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
        if (f.getDeclaringClass() == Navigator.class) return invoke("nav", new Class<?>[0]);
        if (f.getDeclaringClass() == ScreenFrame.class) return invoke("frame", new Class<?>[0]);
        if (f.getDeclaringClass() == AccountDialogs.class) return invoke("dialogs", new Class<?>[0]);
        if (f.getDeclaringClass() == CoinPage.class) return invoke("coinPage", new Class<?>[0]);
        if (f.getDeclaringClass() == AnalyticsPage.class) return invoke("analyticsPage", new Class<?>[0]);
        if (f.getDeclaringClass() == SettingsPage.class) return invoke("settingsPage", new Class<?>[0]);
        if (f.getDeclaringClass() == AccountSession.class) return invoke("account", new Class<?>[0]);
        if (f.getDeclaringClass() == BalanceRecorder.class) return invoke("recorder", new Class<?>[0]);
        if (f.getDeclaringClass() == LedgerSync.class) return invoke("sync", new Class<?>[0]);
        HistoryCharts history = (HistoryCharts) invoke("history", new Class<?>[0]);
        return f.getDeclaringClass() == HistoryCharts.class ? history : history.downloads();
    }
    Object invoke(String name, Class<?>[] types, Object... arguments) throws Exception {
        Object target = activity;
        Method method;
        try {
            method = MainActivity.class.getDeclaredMethod(name, types);
        } catch (NoSuchMethodException moved) {
            // Pages are built in PageGraph, the parts behind them in ServiceGraph, and the open
            // portfolio's figures live in OpenLedger, the drawing in ScreenRenderer; the tests still reach them
            // by their old names.
            method = null;
            for (String holder : new String[]{"pages", "services", "records", "screen", "switcher", "amounts",
                    "models", "events", "go"}) {
                Field graph = MainActivity.class.getDeclaredField(holder);
                try {
                    method = graph.getType().getDeclaredMethod(name, types);
                } catch (NoSuchMethodException elsewhere) {
                    continue;
                }
                graph.setAccessible(true);
                target = graph.get(activity);
                break;
            }
            if (method == null) throw moved;
        }
        method.setAccessible(true);
        return method.invoke(target, arguments);
    }
    @SuppressWarnings("unchecked") private List<Dialog> dialogs() throws Exception {
        List<Dialog> showing = new ArrayList<>();
        for (Dialog dialog : (List<Dialog>) get("accountDialogs")) if (dialog.isShowing()) showing.add(dialog);
        return showing;
    }
    private Dialog latestDialog() throws Exception { List<Dialog> showing = dialogs(); assertFalse("A real native dialog is showing", showing.isEmpty()); return showing.get(showing.size() - 1); }
    private void dismissDialogs() throws Exception { for (Dialog dialog : dialogs()) dialog.dismiss(); }
    private static void dump(View view, StringBuilder out, String indent) {
        if (view.getVisibility() != View.VISIBLE) return;
        out.append(indent).append(view.getClass().getSimpleName()).append(' ')
                .append(view.getWidth()).append('x').append(view.getHeight());
        if (view instanceof TextView) out.append(" text=").append(((TextView) view).getText());
        if (view.getContentDescription() != null) out.append(" description=").append(view.getContentDescription());
        out.append('\n');
        if (view instanceof ViewGroup) { ViewGroup group = (ViewGroup) view; for (int i = 0; i < group.getChildCount(); i++) dump(group.getChildAt(i), out, indent + "  "); }
    }
    private static void write(File file, String content) throws Exception {
        try (FileOutputStream out = new FileOutputStream(file)) { out.write(content.getBytes(StandardCharsets.UTF_8)); }
    }
    /** Waits up to five seconds for [text] (in any case) on screen, from a TextView or a Compose text alike. */
    private void awaitText(String text) throws Exception {
        long deadline = SystemClock.uptimeMillis() + 5_000;
        java.util.concurrent.atomic.AtomicBoolean found = new java.util.concurrent.atomic.AtomicBoolean();
        while (true) {
            onMain(() -> found.set(UiNodes.texts(activity.getWindow().getDecorView()).stream()
                    .anyMatch(shown -> text.equalsIgnoreCase(shown.getValue()))));
            if (found.get()) return;
            if (SystemClock.uptimeMillis() > deadline) throw new AssertionError("«" + text + "» is not on screen");
            SystemClock.sleep(50);
        }
    }

    /** Waits up to five seconds for the dialog on top to show a text holding [part], a TextView or Compose alike. */
    private void awaitDialogText(String part) throws Exception {
        long deadline = SystemClock.uptimeMillis() + 5_000;
        java.util.concurrent.atomic.AtomicBoolean found = new java.util.concurrent.atomic.AtomicBoolean();
        while (true) {
            onMain(() -> found.set(UiNodes.texts(latestDialog().getWindow().getDecorView()).stream()
                    .anyMatch(shown -> shown.getValue().contains(part))));
            if (found.get()) return;
            if (SystemClock.uptimeMillis() > deadline) throw new AssertionError("«" + part + "» is not in the dialog");
            SystemClock.sleep(50);
        }
    }

    /**
     * Waits until the dialog on top shows [count] text fields, EditTexts or fields drawn by Compose alike (UiFields):
     * Compose shows a new window's fields in its next frame.
     */
    private void awaitDialogFields(int count, String what) throws Exception {
        long deadline = SystemClock.uptimeMillis() + 5_000;
        AtomicReference<Integer> shown = new AtomicReference<>(0);
        while (true) {
            onMain(() -> shown.set(UiDates.fields(latestDialog().getWindow().getDecorView()).size()));
            if (shown.get() == count) return;
            if (SystemClock.uptimeMillis() > deadline) assertEquals(what, count, (int) shown.get());
            SystemClock.sleep(50);
        }
    }

    interface Checked { void run() throws Exception; }

    /**
     * Runs [action] on the main thread once the window has drawn two more frames: Compose shows what a step changed in
     * a frame to come, as a person's next touch comes after it, so each step finds the screen the last one left.
     */
    void onMain(Checked action) throws Exception {
        awaitFrames(2);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> { try { action.run(); } catch (Throwable error) { failure.set(error); } });
        Throwable error = failure.get();
        if (error instanceof Exception) throw (Exception) error;
        if (error != null) throw new AssertionError("Native screenshot setup failed", error);
    }

    /** Waits until the main thread has run [count] frames from now, five seconds at most. */
    private void awaitFrames(int count) throws InterruptedException {
        java.util.concurrent.CountDownLatch frames = new java.util.concurrent.CountDownLatch(count);
        instrumentation.runOnMainSync(() -> nextFrame(frames));
        frames.await(5, java.util.concurrent.TimeUnit.SECONDS);
    }

    /** Counts down [frames] in the next frame, and in each after it until it is at zero. */
    private static void nextFrame(java.util.concurrent.CountDownLatch frames) {
        android.view.Choreographer.getInstance().postFrameCallback(time -> {
            frames.countDown();
            if (frames.getCount() > 0) nextFrame(frames);
        });
    }
}
