package com.coinfolio.portfolio;

import com.coinfolio.portfolio.data.*;

import com.coinfolio.portfolio.domain.*;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

/** Backup files of every version still import, and an export imports back unchanged. */
public class BackupJsonGoldenTest {
    private static final String V1 = "{\"version\":1,\"purchases\":["
        + "{\"id\":\"a1\",\"coin\":\"bitcoin\",\"quantity\":0.5,\"price\":40000,\"date\":\"2024-01-10\"}]}";

    private static final String V2 = "{\"version\":2,\"purchases\":["
        + "{\"id\":\"a1\",\"coin\":\"bitcoin\",\"quantity\":0.5,\"price\":40000,\"dateISO\":\"2024-01-10\",\"invested\":20100}],"
        + "\"assets\":[{\"id\":\"my-token\",\"symbol\":\"MYT\",\"name\":\"My Token\"}]}";

    private static final String V3 = "{\"version\":3,\"purchases\":["
        + "{\"id\":\"a1\",\"coin\":\"bitcoin\",\"quantity\":0.5,\"price\":40000,\"date\":\"2024-01-10\",\"invested\":20100}],"
        + "\"assets\":[],\"balanceOperations\":["
        + "{\"id\":\"f1\",\"coin\":\"bitcoin\",\"type\":\"fee\",\"quantity\":-0.002,\"date\":\"2024-04-01\",\"note\":\"withdrawal\"},"
        + "{\"id\":\"j1\",\"coin\":\"bitcoin\",\"type\":\"adjustment\",\"quantity\":0.001,\"date\":\"2024-05-01\",\"note\":\"\"}]}";

    @Test public void version1WithoutInvestedUsesPriceTimesQuantity() throws Exception {
        BackupJson b = BackupJson.decode(V1);
        assertEquals(1, b.purchases.size());
        assertEquals(20000.00, b.purchases.get(0).invested, 0.005);
        assertTrue(b.operations.isEmpty());
    }

    @Test public void version2KeepsInvestedAndCustomAssets() throws Exception {
        BackupJson b = BackupJson.decode(V2);
        assertEquals(20100.00, b.purchases.get(0).invested, 0.005);
        assertEquals("2024-01-10", b.purchases.get(0).date);
        assertEquals("MYT", b.assets.get(0).symbol);
    }

    @Test public void version3KeepsFeesAndAdjustments() throws Exception {
        BackupJson b = BackupJson.decode(V3);
        assertEquals(2, b.operations.size());
        Portfolio.Holding h = Portfolio.holdings(b.purchases, b.operations).get(0);
        assertEquals(0.499, h.quantity, 1e-12);
        assertEquals(20100.00, h.cost, 0.005);
    }

    @Test public void oldVersionsRejectNewerContent() {
        String v2WithFees = V3.replace("\"version\":3", "\"version\":2");
        try { BackupJson.decode(v2WithFees); fail("v2 with fees accepted"); } catch (Exception expected) { }
        String v3WithSale = V3.replace("\"type\":\"fee\",\"quantity\":-0.002",
            "\"type\":\"sale\",\"quantity\":-0.1,\"price\":50000,\"proceeds\":5000");
        try { BackupJson.decode(v3WithSale); fail("v3 with a sale accepted"); } catch (Exception expected) { }
    }

    /** The whole golden ledger: export, import, and every figure is the same to the cent. */
    @Test public void exportImportRoundTripKeepsEveryRecordAndTotal() throws Exception {
        List<Portfolio.Purchase> buys = GoldenLedgerTest.purchases();
        List<Portfolio.BalanceOperation> ops = GoldenLedgerTest.operations();
        List<Portfolio.Asset> assets = Collections.singletonList(new Portfolio.Asset("my-token", "MYT", "My Token", "◈"));
        String exported = new BackupJson(buys, assets, ops).encode("2024-08-03T00:00:00Z").toString();
        BackupJson back = BackupJson.decode(exported);
        assertEquals(buys.size(), back.purchases.size());
        for (int i = 0; i < buys.size(); i++) {
            Portfolio.Purchase a = buys.get(i), b = back.purchases.get(i);
            assertEquals(a.id, b.id); assertEquals(a.coin, b.coin); assertEquals(a.date, b.date);
            assertEquals(a.quantity, b.quantity, 0); assertEquals(a.price, b.price, 0); assertEquals(a.invested, b.invested, 0);
        }
        assertEquals(ops.size(), back.operations.size());
        for (int i = 0; i < ops.size(); i++) {
            Portfolio.BalanceOperation a = ops.get(i), b = back.operations.get(i);
            assertEquals(a.id, b.id); assertEquals(a.type, b.type); assertEquals(a.coin, b.coin); assertEquals(a.date, b.date);
            assertEquals(a.quantity, b.quantity, 0); assertEquals(a.note, b.note);
            if (a.isPriced()) { assertEquals(a.price, b.price, 0); assertEquals(a.proceeds, b.proceeds, 0); }
        }
        assertEquals("MYT", back.assets.get(0).symbol);
        PortfolioAnalytics.Snapshot before = PortfolioAnalytics.calculate(Portfolio.holdings(buys, ops), GoldenLedgerTest.prices(), Collections.emptyMap());
        PortfolioAnalytics.Snapshot after = PortfolioAnalytics.calculate(Portfolio.holdings(back.purchases, back.operations), GoldenLedgerTest.prices(), Collections.emptyMap());
        assertEquals(before.totalValue, after.totalValue, 0);
        assertEquals(before.totalProfit, after.totalProfit, 0);
        assertEquals(31050.00, after.totalProfit, 0.005);
        // A second export of the imported data is byte-for-byte the same.
        assertEquals(exported, new BackupJson(back.purchases, back.assets, back.operations).encode("2024-08-03T00:00:00Z").toString());
    }

    /** The reason is the app's text (UserTexts); BackupJsonContractTest checks how it reads in either language. */
    @Test public void unsupportedVersionIsRefused() {
        try { BackupJson.decode(V1.replace("\"version\":1", "\"version\":9")); fail("version 9 accepted"); }
        catch (IOException expected) {
            assertEquals(UserTexts.get(R.string.backup_version_unsupported), expected.getMessage());
        }
        catch (Exception other) { fail(other.toString()); }
    }
}
