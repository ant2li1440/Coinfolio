package com.coinfolio.portfolio;

import com.coinfolio.portfolio.domain.*;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.FrameMetrics;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public final class AuroraMotionAndroidTest extends AuroraScreenshotTest {
    private final Context context=instrumentation.getTargetContext();

    @Test public void visualEffectsUseExactValuesAndStopImmediately() throws Exception {
        directory=new File(context.getFilesDir(),"aurora-motion");
        assertTrue(directory.isDirectory()||directory.mkdirs());
        AuroraTheme.setMode(context,"light");
        launch();
        try {
            onMain(()->{
                assertTrue(motion().preferenceEnabled());
                assertTrue(motion().enabled());
                seedInMemoryFixture();
                quotesModel().setAuto(false);
                buyMoreAssets();
            });
            awaitCoinfolioWindow();
            onMain(()->{
                assertEquals("portfolio",get("selectedSection"));
                tap("Настройки");
                assertEquals("settings",get("selectedSection"));
                assertTrue("The page slides in from below",movingPage().getSlide().getOffsetPx()>0f);
                // The settings list is Compose; its rows call openSettingsItem (tapped in SettingsScreenTest).
                assertNotNull(get("settingsHost"));
                activity.openSettingsItem(com.coinfolio.portfolio.ui.settings.SettingsItem.APPEARANCE);
            });
            // «Внешний вид» is drawn by Compose (KitDialog): its form joins the window after Compose lays it out.
            await(()->UiToggles.all(activeDialog().getWindow().getDecorView()).stream()
                    .anyMatch(toggle->ANIMATION.equals(toggle.getLabel())));
            onMain(()->{
                Dialog dialog=activeDialog();
                assertEquals(R.style.AuroraMotionWindow,dialog.getWindow().getAttributes().windowAnimations);
                UiToggles.Toggle toggle=UiToggles.find(dialog.getWindow().getDecorView(),ANIMATION);
                assertTrue(toggle.getOn());
                assertTrue(toggle.click());
                assertFalse(motion().enabled());
                assertEquals(0,dialog.getWindow().getAttributes().windowAnimations);
                dialog.dismiss();
                activity.onBackPressed();
                assertEquals(0f,movingPage().getSlide().getOffsetPx(),0);
            });
            onMain(()->motion().setEnabled(true));
            verifyExactMoneyWhenUpdated();
            await(()->movingPage().getWidth()>0);
            AtomicInteger previousPalette=new AtomicInteger();
            onMain(()->{
                previousPalette.set((int)get("screens"));
                tap("Включить тёмную тему");
                assertTrue(AuroraTheme.isDark(activity));
                assertNotEquals("The screen is drawn anew in the new theme",previousPalette.get(),get("screens"));
                // The old screen stays visible as a snapshot while the new theme spreads in a circle.
                assertTrue("The old palette is visible during the transition",motion().revealingTheme());
            });
            await(()->!motion().revealingTheme());
            awaitCoinfolioWindow();
            capture("dark-portfolio");
            onMain(()->{
                tapEnding(HISTORY);
            });
            awaitHistoricalChart();
            for(String range:new String[]{"24ч","7д","1г","Всё","1м"}){
                onMain(()->choose("Период: ",range));
                instrumentation.waitForIdleSync();
            }
            onMain(()->{
                assertEquals("1m",get("historicalHorizon"));
                assertTrue(isChosen("Период: ","1м"));
            });
            awaitHistoricalChart();
            capture("dark-history");
            onMain(()->activity.onBackPressed());
            instrumentation.waitForIdleSync();
            revealRows();
            await(()->firstCoin()!=null);
            onMain(()->{
                assertTrue("The row's click handler ran",requiredFirstCoin().click());
                assertNotNull(get("selectedCoinId"));
            });
            // The coin's page is drawn by Compose in a frame to come.
            onMain(()->{
                // «Купить» is found as a screen reader finds it, whether a View or a Compose button.
                UiNodes.Node buy=UiNodes.find(root(),"Купить");
                assertNotNull("«Купить» is on the coin page",buy);
                assertTrue("Its click handler ran",buy.click());
                assertEquals(R.style.AuroraMotionWindow,activeDialog().getWindow().getAttributes().windowAnimations);
            });
            capture("dark-purchase");
            onMain(()->{
                activeDialog().onBackPressed();
                assertFalse(hasDialog());
                motion().setEnabled(false);
            });
        }finally{finish();}
        launch();
        try {
            onMain(()->{
                assertFalse(motion().preferenceEnabled());
                assertFalse(motion().enabled());
                motion().setEnabled(true);
            });
            systemScale("animator_duration_scale",0);
            await(()->!motion().enabled());
            onMain(this::seedInMemoryFixture);
            // The tabs are drawn under the portfolio in a frame to come: they are part of the page's view.
            onMain(()->{
                tap("Настройки");
                assertEquals(0f,movingPage().getSlide().getOffsetPx(),0);
                assertTrue(motion().preferenceEnabled());
            });
            systemScale("animator_duration_scale",1);
            MainActivity portrait=activity;
            onMain(()->{
                motion().setEnabled(false);
                portrait.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
            });
            await(()->{
                for(var resumed:ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)){
                    if(resumed instanceof MainActivity && resumed.getResources().getConfiguration().orientation
                            ==Configuration.ORIENTATION_LANDSCAPE){
                        activity=(MainActivity)resumed;
                        return true;
                    }
                }
                return false;
            });
            onMain(()->{
                assertFalse(motion().preferenceEnabled());
                assertFalse(motion().enabled());
                motion().setEnabled(true);
            });
        }finally{
            systemScale("animator_duration_scale",1);
            finish();
        }
    }

    @Test public void frameMetricsForNavigationAndLongLists() throws Exception {
        launch();
        Window window=activity.getWindow();
        List<Long> frames=Collections.synchronizedList(new ArrayList<>());
        Window.OnFrameMetricsAvailableListener listener=(win,metric,dropped)->{
            long total=metric.getMetric(FrameMetrics.TOTAL_DURATION);
            if(total>0)frames.add(total);
        };
        try {
            onMain(()->{
                seedInMemoryFixture();
                quotesModel().setAuto(false);
                buyMoreAssets();
                window.addOnFrameMetricsAvailableListener(listener,
                        new android.os.Handler(android.os.Looper.getMainLooper()));
            });
            for(boolean enabled:new boolean[]{false,true}){
                onMain(()->motion().setEnabled(enabled));
                frames.clear();
                for(int i=0;i<3;i++){
                    onMain(()->tap("Настройки"));
                    SystemClock.sleep(275);
                    onMain(()->activity.onBackPressed());
                    SystemClock.sleep(275);
                    onMain(()->((RowsList)get("rowsList")).glideTo(36));
                    SystemClock.sleep(550);
                    onMain(()->((RowsList)get("rowsList")).showAt(0,0));
                    SystemClock.sleep(100);
                }
                var measured=new ArrayList<>(frames);
                measured.sort(Long::compare);
                assertTrue("The Android frame listener must produce samples",measured.size()>5);
                long slow=measured.stream().filter(n->n>16_666_667).count();
                android.util.Log.i("AuroraMotionTest",String.format(java.util.Locale.ROOT,
                        "enabled=%s frames=%d p90_ms=%.2f over_16_7ms=%d",enabled,measured.size(),
                        measured.get((int)((measured.size()-1)*.9))/1_000_000d,slow));
            }
        }finally{
            onMain(()->window.removeOnFrameMetricsAvailableListener(listener));
            finish();
        }
    }

    @SuppressWarnings("unchecked")
    private void buyMoreAssets() throws Exception {
        List<Portfolio.Purchase> purchases=(List<Portfolio.Purchase>)get("purchases");
        var quotes=new java.util.HashMap<String,Double>();
        for(int index=0;index<42;index++){
            String id="motion-fixture-"+index;
            purchases.add(new Portfolio.Purchase(id,id,1,1,"2026-11-01",1));
            quotes.put(id,1d);
        }
        putQuotes(quotes);
        set("calculatedHoldings",null);
        set("calculatedAnalytics",null);
        set("historicalInputsDirty",true);
        invoke("render",new Class<?>[0]);
    }

    /**
     * A new price shows the exact new amount, and the same amount drawn again stays. The amount is read as on screen
     * once it has drawn: Compose composes its text on the next frame, not during the render that adds it.
     */
    @SuppressWarnings("unchecked")
    private void verifyExactMoneyWhenUpdated() throws Exception {
        AtomicReference<String> money=new AtomicReference<>();
        onMain(()->{
            putQuotes(java.util.Collections.singletonMap("bitcoin",quotesModel().getPrices().get("bitcoin")+100));
            set("calculatedAnalytics",null);
            Object data=invoke("analyticsSnapshot",new Class<?>[0]);
            double exact=((PortfolioAnalytics.Snapshot)data).totalValue;
            money.set((String)invoke("money",new Class<?>[]{double.class},exact));
            invoke("render",new Class<?>[0]);
        });
        // How a changed amount pulses (and the same one keeps still) is HomeBalanceLookTest's: the value is drawn by
        // Compose, whose motion a View's alpha no longer shows.
        await("The exact new amount is shown",()->shows(root(),money.get()));
        onMain(()->invoke("render",new Class<?>[0]));
        await("The same amount is shown again",()->shows(root(),money.get()));
    }

    @Test public void pressFeedbackTracksOnlyTheTouch() throws Exception {
        launch();
        try{
            onMain(()->{seedInMemoryFixture();quotesModel().setAuto(false);});
            awaitCoinfolioWindow();
            AtomicReference<View> holder=new AtomicReference<>();
            android.graphics.Rect rest=new android.graphics.Rect();
            int[] center=new int[2];
            // The first coin's row on the home page, found as a screen reader finds it: it opens the coin on a tap,
            // not on the cancelled touch below. Held, it shrinks a little and its ripple is pressed; where it is on
            // screen shows the shrink, whether the row is a View or Compose. It is scrolled wholly on screen first,
            // and the touch waits until it stands still there.
            onMain(()->{
                View view=requiredFirstCoin().getHolder();
                view.requestRectangleOnScreen(new android.graphics.Rect(0,0,view.getWidth(),view.getHeight()),true);
            });
            await("The pressed control is wholly on screen",()->{
                View view=requiredFirstCoin().getHolder();
                android.graphics.Rect shown=new android.graphics.Rect();
                return view.getGlobalVisibleRect(shown)&&shown.width()==view.getWidth()
                        &&shown.height()==view.getHeight();
            });
            onMain(()->{
                UiNodes.Node row=requiredFirstCoin();
                assertTrue(row.getBounds().width()>0);
                assertEquals("At rest its ripple is not pressed",0,UiRipples.pressed(row.getHolder()));
                rest.set(row.getBounds());
                center[0]=rest.centerX();
                center[1]=rest.centerY();
                holder.set(row.getHolder());
            });
            long down=SystemClock.uptimeMillis();
            pointer(down,MotionEvent.ACTION_DOWN,center);
            try{
                await("Held, the row shrinks and its ripple is pressed",()->{
                    UiNodes.Node row=requiredFirstCoin();
                    assertSame("The app must keep the pressed control in its current hierarchy",
                            holder.get(),row.getHolder());
                    return row.getBounds().width()<rest.width()*PRESSED&&UiRipples.pressed(row.getHolder())>0;
                });
            }finally{pointer(down,MotionEvent.ACTION_CANCEL,center);}
            await("Let go, the row is as it was",()->{
                UiNodes.Node row=requiredFirstCoin();
                return row.getBounds().width()==rest.width()&&UiRipples.pressed(row.getHolder())==0;
            });
            onMain(()->{
                assertEquals("portfolio",get("selectedSection"));
                assertNull("The cancelled touch opened no coin",get("selectedCoinId"));
            });
        }finally{finish();}
    }

    private void pointer(long down,int action,int[] center) {
        MotionEvent event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,center[0],center[1],0);
        event.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
        try{instrumentation.sendPointerSync(event);}finally{event.recycle();}
    }

    private void launch() {
        activity=(MainActivity)instrumentation.startActivitySync(new Intent(context,MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
        instrumentation.waitForIdleSync();
    }

    private void finish() throws Exception {
        onMain(()->activity.finish());
        instrumentation.waitForIdleSync();
    }

    private View root(){return activity.getWindow().getDecorView();}

    /** The portfolio's value on the home page is described as «<amount>. Открыть историю стоимости». */
    private static final String HISTORY=". Открыть историю стоимости";
    /** The switch of «Внешний вид» that turns the interface animation off and on. */
    private static final String ANIMATION="Анимация интерфейса";

    /** The first coin's row on the home page is described as beginning so. */
    private static final String FIRST_COIN="Позиция 1.";

    /** A held row is drawn at most this part of its width. */
    private static final float PRESSED=.99f;

    /** The first coin's row as a screen reader finds it, or null while it is not on the page. */
    private UiNodes.Node firstCoin(){
        return UiNodes.all(root()).stream().filter(node->node.getDescription().startsWith(FIRST_COIN))
                .findFirst().orElse(null);
    }

    private UiNodes.Node requiredFirstCoin(){
        UiNodes.Node row=firstCoin();
        assertNotNull(FIRST_COIN,row);
        return row;
    }

    private AuroraMotion motion() throws Exception {return (AuroraMotion)get("motion");}

    @SuppressWarnings("unchecked")
    private boolean hasDialog() throws Exception {
        return ((List<Dialog>)get("accountDialogs")).stream().anyMatch(Dialog::isShowing);
    }

    @SuppressWarnings("unchecked")
    private Dialog activeDialog() throws Exception {
        return ((List<Dialog>)get("accountDialogs")).stream().filter(Dialog::isShowing).reduce((a,b)->b).orElseThrow();
    }

    private void systemScale(String key,int value) throws Exception {
        ParcelFileDescriptor file=instrumentation.getUiAutomation().executeShellCommand("settings put global "+key+" "+value);
        try(InputStream output=new ParcelFileDescriptor.AutoCloseInputStream(file)){
            while(output.read()!=-1){}
        }
    }

    private void await(java.util.concurrent.Callable<Boolean> check) throws Exception {
        await("The expected motion state did not arrive",check);
    }

    /** Waits up to ten seconds for [check] to hold on the main thread; fails with [what] if it never does. */
    private void await(String what,java.util.concurrent.Callable<Boolean> check) throws Exception {
        long until=SystemClock.elapsedRealtime()+10_000;
        while(SystemClock.elapsedRealtime()<until){
            AtomicReference<Boolean> met=new AtomicReference<>(false);
            onMain(()->met.set(check.call()));
            if(met.get())return;
            SystemClock.sleep(60);
        }
        fail(what);
    }
}
