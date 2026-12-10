package com.coinfolio.portfolio;

import com.coinfolio.portfolio.ui.portfolio.CoinRowKt;
import com.coinfolio.portfolio.ui.quotes.QuotesViewModel;
import com.coinfolio.portfolio.domain.*;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.view.View;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public final class AuroraPolishTest extends AuroraScreenshotTest {
    @Test public void compactPortfolioAndPriceMetricsInBothThemes() throws Exception {
        Context context = instrumentation.getTargetContext();
        directory = new File(context.getFilesDir(), "aurora-polish");
        assertTrue(directory.isDirectory() || directory.mkdirs());
        AuroraTheme.setMode(context, "light");
        for (String theme : new String[]{"light", "dark"}) {
            activity = (MainActivity) instrumentation.startActivitySync(new Intent(context, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            awaitNextLayout();
            try {
                if ("dark".equals(theme)) {
                    assertEquals("light", AuroraTheme.getMode(context));
                }
                onMain(() -> {
                    seedInMemoryFixture();
                    quotesModel().setAuto(false);
                    portfolioModel().setSort(PortfolioAnalytics.SORT_SHARE);
                    populateLargeLedger();
                });
                awaitNextLayout();
                if ("dark".equals(theme)) {
                    onMain(() -> tap("Включить тёмную тему"));
                    awaitNextLayout();
                }
                assertEquals(theme, AuroraTheme.getMode(context));
                revealRows();
                onMain(this::verifyPortfolio);
                capturePolishedScreen(theme + "-portfolio");
                android.util.Log.i("AuroraPolish", theme + " search and sort");
                checkSearchAndSort();
                android.util.Log.i("AuroraPolish", theme + " scroll");
                checkEndOfList();
                android.util.Log.i("AuroraPolish", theme + " price metrics");
                checkAssetMetrics(theme);
            } finally {
                onMain(() -> activity.finish());
                awaitNextLayout();
            }
        }
    }

    private void capturePolishedScreen(String name) throws Exception {
        awaitCoinfolioWindow();
        capture(name);
    }

    private void awaitNextLayout() throws Exception {
        android.os.SystemClock.sleep(180);
        onMain(() -> {});
    }

    private View root() { return activity.getWindow().getDecorView(); }

    /** The sort's dialog once it shows its choices, five seconds at most. */
    private Dialog awaitSortDialog() throws Exception {
        long deadline = android.os.SystemClock.uptimeMillis() + 5_000;
        java.util.concurrent.atomic.AtomicReference<Dialog> shown = new java.util.concurrent.atomic.AtomicReference<>();
        while (true) {
            onMain(() -> {
                for (Object candidate : (List<?>) get("accountDialogs"))
                    if (candidate instanceof Dialog && ((Dialog) candidate).isShowing()
                            && !UiDialogs.items((Dialog) candidate).isEmpty()) shown.set((Dialog) candidate);
            });
            if (shown.get() != null) return shown.get();
            if (android.os.SystemClock.uptimeMillis() > deadline) fail("Missing sort dialog");
            android.os.SystemClock.sleep(50);
        }
    }

    private RowsList list() throws Exception { return (RowsList) get("rowsList"); }

    /**
     * The coin's row as a screen reader finds it: «Позиция N. <coin>. … Открыть актив», a View or Compose alike; null
     * when it is not on the page.
     */
    private UiNodes.Node row(String coin) {
        for (UiNodes.Node node : UiNodes.all(root()))
            if (node.getDescription().contains(coin) && node.getDescription().endsWith("Открыть актив")) return node;
        return null;
    }

    private void verifyPortfolio() throws Exception {
        assertAssetHeadingSpacing();
        assertTrue("«Активы» over the coins", shows(root(), "Активы"));
        assertNull(findView(root(), v -> v instanceof TextView && (((TextView)v).getText().toString().startsWith("Цены: ")
                || ((TextView)v).getText().toString().startsWith("Ваши активы"))));
        assertEquals(42, list().count());  // 40 assets, header, footer
        // The row's ripple, held and let go, is checked in AuroraMotionAndroidTest#pressFeedbackTracksOnlyTheTouch.
        UiNodes.Node bitcoinRow = row("Bitcoin, BTC");
        assertNotNull(bitcoinRow);
        // The long portfolio's list draws its rows: the row is a node of the list's Compose view, where its bounds are.
        View bitcoin = bitcoinRow.getHolder();
        Rect row = bitcoinRow.getBounds();
        Rect visible = new Rect();
        assertTrue(bitcoin.getGlobalVisibleRect(visible) && Rect.intersects(visible, row));
        assertTrue(row.height() >= Math.round(48 * activity.getResources().getDisplayMetrics().density) - 1);
        // The divider under the row: the Compose line tagged as it.
        List<Rect> divider = new java.util.ArrayList<>();
        for (Rect line : UiNodes.tagged(bitcoin, CoinRowKt.COIN_DIVIDER_TAG)) if (row.contains(line)) divider.add(line);
        assertEquals(1, divider.size());
        assertEquals(1, divider.get(0).height());
        // Its texts and the price's description, whether Views or Compose show them.
        List<String> texts = new java.util.ArrayList<>();
        for (UiNodes.Text shown : UiNodes.texts(bitcoin)) if (row.contains(shown.getBounds())) texts.add(shown.getValue());
        assertTrue(texts.toString(), texts.contains("Bitcoin"));
        assertTrue(texts.toString(), texts.contains("BTC"));
        assertTrue(UiNodes.descriptions(bitcoin).stream().anyMatch(said -> said.startsWith("Цена одной BTC: $")));
        assertTrue(texts.toString(), texts.stream().noneMatch(text -> text.contains("#")));
    }

    @SuppressWarnings("unchecked")
    private void checkSearchAndSort() throws Exception {
        onMain(() -> {
            QuotesViewModel quotes = quotesModel();
            Map<String,Integer> ranks = new java.util.HashMap<>(quotes.getRanks());
            ranks.put("ethereum", 1);
            ranks.put("bitcoin", 4);
            quotes.replace(quotes.getPrices(), ranks, quotes.getTime());
            set("calculatedAnalytics", null);
            tap("Сортировка активов");
        });
        // The sort's choices are drawn by Compose, which shows them in the dialog window's next frame.
        Dialog sort = awaitSortDialog();
        onMain(() -> assertTrue(UiDialogs.choose(sort, 1))); // «По рейтингу ↑»
        awaitNextLayout();
        revealRows();
        onMain(() -> {
            assertEquals(PortfolioAnalytics.SORT_RANK, portfolioModel().getSort());
            UiNodes.Node ethereum = row("Ethereum, ETH");
            assertNotNull(ethereum);
            assertTrue(ethereum.getDescription().startsWith("Позиция 1."));
            tap("Поиск в портфеле");
        });
        // The search input sits in a fixed header and attaches on the next list layout.
        awaitNextLayout();
        onMain(() -> {
            UiFields.Field field = searchField();
            assertNotNull(field);
            View focused = root().findFocus();
            if (focused != null) focused.clearFocus();
            field.type("sOL");
        });
        awaitNextLayout();
        revealRows();
        onMain(() -> {
            assertEquals(3, list().count());
            assertNotNull(row("Solana, SOL"));
            assertNull(row("Bitcoin, BTC"));
            searchField().type("bitcoin");
        });
        awaitNextLayout();
        revealRows();
        onMain(() -> {
            assertEquals(3, list().count());
            assertNotNull(row("Bitcoin, BTC"));
            tap("Поиск в портфеле");
        });
        awaitNextLayout();
        onMain(() -> assertEquals(42, list().count()));
    }

    /** The home search, an EditText or a field drawn by Compose alike (UiFields); null while it is closed. */
    private UiFields.Field searchField() {
        return UiFields.all(root()).stream()
                .filter(field -> field.getDescription().equals("Поиск по названию или тикеру актива"))
                .findFirst().orElse(null);
    }

    private void checkEndOfList() throws Exception {
        onMain(() -> {
            RowsList rows = list();
            for (int page=0; page<24 && rows.canScroll(1); page++)
                rows.scrollBy(Math.max(1, rows.view().getHeight()*3/4));
            assertFalse(rows.canScroll(1));
            assertEquals(rows.count()-1, rows.lastShown());
            // The last item is the footer; the lowest row that opens an asset is the last row.
            UiNodes.Node row = UiNodes.all(rows.view()).stream()
                    .filter(node -> node.getDescription().endsWith("Открыть актив"))
                    .max(java.util.Comparator.comparingInt(node -> node.getBounds().top)).orElse(null);
            assertNotNull("The last row is found as a screen reader finds it", row);
            assertTrue("Its click handler ran", row.click());
            assertNotNull(get("selectedCoinId"));
            invoke("openAsset", new Class<?>[]{String.class}, "ethereum");
        });
    }

    @SuppressWarnings("unchecked")
    private void checkAssetMetrics(String theme) throws Exception {
        onMain(() -> {
            List<Portfolio.Purchase> buys = (List<Portfolio.Purchase>)get("purchases");
            buys.removeIf(p -> p.coin.equals("ethereum"));
            buys.add(new Portfolio.Purchase("rounded", "ethereum", .25, 2800, "2026-11-01", 700.0008));
            signalLedger();
        });
        awaitNextLayout();
        android.os.SystemClock.sleep(100);
        awaitNextLayout();
        onMain(() -> {
            // Break-even equal to the average buy price is not repeated as a second figure.
            assertEquals("$2\u202F800,00", metricValue("Средняя цена покупки"));
            assertNull(metricValue("Безубыточность"));
            assertNotNull(metricValue("Прибыль / убыток"));  // no sales yet: the cell shows profit / loss
        });
        capturePolishedScreen(theme + "-asset-equal");
        setAdjustment(-.025);
        onMain(() -> {
            assertEquals("$2\u202F800,00", metricValue("Средняя цена покупки"));
            assertEquals("$3\u202F111,11", metricValue("Безубыточность"));
        });
        capturePolishedScreen(theme + "-asset-different");
        setAdjustment(-.25);
        onMain(() -> {
            assertEquals("$2\u202F800,00", metricValue("Средняя цена покупки"));
            assertNull(metricValue("Безубыточность"));  // nothing left to break even on
        });
    }

    @SuppressWarnings("unchecked")
    private void setAdjustment(double change) throws Exception {
        onMain(() -> {
            List<Portfolio.BalanceOperation> adjustments = (List<Portfolio.BalanceOperation>)get("balanceOperations");
            adjustments.clear();
            adjustments.add(new Portfolio.BalanceOperation("adjust", "ethereum", "adjustment", change, "2026-11-01", ""));
            signalLedger();
        });
        android.os.SystemClock.sleep(100);
        awaitNextLayout();
    }

    private void signalLedger() throws Exception {
        invoke("onLedgerSnapshot", new Class<?>[]{boolean.class,boolean.class}, true, true);
    }

    /** Sort and search of the home list live in the portfolio view model. */
    private com.coinfolio.portfolio.ui.portfolio.PortfolioViewModel portfolioModel() {
        return activity.models.portfolioModel();
    }

    /** The figures under the hero are Compose: read the value the page shows from its view model. */
    private String metricValue(String label) {
        return AssetFigures.value(activity, label);
    }
}
