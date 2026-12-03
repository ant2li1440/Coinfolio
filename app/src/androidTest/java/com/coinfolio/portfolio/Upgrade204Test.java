package com.coinfolio.portfolio;

import com.coinfolio.portfolio.data.*;

import com.coinfolio.portfolio.domain.*;

import static org.junit.Assert.*;
import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import org.junit.Test;

/** Two halves run on the same emulator before and after adb install -r. */
public final class Upgrade204Test {
    private final Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
    private final String uid="ci-aurora-upgrade-203-204";

    @Test public void writeOnBaseline() throws Exception {
        assertEquals("2.0.3", context.getPackageManager().getPackageInfo(context.getPackageName(),0).versionName);
        LocalBackups backups=new LocalBackups(context,uid);
        Portfolio.Purchase p=new Portfolio.Purchase("upgrade-purchase","bitcoin",.25,40000,"2026-01-10",10100);
        backups.stageIfChanged(new BackupJson(Collections.singletonList(p),Collections.emptyList(),Collections.emptyList()));
        backups.archive();
        new HistoricalQuoteCache(context.getCacheDir(),backups.account,"coinbase").write(
                Collections.singletonMap("bitcoin",Collections.singletonMap("2021-10-30",62470.5)),1791000000000L);
        assertTrue(new BalanceHistoryStore(context,uid).append(new BalanceHistory.Record(1770000000000L,10400,10100)).success);
    }

    @Test public void readAfterUpdate() throws Exception {
        assertEquals("2.0.4", context.getPackageManager().getPackageInfo(context.getPackageName(),0).versionName);
        LocalBackups backups=new LocalBackups(context,uid);
        assertEquals(1,backups.versions().length);
        backups.verify(backups.versions()[0]);
        BackupJson saved=BackupJson.decode(new String(Files.readAllBytes(backups.versions()[0].toPath()),StandardCharsets.UTF_8));
        assertEquals("upgrade-purchase",saved.purchases.get(0).id);
        assertEquals(10100,saved.purchases.get(0).invested,0);
        BalanceHistory.Record record=new BalanceHistoryStore(context,uid).load().records.get(0);
        assertEquals(10400,record.totalValue,0);
        try(HistoryQuoteStore cache=new HistoryQuoteStore(context,backups.account)){
            cache.importPrevious(context);
            long at=java.time.LocalDate.of(2021,10,30).toEpochDay()*86400;
            assertEquals(62470.5,cache.quotes("bitcoin",false,at,at).get(at),0);
        }
    }

    @Test public void reloadDailyQuotes() throws Exception {
        String account=new LocalBackups(context,uid).account;
        HistoricalQuoteCache cache=new HistoricalQuoteCache(context.getCacheDir(),account,"coinbase");
        cache.write(Collections.singletonMap("bitcoin",Collections.singletonMap("2026-09-30",62470.5)),1791000000000L);
        HistoricalPriceClient.Result saved=new HistoricalQuoteCache(context.getCacheDir(),account,"coinbase").read();
        assertEquals(62470.5,saved.prices.get("bitcoin").get("2026-09-30"),0);
        assertEquals(1791000000000L,saved.fetchedAt);
    }
}
