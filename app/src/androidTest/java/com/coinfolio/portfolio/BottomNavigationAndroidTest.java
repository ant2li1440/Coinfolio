package com.coinfolio.portfolio;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;
import android.widget.TextView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.util.List;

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
                AuroraBottomNavigation bar=(AuroraBottomNavigation)get("bottomNavigation");
                Rect baseline=new Rect();
                onMain(()->baseline.set(bounds(bar)));
                assertTrue(baseline.height()>0);
                for(int index:new int[]{0,1,3,4}){
                    onMain(()->bar.getChildAt(index).performClick());
                    instrumentation.waitForIdleSync();
                    if(index==1)awaitHistoricalChart();
                    onMain(()->{
                        assertNavigation(bar,index,baseline);
                        Object screen=get("screenRoot");
                        bar.getChildAt(index).performClick();
                        assertSame("Tapping the active tab must keep the current screen",screen,get("screenRoot"));
                    });
                    awaitCoinfolioWindow();
                    capture(theme+"-"+ROUTES[index]);
                    openAndClosePurchase(bar,index,baseline);
                }
                onMain(()->{
                    for(int index:new int[]{1,3,4,0,3,1,0})bar.getChildAt(index).performClick();
                    assertSame(bar,get("bottomNavigation"));
                    assertEquals("portfolio",get("selectedSection"));
                    populateLargeLedger();
                });
                instrumentation.waitForIdleSync();
                onMain(()->{
                    ListView list=(ListView)get("rowsList");
                    assertTrue(list.getCount()>35);
                    list.setSelection(list.getCount()-1);
                });
                instrumentation.waitForIdleSync();
                onMain(()->{
                    ListView list=(ListView)get("rowsList");
                    assertEquals(list.getCount()-1,list.getLastVisiblePosition());
                    assertTrue(bounds(list.getChildAt(list.getChildCount()-1)).bottom<=baseline.top);
                    assertTrue(list.getFirstVisiblePosition()>0);
                    bar.getChildAt(4).performClick();
                    bar.getChildAt(0).performClick();
                    bar.getChildAt(3).performClick();
                    bar.getChildAt(0).performClick();
                });
                instrumentation.waitForIdleSync();
                onMain(()->{
                    ListView list=(ListView)get("rowsList");
                    assertEquals("The last asset stays visible after rapid tab changes",
                            list.getCount()-1,list.getLastVisiblePosition());
                    assertNavigation(bar,0,baseline);
                    // The last list item is the footer (other assets, exchanges); the last asset is before it.
                    var row=(ViewGroup)list.getChildAt(list.getChildCount()-2);
                    assertTrue(row.getChildAt(0).performClick());
                    assertNotNull(get("selectedCoinId"));
                    assertEquals(View.GONE,bar.getVisibility());
                    activity.onBackPressed();
                    assertSame(bar,get("bottomNavigation"));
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
            AuroraBottomNavigation bar=(AuroraBottomNavigation)get("bottomNavigation");
            Rect geometry=new Rect();
            onMain(()->geometry.set(bounds(bar)));
            for(int index:new int[]{0,1,3,4}){
                onMain(()->bar.getChildAt(index).performClick());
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
    private void openAndClosePurchase(AuroraBottomNavigation bar,int index,Rect geometry) throws Exception {
        onMain(()->tapCenter(bar,bar.getChildAt(2)));
        instrumentation.waitForIdleSync();
        onMain(()->{
            List<Dialog> pending=(List<Dialog>)get("accountDialogs");
            AlertDialog chooser=(AlertDialog)pending.stream().filter(Dialog::isShowing).findFirst().orElseThrow();
            assertNotNull(chooser.getButton(AlertDialog.BUTTON_POSITIVE));
            assertTrue(chooser.getButton(AlertDialog.BUTTON_POSITIVE).performClick());
        });
        instrumentation.waitForIdleSync();
        onMain(()->{
            List<Dialog> pending=(List<Dialog>)get("accountDialogs");
            Dialog form=pending.stream().filter(Dialog::isShowing)
                    .filter(dialog->findView(dialog.getWindow().getDecorView(),view->view instanceof TextView
                            && "Добавить покупку".contentEquals(((TextView)view).getText()))!=null).findFirst().orElseThrow();
            form.onBackPressed();
            assertFalse(form.isShowing());
            assertEquals(ROUTES[index],get("selectedSection"));
            assertNavigation(bar,index,geometry);
        });
        instrumentation.waitForIdleSync();
    }

    private void assertNavigation(AuroraBottomNavigation bar,int active,Rect geometry) throws Exception {
        assertSame(bar,get("bottomNavigation"));
        assertEquals(View.VISIBLE,bar.getVisibility());
        assertEquals(geometry,bounds(bar));
        assertEquals(5,bar.getChildCount());
        float density=activity.getResources().getDisplayMetrics().density;
        assertEquals(Math.round(66*density),bar.getHeight());
        for(int i=0;i<LABELS.length;i++){
            ViewGroup item=(ViewGroup)bar.getChildAt(i);
            assertEquals(LABELS[i],description(item));
            assertEquals(i==active,item.isSelected());
            assertTrue(Math.abs(item.getWidth()-bar.getChildAt(0).getWidth())<=1);
            View glyph=item.getChildAt(0);
            assertFalse("The icon itself must not consume the tab's touch",glyph.isClickable());
            if(i==2){
                assertEquals(Math.round(48*density),glyph.getWidth());
                assertEquals(glyph.getWidth(),glyph.getHeight());
                assertEquals(GradientDrawable.OVAL,((GradientDrawable)glyph.getBackground()).getShape());
            }else{
                assertEquals(Math.round(30*density),glyph.getWidth());
                assertEquals(Math.round(27*density),glyph.getHeight());
            }
        }
        View viewport=(View)get("composePage");  // Compose pages (purchases) scroll by themselves
        if(viewport==null)viewport=(View)get("rowsList");
        if(viewport==null)viewport=(View)get("scroll");
        assertTrue("The last rows have their own viewport above the bar",bounds(viewport).bottom<=geometry.top);
    }

    private static Rect bounds(View view){
        int[] position=new int[2];
        view.getLocationOnScreen(position);
        return new Rect(position[0],position[1],position[0]+view.getWidth(),position[1]+view.getHeight());
    }

    private static void tapCenter(ViewGroup parent,View item){
        View icon=((ViewGroup)item).getChildAt(0);
        float x=item.getLeft()+icon.getLeft()+icon.getWidth()/2f;
        float y=item.getTop()+icon.getTop()+icon.getHeight()/2f;
        long at=SystemClock.uptimeMillis();
        for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}){
            MotionEvent event=MotionEvent.obtain(at,at,action,x,y,0);
            try{assertTrue(parent.dispatchTouchEvent(event));}finally{event.recycle();}
        }
    }
}
