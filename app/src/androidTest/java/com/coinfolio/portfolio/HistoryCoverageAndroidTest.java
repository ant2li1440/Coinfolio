package com.coinfolio.portfolio;

import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.view.View;
import android.widget.TextView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public final class HistoryCoverageAndroidTest extends AuroraScreenshotTest {
    private static final long CAPTURE_TIME=Instant.parse("2026-11-25T13:45:00Z").toEpochMilli();

    @Test public void sixPeriodsWithPublicQuotesInBothThemes() throws Exception {
        Context context=instrumentation.getTargetContext();
        directory=new File(context.getFilesDir(),"aurora-history-207");
        assertTrue(directory.isDirectory()||directory.mkdirs());
        for(String theme:List.of("light","dark")){
            AuroraTheme.setMode(context,theme);
            activity=(MainActivity)instrumentation.startActivitySync(new Intent(context,MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
            instrumentation.waitForIdleSync();
            try {
                onMain(this::seedInMemoryFixture);
                seedPublicPricesAndTestLedger();
                awaitHistoricalChart();
                String[] labels={"24ч","7д","1м","3м","1г","Всё"};
                String[] names={"24h","7d","1m","3m","1y","all"};
                int[] expected={24,6,30,91,364,1851};
                for(int i=0;i<labels.length;i++){
                    final int index=i;
                    onMain(()->click(v->textIs(v,labels[index])));
                    awaitHistoricalChart();
                    onMain(()->{
                        View selected=findView(activity.getWindow().getDecorView(),v->textIs(v,labels[index]));
                        assertNotNull(selected);assertTrue(selected.isSelected());
                        Object chart=findView(activity.getWindow().getDecorView(),v->v instanceof AuroraHistoryView);
                        java.lang.reflect.Field frameField=chart.getClass().getDeclaredField("frame");
                        frameField.setAccessible(true);
                        HistorySeries.Frame frame=(HistorySeries.Frame)frameField.get(chart);
                        assertTrue("Period "+names[index]+" should draw real points",frame.known>=expected[index]);
                        if(index==5)assertTrue(frame.known>frame.complete);
                    });
                    awaitCoinfolioWindow();
                    capture(theme+"-"+names[i]);
                }
                onMain(()->invoke("openAssetHistory",new Class<?>[]{String.class},"the-open-network"));
                awaitHistoricalChart();
                onMain(()->assertNotNull(findView(activity.getWindow().getDecorView(),
                        v->v instanceof TextView&&((TextView)v).getText().toString().contains("Средняя цена покупки"))));
            } finally{
                onMain(()->activity.finish());instrumentation.waitForIdleSync();
            }
        }
    }

    private void awaitCoinfolioWindow() throws Exception {
        long deadline=SystemClock.elapsedRealtime()+12_000;
        var automation=instrumentation.getUiAutomation();
        while(SystemClock.elapsedRealtime()<deadline){
            var active=automation.getRootInActiveWindow();
            var focused=new java.util.concurrent.atomic.AtomicBoolean();
            onMain(()->focused.set(activity.hasWindowFocus()));
            if(focused.get()&&(active==null||activity.getPackageName().contentEquals(active.getPackageName())))return;
            SystemClock.sleep(150);
        }
        fail("Coinfolio must own the focused window before taking a chart screenshot");
    }

    @SuppressWarnings("unchecked")
    private void seedPublicPricesAndTestLedger() throws Exception {
        Map<String,Map<String,Double>> days=new HashMap<>();
        Map<String,Map<Long,Double>> hours=new HashMap<>();
        try(BufferedReader input=new BufferedReader(new InputStreamReader(instrumentation.getContext()
                .getAssets().open("history-207-coinbase.tsv"),StandardCharsets.UTF_8))){
            String line;
            while((line=input.readLine())!=null){
                if(line.startsWith("#"))continue;
                String[] fields=line.split("\t");
                double value=Double.parseDouble(fields[3]);
                if("day".equals(fields[1]))days.computeIfAbsent(fields[0],id->new HashMap<>()).put(fields[2],value);
                else hours.computeIfAbsent(fields[0],id->new HashMap<>()).put(Long.valueOf(fields[2]),value);
            }
        }
        onMain(()->{
            set("chartClock",(java.util.function.LongSupplier)()->CAPTURE_TIME);
            set("priceAuto",false);
            set("quoteTime",0L);set("historyMode","reconstructed");
            set("dailyHistory",days);set("hourlyHistory",hours);
            List<Portfolio.Purchase> buys=(List<Portfolio.Purchase>)get("purchases");
            buys.clear();
            buys.add(new Portfolio.Purchase("test-btc","bitcoin",.04,61000,"2021-10-30",2440));
            buys.add(new Portfolio.Purchase("test-ton","the-open-network",100,2.25,"2023-10-31",225));
            invoke("onLedgerSnapshot",new Class<?>[]{boolean.class,boolean.class},true,true);
            invoke("openHistory",new Class<?>[0]);
        });
    }

    @Test public void retainsRealIntradaySnapshotsInStorageAcrossOpen() {
        Context context=instrumentation.getTargetContext();
        String account=new LocalBackups(context,"fixture-intraday-207").account;
        try(HistoryQuoteStore store=new HistoryQuoteStore(context,account)){
            store.saveObservation(null,new BalanceHistory.Record(CAPTURE_TIME-3_600_000,120,100));
            store.saveObservation(null,new BalanceHistory.Record(CAPTURE_TIME-2_000,125,100));
        }
        try(HistoryQuoteStore store=new HistoryQuoteStore(context,account)){
            var points=store.observations(null,CAPTURE_TIME-86_400_000);
            assertEquals(2,points.size());
            assertEquals(125,points.get(1).totalValue,0);
            assertTrue(store.observations("bitcoin",0).isEmpty());
        }
    }

    private static boolean textIs(View v,String label) {
        return v instanceof TextView && label.contentEquals(((TextView)v).getText());
    }
}
