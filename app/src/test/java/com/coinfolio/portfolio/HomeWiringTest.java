package com.coinfolio.portfolio;

import com.coinfolio.portfolio.data.CloudRepository;
import com.coinfolio.portfolio.data.wallets.Wallet;
import com.coinfolio.portfolio.data.wallets.WalletChoice;
import com.coinfolio.portfolio.data.wallets.WalletPlace;
import com.coinfolio.portfolio.data.wallets.WalletPlaces;
import com.coinfolio.portfolio.data.wallets.WalletRepository;
import com.coinfolio.portfolio.domain.*;
import com.coinfolio.portfolio.ui.asset.AssetTab;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.robolectric.Shadows.shadowOf;

import android.app.Dialog;
import android.os.Looper;

import androidx.compose.ui.test.junit4.AndroidComposeTestRule_androidKt;
import androidx.compose.ui.test.junit4.ComposeTestRule;

import com.google.firebase.FirebaseApp;

import java.lang.reflect.Field;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

/**
 * How the home page and the parts reached from it are wired to the activity: the page, its top, the coin
 * rows, «Другие активы», «Сегодня» and «Анализ портфеля», «Биржи». Each part's Host is taken from the real
 * MainActivity (seeded as in ScreensVisualTest) and must answer from the activity's state and act on it.
 * ScreensTest taps through the main paths; this covers every answer and action the screens rely on.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, qualifiers = "w393dp-h852dp-xxhdpi")
public class HomeWiringTest {
    @Rule public final ComposeTestRule compose = AndroidComposeTestRule_androidKt.createEmptyComposeRule();

    private ActivityController<MainActivity> controller;
    private final ScreensVisualTest fixture = new ScreensVisualTest();
    private MainActivity a;
    private String currencyBefore;
    private Map<String, Double> ratesBefore;

    @Before public void start() throws Exception {
        currencyBefore = Formats.getCurrency();
        ratesBefore = Formats.getRates();
        if (FirebaseApp.getApps(RuntimeEnvironment.getApplication()).isEmpty())
            FirebaseApp.initializeApp(RuntimeEnvironment.getApplication());
        AppLanguage.use(false);
        AuroraTheme.setMode(RuntimeEnvironment.getApplication(), "light");
        OfflineQuotes.install(RuntimeEnvironment.getApplication());
        controller = Robolectric.buildActivity(MainActivity.class).setup();
        fixture.activity = controller.get();
        a = fixture.activity;
        fixture.seed();
        show("portfolio");
    }

    @After public void stop() {
        controller.pause().stop().destroy();
        Formats.setCurrency(currencyBefore);
        Formats.setRates(ratesBefore);
    }

    /**
     * Runs what is queued on the main thread and Compose's frames. A Compose view (the long list) is laid out as it
     * is drawn, and Robolectric draws nothing: the test rule lays it out as each frame would.
     */
    private void idle() {
        shadowOf(Looper.getMainLooper()).idle();
        ComposeWindowsKt.waitForIdleIfShown(compose);
        shadowOf(Looper.getMainLooper()).idle();
    }

    /** Two rows 40dp tall. */
    private void twoRows(PortfolioRows.Host rows) {
        rows.showRows(2, BlankRows.of(40));
    }

    /** The space between the first two rows of [list], shown from the first. */
    private int gap(RowsList list) {
        list.showAt(1, 0);
        idle();
        Map<Object, Integer> tops = list.rowsOnScreen();
        return tops.get(1) - tops.get(0) - a.kit.dp(40);
    }

    private void show(String section) {
        a.nav.selectedSection = section;
        a.nav.selectedCoinId = null;
        a.render();
        idle();
    }

    /** The Host a part was built with. */
    @SuppressWarnings("unchecked")
    private static <T> T host(Object part) throws Exception {
        Field field = part.getClass().getDeclaredField("host");
        field.setAccessible(true);
        return (T) field.get(part);
    }

    @Test public void theHomePageGetsItsPartsAndTheActivitysState() throws Exception {
        HomePage.Host home = host(a.pages.homePage());
        assertSame(a.pages.homeSummary(), home.summary());
        assertSame(a.pages.others(), home.others());
        assertSame(a.pages.portfolioRows(), home.rows());
        assertSame(a.models.portfolioModel(), home.model());
        // A short portfolio keeps its rows in the page's column; a long one moves them into a list.
        PortfolioRows.Host rows = host(a.pages.portfolioRows());
        rows.showRows(1, BlankRows.of(40));
        assertNotNull("the rows are now in a list", a.services.frame().rowsList);
        assertSame(a.services.frame().rowsList, home.list());
        assertTrue(home.ledgerReady());
        assertFalse(home.amountsHidden());
        a.amounts.balancesHidden = true;
        assertTrue(home.amountsHidden());
    }

    @Test public void theHomePageKnowsWhetherThePortfolioHasRecords() throws Exception {
        HomePage.Host home = host(a.pages.homePage());
        assertTrue(home.hasRecords());
        a.records.purchases.clear();
        assertTrue("sales and fees are records too", home.hasRecords());
        a.records.balanceOperations.clear();
        assertFalse(home.hasRecords());
        a.records.purchases.add(new Portfolio.Purchase("p1", "bitcoin", 1, 10, "2025-01-01", 10));
        assertTrue(home.hasRecords());
    }

    @Test public void theHomePageOpensTheExchangesAndWarmsUpAnalytics() throws Exception {
        assertFalse("not before the home page has stood still", a.pages.analyticsPage().warmed());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(AnalyticsPage.WARM_DELAY + 100));
        assertTrue("prepared ahead once the home page was drawn", a.pages.analyticsPage().warmed());
        HomePage.Host home = host(a.pages.homePage());
        home.openExchange("okx");
        idle();
        assertEquals("exchange/okx", a.nav.selectedSection);
        home.openExchangeSettings();
        idle();
        assertEquals("where exchanges are connected", "exchanges", a.nav.selectedSection);
    }

    @Test public void theHomeTopAnswersFromTheActivity() throws Exception {
        HomeSummary.Host top = host(a.pages.homeSummary());
        assertFalse(top.amountsHidden());
        assertTrue(top.ledgerReady());
        assertSame(a.records.shownSnapshot(), top.snapshot());
        assertEquals(a.models.quotes(), top.quotes());
        assertEquals(a.models.quotesModel().getTime(), top.quoteTime());
        assertEquals("BTC", top.asset("bitcoin").symbol);
        assertEquals("visual-fixture", top.uid());
        assertEquals("Основной", top.bookName());
        a.account.books.add(new CloudRepository.Book("b1", "Альфа"));
        a.account.activeBook = "b1";
        assertEquals("Альфа", top.bookName());
    }

    /** The widget is told of the wallets of the open portfolio alone, and by it which portfolio that is. */
    @Test public void theHomeTopKnowsWhetherTheOpenPortfolioHasWallets() throws Exception {
        HomeSummary.Host top = host(a.pages.homeSummary());
        assertNull("No wallet is connected", top.walletsPlace());
        WalletRepository wallets = AppContainer.of(a).getWalletRepository();
        wallets.follow("bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4", "", new WalletChoice.New(Wallet.LEDGER), null);
        String wallet = wallets.getState().getValue().getWallets().get(0).getId();
        assertNull("It is counted in none", top.walletsPlace());
        for (String book : new String[]{null, "b1"}) {
            wallets.change(kept -> WalletPlaces.count(kept, wallet, new WalletPlace(book), List.of()));
            a.account.activeBook = book;
            assertEquals(new WalletPlace(book), top.walletsPlace());
            a.account.activeBook = "b2";
            assertNull("It is counted in another", top.walletsPlace());
        }
    }

    /**
     * «USD ▾» opens the list of the display currencies, the one in use checked: the one tapped is shown, and kept for
     * the next start.
     */
    @Test public void theHomeTopsCurrencySwitchChangesTheDisplayCurrency() throws Exception {
        Map<String, Double> rates = new HashMap<>();
        rates.put("EUR", 0.92);
        Formats.setRates(rates);
        Formats.setCurrency("USD");
        HomeSummary.Host top = host(a.pages.homeSummary());
        top.chooseDisplayCurrency();
        idle();
        Dialog list = ShadowDialog.getLatestDialog();
        assertEquals("Валюта отображения", UiDialogs.title(list));
        List<String> rows = UiDialogs.items(list);
        assertEquals("USD — доллар США", rows.get(UiDialogs.chosen(list)));
        assertTrue(UiDialogs.choose(list, rows.indexOf("EUR — евро")));
        idle();
        assertFalse("The list closes", list.isShowing());
        assertEquals("EUR", Formats.getCurrency());
        Formats.setCurrency("USD");
        AppContainer.of(a).getSettings().applyDisplayFormat();
        assertEquals("Kept for the next start", "EUR", Formats.getCurrency());
    }

    @Test public void theHomeTopOpensTodayAnalysisHistoryAndThePortfolios() throws Exception {
        HomeSummary.Host top = host(a.pages.homeSummary());
        top.openToday();
        idle();
        assertEquals("today", a.nav.selectedSection);
        show("portfolio");
        top.openInsights();
        idle();
        assertEquals("insights", a.nav.selectedSection);
        show("portfolio");
        top.openHistory();
        idle();
        assertEquals("history", a.nav.selectedSection);
        show("portfolio");
        top.showBooks();
        idle();
        Dialog books = ShadowDialog.getLatestDialog();
        assertNotNull("the portfolios list", books);
        assertEquals("Основной", UiDialogs.items(books).get(0));
        books.dismiss();
        boolean dark = AuroraTheme.isDark(a);
        top.toggleTheme();
        idle();
        assertEquals(!dark, AuroraTheme.isDark(a));
    }

    @Test public void coinRowsOpenTheirCoinAndKeepAGapOffTheHomePage() throws Exception {
        PortfolioRows.Host rows = host(a.pages.portfolioRows());
        assertSame(a.models.portfolioModel(), rows.model());
        assertSame(a.services.frame().rowsList, rows.list());
        assertEquals(a.services.frame().screens, rows.screen());
        assertEquals(a.services.frame().listIdle(), rows.scrollIdle());
        assertEquals("Сбой", rows.privateMessage("Сбой"));
        a.amounts.balancesHidden = true;
        assertEquals("Проверьте данные портфеля. Подробности доступны после показа сумм.",
                rows.privateMessage("Сбой"));
        a.amounts.balancesHidden = false;
        // A page drawn anew takes its rows before it is first laid out, as each render does.
        a.render();
        twoRows(rows);
        RowsList list = rows.list();
        assertEquals("no gap under rows on the home page", 0, gap(list));
        a.nav.selectedSection = "other";
        twoRows(rows);
        assertEquals("a small gap elsewhere", a.kit.dp(2), gap(list));
        show("portfolio");
        rows.openAsset("solana");
        idle();
        assertEquals("solana", a.nav.selectedCoinId);
    }

    @Test public void otherAssetsAreSavedAndDeletedThroughTheOpenAccount() throws Exception {
        CloudRepository cloud = mock(CloudRepository.class);
        a.account.repository = cloud;
        OtherAssetsScreen.Host others = host(a.pages.others());
        assertSame(a.records.otherAssets, others.otherAssets());
        assertSame(a.records.shownSnapshot(), others.snapshot());
        assertEquals("Solana", others.asset("solana").name);
        Portfolio.OtherAsset gold = new Portfolio.OtherAsset("o3", "Серебро", 120, "USD");
        others.save(gold);
        verify(cloud).upsertOtherAsset(same(gold), any());
        others.delete("o1");
        verify(cloud).deleteOtherAsset(eq("o1"), any());
    }

    @Test public void otherAssetsAreEditableOnlyWithAmountsShownAnAccountAndALoadedPortfolio() throws Exception {
        OtherAssetsScreen.Host others = host(a.pages.others());
        assertTrue(others.canEdit());
        a.amounts.balancesHidden = true;
        assertFalse("amounts hidden", others.canEdit());
        a.amounts.balancesHidden = false;
        CloudRepository repository = a.account.repository;
        a.account.repository = null;
        assertFalse("no account", others.canEdit());
        a.account.repository = repository;
        fixture.set("purchasesLoaded", false);
        assertFalse("portfolio still loading", others.canEdit());
    }

    @Test public void otherAssetsOpenTheirPageAndASoldCoinsOperations() throws Exception {
        OtherAssetsScreen.Host others = host(a.pages.others());
        others.openOtherAssets();
        idle();
        assertEquals("other", a.nav.selectedSection);
        others.openOperations("dogecoin");
        idle();
        assertEquals("dogecoin", a.nav.selectedCoinId);
        assertEquals(AssetTab.OPERATIONS, a.models.assetModel().getTab());
    }

    @Test public void todayAndTheAnalysisNameCoinsAndOpenThem() throws Exception {
        InsightsScreen.Host insights = host(a.pages.insights());
        assertEquals("Ethereum", insights.assetName("ethereum"));
        assertFalse(insights.amountsHidden());
        insights.openAsset("ethereum");
        idle();
        assertEquals("ethereum", a.nav.selectedCoinId);
    }

    @Test public void theCoinSearchWorksInTheOpenAccountsSession() throws Exception {
        CoinPicker.Host picker = host(a.pages.coinPicker());
        assertSame("The open account's work", a.account.scope(), picker.sessionScope());
    }

    @Test public void exchangesKnowWhatIsRecordedAndWhetherTheyAreShowing() throws Exception {
        ExchangesScreen.Host exchanges = host(a.pages.exchanges());
        Map<String, Double> recorded = new HashMap<>(exchanges.recordedByTicker());
        assertEquals(0.4496, recorded.remove("BTC"), 1e-12);
        assertEquals(4.5, recorded.remove("ETH"), 1e-12);
        assertEquals(45, recorded.remove("SOL"), 1e-12);
        assertEquals(540, recorded.remove("TON"), 1e-12);
        assertEquals(150, recorded.remove("LINK"), 1e-12);
        assertEquals("a sold-out coin is listed with nothing left", 0.0, recorded.remove("DOGE"), 1e-12);
        assertTrue("nothing else: " + recorded, recorded.isEmpty());
        assertSame("The open account's work", a.account.scope(), exchanges.sessionScope());
        assertTrue(exchanges.showingHome());
        assertFalse(exchanges.showingExchanges());
        show("exchanges");
        assertTrue(exchanges.showingExchanges());
        assertFalse(exchanges.showingHome());
        show("exchange/binance");
        assertTrue("The page of one exchange too", exchanges.showingExchanges());
        assertFalse(exchanges.showingHome());
        assertFalse(exchanges.amountsHidden());
    }
}
