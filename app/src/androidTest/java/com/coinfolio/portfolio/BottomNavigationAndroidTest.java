package com.coinfolio.portfolio;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;
import com.coinfolio.portfolio.ui.kit.KitPageViewKt;
import com.coinfolio.portfolio.ui.nav.BottomBar;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public final class BottomNavigationAndroidTest extends AuroraScreenshotTest {
    private static final String[] LABELS={"Портфель","Аналитика","Добавить","Покупки","Настройки"};
    private static final String[] ROUTES={"portfolio","analytics","add","purchases","settings"};
    private final Context context=instrumentation.getTargetContext();

    @Test public void fourTabsKeepTheSameBarAndOpenPurchasesInBothThemes() throws Exception {
        directory=new File(context.getFilesDir(),"aurora-navigation");
        assertTrue(directory.isDirectory()||directory.mkdirs());
        for(String theme:List.of("light","dark")){
            AuroraTheme.setMode(context,theme);
            launch();
            try{
                onMain(()->{ seedInMemoryFixture(); quotesModel().setAuto(false); });
                instrumentation.waitForIdleSync();
                // The tabs are drawn under the page by the page's Compose view, the window's content.
                View bar=(View)get("pageView");
                Rect baseline=new Rect();
                onMain(()->baseline.set(tabsPlace(bar)));
                assertTrue(baseline.height()>0);
                for(int index:new int[]{0,1,3,4}){
                    onMain(()->assertTrue(tab(bar,index).click()));
                    instrumentation.waitForIdleSync();
                    if(index==1)awaitHistoricalChart();
                    onMain(()->{
                        assertNavigation(bar,index,baseline);
                        Object screen=get("screens");
                        tab(bar,index).click();
                        assertEquals("Tapping the active tab must keep the current screen",screen,get("screens"));
                    });
                    awaitCoinfolioWindow();
                    capture(theme+"-"+ROUTES[index]);
                    openAndClosePurchase(bar,index,baseline);
                }
                onMain(()->{
                    for(int index:new int[]{1,3,4,0,3,1,0})tab(bar,index).click();
                    assertSame(bar,get("pageView"));
                    assertEquals("portfolio",get("selectedSection"));
                    populateLargeLedger();
                });
                instrumentation.waitForIdleSync();
                onMain(()->{
                    RowsList list=(RowsList)get("rowsList");
                    assertTrue(list.count()>35);
                    list.showAt(list.count()-1,0);
                });
                instrumentation.waitForIdleSync();
                onMain(()->{
                    RowsList list=(RowsList)get("rowsList");
                    assertEquals(list.count()-1,list.lastShown());
                    // At its end, the list's last item ends where the list does: above the bar.
                    assertFalse(list.canScroll(1));
                    assertTrue(pagePlace(bar).bottom<=baseline.top);
                    assertTrue(list.firstShown()>0);
                    tab(bar,4).click();
                    tab(bar,0).click();
                    tab(bar,3).click();
                    tab(bar,0).click();
                });
                instrumentation.waitForIdleSync();
                onMain(()->{
                    RowsList list=(RowsList)get("rowsList");
                    assertEquals("The last asset stays visible after rapid tab changes",
                            list.count()-1,list.lastShown());
                    assertNavigation(bar,0,baseline);
                    // The last list item is the footer (other assets, exchanges); the last asset is before it.
                    // The last asset's row is tapped as a screen reader taps it, a View or Compose alike.
                    UiNodes.Node last=UiNodes.all(list.view()).stream()
                            .filter(node->node.getDescription().endsWith("Открыть актив"))
                            .max(java.util.Comparator.comparingInt(node->node.getBounds().top)).orElse(null);
                    assertNotNull("The last asset's row is found as a screen reader finds it",last);
                    assertTrue("Its click handler ran",last.click());
                    assertNotNull(get("selectedCoinId"));
                });
                // The coin's page is drawn without the tabs in a frame to come: they are part of the page's view.
                onMain(()->{
                    assertTrue("No tabs under the coin's page",
                            UiNodes.tagged(bar,BottomBar.TAG).isEmpty());
                    activity.onBackPressed();
                    assertSame(bar,get("pageView"));
                });
            }finally{
                onMain(()->activity.finish());
                instrumentation.waitForIdleSync();
            }
        }
    }

    @Test public void landscapeKeepsTheBarOutsideScrollableContent() throws Exception {
        launch();
        try{
            onMain(()->activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE));
            long deadline=SystemClock.elapsedRealtime()+20_000;
            while(SystemClock.elapsedRealtime()<deadline){
                onMain(()->{
                    for(var resumed:ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED))
                        if(resumed instanceof MainActivity && resumed.getResources().getConfiguration().orientation
                                ==Configuration.ORIENTATION_LANDSCAPE)activity=(MainActivity)resumed;
                });
                if(activity.getResources().getConfiguration().orientation==Configuration.ORIENTATION_LANDSCAPE)break;
                SystemClock.sleep(75);
            }
            assertEquals(Configuration.ORIENTATION_LANDSCAPE,activity.getResources().getConfiguration().orientation);
            onMain(()->{seedInMemoryFixture();quotesModel().setAuto(false);});
            instrumentation.waitForIdleSync();
            View bar=(View)get("pageView");
            Rect geometry=new Rect();
            onMain(()->geometry.set(tabsPlace(bar)));
            for(int index:new int[]{0,1,3,4}){
                onMain(()->assertTrue(tab(bar,index).click()));
                instrumentation.waitForIdleSync();
                onMain(()->assertNavigation(bar,index,geometry));
            }
        }finally{
            onMain(()->activity.finish());
            instrumentation.waitForIdleSync();
        }
    }

    private void launch(){
        activity=(MainActivity)instrumentation.startActivitySync(new Intent(context,MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
        instrumentation.waitForIdleSync();
    }

    @SuppressWarnings("unchecked")
    private void openAndClosePurchase(View bar,int index,Rect geometry) throws Exception {
        onMain(()->tapCenter(bar,tab(bar,2)));
        instrumentation.waitForIdleSync();
        // «Выберите монету» is a page drawn by Compose: its coins are in the window from its next frame.
        AtomicReference<Dialog> chooser=new AtomicReference<>();
        long shown=SystemClock.uptimeMillis()+5_000;
        while(chooser.get()==null&&SystemClock.uptimeMillis()<shown){
            onMain(()->((List<Dialog>)get("accountDialogs")).stream().filter(Dialog::isShowing)
                    .filter(dialog->UiCoinChoice.listed(dialog.getWindow().getDecorView()).contains("bitcoin"))
                    .findFirst().ifPresent(chooser::set));
            if(chooser.get()==null)SystemClock.sleep(50);
        }
        assertNotNull("The coin choice is open",chooser.get());
        onMain(()->assertTrue(UiCoinChoice.pick(chooser.get().getWindow().getDecorView(),"bitcoin")));
        instrumentation.waitForIdleSync();
        // The form's heading is drawn by Compose, which shows it in the window's next frame.
        AtomicReference<Dialog> open=new AtomicReference<>();
        long deadline=SystemClock.uptimeMillis()+5_000;
        while(open.get()==null&&SystemClock.uptimeMillis()<deadline){
            onMain(()->((List<Dialog>)get("accountDialogs")).stream().filter(Dialog::isShowing)
                    .filter(dialog->shows(dialog.getWindow().getDecorView(),"Добавить покупку"))
                    .findFirst().ifPresent(open::set));
            if(open.get()==null)SystemClock.sleep(50);
        }
        assertNotNull("The purchase form is open",open.get());
        onMain(()->{
            Dialog form=open.get();
            form.onBackPressed();
            assertFalse(form.isShowing());
            assertEquals(ROUTES[index],get("selectedSection"));
            assertNavigation(bar,index,geometry);
        });
        instrumentation.waitForIdleSync();
    }

    /** Where the tabs are drawn on screen, under the page in [shell], the page's view. */
    private static Rect tabsPlace(View shell){
        List<Rect> places=UiNodes.tagged(shell,BottomBar.TAG);
        assertEquals("The tabs are drawn",1,places.size());
        return places.get(0);
    }

    /** Where the page is drawn on screen in [shell], over the tabs. */
    private static Rect pagePlace(View shell){
        return UiNodes.tagged(shell,KitPageViewKt.PAGE_TAG).get(0);
    }

    /**
     * The five tabs as a screen reader finds them in the tabs' place under the page, left to right: a View or a
     * Compose node, each tappable with its label.
     */
    private static List<UiNodes.Node> tabs(View bar){
        Rect area=tabsPlace(bar);
        List<UiNodes.Node> tabs=new ArrayList<>();
        for(UiNodes.Node node:UiNodes.all(bar.getRootView()))
            if(Arrays.asList(LABELS).contains(node.getDescription())&&area.contains(node.getBounds()))tabs.add(node);
        tabs.sort((a,b)->Integer.compare(a.getBounds().left,b.getBounds().left));
        return tabs;
    }

    private static UiNodes.Node tab(View bar,int index){
        List<UiNodes.Node> tabs=tabs(bar);
        assertEquals("Five tabs in the bar",LABELS.length,tabs.size());
        return tabs.get(index);
    }

    private void assertNavigation(View bar,int active,Rect geometry) throws Exception {
        assertSame(bar,get("pageView"));
        assertEquals(View.VISIBLE,bar.getVisibility());
        assertEquals(geometry,tabsPlace(bar));
        float density=activity.getResources().getDisplayMetrics().density;
        assertEquals(Math.round(66*density),tabsPlace(bar).height());
        List<UiNodes.Node> tabs=tabs(bar);
        assertEquals(LABELS.length,tabs.size());
        int width=tabs.get(0).getBounds().width();
        for(int i=0;i<LABELS.length;i++){
            UiNodes.Node item=tabs.get(i);
            assertEquals(LABELS[i],item.getDescription());
            assertEquals(i==active,item.getSelected());
            assertTrue("Five tabs of one width",Math.abs(item.getBounds().width()-width)<=1);
        }
        // The page in the page's Compose view scrolls by itself
        assertTrue("The last rows have their own viewport above the bar",pagePlace(bar).bottom<=geometry.top);
    }

    private static Rect bounds(View view){
        int[] position=new int[2];
        view.getLocationOnScreen(position);
        return new Rect(position[0],position[1],position[0]+view.getWidth(),position[1]+view.getHeight());
    }

    /** A real touch, down and up, in the middle of [item] (where the plus is drawn), sent to the page's view. */
    private static void tapCenter(View bar,UiNodes.Node item){
        Rect area=bounds(bar);
        float x=item.getBounds().exactCenterX()-area.left;
        float y=item.getBounds().exactCenterY()-area.top;
        long at=SystemClock.uptimeMillis();
        for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}){
            MotionEvent event=MotionEvent.obtain(at,at,action,x,y,0);
            try{assertTrue(((ViewGroup)bar).dispatchTouchEvent(event));}finally{event.recycle();}
        }
    }
}
