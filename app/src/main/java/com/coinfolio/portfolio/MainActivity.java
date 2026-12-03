package com.coinfolio.portfolio;

import com.coinfolio.portfolio.data.*;

import com.coinfolio.portfolio.domain.*;

import android.app.Activity;
import android.content.res.Configuration;
import android.graphics.drawable.ColorDrawable;
import android.view.Window;
import android.view.WindowManager;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.Gravity;
import android.widget.*;
import com.google.android.gms.auth.api.signin.*;
import com.google.android.gms.common.api.ApiException;
import com.google.firebase.auth.*;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;

/** Native Android screen. Firestore owns the persistent, account-scoped cache. */
public class MainActivity extends androidx.activity.ComponentActivity {
    private static final int LOGIN=10, EXPORT=11, IMPORT=12, BACKUP_FOLDER=14, EXCEL=15;
    private AuroraTheme.Palette palette;
    private int INK, MUTED, PURPLE, PAGE, LINE, POSITIVE, NEGATIVE;
    private String portfolioQuery="",assetTab="overview";
    private boolean searchVisible=false,assetDetailsExpanded=false,purchasesNewestFirst=true;
    private LinearLayout portfolioRows;
    private ListView rowsList;
    private AnalyticsHost analyticsHost;

    private void showRows(int count, java.util.function.IntFunction<View> makeRow) {
        if (rowsList == null) {
            rowsList = new ListView(this);
            rowsList.setDivider(null);
            rowsList.setItemsCanFocus(true);
            portfolioScrollState=AbsListView.OnScrollListener.SCROLL_STATE_IDLE;
            rowsList.setOnScrollListener(new AbsListView.OnScrollListener(){
                @Override public void onScrollStateChanged(AbsListView list,int state){
                    if(list==rowsList&&isPortfolioHome()){
                        portfolioScrollState=state;
                        if(state!=SCROLL_STATE_IDLE)motion.settle();
                    }
                }
                @Override public void onScroll(AbsListView list,int first,int visible,int total){}
            });
            ViewGroup parent = (ViewGroup) scroll.getParent();
            int position = parent.indexOfChild(scroll);
            ViewGroup.LayoutParams params = scroll.getLayoutParams();
            parent.removeView(scroll);
            scroll.removeView(content);
            // ListView can inspect an offscreen fixed header before its first attachment.
            content.setLayoutParams(new AbsListView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            rowsList.addHeaderView(content,null,false);
            parent.addView(rowsList,position,params);
            if (parent instanceof androidx.swiperefreshlayout.widget.SwipeRefreshLayout) {
                ListView list=rowsList;
                ((androidx.swiperefreshlayout.widget.SwipeRefreshLayout)parent).setOnChildScrollUpCallback((layout,child)->list.canScrollVertically(-1));
            }
        }
        int rowGap = isPortfolioHome() ? 0 : dp(2);
        rowsList.setAdapter(new BaseAdapter() {
            public int getCount() { return count; }
            public Object getItem(int position) { return position; }
            public long getItemId(int position) { return position; }
            public View getView(int position, View recycled, ViewGroup parent) {
                FrameLayout slot;
                if (recycled instanceof FrameLayout) {
                    slot = (FrameLayout) recycled;
                    slot.removeAllViews();
                } else {
                    slot = new FrameLayout(MainActivity.this);
                    slot.setLayoutParams(new AbsListView.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                    slot.setPadding(dp(12),0,dp(12),rowGap);
                }
                slot.addView(makeRow.apply(position));
                I18n.translateTree(slot);
                return slot;
            }
        });
    }

    private EditText portfolioSearch;
    private AuroraMotion motion;
    private LinearLayout appShell;
    private AuroraBottomNavigation bottomNavigation;
    private final Bundle tabPositions=new Bundle();
    private boolean renderedTabReady;
    private ListView pendingListRestore;
    private int[] pendingTabPosition;
    private ScrollView pendingScrollRestore;
    private View themeToggle;
    private String displayedChartSignature;
    private PerformanceChartView displayedChart;
    private String displayedChartKey;
    private PerformanceChartView outgoingChart;
    private String outgoingChartKey;
    private boolean firstHomeRows = true;
    private boolean firstHomeAmount = true;
    private boolean backwardMotion;
    private int portfolioScrollState;
    private Map<String,Integer> positionsBeforeSort = Collections.emptyMap();
    private String lastPortfolioAmount;
    private long lastAmountEffect;
    private String restoredUiUid;
    private String restoredCoin;
    private boolean restoreUiPending=false;
    private final List<android.app.Dialog> accountDialogs=new ArrayList<>();
    private static final ExecutorService historyIo = Executors.newSingleThreadExecutor();
    private List<Portfolio.Holding> calculatedHoldings;
    private PortfolioAnalytics.Snapshot calculatedAnalytics;
    private boolean historicalInputsDirty = true;
    private final Runnable ledgerChanged = () -> { requestRender(); loadQuotes(); };

    /** A finger is on the screen: rebuilding now would swap the button under it and lose the tap. */
    private boolean touching;
    private final Runnable deferredRender = () -> { if (touching) { pendingDeferred = true; return; } render(); };

    /**
     * Background updates (sync, quotes, history) rebuild the screen through here: bursts are
     * merged into one rebuild, and none happens while the user is touching the screen.
     */
    private void requestRender() {
        handler.removeCallbacks(deferredRender);
        if (touching) pendingDeferred = true;
        else handler.postDelayed(deferredRender, 48);
    }

    @Override public boolean dispatchTouchEvent(android.view.MotionEvent event) {
        int action = event.getActionMasked();
        if (action == android.view.MotionEvent.ACTION_DOWN) touching = true;
        boolean handled = super.dispatchTouchEvent(event);
        if (action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL) {
            touching = false;
            // A rebuild that waited for the finger runs after the click has been delivered.
            if (pendingDeferred) { pendingDeferred = false; handler.removeCallbacks(deferredRender); handler.postDelayed(deferredRender, 120); }
        }
        return handled;
    }
    private boolean pendingDeferred;

    /**
     * The first composition of the Compose analytics screen (classes, fonts, text layout) takes
     * a noticeable moment. It is done ahead, invisibly, while the home screen sits idle, so the
     * first tap on «Аналитика» shows a ready screen.
     */
    private void retryWarmAnalytics() { warmAnalytics.run(); }
    private LinearLayout warmHolder;
    private boolean analyticsWarm;
    private final Runnable warmAnalytics = () -> {
        if (analyticsWarm || isFinishing() || isDestroyed() || !isPortfolioHome() || !ledgerReady()) return;
        if (touching) { this.handler.postDelayed(this::retryWarmAnalytics, 700); return; }
        AnalyticsHost host = analyticsHost();
        if (host.isShowing()) return;
        try { host.update(analyticsState(analyticsSnapshot()), palette); } catch (IllegalArgumentException invalid) { return; }
        ViewGroup decor = (ViewGroup) getWindow().getDecorView();
        if (warmHolder == null) {
            warmHolder = new LinearLayout(this);
            warmHolder.setOrientation(LinearLayout.VERTICAL);
            warmHolder.setVisibility(View.INVISIBLE);
            warmHolder.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        }
        if (warmHolder.getParent() == null)
            decor.addView(warmHolder, new FrameLayout.LayoutParams(Math.max(1, decor.getWidth() - dp(32)), ViewGroup.LayoutParams.WRAP_CONTENT));
        host.detach();
        warmHolder.addView(host.getSummary(), new LinearLayout.LayoutParams(-1, -2));
        warmHolder.addView(host.getDetails(), new LinearLayout.LayoutParams(-1, -2));
        analyticsWarm = true;
    };
    private void onLedgerSnapshot(boolean ledgerContents, boolean anyChange) {
        if (anyChange) backupRevision++;
        if (ledgerContents) {
            calculatedHoldings = null;
            calculatedAnalytics = null;
            historicalInputsDirty = true;
        }
        queueLedgerBackup();
        if (!anyChange) {
            // Only sync metadata changed (from cache, pending writes): update the status line.
            if (cloudStatus != null) updateCloudStatus(); else if (!ledgerReady() || pendingWrites || assetsPendingWrites || operationsPendingWrites) requestRender();
            return;
        }
        handler.removeCallbacks(ledgerChanged);
        handler.postDelayed(ledgerChanged,16);
    }
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newFixedThreadPool(2);
    // Backfills may wait on provider rate limits; never occupy current-price/export workers.
    private final ExecutorService historicalExecutor=Executors.newSingleThreadExecutor();
    private final ExecutorService reconstructionExecutor=Executors.newSingleThreadExecutor();
    private final List<Portfolio.Purchase> purchases=new ArrayList<>();
    private final List<Portfolio.BalanceOperation> balanceOperations=new ArrayList<>();
    private final Map<String,Double> quotes=new HashMap<>();
    private final Map<String,Integer> marketRanks=new HashMap<>();
    private String selectedSection="portfolio",lastRenderedSection=null,portfolioSort=PortfolioAnalytics.SORT_SHARE;
    private boolean analyticsPercent=false;
    private static final String PRIVATE_VALUE="••••";
    private boolean balancesHidden=false;
    private String historicalHorizon=PerformanceSeries.H_ALL;
    private static final String[] HISTORY_HORIZONS={"1d","7d","1m","1y","all"};
    private static final String[] HISTORY_LABELS={"24ч","7д","1м","1г","Всё"};
    /** Chart styles the user can choose; the choice is remembered separately for portfolio and coins. */
    private static final PerformanceChartView.Type[] PORTFOLIO_CHARTS={PerformanceChartView.Type.VALUE,
            PerformanceChartView.Type.PROFIT};
    private static final PerformanceChartView.Type[] COIN_CHARTS={PerformanceChartView.Type.PRICE,
            PerformanceChartView.Type.VALUE,PerformanceChartView.Type.PROFIT};
    /** Profit chart in percent of the money put in instead of dollars. */
    private boolean profitPercent;
    /** Home shows a compact chart: periods and the line, no chart-type chips or detail text. */
    private boolean compactChart;
    /** The open portfolio: null is the main one; others are listed in [books]. */
    private String activeBook;
    private final List<CloudRepository.Book> books=new ArrayList<>();
    /** Local caches (history, backups) are kept per portfolio. */
    private String storeKey(String uid){return uid==null||activeBook==null?uid:uid+"/"+activeBook;}
    /** The next «Анализ портфеля» render composes its paragraphs one by one. */
    private boolean insightsFresh;
    private PerformanceChartView.Type portfolioChart=PerformanceChartView.Type.VALUE,coinChart=PerformanceChartView.Type.PRICE;
    private HistoricalPriceClient.Cancellation historyDownload;
    private String downloadedHistoryKey, runningHistoryKey;
    private long historicalRevision, pricesRevision, observationsRevision, historyRetryAt;
    private AutomaticHistory.Status historyStatus=AutomaticHistory.Status.DONE;
    private int historyPages;
    private TextView historyProgressLabel;
    private boolean historyOffline;
    private Map<String,Map<String,Double>> dailyHistory=Collections.emptyMap();
    private Map<String,Map<Long,Double>> hourlyHistory=Collections.emptyMap();
    private final Map<String,Long> chartDates=new HashMap<>();
    private String scopeInView;
    private Future<?> chartCalculation;
    private String pendingChart;
    private AutomaticHistory.Gateway historyGatewayOverride;
    private java.util.function.LongSupplier chartClock=System::currentTimeMillis;
    private static final class PreparedChart {
        final String key;
        final Map<String,PerformanceSeries.Frame> frames;
        PreparedChart(String key, Map<String,PerformanceSeries.Frame> frames) {this.key=key;this.frames=frames;}
    }
    private final Map<String,PreparedChart> readyCharts=new LinkedHashMap<String,PreparedChart>(6,.75f,true){
        @Override protected boolean removeEldestEntry(Map.Entry<String,PreparedChart> eldest){return size()>5;}
    };

    private BalanceHistoryStore historyStore;
    private List<BalanceHistory.Record> historyRecords=Collections.emptyList();
    private String historyWarning=null,historySaveError=null;
    private String assetHistoryCoin=null,lastRenderedAssetHistoryCoin=null;
    private static final class AssetHistoryState {
        final BalanceHistoryStore store;
        List<BalanceHistory.Record> records;
        String warning,saveError;
        AssetHistoryState(BalanceHistoryStore store){this.store=store;records=Collections.emptyList();}
    }
    private final Map<String,AssetHistoryState> assetHistories=new HashMap<>();
    /** UID alone cannot distinguish A → B → A callbacks from an earlier session. */
    private volatile long accountGeneration=0;
    private final List<Portfolio.OtherAsset> otherAssets=new ArrayList<>();
    private final Map<String,Portfolio.Asset> customAssets=new LinkedHashMap<>();
    private String selectedCoinId=null, lastRenderedCoin=null;
    private boolean assetsFromCache=true, assetsPendingWrites=false;
    private String assetsError=null, balanceError=null, purchasesError=null, priceError=null;
    private boolean operationsFromCache=true, operationsPendingWrites=false, operationsLoaded=false;
    private FirebaseAuth auth;
    private FirebaseAuth.AuthStateListener authListener;
    private GoogleSignInClient google;
    private CoinLogoLoader logos;
    private CloudRepository repository;
    private volatile String activeUid;
    private String fileRequestUid, deferredFileUid;
    private int fileRequestKind=0, deferredFileKind=0;
    private Uri deferredFileUri;
    private boolean purchasesLoaded=false, assetsLoaded=false;
    private LinearLayout content;
    private LinearLayout screenRoot,backToolbar;
    private Button backButton;
    private ScrollView scroll;
    private TextView cloudStatus, priceStatus;
    private Button priceButton;
    private TextView dialogPriceStatus;
    private boolean foregroundActive;
    private androidx.swiperefreshlayout.widget.SwipeRefreshLayout pullPrices;
    private boolean priceAuto=true, quoteCachePending;
    private int priceMinutes=5;
    private long lastQuoteAttempt = -1;
    private Set<String> lastQuoteIds = Collections.emptySet();
    private boolean fromCache=true, pendingWrites=false, priceBusy=false;
    private int outstanding=0;
    private long quoteTime=0;
    private String cloudError=null;
    private LocalBackups backups;
    private String folderRequestUid;
    private final Map<String, Portfolio.Purchase> requestedBackupEdits = new LinkedHashMap<>();
    private boolean backupSnapshotQueued;
    private long backupRevision, stagedRevision = -1;
    private final Runnable backupAfterListeners = () -> {
        backupSnapshotQueued = false;
        if (backups == null || !ledgerReady() || !sameAccount(activeUid)) return;
        boolean confirmedChange = historyLedgerConfirmed() && stagedRevision != backupRevision;
        if (requestedBackupEdits.isEmpty() && !confirmedChange) return;
        BackupJson snapshot = new BackupJson(purchases, customAssets.values(), balanceOperations);
        if (!requestedBackupEdits.isEmpty()) {
            Map<String, Portfolio.Purchase> seen = new HashMap<>();
            for (Portfolio.Purchase purchase : purchases) seen.put(purchase.id, purchase);
            Iterator<Map.Entry<String, Portfolio.Purchase>> iterator = requestedBackupEdits.entrySet().iterator();
            while (iterator.hasNext()) {
                Map.Entry<String, Portfolio.Purchase> edit = iterator.next();
                if (!samePurchase(seen.get(edit.getKey()), edit.getValue())) continue;
                backups.stagePurchase(edit.getValue(), edit.getKey(), snapshot);
                iterator.remove();
            }
        }
        if (confirmedChange) {
            stagedRevision = backupRevision;
            long revision = backupRevision;
            LocalBackups origin = backups;
            backups.stage(snapshot, () -> handler.post(() -> {
                if (origin == backups && stagedRevision == revision) stagedRevision = -1;
            }));
        }
    };

    private static boolean samePurchase(Portfolio.Purchase a, Portfolio.Purchase b) {
        return a == b || a != null && b != null && a.id.equals(b.id) && a.coin.equals(b.coin)
                && a.date.equals(b.date) && a.quantity == b.quantity && a.price == b.price && a.invested == b.invested;
    }

    private void queueLedgerBackup() {
        if (backupSnapshotQueued) return;
        backupSnapshotQueued = true;
        handler.post(backupAfterListeners);
    }

    private final Runnable ticker = this::loadQuotes;

    private void schedulePrices(long delay) {
        handler.removeCallbacks(ticker);
        if (foregroundActive && priceAuto) handler.postDelayed(ticker, Math.max(1000, delay));
    }

    @Override public void onCreate(Bundle state){
        // System splash while auth and cached data prepare the first screen; never longer than 1.2 s.
        long splashStarted=android.os.SystemClock.uptimeMillis();
        androidx.core.splashscreen.SplashScreen.installSplashScreen(this)
                .setKeepOnScreenCondition(()->content==null&&android.os.SystemClock.uptimeMillis()-splashStarted<1200);
        AuroraTheme.applyThemeResource(this);
        super.onCreate(state);
        motion=new AuroraMotion(this,getPreferences(MODE_PRIVATE));
        priceAuto = getPreferences(MODE_PRIVATE).getBoolean("autoMarketPrices", true);
        priceMinutes = QuoteRefreshPolicy.minutes(getPreferences(MODE_PRIVATE).getInt("priceMinutes", 5));
        updatePalette();AuroraTheme.applyWindow(this);
        profitPercent=getPreferences(MODE_PRIVATE).getBoolean("profitPercent",false);if(state!=null){Bundle positions=state.getBundle("tabPositions");if(positions!=null)tabPositions.putAll(positions);folderRequestUid=state.getString("folderRequestUid");String section=state.getString("selectedSection");if("analytics".equals(section)||"history".equals(section)||"purchases".equals(section)||"settings".equals(section))selectedSection=section;restoredUiUid=state.getString("uiUid");restoredCoin=state.getString("selectedCoin");portfolioQuery=state.getString("portfolioQuery","");searchVisible=state.getBoolean("searchVisible",false);assetTab=state.getString("assetTab","overview");assetDetailsExpanded=state.getBoolean("assetDetailsExpanded",false);purchasesNewestFirst=state.getBoolean("purchasesNewestFirst",true);restoreUiPending=true;String horizon=state.getString("historicalHorizon");if(PerformanceSeries.supported(horizon))historicalHorizon=horizon;fileRequestUid=state.getString("fileRequestUid");fileRequestKind=state.getInt("fileRequestKind",0);deferredFileUid=state.getString("deferredFileUid");deferredFileKind=state.getInt("deferredFileKind",0);String savedUri=state.getString("deferredFileUri");if(savedUri!=null)deferredFileUri=Uri.parse(savedUri);}
        logos=new CoinLogoLoader(getApplicationContext());

        auth=FirebaseAuth.getInstance();
        loadDisplayPreferences();
        authListener=a->switchAccount(a.getCurrentUser());
        auth.addAuthStateListener(authListener);
        DailySummary.schedule(this,false);
    }
    private GoogleSignInClient googleClient() {
        if (google == null) google = GoogleSignIn.getClient(this,
                new GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                        .requestIdToken(getString(R.string.default_web_client_id)).requestEmail().build());
        return google;
    }
    @Override protected void onSaveInstanceState(Bundle state){
        rememberTabPosition();
        state.putBundle("tabPositions",new Bundle(tabPositions));
        state.putString("folderRequestUid",folderRequestUid);state.putString("uiUid",activeUid);state.putString("selectedCoin",selectedCoinId);state.putString("portfolioQuery",portfolioQuery);state.putBoolean("searchVisible",searchVisible);state.putString("assetTab",assetTab);state.putBoolean("assetDetailsExpanded",assetDetailsExpanded);state.putBoolean("purchasesNewestFirst",purchasesNewestFirst);state.putString("selectedSection",selectedSection);state.putString("historicalHorizon",historicalHorizon);state.putString("fileRequestUid",fileRequestUid);state.putInt("fileRequestKind",fileRequestKind);state.putString("deferredFileUid",deferredFileUid);state.putInt("deferredFileKind",deferredFileKind);if(deferredFileUri!=null)state.putString("deferredFileUri",deferredFileUri.toString());super.onSaveInstanceState(state);
    }
    @Override protected void onResume(){super.onResume();motion.start();foregroundActive=true;if(palette!=null&&palette.dark!=AuroraTheme.isDark(this))applyAppearance(false);handler.removeCallbacks(ticker);handler.post(ticker);if(scopeInView!=null)render();}
    @Override public void onConfigurationChanged(Configuration configuration){super.onConfigurationChanged(configuration);if(palette!=null&&palette.dark!=AuroraTheme.isDark(this))applyAppearance(false);}
    @Override protected void onPause(){foregroundActive=false;motion.stop();handler.removeCallbacks(ticker);cancelHistoryDownload();super.onPause();}
    @Override protected void onDestroy(){motion.stop();cancelHistoryDownload();if(chartCalculation!=null)chartCalculation.cancel(true);historicalExecutor.shutdownNow();reconstructionExecutor.shutdownNow();if(logos!=null)logos.close();if(repository!=null)repository.stop();if(authListener!=null)auth.removeAuthStateListener(authListener);handler.removeCallbacksAndMessages(null);io.shutdownNow();super.onDestroy();}
    private void switchAccount(FirebaseUser user){
        String uid=user==null?null:user.getUid();
        if(Objects.equals(uid,activeUid)&&content!=null)return;
        if(uid==null||(activeUid!=null&&!uid.equals(activeUid))){DailySummary.clear(this);Exchanges.clearAll(this);}
        motion.settle();
        if(!restoreUiPending||uid==null||!uid.equals(restoredUiUid))tabPositions.clear();
        renderedTabReady=false;
        pendingListRestore=null;pendingScrollRestore=null;pendingTabPosition=null;
        lastPortfolioAmount=null;firstHomeAmount=true;firstHomeRows=true;
        final long generation=++accountGeneration;
        analyticsHost=null;analyticsWarm=false;handler.removeCallbacks(warmAnalytics);
        if(warmHolder!=null){warmHolder.removeAllViews();if(warmHolder.getParent()!=null)((ViewGroup)warmHolder.getParent()).removeView(warmHolder);}
        otherAssets.clear();
        cancelHistoryDownload();
        invalidateHistoricalLedger();
        dailyHistory=Collections.emptyMap();hourlyHistory=Collections.emptyMap();
        downloadedHistoryKey=null;historyStatus=AutomaticHistory.Status.DONE;
        historyOffline=false;historyRetryAt=0;chartDates.clear();
        for(android.app.Dialog dialog:accountDialogs)dialog.dismiss();accountDialogs.clear();
        if(activeUid!=null&&!Objects.equals(activeUid,uid)){fileRequestUid=null;fileRequestKind=0;clearDeferredFileRequest();}
        if(repository!=null){repository.stop();repository=null;}
        if(activeUid!=null||uid==null)selectedSection="portfolio";
        handler.removeCallbacks(ledgerChanged);
        calculatedHoldings = null;
        calculatedAnalytics = null;
        historicalInputsDirty = true;
        handler.removeCallbacks(backupAfterListeners);
        backupSnapshotQueued = false;
        stagedRevision = -1;
        requestedBackupEdits.clear();
        activeBook = uid == null ? null : getPreferences(MODE_PRIVATE).getString("book/" + uid, null);
        books.clear();
        backups = uid == null ? null : new LocalBackups(this, storeKey(uid));
        if (backups != null) backups.start();
        quoteCachePending=false;lastQuoteAttempt=-1;lastQuoteIds=Collections.emptySet();
        activeUid=uid;purchases.clear();balanceOperations.clear();customAssets.clear();selectedCoinId=null;assetHistoryCoin=null;assetHistories.clear();purchasesLoaded=false;assetsLoaded=false;operationsLoaded=false;operationsFromCache=true;operationsPendingWrites=false;balanceError=null;purchasesError=null;pendingWrites=false;fromCache=true;assetsFromCache=true;assetsPendingWrites=false;assetsError=null;outstanding=0;cloudError=null;priceBusy=false;priceError=null;
        if(restoreUiPending&&uid!=null&&uid.equals(restoredUiUid)){selectedCoinId=Portfolio.validCoinId(restoredCoin)?restoredCoin:null;}
        else{if(restoreUiPending)selectedSection="portfolio";portfolioQuery="";searchVisible=false;assetTab="overview";assetDetailsExpanded=false;purchasesNewestFirst=true;}
        restoreUiPending=false;restoredCoin=null;restoredUiUid=null;
        historyStore=null;historyRecords=Collections.emptyList();historyWarning=null;historySaveError=null;
        if (uid != null) {
            if (quoteTime == 0) loadQuoteCache();
            historyStore = new BalanceHistoryStore(getApplicationContext(), storeKey(uid));
            BalanceHistoryStore store = historyStore;
            historyIo.execute(() -> {
                BalanceHistoryStore.LoadResult saved = store.load();
                handler.post(() -> {
                    if (!sameSession(uid, generation) || historyStore != store) return;
                    historyRecords = saved.records;
                    historyWarning = saved.warning;
                    if (!saved.records.isEmpty() || saved.warning != null) observationsChanged();
                });
            });
        }
        render();
        if(user!=null){
            repository=new CloudRepository(uid,activeBook);
            repository.start(new CloudRepository.Observer(){
                @Override public void onBooks(List<CloudRepository.Book> list,boolean cached){
                    if(!sameSession(uid,generation))return;
                    boolean sameBooks=books.size()==list.size();
                    for(int i=0;sameBooks&&i<list.size();i++)sameBooks=books.get(i).id.equals(list.get(i).id)&&books.get(i).name.equals(list.get(i).name);
                    books.clear();books.addAll(list);
                    boolean known=activeBook==null;
                    for(CloudRepository.Book b:list)if(b.id.equals(activeBook)&&!b.archived)known=true;
                    // The open portfolio was deleted on another device: return to the main one.
                    if(!known&&!cached){openBook(null);return;}
                    if(isPortfolioHome()&&!sameBooks)requestRender();
                }
                private List<Portfolio.Purchase> previousPurchases;
                private List<Portfolio.Asset> previousAssets;
                private List<Portfolio.BalanceOperation> previousOperations;
                @Override public void onData(List<Portfolio.Purchase> records,boolean cached,boolean pending){
                    if(!sameSession(uid,generation))return;
                    boolean changed = previousPurchases != records;
                    if (changed) { purchases.clear(); purchases.addAll(records); previousPurchases = records; }
                    fromCache=cached;pendingWrites=pending;purchasesLoaded=true;
                    purchasesError=null;onLedgerSnapshot(changed,changed);
                }
                @Override public void onAssets(List<Portfolio.Asset> assets,boolean cached,boolean pending){
                    if(!sameSession(uid,generation))return;
                    boolean changed = previousAssets != assets;
                    if (changed) {
                        customAssets.clear();
                        for (Portfolio.Asset a:assets) customAssets.put(a.id,a);
                        previousAssets = assets;
                    }
                    assetsFromCache=cached;assetsPendingWrites=pending;assetsLoaded=true;assetsError=null;onLedgerSnapshot(false,changed);
                }
                @Override public void onAssetsError(String message){if(sameSession(uid,generation)){assetsError=message;render();}}
                @Override public void onBalanceOperations(List<Portfolio.BalanceOperation> records,boolean cached,boolean pending){
                    if(!sameSession(uid,generation))return;
                    boolean changed = previousOperations != records;
                    if (changed) { balanceOperations.clear(); balanceOperations.addAll(records); previousOperations = records; }
                    operationsFromCache=cached;operationsPendingWrites=pending;operationsLoaded=true;balanceError=null;onLedgerSnapshot(changed,changed);
                }
                @Override public void onBalanceOperationsError(String message){if(sameSession(uid,generation)){balanceError=message;render();}}
                private String previousOthers;
                @Override public void onOtherAssets(List<Portfolio.OtherAsset> records,boolean cached,boolean pending){
                    if(!sameSession(uid,generation))return;
                    StringBuilder key=new StringBuilder();for(Portfolio.OtherAsset a:records)key.append(a.id).append('|').append(a.name).append('|').append(a.value).append(a.currency).append(';');
                    if(key.toString().equals(previousOthers))return;  // metadata only
                    previousOthers=key.toString();
                    otherAssets.clear();otherAssets.addAll(records);requestRender();}
                @Override public void onError(String message){if(sameSession(uid,generation)){purchasesError=message;render();}}
            });
        }
    }
    private AlertDialog.Builder accountDialogBuilder(){
        return new AlertDialog.Builder(this){
            @Override public AlertDialog.Builder setTitle(CharSequence title){return super.setTitle(I18n.tr(title));}
            @Override public AlertDialog.Builder setMessage(CharSequence message){return super.setMessage(I18n.tr(message));}
            @Override public AlertDialog.Builder setPositiveButton(CharSequence label,android.content.DialogInterface.OnClickListener l){return super.setPositiveButton(I18n.tr(label),l);}
            @Override public AlertDialog.Builder setNegativeButton(CharSequence label,android.content.DialogInterface.OnClickListener l){return super.setNegativeButton(I18n.tr(label),l);}
            @Override public AlertDialog.Builder setNeutralButton(CharSequence label,android.content.DialogInterface.OnClickListener l){return super.setNeutralButton(I18n.tr(label),l);}
            @Override public AlertDialog.Builder setItems(CharSequence[] items,android.content.DialogInterface.OnClickListener l){return super.setItems(I18n.tr(items),l);}
            @Override public AlertDialog.Builder setSingleChoiceItems(CharSequence[] items,int checked,android.content.DialogInterface.OnClickListener l){return super.setSingleChoiceItems(I18n.tr(items),checked,l);}
            @Override public AlertDialog.Builder setMultiChoiceItems(CharSequence[] items,boolean[] checked,android.content.DialogInterface.OnMultiChoiceClickListener l){return super.setMultiChoiceItems(I18n.tr(items),checked,l);}
            @Override public AlertDialog.Builder setView(View view){I18n.translateTree(view);return super.setView(view);}
            @Override public AlertDialog create(){accountDialogs.removeIf(dialog -> !dialog.isShowing());AlertDialog dialog=super.create();accountDialogs.add(dialog);return dialog;}
            @Override public AlertDialog show(){AlertDialog dialog=create();showAccountDialog(dialog);return dialog;}
        };
    }
    // Darker derived Light secondary text also clears 4.5:1 on raised input and table surfaces.
    private void updatePalette(){palette=AuroraTheme.palette(this);INK=palette.text;MUTED=palette.dark?palette.muted:0xff5f6880;PURPLE=palette.accent;PAGE=palette.background;LINE=palette.border;POSITIVE=palette.positiveText;NEGATIVE=palette.negativeText;}
    private void applyAppearance(boolean animate){
        motion.settle();
        View previous=screenRoot;
        // The new theme spreads from the sun/moon button over a snapshot of the old screen.
        AuroraMotion.Reveal reveal=animate&&appShell!=null?motion.captureTheme(appShell,themeToggle):null;
        boolean oldDark=palette!=null&&palette.dark;
        AuroraTheme.applyThemeResource(this);updatePalette();AuroraTheme.applyWindow(this);
        if(auth!=null&&content!=null)render();
        for(android.app.Dialog dialog:new ArrayList<>(accountDialogs))if(dialog.isShowing())styleDialog(dialog);
        if(animate&&oldDark!=palette.dark&&previous!=screenRoot){
            if(reveal!=null)motion.revealTheme(appShell,reveal);
            else if(appShell!=null)motion.switchTheme(appShell,previous);
        }
        if(reveal!=null)reveal.release();
    }
    private void setAppearance(String mode){AuroraTheme.setMode(this,mode);applyAppearance(true);}
    private void showAccountDialog(android.app.Dialog dialog){motion.configure(dialog.getWindow());dialog.show();accountDialogs.removeIf(previous -> !previous.isShowing());if(!accountDialogs.contains(dialog))accountDialogs.add(dialog);styleDialog(dialog);}
    private void showFormDialog(AlertDialog dialog){showAccountDialog(dialog);Window window=dialog.getWindow();if(window!=null){window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT);window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);}}
    private void styleDialog(android.app.Dialog dialog){
        Window window=dialog.getWindow();if(window==null)return;I18n.translateTree(window.getDecorView());window.setBackgroundDrawable(new ColorDrawable(palette.card));window.setStatusBarColor(PAGE);window.setNavigationBarColor(palette.card);int lightFlags=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;int flags=window.getDecorView().getSystemUiVisibility();window.getDecorView().setSystemUiVisibility(palette.dark?flags&~lightFlags:flags|lightFlags);styleDialogView(window.getDecorView());
        if(dialog instanceof AlertDialog){AlertDialog alert=(AlertDialog)dialog;for(int id:new int[]{AlertDialog.BUTTON_POSITIVE,AlertDialog.BUTTON_NEGATIVE,AlertDialog.BUTTON_NEUTRAL}){Button b=alert.getButton(id);if(b!=null){motion.press(b);b.setTextColor(PURPLE);b.setMinHeight(dp(48));b.setMinimumHeight(dp(48));}}}
    }
    private void styleDialogView(View view){
        if(view instanceof DatePicker)return;
        Object role=view.getTag();
        if("aurora.purchasePage".equals(role))view.setBackgroundColor(PAGE);
        if("aurora.purchaseRow".equals(role))view.setBackground(referenceSurface(16));
        if("aurora.purchaseGlyph".equals(role) && view instanceof AuroraIconView)((AuroraIconView)view).setIconColor(PURPLE);
        if(view instanceof EditText){EditText field=(EditText)view;field.setTextColor(INK);field.setHintTextColor(MUTED);if(!"aurora.purchaseField".equals(role))field.setBackground(interactiveSurface(palette.raised,palette.raised,LINE));}
        else if(view instanceof Button){Button button=(Button)view;boolean primary="aurora.primary".equals(role);button.setTextColor(primary?palette.primaryText:INK);if(primary)button.setBackground(primarySurface());else if("aurora.button".equals(role))button.setBackground(interactiveSurface(palette.card,palette.card,LINE));}
        else if(view instanceof TextView){TextView label=(TextView)view;int old=label.getCurrentTextColor();if("aurora.negative".equals(role)||old==0xffc84d62)label.setTextColor(balancesHidden?MUTED:NEGATIVE);else if("aurora.positive".equals(role)||old==0xff258665)label.setTextColor(balancesHidden?MUTED:POSITIVE);else if("aurora.muted".equals(role))label.setTextColor(MUTED);else if("aurora.accent".equals(role))label.setTextColor(PURPLE);else label.setTextColor(INK);}
        if(view instanceof ViewGroup){ViewGroup parent=(ViewGroup)view;for(int i=0;i<parent.getChildCount();i++)styleDialogView(parent.getChildAt(i));}
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private GradientDrawable background(int color){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(14));return d;}
    private TextView text(String value,int size,int color,boolean bold){TextView v=new LocalizedTextView(this);v.setText(value);v.setTextSize(size);v.setIncludeFontPadding(false);int resolved=color==0xffc84d62?NEGATIVE:color==0xff258665?POSITIVE:color;v.setTextColor(balancesHidden&&(resolved==POSITIVE||resolved==NEGATIVE)?MUTED:resolved);v.setTag(resolved==POSITIVE?"aurora.positive":resolved==NEGATIVE?"aurora.negative":resolved==MUTED?"aurora.muted":resolved==PURPLE?"aurora.accent":"aurora.text");applyType(v,size,bold);return v;}
    /** Vogue typography: Cormorant Garamond for headings and large figures, Manrope for the interface. */
    private void applyType(TextView v,float size,boolean bold){
        if(size>=20){v.setFontFeatureSettings("lnum");v.setTypeface(VogueTheme.weighted(VogueTheme.display(this),bold?600:500));v.setTextSize(Math.round(size*1.25f));v.setLetterSpacing(-0.01f);}
        else{v.setFontFeatureSettings(VogueTheme.TABULAR);v.setTypeface(VogueTheme.weighted(VogueTheme.body(this),bold?600:400));}
    }
    private void addText(LinearLayout parent,String value,int size,int color,boolean bold){TextView t=text(value,size,color,bold);t.setPadding(0,dp(5),0,dp(5));parent.addView(t);}
    private FrameLayout coinIcon(Portfolio.Asset asset,int size){
        FrameLayout badge=new FrameLayout(this);GradientDrawable disc=new GradientDrawable();disc.setShape(GradientDrawable.OVAL);disc.setColor(palette.raised);badge.setBackground(disc);badge.setClipToOutline(true);
        badge.setLayoutParams(new LinearLayout.LayoutParams(dp(size),dp(size)));
        ImageView image=new ImageView(this);image.setScaleType(ImageView.ScaleType.FIT_CENTER);image.setContentDescription("Логотип "+asset.name);
        TextView fallback=text(asset.glyph,Math.max(16,size/2),PURPLE,true);fallback.setGravity(Gravity.CENTER);fallback.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        badge.addView(image,new FrameLayout.LayoutParams(-1,-1));badge.addView(fallback,new FrameLayout.LayoutParams(-1,-1));
        logos.bind(image,fallback,asset.id,asset.glyph);return badge;
    }
    private LinearLayout assetRow(Portfolio.Asset asset,int size,boolean showId){return assetRow(asset,size,showId,0);}
    private LinearLayout assetRow(Portfolio.Asset asset,int size,boolean showId,int position){
        LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.HORIZONTAL);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(0,dp(6),0,dp(6));
        row.addView(coinIcon(asset,size>=22?44:36));
        TextView title=text((position>0?position+". ":"")+asset.name+" · "+asset.symbol+(showId?"\nID: "+asset.id:""),size,INK,true);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.setMargins(dp(12),0,0,0);row.addView(title,lp);return row;
    }
    private void addAssetTitle(LinearLayout parent,Portfolio.Asset asset,int size){parent.addView(assetRow(asset,size,false));}
    private GradientDrawable lightSurface(int from,int to,int stroke,int radius){GradientDrawable shape=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{from,to});shape.setCornerRadius(dp(Math.min(radius,14)));if(stroke!=0)shape.setStroke(Math.max(1,Math.round(getResources().getDisplayMetrics().density*.75f)),stroke);return shape;}
    private StateListDrawable interactiveSurface(int from,int to,int stroke){
        StateListDrawable states=new StateListDrawable();states.addState(new int[]{-android.R.attr.state_enabled},lightSurface(palette.raised,palette.raised,LINE,16));states.addState(new int[]{android.R.attr.state_pressed},lightSurface(palette.raised,palette.raised,PURPLE,16));states.addState(new int[]{android.R.attr.state_focused},lightSurface(from,to,PURPLE,16));states.addState(new int[]{},lightSurface(from,to,stroke,16));return states;
    }
    // A 6% black overlay on the exact light primary gradient keeps small white labels above 4.5:1.
    private int primaryFill(int color){return color;}
    private StateListDrawable primarySurface(){StateListDrawable states=new StateListDrawable();states.addState(new int[]{-android.R.attr.state_enabled},lightSurface(palette.raised,palette.raised,LINE,16));states.addState(new int[]{android.R.attr.state_pressed},lightSurface(palette.primaryPressed,palette.primaryPressed,0,14));states.addState(new int[]{android.R.attr.state_focused},lightSurface(primaryFill(palette.primaryStart),primaryFill(palette.primaryEnd),PURPLE,16));states.addState(new int[]{},lightSurface(primaryFill(palette.primaryStart),primaryFill(palette.primaryEnd),0,16));return states;}
    private Button styledButton(String title,Runnable action,int kind,boolean active){
        Button b=new Button(this);b.setText(title);b.setAllCaps(false);b.setTextSize(14);b.setTypeface(VogueTheme.weighted(VogueTheme.body(this),600));b.setLetterSpacing(0.02f);b.setStateListAnimator(null);b.setMinHeight(dp(48));b.setMinimumHeight(dp(48));b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(dp(14),dp(10),dp(14),dp(10));b.setBackgroundTintList(null);
        boolean filled=kind==1||active;int fill=palette.card;b.setTextColor(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{}},new int[]{MUTED,filled?palette.primaryText:INK}));
        b.setTag(filled?"aurora.primary":"aurora.button");b.setBackground(filled?primarySurface():kind==2?interactiveSurface(palette.goldSoft,palette.goldSoft,0):interactiveSurface(palette.background,palette.background,LINE));b.setElevation(0);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,dp(4),0,dp(4));b.setLayoutParams(lp);motion.press(b);b.setOnClickListener(v->action.run());return b;
    }
    private Button button(String title,Runnable action){return styledButton(title,action,0,false);}
    private Button primaryButton(String title,Runnable action){return styledButton(title,action,1,false);}
    private Button tealButton(String title,Runnable action){return styledButton(title,action,2,false);}
    private Button selectionButton(String title,boolean active,Runnable action){return styledButton(title,action,0,active);}
    private LinearLayout card(){return card(content);}
    private LinearLayout card(LinearLayout parent){LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(16),dp(16),dp(16),dp(16));box.setBackground(lightSurface(palette.card,palette.card,LINE,12));box.setElevation(0);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,dp(12),0,0);parent.addView(box,lp);return box;}
    private StateListDrawable tableRowSurface(int normal){return interactiveSurface(normal,normal,0);}
    private AuroraIconView icon(String name,String description,Runnable action){AuroraIconView v=new AuroraIconView(this,name,PURPLE);v.setContentDescription(description);StateListDrawable iconStates=new StateListDrawable();iconStates.addState(new int[]{android.R.attr.state_pressed},lightSurface(palette.raised,palette.raised,0,24));iconStates.addState(new int[]{},new ColorDrawable(0));v.setBackground(iconStates);motion.press(v);v.setOnClickListener(view->action.run());return v;}
    private void addIcon(LinearLayout parent,String name,String description,Runnable action){parent.addView(icon(name,description,action),new LinearLayout.LayoutParams(dp(48),dp(48)));}
    private void divider(LinearLayout parent){View line=new View(this);line.setBackgroundColor(LINE);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(1));lp.setMargins(0,dp(6),0,dp(6));parent.addView(line,lp);}
    private LinearLayout horizontal(){LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.HORIZONTAL);row.setGravity(Gravity.CENTER_VERTICAL);return row;}
    private void metric(LinearLayout parent,String label,String value,int color){LinearLayout column=new LinearLayout(this);column.setOrientation(LinearLayout.VERTICAL);column.setPadding(dp(5),dp(6),dp(5),dp(6));addText(column,label,11,MUTED,false);addText(column,value,15,color,true);parent.addView(column,new LinearLayout.LayoutParams(0,-2,1));}
    private void metricPair(LinearLayout panel,String leftLabel,String left,String rightLabel,String right){LinearLayout row=horizontal();metric(row,leftLabel,left,INK);metric(row,rightLabel,right,INK);panel.addView(row);}
    private boolean sparklineAvailable(List<BalanceHistory.Record> records){if(balancesHidden||records==null||records.size()<2)return false;long first=records.get(0).at/86400000L;for(BalanceHistory.Record record:records)if(record.at/86400000L!=first)return true;return false;}
    private boolean isPortfolioHome(){return selectedCoinId==null&&assetHistoryCoin==null&&"portfolio".equals(selectedSection);}
    private void addBrand(){
        LinearLayout brand=horizontal();if(false){ImageView logo=new ImageView(this);logo.setImageResource(R.drawable.ic_coinfolio);logo.setScaleType(ImageView.ScaleType.FIT_CENTER);logo.setContentDescription("Логотип Coinfolio");logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);LinearLayout.LayoutParams logoParams=new LinearLayout.LayoutParams(dp(32),dp(32));logoParams.setMargins(0,0,dp(8),0);brand.addView(logo,logoParams);}TextView title=text("Coinfolio",23,INK,false);title.setTypeface(VogueTheme.logo(this));title.setTextSize(27);title.setLetterSpacing(0f);brand.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        AuroraIconView toggle=icon(palette.dark?"sun":"moon",palette.dark?"Включить светлую тему":"Включить тёмную тему",()->{AuroraTheme.toggle(this);applyAppearance(true);});brand.addView(toggle,new LinearLayout.LayoutParams(dp(48),dp(48)));themeToggle=toggle;
        // Search belongs to the asset list; pages like «Анализ портфеля» have nothing to search.
        boolean page="today".equals(selectedSection)||"insights".equals(selectedSection)||"exchanges".equals(selectedSection)||"other".equals(selectedSection);
        if(auth!=null&&auth.getCurrentUser()!=null){if(!page)addIcon(brand,"search","Поиск активов",()->{selectedSection="portfolio";selectedCoinId=null;assetHistoryCoin=null;searchVisible=!searchVisible;render();if(searchVisible&&portfolioSearch!=null)portfolioSearch.requestFocus();});if(!page)addIcon(brand,"more","Действия портфеля",this::showOverflow);if(!isPortfolioHome())brand.addView(new EyeControlView(),new LinearLayout.LayoutParams(dp(48),dp(48)));}content.addView(brand);
    }
    private void showOverflow(){final String uid=activeUid;final long generation=accountGeneration;accountDialogBuilder().setTitle("Портфель").setItems(new String[]{"История портфеля","Обновить цены","Экспорт в Excel","Экспорт JSON","Импорт JSON","Настройки"},(d,index)->{if(!sameSession(uid,generation))return;if(index==0)openHistory();else if(index==1)refreshQuotes(true);else if(index==2)exportExcel();else if(index==3)exportFile();else if(index==4)importFile();else navigate("settings");}).setNegativeButton("Закрыть",null).show();}
    private void addMountainHeader(String title,String subtitle){FrameLayout frame=new FrameLayout(this);frame.addView(new LivingArtView(this,LivingArt.pick(this,"welcome",null,palette.dark),true),new FrameLayout.LayoutParams(-1,-1));LinearLayout caption=new LinearLayout(this);caption.setOrientation(LinearLayout.VERTICAL);caption.setPadding(dp(14),dp(12),dp(12),0);if(!title.isEmpty()){addText(caption,title,18,INK,true);addText(caption,subtitle,12,MUTED,false);frame.addView(caption,new FrameLayout.LayoutParams(-1,-2));}LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(128));lp.setMargins(0,dp(4),0,0);content.addView(frame,lp);}

    private void addMountainFooter() {
        // Fill the unused lower screen when the list is short, then blend into page color.
        View spacer = new View(this);
        content.addView(spacer, new LinearLayout.LayoutParams(-1, 0, 1));

    }

    private GradientDrawable referenceSurface(int radius) {
        return lightSurface(palette.card, palette.card, LINE, 12);
    }

    private LinearLayout referencePanel(LinearLayout parent, int padding, int marginTop) {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(padding), dp(padding), dp(padding), dp(padding));
        panel.setBackground(referenceSurface(17));
        panel.setElevation(0);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(marginTop);
        parent.addView(panel, params);
        return panel;
    }

    private void referenceTabs(LinearLayout parent, String[] labels, int selected,
                               java.util.function.IntConsumer onSelect) {
        LinearLayout rail = horizontal();
        rail.setPadding(dp(2), dp(2), dp(2), dp(2));
        rail.setBackground(referenceSurface(25));
        for (int i = 0; i < labels.length; i++) {
            int index = i;
            boolean active = i == selected;
            TextView tab = text(labels[i], 13, active ? palette.primaryText : INK, true);
            tab.setMinHeight(dp(44));
            tab.setGravity(Gravity.CENTER);
            tab.setPadding(dp(4), 0, dp(4), 0);
            if (active) {
                tab.setBackground(lightSurface(primaryFill(palette.primaryStart),
                        primaryFill(palette.primaryEnd), 0, 22));
                tab.setElevation(dp(palette.dark ? 1 : 2));
            }
            tab.setSelected(active);
            tab.setFocusable(true);
            motion.press(tab);
            tab.setOnClickListener(v -> onSelect.accept(index));
            rail.addView(tab, new LinearLayout.LayoutParams(0, -2, 1));
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(8);
        parent.addView(rail, params);
    }
    private String money(double value) {
        return balancesHidden ? PRIVATE_VALUE : formatMoney(value);
    }

    private static String formatMoney(double value) { return Formats.money(value); }
    private String unitPrice(Double quote) {
        if (balancesHidden) return PRIVATE_VALUE;
        if (quote == null || !Double.isFinite(quote) || quote <= 0) return "—";
        if (quote >= .01) return Formats.price(quote);
        java.math.BigDecimal precise = java.math.BigDecimal.valueOf(quote)
                .round(new java.math.MathContext(4)).stripTrailingZeros();
        String value = precise.toPlainString();
        return "$" + (value.length() <= 12 ? value : precise.toEngineeringString());
    }
    private String quantity(double n){if(balancesHidden)return PRIVATE_VALUE;return Formats.quantity(n);}
    private String signedQuantity(double n){return balancesHidden?PRIVATE_VALUE:(n>0?"+":"")+quantity(n);}
    private String privateMessage(String message){return balancesHidden?"Проверьте данные портфеля. Подробности доступны после показа сумм.":message;}
    private boolean requireRevealed(){if(!balancesHidden)return true;toast("Сначала покажите суммы.");return false;}
    private boolean ledgerReady(){return purchasesLoaded&&assetsLoaded&&operationsLoaded&&purchasesError==null&&assetsError==null&&balanceError==null;}
    private boolean requireLedgerReady(){if(ledgerReady())return true;toast("Дождитесь загрузки портфеля.");return false;}
    private boolean exportReady(){return ledgerReady()&&cloudError==null;}
    private List<Portfolio.Holding> currentHoldings(){if(calculatedHoldings==null)calculatedHoldings=Portfolio.holdings(purchases,balanceOperations);return calculatedHoldings;}
    private Portfolio.Holding holding(String coin){for(Portfolio.Holding h:currentHoldings())if(h.coin.equals(coin))return h;return null;}
    private double currentQuantity(String coin){Portfolio.Holding h=holding(coin);return h==null?0:h.quantity;}
    private Double holdingValue(Portfolio.Holding h){if(!h.balanceValid)return null;if(h.quantity==0)return 0.0;Double quote=quotes.get(h.coin);if(quote==null)return null;double value=quote*h.quantity;return Double.isFinite(value)?value:null;}
    /** A repair may improve an existing inconsistent balance, but may not deepen any deficit. */
    private void validateBalances(List<Portfolio.Purchase> candidatePurchases,List<Portfolio.BalanceOperation> candidateOperations){
        Map<String,Portfolio.Holding> before=new HashMap<>();for(Portfolio.Holding h:currentHoldings())before.put(h.coin,h);
        for(Portfolio.Holding h:Portfolio.holdings(candidatePurchases,candidateOperations))if(!h.balanceValid){Portfolio.Holding old=before.get(h.coin);if(old==null||old.balanceValid||h.quantity<old.quantity)throw new IllegalArgumentException("Недостаточно "+asset(h.coin).symbol+". После операции остаток: "+quantity(h.quantity)+". Проверьте комиссии и покупки.");}
    }
    private List<Portfolio.Purchase> changedPurchases(Portfolio.Purchase replacement,String deletedId){List<Portfolio.Purchase> result=new ArrayList<>();for(Portfolio.Purchase p:purchases)if(!p.id.equals(deletedId)&&(replacement==null||!p.id.equals(replacement.id)))result.add(p);if(replacement!=null)result.add(replacement);return result;}
    private List<Portfolio.BalanceOperation> changedOperations(Portfolio.BalanceOperation replacement,String deletedId){List<Portfolio.BalanceOperation> result=new ArrayList<>();for(Portfolio.BalanceOperation o:balanceOperations)if(!o.id.equals(deletedId)&&(replacement==null||!o.id.equals(replacement.id)))result.add(o);if(replacement!=null)result.add(replacement);return result;}
    /** A real outlined eye, with a slash only while sums are hidden. No image resource needed. */
    private final class EyeControlView extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final boolean compact;
        EyeControlView(){this(false);}
        EyeControlView(boolean compact){super(MainActivity.this);this.compact=compact;setMinimumHeight(dp(48));setMinimumWidth(dp(48));setFocusable(true);setClickable(true);setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf((PURPLE&0x00ffffff)|0x30000000),null,new ColorDrawable(0xff000000)));setContentDescription(balancesHidden?"Показать все суммы":"Скрыть все суммы");motion.press(this);setOnClickListener(v->{motion.settle();lastPortfolioAmount=null;balancesHidden=!balancesHidden;if(balancesHidden){cancelHistoryDownload();for(android.app.Dialog dialog:accountDialogs)dialog.dismiss();accountDialogs.clear();}getPreferences(MODE_PRIVATE).edit().putBoolean("balancesHidden",balancesHidden).apply();render();});}
        @Override protected void onDraw(Canvas canvas){super.onDraw(canvas);float cx=getWidth()/2f,cy=getHeight()/2f;float w=iconDp(compact?9:13),h=iconDp(compact?5.5f:8);paint.setColor(PURPLE);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(iconDp(2));Path outline=new Path();outline.moveTo(cx-w,cy);outline.cubicTo(cx-w/2,cy-h,cx+w/2,cy-h,cx+w,cy);outline.cubicTo(cx+w/2,cy+h,cx-w/2,cy+h,cx-w,cy);canvas.drawPath(outline,paint);canvas.drawCircle(cx,cy,iconDp(compact?2.3f:3.6f),paint);if(balancesHidden)canvas.drawLine(cx-w-1,cy-h-1,cx+w+1,cy+h+1,paint);}
        private float iconDp(float n){return n*getResources().getDisplayMetrics().density;}
    }
    private void addBalanceControl(LinearLayout hero) {
        PortfolioAnalytics.Snapshot snapshot = null;
        if (ledgerReady()) try {
            snapshot = analyticsSnapshot();
        } catch (IllegalArgumentException ignored) {}
        Double pnl = snapshot == null ? null : snapshot.totalProfit;
        Double change = snapshot != null && snapshot.complete && snapshot.invested > 0
                ? pnl / snapshot.invested * 100 : null;
        int resultColor = pnl == null ? MUTED : pnl < 0 ? NEGATIVE : POSITIVE;
        String amount = balancesHidden ? PRIVATE_VALUE : snapshot == null ? "Загрузка…"
                : snapshot.complete ? money(snapshot.totalValue) : "Нет полной оценки";

        LinearLayout balancePanel = referencePanel(hero, 0, 0);
        balancePanel.setPadding(0, dp(4), 0, dp(4));
        balancePanel.setElevation(0);
        balancePanel.setBackground(null);
        LinearLayout balanceRow = horizontal();
        LinearLayout values = new LinearLayout(this);
        values.setOrientation(LinearLayout.VERTICAL);
        LinearLayout label = horizontal();
        label.addView(overline("Стоимость портфеля"));
        TextView unit = overline(Formats.getCurrency() + " ▾");
        unit.setTextColor(PURPLE);
        unit.setPadding(dp(10), dp(6), dp(10), dp(6));
        unit.setContentDescription("Валюта отображения: " + Formats.getCurrency() + ". Сменить");
        unit.setFocusable(true);
        motion.press(unit);
        unit.setOnClickListener(v -> {
            int next = (java.util.Arrays.asList(Formats.CURRENCIES).indexOf(Formats.getCurrency()) + 1) % Formats.CURRENCIES.length;
            v.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
            setDisplayCurrency(Formats.CURRENCIES[next]);
        });
        label.addView(unit);
        values.addView(label);
        TextView balance = text(amount, snapshot != null && !snapshot.complete && !balancesHidden ? 19 : 37, INK, false);
        balance.setMinHeight(dp(60));
        balance.setGravity(Gravity.CENTER_VERTICAL);
        balance.setFocusable(true);
        balance.setContentDescription(balancesHidden ? "Стоимость портфеля скрыта. Открыть историю стоимости"
                : amount + ". Открыть историю стоимости");
        motion.press(balance);
        balance.setOnClickListener(v -> openHistory());
        if(!balancesHidden && snapshot!=null && snapshot.complete){
            long now=android.os.SystemClock.uptimeMillis();
            if(firstHomeAmount){
                firstHomeAmount=false;
                motion.enter(balance,4,255);
            }else if(lastPortfolioAmount!=null&&!amount.equals(lastPortfolioAmount)&&now-lastAmountEffect>=400){
                motion.updateAmount(balance);
                lastAmountEffect=now;
            }
            lastPortfolioAmount=amount;
        }else lastPortfolioAmount=null;
        LinearLayout amountLine = horizontal();
        balance.setAutoSizeTextTypeUniformWithConfiguration(20, 46, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        balance.setSingleLine(true);
        amountLine.addView(balance, new LinearLayout.LayoutParams(0, dp(62), 1));
        amountLine.addView(new EyeControlView(true), new LinearLayout.LayoutParams(dp(48), dp(48)));
        values.addView(amountLine);
        LinearLayout resultLine = horizontal();
        TextView pill = text((pnl == null ? "" : pnl < 0 ? "↘ " : "↗ ") + signedPercent(change), 13, resultColor, true);
        pill.setPadding(dp(10), dp(4), dp(10), dp(4));
        if (pnl != null && !balancesHidden) pill.setBackground(lightSurface(pnl < 0 ? palette.dangerBackground : palette.successBackground,
                pnl < 0 ? palette.dangerBackground : palette.successBackground, 0, 14));
        resultLine.addView(pill);
        TextView absolute = text(signedMoney(pnl) + " за всё время", 13, MUTED, false);
        absolute.setPadding(dp(10), 0, 0, 0);
        resultLine.addView(absolute);
        values.addView(resultLine);
        balanceRow.addView(values, new LinearLayout.LayoutParams(0, -2, 1));
        if (false) {
            int lineColor = palette.dark && pnl != null && pnl < 0 ? palette.negative : palette.chartLine;
            AuroraSparklineView chart = new AuroraSparklineView(this, historyRecords, lineColor, true);
            LinearLayout.LayoutParams chartParams = new LinearLayout.LayoutParams(dp(100), dp(70));
            chartParams.gravity = Gravity.BOTTOM;
            chartParams.leftMargin = dp(4);
            balanceRow.addView(chart, chartParams);
        }
        balancePanel.addView(balanceRow);
        if (snapshot != null && !snapshot.invalidBalances.isEmpty())
            addText(balancePanel, "Отрицательный остаток. Проверьте операции.", 12, NEGATIVE, false);

        LinearLayout metrics = horizontal();
        metrics.setBaselineAligned(false);
        metrics.setGravity(Gravity.FILL_VERTICAL);
        addPortfolioMetric(metrics, "coins", "Инвестировано", snapshot == null ? "—" : money(snapshot.invested), INK);
        addPortfolioMetric(metrics, "chart", "Результат", signedMoney(pnl), resultColor);
        addPortfolioMetric(metrics, "fee", "Доходность", signedPercent(change), resultColor);
        LinearLayout.LayoutParams metricsParams = new LinearLayout.LayoutParams(-1, -2);
        metricsParams.topMargin = dp(14);
        hairline(content);
        content.addView(metrics, metricsParams);
        hairline(content);
    }

    private void openHistory(){assetHistoryCoin=null;selectedCoinId=null;selectedSection="history";render();}
    private AssetHistoryState historyForAsset(String coin){
        if(activeUid==null||!Portfolio.validCoinId(coin))return null;
        AssetHistoryState saved=assetHistories.get(coin);
        if(saved==null){saved=new AssetHistoryState(BalanceHistoryStore.forAsset(getApplicationContext(),storeKey(activeUid),coin));assetHistories.put(coin,saved);
            final AssetHistoryState state = saved;
            final List<BalanceHistory.Record> initialRecords = state.records;
            String uid = activeUid;
            long generation = accountGeneration;
            historyIo.execute(() -> {
                BalanceHistoryStore.LoadResult loaded = state.store.load();
                handler.post(() -> {
                    if (!sameSession(uid,generation) || state != assetHistories.get(coin) || state.records != initialRecords) return;
                    state.records = loaded.records;
                    state.warning = loaded.warning;
                    if (!loaded.records.isEmpty() || loaded.warning != null) observationsChanged();
                });
            });
        }
        return saved;
    }
    private void openAssetHistory(String coin){if(Portfolio.validCoinId(coin)&&activeUid!=null)openAsset(coin);}
    private void renderHistory(){
        LinearLayout panel=card();
        addAutomaticChart(panel,null);
        if(historyWarning!=null){
            addText(panel,"Ошибка локальной истории. Запись приостановлена.",14,NEGATIVE,false);
            panel.addView(button("Начать историю заново",this::confirmClearHistory));
        }
        addHistoryRefresh(panel);
    }
    private String historyTime(long at){java.text.SimpleDateFormat format=I18n.getEnglish()?new java.text.SimpleDateFormat("d MMM yyyy HH:mm 'UTC'",Locale.ENGLISH):new java.text.SimpleDateFormat("dd.MM.yyyy HH:mm 'UTC'",Locale.ROOT);format.setTimeZone(TimeZone.getTimeZone("UTC"));return format.format(new Date(at));}
    private void confirmClearHistory(){
        final String uid=activeUid;final long generation=accountGeneration;final BalanceHistoryStore store=historyStore;if(store==null)return;
        accountDialogBuilder().setTitle("Начать историю заново?").setMessage("Локальная история будет удалена безвозвратно. Покупки, комиссии и облачные данные сохранятся.").setNegativeButton("Отмена",null).setPositiveButton("Начать заново",(d,w)->{if(!sameSession(uid,generation)||store!=historyStore)return;submitHistoryWrites(Collections.singletonList(new HistoryWrite(null,store,null,null)));}).show();
    }
    private void renderAssetHistory(String coin){
        AssetHistoryState saved=historyForAsset(coin);
        if(saved==null)return;
        LinearLayout panel=card();
        addAutomaticChart(panel,coin);
        if(saved.warning!=null){
            addText(panel,"Ошибка истории актива. Запись приостановлена.",14,NEGATIVE,false);
            panel.addView(button("Начать историю актива заново",()->confirmClearAssetHistory(coin)));
        }
        addHistoryRefresh(panel);
    }

    private void addHistoryRefresh(LinearLayout panel){
        priceStatus=text("",12,MUTED,false);
        panel.addView(priceStatus);
        updatePriceStatus();
        priceButton=tealButton("↻ Обновить цены и историю",()->{
            refreshQuotes(true);
            if(historyStatus!=AutomaticHistory.Status.LIMIT || chartClock.getAsLong()>=historyRetryAt){
                downloadedHistoryKey=null;
                requestAutomaticHistory();
                render();
            }
        });
        priceButton.setEnabled(!priceBusy);
        panel.addView(priceButton);
    }
    private void confirmClearAssetHistory(String coin){
        final String uid=activeUid;final long generation=accountGeneration;final AssetHistoryState saved=historyForAsset(coin);if(saved==null)return;
        Portfolio.Asset definition=asset(coin);
        accountDialogBuilder().setTitle("Начать историю актива заново?").setMessage("История "+definition.name+" ("+definition.symbol+") будет удалена безвозвратно. Покупки, комиссии и остальные истории сохранятся.").setNegativeButton("Отмена",null).setPositiveButton("Начать заново",(d,w)->{if(!sameSession(uid,generation)||assetHistories.get(coin)!=saved)return;submitHistoryWrites(Collections.singletonList(new HistoryWrite(saved,saved.store,null,coin)));}).show();
    }
    private boolean historyLedgerConfirmed(){return ledgerReady()&&!fromCache&&!assetsFromCache&&!operationsFromCache&&!pendingWrites&&!assetsPendingWrites&&!operationsPendingWrites&&outstanding==0&&cloudError==null;}
    private final Runnable historyUi = this::requestRender;
    private boolean displaysValuation() {
        return !"settings".equals(selectedSection) && !"purchases".equals(selectedSection);
    }
    private void observationsChanged() {
        observationsRevision++;
        if(scopeInView==null)return;
        handler.removeCallbacks(historyUi);
        handler.postDelayed(historyUi, 32);
    }

    private static final class HistoryWrite {
        final AssetHistoryState asset;
        final BalanceHistoryStore store;
        BalanceHistory.Record record;
        final List<Portfolio.Holding> holdings;
        final String coin;
        BalanceHistoryStore.SaveResult result;
        HistoryWrite(AssetHistoryState asset, BalanceHistoryStore store, BalanceHistory.Record record,String coin) {
            this(asset,store,record,coin,Collections.emptyList());
        }
        HistoryWrite(AssetHistoryState asset,BalanceHistoryStore store,BalanceHistory.Record record,
                     String coin,List<Portfolio.Holding> holdings){
            this.asset=asset;this.store=store;this.record=record;this.coin=coin;this.holdings=holdings;
        }
    }

    /** Capture validated values on the UI thread. Serialize commits and explicit clears in submission order. */
    private void saveFreshHistory(Map<String, Double> fresh, Set<String> requested, long at) {
        if (!historyLedgerConfirmed()) return;
        PortfolioAnalytics.Snapshot snapshot = analyticsSnapshot();
        List<HistoryWrite> writes = new ArrayList<>();
        for (PortfolioAnalytics.Row row : snapshot.rows) {
            Portfolio.Holding h = row.holding;
            if (!requested.contains(row.coin) || !h.balanceValid || !Double.isFinite(h.quantity)
                    || h.quantity < 0 || !Double.isFinite(h.cost) || h.cost < 0
                    || row.value == null || !Double.isFinite(row.value) || row.value < 0
                    || row.invested == null || Double.compare(h.cost,row.invested) != 0) continue;
            Double quote = fresh.get(row.coin);
            if (h.quantity == 0 ? row.value != 0 : quote == null || quote <= 0
                    || Double.compare(quote * h.quantity, row.value) != 0) continue;
            AssetHistoryState state = historyForAsset(row.coin);
            if (state != null && state.warning == null) writes.add(new HistoryWrite(state, state.store,
                    new BalanceHistory.Record(at, row.value, row.invested),row.coin,Collections.singletonList(h)));
        }
        if (priceError == null && historyStore != null && historyWarning == null && snapshot.complete
                && snapshot.totalValue != null && Double.isFinite(snapshot.totalValue) && snapshot.totalValue >= 0
                && Double.isFinite(snapshot.invested) && snapshot.invested >= 0){
            List<Portfolio.Holding> holdings=new ArrayList<>();
            for(PortfolioAnalytics.Row row:snapshot.rows)holdings.add(row.holding);
            writes.add(new HistoryWrite(null,historyStore,new BalanceHistory.Record(at,snapshot.totalValue,snapshot.invested),null,holdings));
        }
        if (!writes.isEmpty()) submitHistoryWrites(writes);
    }

    private void submitHistoryWrites(List<HistoryWrite> writes) {
        String uid = activeUid;
        long generation = accountGeneration;
        String account=backups==null?null:backups.account;
        historyIo.execute(() -> {
            for (HistoryWrite write : writes){
                if(write.record!=null){
                    BalanceHistory.Record record=write.record;
                    write.record=new BalanceHistory.Record(record.at,record.totalValue,record.invested,
                            BalanceHistory.composition(write.holdings));
                }
                write.result=write.record==null?write.store.clear():write.store.append(write.record);
            }
            if(account!=null)try(HistoryQuoteStore store=new HistoryQuoteStore(getApplicationContext(),account)){
                for(HistoryWrite write:writes)if(write.result.success){
                    if(write.record==null)store.clearObservations(write.coin);
                    else store.saveObservation(write.coin,write.record);
                }
            }catch(RuntimeException failure){
                android.util.Log.w("AuroraHistory","Local intraday recording unavailable",failure);
            }
            handler.post(() -> {
                if (!sameSession(uid,generation)) return;
                for (HistoryWrite write : writes) {
                    BalanceHistoryStore.SaveResult result = write.result;
                    if (write.asset == null) {
                        historyRecords = result.records;
                        historySaveError = historyWarning = result.error;
                    } else {
                        write.asset.records = result.records;
                        write.asset.saveError = write.asset.warning = result.error;
                    }
                }
                observationsChanged();
            });
        });
    }

    private void attachScreen(FirebaseUser user,View previous) {
        if(appShell==null){
            appShell=new LinearLayout(this);
            appShell.setOrientation(LinearLayout.VERTICAL);
            appShell.setOnApplyWindowInsetsListener((view,insets)->{
                view.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
                return insets;
            });
            bottomNavigation=new AuroraBottomNavigation(this,motion,this::navigate,this::addPurchaseFromNavigation);
            LinearLayout.LayoutParams navigationSize=new LinearLayout.LayoutParams(-1,dp(66));
            navigationSize.setMargins(dp(12),dp(3),dp(12),dp(6));
            appShell.addView(bottomNavigation,navigationSize);
            setContentView(appShell);
            appShell.requestApplyInsets();
        }
        appShell.setBackgroundColor(PAGE);
        if(previous!=null)appShell.removeView(previous);
        appShell.addView(screenRoot,0,new LinearLayout.LayoutParams(-1,0,1));
        boolean mainTab=selectedCoinId==null&&assetHistoryCoin==null&&AuroraBottomNavigation.isTab(selectedSection);
        boolean history=assetHistoryCoin!=null||"history".equals(selectedSection)||"today".equals(selectedSection)||"insights".equals(selectedSection)||"exchanges".equals(selectedSection)||"other".equals(selectedSection);
        bottomNavigation.setVisibility(user!=null&&(mainTab||history)?View.VISIBLE:View.GONE);
        bottomNavigation.update(palette,mainTab?selectedSection:history?"portfolio":null);
    }

    private void rememberTabPosition() {
        if(!renderedTabReady||lastRenderedCoin!=null||lastRenderedAssetHistoryCoin!=null
                ||!AuroraBottomNavigation.isTab(lastRenderedSection)||scroll==null)return;
        if((rowsList!=null&&rowsList==pendingListRestore)||(rowsList==null&&scroll==pendingScrollRestore)){
            if(pendingTabPosition!=null)tabPositions.putIntArray(lastRenderedSection,pendingTabPosition);
            return;
        }
        if(rowsList!=null&&rowsList.getChildAt(0)!=null){
            tabPositions.putIntArray(lastRenderedSection,new int[]{rowsList.getFirstVisiblePosition(),
                    rowsList.getChildAt(0).getTop(),0});
        }else if(rowsList==null&&scroll.isLaidOut()) {
            tabPositions.putIntArray(lastRenderedSection,new int[]{0,0,scroll.getScrollY()});
        }
    }

    private void restorePosition(int[] position) {
        pendingListRestore=null;pendingScrollRestore=null;pendingTabPosition=null;
        if(rowsList!=null){
            ListView target=rowsList;
            pendingListRestore=target;pendingTabPosition=position;
            target.setSelectionFromTop(Math.min(position[0],Math.max(0,target.getCount()-1)),position[1]);
            AuroraMotion.beforeDraw(target,()->{
                if(pendingListRestore==target){pendingListRestore=null;pendingTabPosition=null;}
            });
        }else{
            ScrollView target=scroll;
            pendingScrollRestore=target;pendingTabPosition=position;
            AuroraMotion.beforeDraw(target,()->{
                if(pendingScrollRestore==target){target.scrollTo(0,position[2]);pendingScrollRestore=null;pendingTabPosition=null;}
            });
        }
    }

    private void render(){
        if(isFinishing()||isDestroyed())return;
        motion.beforeReplace();
        outgoingChart=displayedChart;outgoingChartKey=displayedChartKey;
        displayedChart=null;displayedChartKey=null;
        updatePalette();
        boolean restoreSearchFocus=portfolioSearch!=null&&portfolioSearch.hasFocus();int searchCursor=portfolioSearch==null?0:portfolioSearch.getSelectionStart();
        rememberTabPosition();
        priceStatus=null;priceButton=null;cloudStatus=null;portfolioRows=null;portfolioSearch=null;scopeInView=null;historyProgressLabel=null;updateHistoryInputs();
        boolean samePage = Objects.equals(lastRenderedCoin,selectedCoinId) && Objects.equals(lastRenderedSection,selectedSection)
                && Objects.equals(lastRenderedAssetHistoryCoin,assetHistoryCoin);
        boolean pageMotion=!samePage&&screenRoot!=null&&auth.getCurrentUser()!=null;
        if(pageMotion)motion.finishTheme();
        boolean mainTab=selectedCoinId==null&&assetHistoryCoin==null&&AuroraBottomNavigation.isTab(selectedSection);
        int[] position=mainTab?tabPositions.getIntArray(selectedSection):null;
        if(position==null && samePage && scroll!=null){
            if(pendingListRestore==rowsList&&rowsList!=null||pendingScrollRestore==scroll)position=pendingTabPosition;
            else position=new int[]{rowsList!=null?rowsList.getFirstVisiblePosition():0,
                    rowsList!=null&&rowsList.getChildAt(0)!=null?rowsList.getChildAt(0).getTop():0,scroll.getScrollY()};
        }
        if(position==null)position=new int[3];
        View previous=screenRoot;
        rowsList=null;
        lastRenderedCoin=selectedCoinId;lastRenderedSection=selectedSection;lastRenderedAssetHistoryCoin=assetHistoryCoin;
        screenRoot=new LinearLayout(this);screenRoot.setOrientation(LinearLayout.VERTICAL);screenRoot.setBackgroundColor(PAGE);backToolbar=null;backButton=null;
        FirebaseUser user = auth.getCurrentUser();
        boolean keepExistingLayout = user == null || assetHistoryCoin != null
                || (selectedCoinId == null && ("analytics".equals(selectedSection) || "history".equals(selectedSection)
                    || "today".equals(selectedSection) || "insights".equals(selectedSection) || "exchanges".equals(selectedSection) || "other".equals(selectedSection)));
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(PAGE);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int sidePadding = dp(keepExistingLayout ? 16 : 12);
        content.setPadding(sidePadding, dp(keepExistingLayout ? 10 : 4), sidePadding, dp(keepExistingLayout ? 24 : 8));
        scroll.addView(content,new ScrollView.LayoutParams(-1,-2));
        pullPrices = null;
        if (user != null && isPortfolioHome()) {
            pullPrices = new androidx.swiperefreshlayout.widget.SwipeRefreshLayout(this);
            pullPrices.setColorSchemeColors(PURPLE);
            pullPrices.setProgressBackgroundColorSchemeColor(palette.card);
            pullPrices.addView(scroll);
            pullPrices.setOnRefreshListener(() -> { pullPrices.setRefreshing(false); refreshQuotes(true); });
            screenRoot.addView(pullPrices, new LinearLayout.LayoutParams(-1, 0, 1));
        } else screenRoot.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        attachScreen(user,previous);
        renderedTabReady=user!=null&&mainTab&&("settings".equals(selectedSection)||ledgerReady());
        if (keepExistingLayout && !"analytics".equals(selectedSection)) addBrand();
        handler.post(this::resumeFileRequest);
        if(user==null){addMountainHeader("","");LinearLayout intro=card();addText(intro,"Все ваши активы в одном месте",23,INK,true);addText(intro,"Войдите, чтобы открыть личный портфель, покупки и историю стоимости.",14,MUTED,false);intro.addView(primaryButton("Войти через Google",()->startActivityForResult(googleClient().getSignInIntent(),LOGIN)));outgoingChart=null;outgoingChartKey=null;return;}
        if(assetHistoryCoin!=null){addBackHeader("История · "+asset(assetHistoryCoin).symbol);renderAssetHistory(assetHistoryCoin);}
        else if(selectedCoinId!=null){renderAsset(selectedCoinId);}
        else if("analytics".equals(selectedSection)){renderAnalytics();}
        else if("history".equals(selectedSection)){addBackHeader("История портфеля");renderHistory();}
        else if("today".equals(selectedSection)){addBackHeader("Что произошло сегодня");renderToday();}
        else if("insights".equals(selectedSection)){addBackHeader("Анализ портфеля");renderInsights();}
        else if("exchanges".equals(selectedSection)){addBackHeader("Биржи");renderExchanges();}
        else if("other".equals(selectedSection)){addBackHeader("Другие активы");addOtherAssetsSection();}
        else if("purchases".equals(selectedSection)){renderPurchases();}
        else if("settings".equals(selectedSection)){renderSettings();}
        else{renderPortfolio();}
        if (scopeInView==null) {
            cancelHistoryDownload();
            if(chartCalculation!=null)chartCalculation.cancel(true);
            pendingChart=null;
        }
        if(!"settings".equals(selectedSection)&&(purchasesError!=null||assetsError!=null||balanceError!=null||cloudError!=null||pendingWrites||assetsPendingWrites||operationsPendingWrites||outstanding>0||!purchasesLoaded||!assetsLoaded||!operationsLoaded)){cloudStatus=text("",12,MUTED,false);cloudStatus.setPadding(0,dp(12),0,dp(4));content.addView(cloudStatus);updateCloudStatus();if(purchasesError!=null||assetsError!=null||balanceError!=null||cloudError!=null)content.addView(button("Аккаунт и синхронизация",()->navigate("settings")));}
        if(restoreSearchFocus&&portfolioSearch!=null){portfolioSearch.requestFocus();portfolioSearch.setSelection(Math.max(0,Math.min(searchCursor,portfolioSearch.length())));}
        I18n.translateTree(screenRoot);
        if(rowsList!=null)I18n.translateTree(content);  // the list header is not attached yet
        if(pageMotion)motion.navigate(rowsList==null?scroll:rowsList,content.getChildAt(0),backwardMotion?-7:9);
        backwardMotion=false;
        outgoingChart=null;outgoingChartKey=null;
        restorePosition(position);
    }
    private void addBackHeader(String title){LinearLayout row=horizontal();addIcon(row,"back","Назад",this::returnToPreviousScreen);row.addView(text(title,20,INK,true),new LinearLayout.LayoutParams(0,-2,1));content.addView(row);}
    private void renderPortfolio(){
        LinearLayout foreground = new LinearLayout(this);
        foreground.setOrientation(LinearLayout.VERTICAL);
        // A MATCH_PARENT landscape must never determine the scroll header's wrap-content height.
        FrameLayout hero = new FrameLayout(this) {
            @Override protected void onMeasure(int widthSpec,int heightSpec) {
                foreground.measure(widthSpec,MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
                int contentHeight=foreground.getMeasuredHeight();
                super.onMeasure(widthSpec,MeasureSpec.makeMeasureSpec(contentHeight,MeasureSpec.EXACTLY));
            }
        };
        // A full-width picture behind the header (the user's artworks, one set per theme).
        HeroArt.Hero heroArt = HeroArt.pick(this, palette.dark);
        if (heroArt != null) {
            HeroArtView picture = new HeroArtView(this, heroArt, PAGE);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -1);
            // Edge to edge: undo the page's side padding.
            lp.leftMargin = -content.getPaddingLeft(); lp.rightMargin = -content.getPaddingRight(); lp.topMargin = -content.getPaddingTop();
            hero.addView(picture, lp);
            hero.setClipChildren(false);
            content.setClipChildren(false);
            content.setClipToPadding(false);
        }
        hero.addView(foreground, new FrameLayout.LayoutParams(-1, -2));
        content.addView(hero, new LinearLayout.LayoutParams(-1, -2));
        addPortfolioBrand(foreground);
        foreground.addView(new View(this), new LinearLayout.LayoutParams(-1, dp(14)));
        addBalanceControl(foreground);
        // The value chart lives in Аналитика; the home page stays light and quick.
        if(ledgerReady()&&(!purchases.isEmpty()||!balanceOperations.isEmpty()))addTodaySection();
        addOtherAssetsEntry();
        LinearLayout heading=horizontal();
        TextView label=text("Активы",19,INK,false);
        heading.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        addIcon(heading, "search", "Поиск в портфеле", this::togglePortfolioSearch);
        LinearLayout.LayoutParams filterSize=new LinearLayout.LayoutParams(dp(48),dp(48));
        filterSize.setMarginStart(dp(8));
        heading.addView(icon("filter","Сортировка активов",()->accountDialogBuilder().setTitle("Сортировка активов")
                .setSingleChoiceItems(new String[]{"По доле ↓","По рейтингу ↑"},PortfolioAnalytics.SORT_RANK.equals(portfolioSort)?1:0,
                        (d,index)->{d.dismiss();selectSort(index==0?PortfolioAnalytics.SORT_SHARE:PortfolioAnalytics.SORT_RANK);})
                .setNegativeButton("Закрыть",null).show()),filterSize);
        LinearLayout.LayoutParams headingSize=new LinearLayout.LayoutParams(-1,-2);
        headingSize.topMargin=dp(12);
        content.addView(heading,headingSize);
        if(searchVisible||!portfolioQuery.isEmpty()){portfolioSearch=input(content,"Найти в портфеле",portfolioQuery,InputType.TYPE_CLASS_TEXT);portfolioSearch.setHint("Название или тикер");portfolioSearch.setContentDescription("Поиск по названию или тикеру актива");portfolioSearch.addTextChangedListener(watch(()->{portfolioQuery=portfolioSearch.getText().toString();populatePortfolioRows();}));}
        portfolioRows=new LinearLayout(this);portfolioRows.setOrientation(LinearLayout.VERTICAL);content.addView(portfolioRows);populatePortfolioRows();
        // Sections after the assets: below the rows, also when a long portfolio uses a ListView.
        LinearLayout footer=new LinearLayout(this);footer.setOrientation(LinearLayout.VERTICAL);
        LinearLayout header=content;content=footer;
        try{addClosedSection();addExchangesSection();}finally{content=header;}
        if(!analyticsWarm){handler.removeCallbacks(warmAnalytics);handler.postDelayed(warmAnalytics,1200);}
        if(rowsList!=null){
            footer.setPadding(header.getPaddingLeft(),0,header.getPaddingRight(),dp(12));
            I18n.translateTree(footer);
            rowsList.addFooterView(footer,null,false);
        }else content.addView(footer);
    }
    // ---- Exchanges (read-only)

    private final java.util.Set<String> exchangeBusy=new java.util.HashSet<>();
    private final Map<String,String> exchangeErrors=new HashMap<>();

    private String exchangesSubtitle(){
        List<String> on=new ArrayList<>();
        for(String e:Exchanges.ALL)if(Exchanges.connected(this,e))on.add(Exchanges.title(e));
        return on.isEmpty()?"Binance, OKX · только чтение":I18n.t("Подключено: ","Connected: ")+String.join(", ",on);
    }

    private String clock(long at){return new java.text.SimpleDateFormat("HH:mm",Locale.ROOT).format(new Date(at));}

    /** Home: connected exchanges at a glance; never added to the portfolio total. */
    private void addExchangesSection(){
        if(!ledgerReady())return;
        List<String> shown=new ArrayList<>();
        for(String e:Exchanges.ALL)if(Exchanges.connected(this,e))shown.add(e);
        if(shown.isEmpty())return;
        LinearLayout heading=horizontal();
        heading.addView(text("Биржи",19,INK,false),new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(-1,-2);hp.topMargin=dp(22);
        content.addView(heading,hp);
        for(String e:shown){
            Exchanges.Snapshot snap=Exchanges.last(this,e);
            String amount=snap==null?"—":balancesHidden?PRIVATE_VALUE:money(snap.getTotal());
            String when=snap==null?I18n.t("ещё не загружено","not loaded yet"):I18n.t("обновлено ","updated ")+clock(snap.getAt());
            ledgerRow(Exchanges.title(e),when,amount,"",INK,()->{selectedSection="exchanges";render();})
                    .setContentDescription(Exchanges.title(e)+": "+amount+". "+when);
        }
    }

    private void renderExchanges(){
        addText(content,"Подключение только для чтения: Coinfolio видит балансы, но не может торговать, переводить или выводить средства. "
                +"Ключи хранятся зашифрованными только на этом телефоне — не в облаке и не в резервной копии.",13,MUTED,false);
        for(String e:Exchanges.ALL){
            LinearLayout block=new LinearLayout(this);block.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-1,-2);bp.topMargin=dp(18);
            content.addView(block,bp);
            hairline(block);
            LinearLayout head=horizontal();head.setPadding(0,dp(12),0,0);
            head.addView(text(Exchanges.title(e),24,INK,false),new LinearLayout.LayoutParams(0,-2,1));
            boolean on=Exchanges.connected(this,e);
            TextView state=overline(on?"Подключена · только чтение":"Не подключена");
            if(on)state.setTextColor(POSITIVE);
            head.addView(state);
            block.addView(head);
            String error=exchangeErrors.get(e);
            if(error!=null)addText(block,error,12,NEGATIVE,false);
            if(!on){
                block.addView(button("Подключить "+Exchanges.title(e),()->showExchangeConnect(e)));
                continue;
            }
            Exchanges.Snapshot snap=Exchanges.last(this,e);
            boolean busy=exchangeBusy.contains(e);
            if(snap==null&&!busy&&error==null){refreshExchange(e);busy=true;}
            else if(snap!=null&&!busy&&System.currentTimeMillis()-snap.getAt()>5*60_000L&&error==null){refreshExchange(e);busy=true;}
            if(snap!=null){
                TextView total=text(balancesHidden?PRIVATE_VALUE:money(snap.getTotal()),30,INK,false);total.setPadding(0,dp(6),0,0);block.addView(total);
                addText(block,(busy?I18n.t("Обновляем… · ","Refreshing… · "):"")+I18n.t("обновлено ","updated ")+clock(snap.getAt())
                        +(snap.getUnpriced().isEmpty()?"":I18n.t(" · без цены: "," · no price: ")+String.join(", ",snap.getUnpriced())),12,MUTED,false);
            }else if(busy)addText(block,"Загружаем балансы…",13,MUTED,false);
            LinearLayout actions=horizontal();
            Button refresh=button("Обновить",()->refreshExchange(e));refresh.setEnabled(!busy);
            Button off=button("Отключить",()->confirmExchangeDisconnect(e));
            LinearLayout.LayoutParams half=new LinearLayout.LayoutParams(0,-2,1);half.rightMargin=dp(8);
            actions.addView(refresh,half);actions.addView(off,new LinearLayout.LayoutParams(0,-2,1));
            block.addView(actions);
            if(snap==null)continue;
            // Each balance next to what the portfolio records for the same ticker, for a quick check.
            Map<String,Double> recorded=new HashMap<>();
            try{for(PortfolioAnalytics.Row row:analyticsSnapshot().rows)if(row.holding!=null)
                recorded.merge(asset(row.coin).symbol.toUpperCase(Locale.ROOT),row.holding.quantity,Double::sum);}catch(IllegalArgumentException ignored){}
            for(Exchanges.Balance b:snap.getBalances()){
                Double mine=recorded.get(b.getAsset().toUpperCase(Locale.ROOT));
                String detail=mine==null?I18n.t("нет в портфеле","not in portfolio"):I18n.t("в портфеле ","in portfolio ")+quantity(mine);
                String value=balancesHidden?PRIVATE_VALUE:b.getValue()==null?I18n.t("нет цены","no price"):money(b.getValue());
                LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.HORIZONTAL);row.setPadding(0,dp(9),0,dp(9));
                LinearLayout left=new LinearLayout(this);left.setOrientation(LinearLayout.VERTICAL);
                left.addView(text(b.getAsset(),14,INK,true));
                left.addView(text(balancesHidden?PRIVATE_VALUE:quantity(b.getQuantity()),12,MUTED,false));
                row.addView(left,new LinearLayout.LayoutParams(0,-2,1));
                LinearLayout right=new LinearLayout(this);right.setOrientation(LinearLayout.VERTICAL);right.setGravity(Gravity.END);
                TextView v=text(value,14,INK,true);v.setGravity(Gravity.END);right.addView(v);
                TextView d=text(balancesHidden?"":detail,12,MUTED,false);d.setGravity(Gravity.END);right.addView(d);
                row.addView(right);
                row.setFocusable(true);
                row.setContentDescription(b.getAsset()+": "+(balancesHidden?PRIVATE_VALUE:quantity(b.getQuantity())+", "+value+", "+detail));
                block.addView(row);hairline(block);
            }
        }
        addText(content,"Балансы бирж показаны для сверки и не прибавляются к стоимости портфеля: купленные там монеты уже учитываются вашими покупками.",12,MUTED,false);
    }

    private void refreshExchange(String exchange){
        if(!exchangeBusy.add(exchange))return;
        exchangeErrors.remove(exchange);
        long generation=accountGeneration;
        io.execute(()->{
            String error=null;
            try{Exchanges.refresh(getApplicationContext(),exchange);}
            catch(Exception ex){error=ex instanceof Exchanges.ExchangeException?ex.getMessage():I18n.t("Не удалось прочитать ответ биржи.","Could not read the exchange response.");}
            String message=error;
            handler.post(()->{
                exchangeBusy.remove(exchange);
                if(generation!=accountGeneration)return;
                if(message!=null)exchangeErrors.put(exchange,message);
                if("exchanges".equals(selectedSection)||isPortfolioHome())requestRender();
            });
        });
        if("exchanges".equals(selectedSection))handler.post(this::render);
    }

    private void confirmExchangeDisconnect(String exchange){
        accountDialogBuilder().setTitle(I18n.t("Отключить ","Disconnect ")+Exchanges.title(exchange)+"?")
                .setMessage("Ключ будет удалён с телефона. Сам ключ на бирже останется — его можно удалить в настройках API биржи.")
                .setNegativeButton("Отмена",null)
                .setPositiveButton("Отключить",(d,w)->{Exchanges.disconnect(this,exchange);exchangeErrors.remove(exchange);render();}).show();
    }

    private void showExchangeConnect(String exchange){
        boolean okx=Exchanges.OKX.equals(exchange);
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(20),dp(8),dp(20),dp(8));
        addText(box,okx?"На OKX: Профиль → API → Создать ключ API. Разрешения: только «Чтение». Задайте фразу-пароль (passphrase) и сохраните ключ."
                :"На Binance: Профиль → Управление API → Создать API (системный ключ). Оставьте включённым только «Включить чтение» (Enable Reading).",13,INK,false);
        addText(box,"Ключ с правом торговли или вывода Coinfolio не примет.",12,MUTED,false);
        EditText key=input(box,"API Key","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS|InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        EditText secret=input(box,"Secret Key","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        EditText pass=okx?input(box,"Passphrase","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD):null;
        TextView status=text("",12,NEGATIVE,false);box.addView(status);
        ScrollView container=new ScrollView(this);container.addView(box);
        AlertDialog dialog=accountDialogBuilder().setTitle(I18n.t("Подключить ","Connect ")+Exchanges.title(exchange)).setView(container)
                .setNegativeButton("Отмена",null).setPositiveButton("Подключить",null).create();
        long generation=accountGeneration;
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            Exchanges.Credentials credentials=new Exchanges.Credentials(key.getText().toString().trim(),secret.getText().toString().trim(),
                    pass==null?"":pass.getText().toString());
            v.setEnabled(false);status.setTextColor(MUTED);status.setText("Проверяем ключ…");
            io.execute(()->{
                String error=null;
                try{Exchanges.connect(getApplicationContext(),exchange,credentials);}
                catch(Exception ex){error=ex instanceof Exchanges.ExchangeException?ex.getMessage():I18n.t("Не удалось проверить или сохранить ключ.","Could not check or save the key.");}
                String message=error;
                handler.post(()->{
                    if(generation!=accountGeneration){dialog.dismiss();return;}
                    if(message==null){dialog.dismiss();exchangeErrors.remove(exchange);render();return;}
                    v.setEnabled(true);status.setTextColor(NEGATIVE);status.setText(message);
                });
            });
        }));
        showFormDialog(dialog);
    }

    /**
     * A frame whose height is its text content alone: an artwork laid under it with MATCH_PARENT
     * height must never stretch it (a short page would otherwise push everything below off screen).
     */
    private final class ArtFrame extends FrameLayout {
        private final View sizing;
        ArtFrame(View sizing){super(MainActivity.this);this.sizing=sizing;}
        @Override protected void onMeasure(int widthSpec,int heightSpec){
            sizing.measure(MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthSpec),MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
            int h=sizing.getMeasuredHeight()+getPaddingTop()+getPaddingBottom();
            super.onMeasure(widthSpec,MeasureSpec.makeMeasureSpec(h,MeasureSpec.EXACTLY));
        }
    }

    /** Coins with their 24-hour move on the quantity held now (top-ups never count as a move). */
    private List<Insights.Coin> insightCoins(PortfolioAnalytics.Snapshot data){
        long dayAgo=chartClock.getAsLong()-PerformanceSeries.DAY_MS;
        List<Insights.Coin> out=new ArrayList<>();
        for(PortfolioAnalytics.Row row:data.rows){
            Double change=null,percent=null;
            Double price=quotes.get(row.coin);
            // The market's own 24-hour change when known; otherwise the downloaded hourly history.
            Double market=CoinGeckoClient.CHANGE_24H.get(row.coin);
            Double before=market!=null&&price!=null&&market>-100?Double.valueOf(price/(1+market/100)):PerformanceSeries.priceAt(dailyHistory,hourlyHistory,row.coin,dayAgo);
            if(price!=null&&price>0&&before!=null&&before>0&&row.holding!=null&&row.holding.balanceValid&&row.holding.quantity>0){
                change=row.holding.quantity*(price-before);percent=100*(price/before-1);
            }
            out.add(new Insights.Coin(row.coin,asset(row.coin).symbol,row.value,row.invested==null?0:row.invested,row.profit,change,percent));
        }
        return out;
    }

    private Insights.Facts insightFacts(PortfolioAnalytics.Snapshot data){
        Double twr=null;List<Double> returns=new ArrayList<>();Double drawdown=null;
        PreparedChart chart=readyCharts.get("portfolio");
        PerformanceSeries.Frame all=chart==null?null:chart.frames.get(PerformanceSeries.H_ALL);
        if(all!=null){
            twr=all.twr(all.lastValued());
            List<Double> growth=new ArrayList<>();
            for(PerformanceSeries.Point p:all.points)if(p.valued()&&!p.live)growth.add(p.growth);
            kotlin.Pair<List<Double>,Double> r=Insights.returnsOf(growth);
            returns=r.getFirst();drawdown=r.getSecond();
        }
        return new Insights.Facts(insightCoins(data),data.complete?data.totalValue:null,data.invested,
                data.complete?data.totalProfit:null,twr,returns,drawdown);
    }

    /** Snapshot for the widget and the daily summary, kept only on this phone. */
    private void publishSummary(PortfolioAnalytics.Snapshot data,List<Insights.Coin> coins){
        if(activeUid==null||!data.complete||!data.invalidBalances.isEmpty())return;
        List<DailySummary.Coin> held=new ArrayList<>();
        java.util.Map<String,Double> changes=new HashMap<>();
        for(PortfolioAnalytics.Row row:data.rows){
            if(row.holding==null)continue;
            held.add(new DailySummary.Coin(row.coin,asset(row.coin).symbol,row.holding.quantity,row.holding.cost,row.holding.realized,quotes.get(row.coin)));
        }
        for(Insights.Coin c:coins)if(c.getChangeTodayPercent()!=null)changes.put(c.getId(),c.getChangeTodayPercent());
        DailySummary.save(this,activeUid,held,changes,balancesHidden,quoteTime>0?quoteTime:System.currentTimeMillis());
    }

    /** Home: «Что произошло сегодня» card and the entry to «Анализ портфеля». */
    private void addTodaySection(){
        PortfolioAnalytics.Snapshot data;
        try{data=analyticsSnapshot();}catch(IllegalArgumentException ex){return;}
        if(data.rows.isEmpty())return;
        List<Insights.Coin> coins=insightCoins(data);
        publishSummary(data,coins);
        Insights.Today today=Insights.today(coins);
        LinearLayout body=new LinearLayout(this);
        FrameLayout card=new ArtFrame(body);
        card.setBackground(lightSurface(palette.card,LINE,1,14));
        LivingArt.Art art=LivingArt.pick(this,"today",null,palette.dark);
        if(art!=null)card.addView(new LivingArtView(this,art,true),new FrameLayout.LayoutParams(Math.round(getResources().getDisplayMetrics().widthPixels*.42f),-1,Gravity.END));
        body.setOrientation(LinearLayout.VERTICAL);body.setPadding(dp(16),dp(14),dp(16),dp(14));
        card.addView(body,new FrameLayout.LayoutParams(-1,-2));
        body.addView(overline("За 24 часа"));
        TextView title=text("Что произошло сегодня",20,INK,false);title.setPadding(0,dp(2),0,dp(6));body.addView(title);
        if(today==null){
            addText(body,"Ждём вчерашние котировки — сводка появится, как только загрузится история цен.",13,MUTED,false);
        }else{
            int color=today.getChange()<0?NEGATIVE:POSITIVE;
            LinearLayout line=horizontal();
            line.addView(text(balancesHidden?PRIVATE_VALUE:signedMoney(today.getChange()),17,color,true));
            if(today.getPercent()!=null){TextView p=text("  "+signedPercent(today.getPercent()),13,color,true);line.addView(p);}
            body.addView(line);
            int shown=0;
            for(Insights.Coin c:today.getMovers()){
                if(shown++==3)break;
                LinearLayout row=horizontal();row.setPadding(0,dp(6),0,0);
                row.addView(text(c.getSymbol(),13,INK,true),new LinearLayout.LayoutParams(dp(64),-2));
                double pc=c.getChangeTodayPercent()==null?0:c.getChangeTodayPercent();
                row.addView(text(signedPercent(pc),13,pc<0?NEGATIVE:POSITIVE,false),new LinearLayout.LayoutParams(dp(72),-2));
                row.addView(text(balancesHidden?PRIVATE_VALUE:signedMoney(c.getChangeToday()),13,MUTED,false));
                body.addView(row);
            }
        }
        card.setFocusable(true);card.setClickable(true);
        card.setContentDescription("Что произошло сегодня"+(today==null||balancesHidden?"":". "+Insights.todayLine(today))+". Открыть подробности");
        motion.press(card);
        card.setOnClickListener(v->{selectedSection="today";render();});
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.topMargin=dp(18);
        content.addView(card,cp);
        Button analysis=button("✦  Анализ портфеля",()->{insightsFresh=true;selectedSection="insights";render();});
        analysis.setContentDescription("Анализ портфеля: структура, риск и главные факторы результата");
        LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(-1,-2);ap.topMargin=dp(10);
        content.addView(analysis,ap);
    }

    private void renderToday(){
        if(!ledgerReady()){addText(content,"Загружаем портфель…",14,MUTED,false);return;}
        PortfolioAnalytics.Snapshot data;
        try{data=analyticsSnapshot();}catch(IllegalArgumentException ex){addText(content,ex.getMessage(),14,NEGATIVE,false);return;}
        if(!purchases.isEmpty()||!balanceOperations.isEmpty())requestAutomaticHistory();
        Insights.Today today=Insights.today(insightCoins(data));
        if(today==null){addText(content,"Ждём вчерашние котировки. Потяните главный экран вниз, чтобы обновить цены.",14,MUTED,false);return;}
        int color=today.getChange()<0?NEGATIVE:POSITIVE;
        content.addView(overline("Изменение за 24 часа"));
        TextView figure=text(balancesHidden?PRIVATE_VALUE:signedMoney(today.getChange()),38,color,false);
        content.addView(figure);
        if(today.getPercent()!=null)addText(content,signedPercent(today.getPercent())+" к стоимости сутки назад",13,MUTED,false);
        addText(content,Insights.todayStory(today),14,INK,false);
        LinearLayout.LayoutParams gap=new LinearLayout.LayoutParams(-1,dp(14));content.addView(new View(this),gap);
        hairline(content);
        int index=0;
        for(Insights.Coin c:today.getMovers()){
            double pc=c.getChangeTodayPercent()==null?0:c.getChangeTodayPercent();
            String coin=c.getId();
            String amount=balancesHidden?PRIVATE_VALUE:signedMoney(c.getChangeToday());
            ledgerRow(c.getSymbol(),asset(coin).name,amount,"цена "+signedPercent(pc),c.getChangeToday()<0?NEGATIVE:POSITIVE,()->openAsset(coin))
                    .setContentDescription(asset(coin).name+": "+amount+", цена "+signedPercent(pc)+". Открыть монету");
            index++;
        }
        int missing=data.rows.size()-index;
        addText(content,"Считается движение цены на монеты, которые у вас есть сейчас: покупки и продажи за сутки не выдаются за рост или падение."
                +(missing>0?" Без вчерашней цены: "+missing+" "+plural(missing,"монета","монеты","монет")+".":""),12,MUTED,false);
    }

    private void renderInsights(){
        if(!ledgerReady()){addText(content,"Загружаем портфель…",14,MUTED,false);return;}
        if(balancesHidden){addText(content,"Суммы скрыты. Откройте их, чтобы увидеть анализ.",14,MUTED,false);return;}
        PortfolioAnalytics.Snapshot data;
        try{data=analyticsSnapshot();}catch(IllegalArgumentException ex){addText(content,ex.getMessage(),14,NEGATIVE,false);return;}
        Insights.Report report=Insights.analyze(insightFacts(data));
        boolean compose=insightsFresh;insightsFresh=false;
        content.addView(overline("Составлено по вашим данным"));
        LinearLayout gauge=new LinearLayout(this);gauge.setOrientation(LinearLayout.VERTICAL);gauge.setPadding(0,dp(10),0,dp(6));
        TextView score=text(report.getScore()+" / 100",34,INK,false);gauge.addView(score);
        addText(gauge,"Профиль риска: "+report.getLevel(),13,MUTED,false);
        RiskScaleView scale=new RiskScaleView(report.getScore());
        LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,dp(18));sp.topMargin=dp(8);gauge.addView(scale,sp);
        LinearLayout ends=horizontal();
        ends.addView(text("консервативный",11,MUTED,false),new LinearLayout.LayoutParams(0,-2,1));
        TextView high=text("агрессивный",11,MUTED,false);high.setGravity(Gravity.END);ends.addView(high,new LinearLayout.LayoutParams(0,-2,1));
        gauge.addView(ends);
        content.addView(gauge);
        hairline(content);
        int index=0;
        for(Insights.Paragraph p:report.getParagraphs()){
            LinearLayout block=new LinearLayout(this);block.setOrientation(LinearLayout.VERTICAL);block.setPadding(0,dp(14),0,dp(2));
            if(!p.getTitle().isEmpty()){
                LinearLayout head=horizontal();
                View mark=new View(this);mark.setBackgroundColor(p.getTone()<0?NEGATIVE:p.getTone()>0?POSITIVE:palette.gold);
                LinearLayout.LayoutParams mp=new LinearLayout.LayoutParams(dp(14),Math.max(1,dp(1)));mp.rightMargin=dp(10);mp.gravity=Gravity.CENTER_VERTICAL;
                head.addView(mark,mp);
                head.addView(text(p.getTitle(),20,INK,false),new LinearLayout.LayoutParams(0,-2,1));
                block.addView(head);
            }
            TextView body=text(p.getText(),p.getTitle().isEmpty()?12:14,p.getTitle().isEmpty()?MUTED:INK,false);
            body.setLineSpacing(dp(3),1f);body.setPadding(0,dp(4),0,0);block.addView(body);
            content.addView(block);
            if(compose)motion.sequence(block,index);
            index++;
        }
    }

    /** A thin three-zone scale with a marker at the risk score. */
    private final class RiskScaleView extends View {
        private final int score;
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        RiskScaleView(int score){super(MainActivity.this);this.score=score;setContentDescription("Риск "+score+" из 100");}
        @Override protected void onDraw(Canvas canvas){
            float h=getHeight(),w=getWidth(),y=h/2f,t=Math.max(2f,dp(3));
            int[] zones={POSITIVE,palette.gold,NEGATIVE};
            for(int i=0;i<3;i++){
                paint.setColor(zones[i]);paint.setAlpha(palette.dark?110:90);
                float from=w*(i==0?0:i==1?.3f:.6f)+(i==0?0:dp(2)),to=w*(i==0?.3f:i==1?.6f:1f);
                canvas.drawRoundRect(from,y-t/2,to,y+t/2,t/2,t/2,paint);
            }
            float x=Math.max(dp(5),Math.min(w-dp(5),w*score/100f));
            paint.setAlpha(255);paint.setColor(INK);
            canvas.drawCircle(x,y,dp(5),paint);
            paint.setColor(PAGE);canvas.drawCircle(x,y,dp(2),paint);
        }
    }

    /** One figure of the home summary: small-caps label over the value, thin rules between figures. */
    private void addPortfolioMetric(LinearLayout metrics, String glyph, String label, String value, int color) {
        if (metrics.getChildCount() > 0) {
            View rule = new View(this);
            rule.setBackgroundColor(LINE);
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(Math.max(1, dp(1) * 3 / 4), dp(34));
            rp.gravity = Gravity.CENTER_VERTICAL;
            metrics.addView(rule, rp);
        }
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER);
        cell.setPadding(dp(4), dp(10), dp(4), dp(10));
        TextView caption = overline(label);
        caption.setGravity(Gravity.CENTER);
        // One line on narrow phones: shrink the small caps instead of breaking a word.
        caption.setMaxLines(1);
        caption.setAutoSizeTextTypeUniformWithConfiguration(7, 10, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        cell.addView(caption);
        TextView number = text(value, 15, color, true);
        number.setGravity(Gravity.CENTER);
        number.setPadding(0, dp(4), 0, 0);
        cell.addView(number);
        metrics.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
    }

    /** Small spaced capitals used for editorial labels ("СТОИМОСТЬ ПОРТФЕЛЯ"). */
    private TextView overline(String value) {
        TextView label = text(I18n.tr(value).toUpperCase(new Locale("ru")), 10, MUTED, true);
        label.setLetterSpacing(0.16f);
        return label;
    }

    /** A thin full-width rule. */
    private void hairline(LinearLayout parent) {
        View line = new View(this);
        line.setBackgroundColor(LINE);
        parent.addView(line, new LinearLayout.LayoutParams(-1, Math.max(1, dp(1) * 3 / 4)));
    }

    /** USD value of the manual assets with a known rate; null when one has no rate yet. */
    private Double otherAssetsUsd(){
        double sum=0;
        for(Portfolio.OtherAsset a:otherAssets){Double usd=Formats.toUsd(a.value,a.currency);if(usd==null)return null;sum+=usd;}
        return sum;
    }

    /** "Другие активы": cash, deposits, gold, property. Part of total capital, kept out of crypto analytics. */
    private void addOtherAssetsSection(){
        if(!ledgerReady())return;
        addText(content,"Наличные, вклады, золото, недвижимость. Входят в общий капитал, но не в криптоаналитику.",13,MUTED,false);
        content.addView(primaryButton("+  Добавить актив",()->showOtherAsset(null)));
        if(otherAssets.isEmpty())return;
        Double total=otherAssetsUsd();
        for(Portfolio.OtherAsset a:otherAssets){
            Double usd=Formats.toUsd(a.value,a.currency);
            String converted="USD".equals(a.currency)&&"USD".equals(Formats.getCurrency())?"":usd==null?"курс не загружен":money(usd);
            ledgerRow(a.name,a.currency,balancesHidden?PRIVATE_VALUE:Formats.moneyIn(a.value,a.currency),converted,INK,()->showOtherAsset(a));
        }
        PortfolioAnalytics.Snapshot snapshot=null;
        try{snapshot=analyticsSnapshot();}catch(IllegalArgumentException ignored){}
        if(total!=null&&snapshot!=null&&snapshot.complete){
            LinearLayout row=horizontal();row.setPadding(0,dp(12),0,dp(4));
            row.addView(overline("Общий капитал"),new LinearLayout.LayoutParams(0,-2,1));
            row.addView(text(money(snapshot.totalValue+total),17,INK,true));
            content.addView(row);
        }
    }

    /** Home: one row with the other assets' total that opens their page; easy to find. */
    private void addOtherAssetsEntry(){
        if(!ledgerReady())return;
        Double total=otherAssetsUsd();
        String amount=otherAssets.isEmpty()?I18n.t("Добавить","Add"):balancesHidden?PRIVATE_VALUE:total==null?I18n.t("курс не загружен","rate not loaded"):money(total);
        String detail=otherAssets.isEmpty()?I18n.t("наличные, вклады, золото","cash, deposits, gold")
                :otherAssets.size()+" "+plural(otherAssets.size(),"актив","актива","активов");
        LinearLayout row=horizontal();row.setPadding(dp(14),dp(12),dp(14),dp(12));
        row.setBackground(lightSurface(palette.card,LINE,1,14));
        LinearLayout left=new LinearLayout(this);left.setOrientation(LinearLayout.VERTICAL);
        left.addView(text("Другие активы",15,INK,true));left.addView(text(detail,12,MUTED,false));
        row.addView(left,new LinearLayout.LayoutParams(0,-2,1));
        row.addView(text(amount,15,otherAssets.isEmpty()?PURPLE:INK,true));
        row.addView(settingsGlyph("chevron",INK),new LinearLayout.LayoutParams(dp(20),dp(28)));
        row.setFocusable(true);motion.press(row);
        row.setContentDescription(I18n.t("Другие активы: ","Other assets: ")+amount+". "+I18n.t("Открыть","Open"));
        row.setOnClickListener(v->{selectedSection="other";render();});
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(10);
        content.addView(row,lp);
    }

    private boolean closedExpanded;

    /** Coins sold out keep their history: realised result, and their operations one tap away. */
    private void addClosedSection(){
        if(!ledgerReady())return;
        PortfolioAnalytics.Snapshot data;
        try{data=analyticsSnapshot();}catch(IllegalArgumentException ex){return;}
        List<PortfolioAnalytics.Row> closed=new ArrayList<>();
        for(PortfolioAnalytics.Row row:data.rows)if(row.holding!=null&&row.holding.balanceValid&&row.holding.quantity==0&&row.holding.purchasedQuantity>0)closed.add(row);
        if(closed.isEmpty())return;
        LinearLayout heading=horizontal();
        heading.addView(text("Проданные монеты",19,INK,false),new LinearLayout.LayoutParams(0,-2,1));
        TextView toggle=text(closedExpanded?I18n.t("Свернуть","Collapse"):I18n.t("Показать · ","Show · ")+closed.size(),13,PURPLE,true);
        toggle.setPadding(dp(8),dp(10),0,dp(10));toggle.setFocusable(true);motion.press(toggle);
        toggle.setOnClickListener(v->{closedExpanded=!closedExpanded;render();});
        heading.addView(toggle);
        LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(-1,-2);hp.topMargin=dp(22);
        content.addView(heading,hp);
        if(!closedExpanded)return;
        for(PortfolioAnalytics.Row row:closed){
            Portfolio.Asset a=asset(row.coin);String coin=row.coin;double r=row.holding.realized;
            ledgerRow(a.symbol,a.name,balancesHidden?PRIVATE_VALUE:signedMoney(r),I18n.t("продано ","sold ")+quantity(row.holding.soldQuantity),
                    r<0?NEGATIVE:POSITIVE,()->{openAsset(coin);assetTab="operations";render();})
                    .setContentDescription(a.name+": "+I18n.t("продана, результат ","sold, result ")+(balancesHidden?PRIVATE_VALUE:signedMoney(r))+". "+I18n.t("Открыть операции","Open operations"));
        }
    }

    private void showOtherAsset(Portfolio.OtherAsset existing){
        if(!requireRevealed()||repository==null||!requireLedgerReady())return;
        String uid=activeUid;long generation=accountGeneration;
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(20),dp(8),dp(20),dp(8));
        EditText name=input(box,"Название (например, «Вклад в банке»)",existing==null?"":existing.name,InputType.TYPE_CLASS_TEXT);
        EditText value=input(box,"Стоимость",existing==null?"":Double.toString(existing.value),InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        String[] codes={"USD","RUB","EUR"};
        String[] currency={existing==null?("RUB".equals(Formats.getCurrency())||"EUR".equals(Formats.getCurrency())?Formats.getCurrency():"USD"):existing.currency};
        LinearLayout[] holder=new LinearLayout[1];
        Runnable[] draw=new Runnable[1];
        draw[0]=()->{
            if(holder[0]!=null)box.removeView(holder[0]);
            holder[0]=segmented(codes,java.util.Arrays.asList(codes).indexOf(currency[0]),"Валюта: ",i->{currency[0]=codes[i];draw[0].run();});
            box.addView(holder[0],3);
        };
        draw[0].run();
        TextView error=text("",12,0xffc84d62,false);box.addView(error);
        ScrollView container=new ScrollView(this);container.addView(box);
        AlertDialog.Builder builder=accountDialogBuilder().setTitle(existing==null?"Другой актив":"Изменить актив").setView(container)
                .setNegativeButton("Отмена",null).setPositiveButton("Сохранить",null);
        if(existing!=null)builder.setNeutralButton("Удалить",(d,w)->{if(sameSession(uid,generation))operation(done->repository.deleteOtherAsset(existing.id,done));});
        AlertDialog dialog=builder.create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(!sameSession(uid,generation)){dialog.dismiss();return;}
            try{
                Portfolio.OtherAsset asset=new Portfolio.OtherAsset(existing==null?UUID.randomUUID().toString():existing.id,
                        name.getText().toString().trim(),number(value),currency[0]);
                Portfolio.validate(asset);
                operation(done->repository.upsertOtherAsset(asset,done));dialog.dismiss();
            }catch(IllegalArgumentException ex){error.setText(ex instanceof NumberFormatException?"Укажите стоимость числом.":ex.getMessage());}
        }));showFormDialog(dialog);
    }

    private void togglePortfolioSearch() {
        searchVisible = !searchVisible && portfolioQuery.isEmpty();
        if (!searchVisible) portfolioQuery = "";
        render();
        if (searchVisible && portfolioSearch != null) portfolioSearch.requestFocus();
    }

    private void addPortfolioBrand(LinearLayout hero) {
        LinearLayout toolbar = horizontal();
        toolbar.setPadding(0, dp(2), 0, dp(2));
        TextView title = text("Coinfolio", 27, INK, false);
        title.setTypeface(VogueTheme.logo(this));
        title.setTextSize(28);
        toolbar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView book = overline(bookName(activeBook) + " ▾");
        book.setTextColor(PURPLE);
        book.setPadding(dp(10), dp(12), dp(6), dp(12));
        book.setFocusable(true);
        book.setContentDescription(I18n.t("Портфель: ", "Portfolio: ") + bookName(activeBook) + I18n.t(". Сменить", ". Change"));
        motion.press(book);
        book.setOnClickListener(v -> showBooks());
        toolbar.addView(book);
        addIcon(toolbar, palette.dark ? "sun" : "moon",
                palette.dark ? "Включить светлую тему" : "Включить тёмную тему", () -> {
                    AuroraTheme.toggle(this);
                    applyAppearance(true);
                });

        hero.addView(toolbar);
    }

    private String bookName(String id){
        if(id==null)return I18n.t("Основной","Main");
        for(CloudRepository.Book b:books)if(b.id.equals(id))return b.name;
        return I18n.t("Портфель","Portfolio");
    }

    /** Opens another portfolio: the whole app switches to its records, like a separate account. */
    private void openBook(String id){
        FirebaseUser user=auth.getCurrentUser();
        if(user==null)return;
        android.content.SharedPreferences.Editor edit=getPreferences(MODE_PRIVATE).edit();
        if(id==null)edit.remove("book/"+user.getUid());else edit.putString("book/"+user.getUid(),id);
        edit.apply();
        selectedSection="portfolio";selectedCoinId=null;assetHistoryCoin=null;
        activeUid=null;  // forces a full reload of the ledger for the chosen portfolio
        switchAccount(user);
    }

    private void showBooks(){
        if(repository==null)return;
        List<String> labels=new ArrayList<>();List<String> ids=new ArrayList<>();
        labels.add(bookName(null));ids.add(null);
        List<CloudRepository.Book> archived=new ArrayList<>();
        for(CloudRepository.Book b:books){if(b.archived){archived.add(b);continue;}labels.add(b.name);ids.add(b.id);}
        if(!archived.isEmpty()){labels.add(I18n.t("Архив · ","Archive · ")+archived.size());ids.add("~archive");}
        int checked=Math.max(0,ids.indexOf(activeBook));
        AlertDialog.Builder builder=accountDialogBuilder().setTitle("Портфели")
                .setSingleChoiceItems(labels.toArray(new String[0]),checked,(d,index)->{
                    d.dismiss();
                    if("~archive".equals(ids.get(index)))showArchive(archived);
                    else if(index!=checked)openBook(ids.get(index));
                })
                .setPositiveButton("Новый портфель",(d,w)->editBook(null));
        if(activeBook!=null)builder.setNeutralButton("Изменить текущий",(d,w)->editBook(activeBook));
        builder.show();
    }

    private void editBook(String id){
        if(!requireRevealed()||repository==null)return;
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(20),dp(8),dp(20),dp(8));
        EditText name=input(box,"Название портфеля",id==null?"":bookName(id),InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        if(id==null)addText(box,"Отдельный портфель со своими покупками, операциями и другими активами. Переключаться можно в шапке главного экрана.",12,MUTED,false);
        String uid=activeUid;long generation=accountGeneration;
        AlertDialog.Builder builder=accountDialogBuilder().setTitle(id==null?"Новый портфель":"Портфель").setView(box)
                .setNegativeButton("Отмена",null)
                .setPositiveButton("Сохранить",(d,w)->{
                    if(!sameSession(uid,generation))return;
                    String book=id==null?UUID.randomUUID().toString().replace("-",""):id;
                    String title=name.getText().toString();
                    operation(done->repository.upsertBook(book,title,error->{done.done(error);if(error==null&&id==null)handler.post(()->openBook(book));}));
                });
        if(id!=null)builder.setNeutralButton("В архив",(d,w)->confirmArchiveBook(id));
        builder.show();
    }

    /** «Удалить» moves a portfolio to the archive: an accidental tap loses nothing. */
    private void confirmArchiveBook(String id){
        if(!id.equals(activeBook))return;
        String uid=activeUid;long generation=accountGeneration;
        accountDialogBuilder().setTitle(I18n.t("Убрать портфель «","Archive portfolio “")+bookName(id)+I18n.t("» в архив?","”?"))
                .setMessage("Портфель исчезнет из списка, но все покупки и операции сохранятся. Вернуть его можно в «Портфели → Архив». Основной портфель не изменится.")
                .setNegativeButton("Отмена",null)
                .setPositiveButton("В архив",(d,w)->{
                    if(!sameSession(uid,generation))return;
                    CloudRepository repo=repository;
                    openBook(null);
                    repo.archiveBook(id,true,error->handler.post(()->{if(error!=null)toast(error);}));
                }).show();
    }

    private void showArchive(List<CloudRepository.Book> archived){
        String[] names=new String[archived.size()];
        for(int i=0;i<names.length;i++)names[i]=archived.get(i).name;
        accountDialogBuilder().setTitle("Архив портфелей").setItems(names,(d,index)->{
            CloudRepository.Book b=archived.get(index);
            accountDialogBuilder().setTitle(b.name)
                    .setItems(new String[]{"Восстановить","Удалить навсегда"},(dd,which)->{
                        if(which==0){CloudRepository repo=repository;if(repo!=null)repo.archiveBook(b.id,false,error->handler.post(()->{if(error!=null)toast(error);else openBook(b.id);}));}
                        else confirmDeleteForever(b);
                    }).setNegativeButton("Закрыть",null).show();
        }).setNegativeButton("Закрыть",null).show();
    }

    private void confirmDeleteForever(CloudRepository.Book b){
        accountDialogBuilder().setTitle(I18n.t("Удалить «","Delete “")+b.name+I18n.t("» навсегда?","” forever?"))
                .setMessage("Будут удалены все покупки, операции и другие активы этого портфеля — с телефона и из облака. Это нельзя отменить.")
                .setNegativeButton("Отмена",null)
                .setPositiveButton("Удалить навсегда",(d,w)->{
                    CloudRepository repo=repository;
                    if(repo!=null)repo.deleteBookForever(b.id,error->handler.post(()->toast(error!=null?error:I18n.t("Портфель удалён","Portfolio deleted"))));
                }).show();
    }

    private void populatePortfolioRows(){
        if(portfolioRows==null)return;portfolioRows.removeAllViews();if(!ledgerReady()){addText(portfolioRows,"Загружаем портфель…",14,MUTED,false);return;}
        PortfolioAnalytics.Snapshot snapshot;try{snapshot=analyticsSnapshot();}catch(IllegalArgumentException ex){addText(portfolioRows,privateMessage(ex.getMessage()),14,NEGATIVE,false);return;}
        String needle=portfolioQuery.trim().toLowerCase(Locale.ROOT);
        List<PortfolioAnalytics.Row> filtered = new ArrayList<>();
        for (PortfolioAnalytics.Row row : PortfolioAnalytics.sorted(snapshot,portfolioSort)) {
            if(row.holding!=null&&row.holding.balanceValid&&row.holding.quantity==0&&row.holding.purchasedQuantity>0)continue;  // in «Проданные монеты»
            Portfolio.Asset a=asset(row.coin);
            if (a.name.toLowerCase(Locale.ROOT).contains(needle)||a.symbol.toLowerCase(Locale.ROOT).contains(needle)) filtered.add(row);
        }
        if(filtered.isEmpty()) addText(portfolioRows,needle.isEmpty()?"Начните с первой покупки":"Активы не найдены",16,MUTED,false);
        java.util.function.IntFunction<View> makeRow = index ->
                portfolioRow(filtered.get(index), index + 1, index + 1 < filtered.size());
        if (snapshot.rows.size() > 12 || rowsList != null) showRows(filtered.size(), makeRow);
        else for (int index=0; index<filtered.size(); index++) portfolioRows.addView(makeRow.apply(index));
        if(!filtered.isEmpty()&&(firstHomeRows||!positionsBeforeSort.isEmpty())){
            boolean first=firstHomeRows;
            Map<String,Integer> prior=positionsBeforeSort;
            View root=screenRoot;
            positionsBeforeSort=Collections.emptyMap();
            firstHomeRows=false;
            if(motion.enabled())AuroraMotion.beforeDraw(root,()->{
                if(screenRoot!=root||portfolioScrollState!=AbsListView.OnScrollListener.SCROLL_STATE_IDLE)return;
                int index=0;
                for(View row:visibleAssetRows()){
                    if(first)motion.row(row,index++);
                    else {
                        Integer old=prior.get(row.getTag(R.id.aurora_coin_row));
                        if(old!=null){
                            int delta=old-screenY(row);
                            if(Math.abs(delta)<=dp(96))motion.moveRow(row,delta);
                        }
                    }
                    if(index==7)break;
                }
            });
        }
    }

    private View portfolioRow(PortfolioAnalytics.Row row, int count, boolean drawDivider) {
        Portfolio.Asset definition = asset(row.coin);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(new android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf((PURPLE & 0x00ffffff) | 0x21000000), null,
                new ColorDrawable(Color.WHITE)));

        LinearLayout line = horizontal();
        line.setMinimumHeight(dp(48));
        line.setPadding(dp(2), 0, dp(2), 0);
        line.addView(coinIcon(definition, 32));

        LinearLayout identity = new LinearLayout(this);
        identity.setOrientation(LinearLayout.VERTICAL);
        identity.setPadding(dp(8), 0, dp(4), 0);
        TextView ticker = text(definition.symbol, 15, INK, true);
        ticker.setSingleLine(true);
        ticker.setEllipsize(android.text.TextUtils.TruncateAt.END);
        identity.addView(ticker);
        TextView name = text(definition.name, 11, MUTED, false);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        identity.addView(name);
        line.addView(identity, new LinearLayout.LayoutParams(0, -2, 1));

        String formattedQuote = unitPrice(quotes.get(row.coin));
        TextView quote = text(formattedQuote, 11, MUTED, false);
        quote.setContentDescription("Цена одной " + definition.symbol + ": " + formattedQuote);
        quote.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        quote.setPadding(dp(2), 0, dp(3), 0);
        line.addView(quote, new LinearLayout.LayoutParams(-2, -2));

        LinearLayout values = new LinearLayout(this);
        values.setOrientation(LinearLayout.VERTICAL);
        values.setGravity(Gravity.RIGHT);
        TextView total = text(row.value == null ? "—" : money(row.value), 16, INK, true);
        total.setGravity(Gravity.RIGHT);
        total.setSingleLine(true);
        total.setEllipsize(android.text.TextUtils.TruncateAt.END);
        values.addView(total);
        int gain = row.profit == null ? MUTED : row.profit < 0 ? NEGATIVE : POSITIVE;
        TextView result = text(signedMoney(row.profit) + " · " + signedPercent(row.profitPercent), 11, gain, true);
        result.setGravity(Gravity.RIGHT);
        result.setSingleLine(true);
        result.setEllipsize(android.text.TextUtils.TruncateAt.END);
        values.addView(result);
        int valueWidth = getResources().getConfiguration().screenWidthDp < 360 ? 99 : 113;
        line.addView(values, new LinearLayout.LayoutParams(dp(valueWidth), -2));
        box.addView(line);

        if (!balancesHidden && getResources().getConfiguration().screenWidthDp >= 425
                && getResources().getConfiguration().fontScale <= 1.15f) {
            AssetHistoryState history = historyForAsset(row.coin);
            if (history != null && sparklineAvailable(history.records)) {
                double start = history.records.get(0).totalValue;
                double end = history.records.get(history.records.size() - 1).totalValue;
                AuroraSparklineView mini = new AuroraSparklineView(this, history.records,
                        end >= start ? POSITIVE : NEGATIVE, true);
                line.addView(mini, 2, new LinearLayout.LayoutParams(dp(42), dp(24)));
            }
        }
        if (!row.holding.balanceValid) addText(box, "Проверьте остаток", 11, NEGATIVE, false);
        if (drawDivider) {
            View divider = new View(this);
            divider.setBackgroundColor((MUTED & 0x00ffffff) | (palette.dark ? 0x33000000 : 0x26000000));
            divider.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            box.addView(divider, new LinearLayout.LayoutParams(-1, 1));
        }

        box.setTag(R.id.aurora_coin_row,row.coin);
        motion.press(box);
        box.setOnClickListener(v -> openAsset(row.coin));
        box.setFocusable(true);
        box.setContentDescription("Позиция " + count + ". " + definition.name + ", " + definition.symbol
                + ". Стоимость " + (row.value == null ? "недоступна" : money(row.value))
                + ". Результат " + signedMoney(row.profit) + ". Открыть актив");
        return box;
    }
    private void navigate(String section){
        if(!AuroraBottomNavigation.isTab(section))return;
        if(selectedCoinId==null&&assetHistoryCoin==null&&section.equals(selectedSection))return;
        assetHistoryCoin=null;selectedCoinId=null;selectedSection=section;render();
    }
    private void addPurchaseFromNavigation(){
        if(accountDialogs.stream().noneMatch(android.app.Dialog::isShowing))showPurchase(null);
    }
    private void sortDisplayedPurchases(List<Portfolio.Purchase> records){records.sort((a,b)->{int order=a.date.compareTo(b.date);if(purchasesNewestFirst)order=-order;return order!=0?order:a.id.compareTo(b.id);});}
    private void addPurchaseSort(LinearLayout parent,int count){LinearLayout heading=horizontal();heading.addView(text("Покупки · "+count,18,INK,true),new LinearLayout.LayoutParams(0,-2,1));addIcon(heading,"filter","Порядок покупок: "+(purchasesNewestFirst?"сначала новые":"сначала старые"),()->{final String uid=activeUid;final long generation=accountGeneration;accountDialogBuilder().setTitle("Порядок покупок").setSingleChoiceItems(new String[]{"Сначала новые","Сначала старые"},purchasesNewestFirst?0:1,(d,index)->{d.dismiss();if(!sameSession(uid,generation))return;purchasesNewestFirst=index==0;render();}).setNegativeButton("Закрыть",null).show();});parent.addView(heading);}
    private void renderPurchases() {
        LinearLayout header = horizontal();
        addIcon(header, "back", "К портфелю", this::returnToPreviousScreen);
        header.addView(text("Покупки", 22, INK, true), new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(new EyeControlView(), new LinearLayout.LayoutParams(dp(48), dp(48)));
        addIcon(header, "filter", "Порядок покупок", this::showPurchaseTableOrder);
        addIcon(header, "download", "Экспорт", this::chooseExport);
        content.addView(header);
        if (!ledgerReady()) {
            addText(content, "Загружаем портфель…", 14, MUTED, false);
            return;
        }

        List<Portfolio.Purchase> records = new ArrayList<>(purchases);
        sortDisplayedPurchases(records);
        LinearLayout table = new LinearLayout(this);
        table.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tableParams = new LinearLayout.LayoutParams(-1, -2);
        tableParams.topMargin = dp(10);
        content.addView(table, tableParams);
        TextView count = overline(records.size() + " " + plural(records.size(), "покупка", "покупки", "покупок"));
        count.setPadding(0, 0, 0, dp(8));
        table.addView(count);
        if (records.isEmpty()) {
            addText(table, "Покупок пока нет", 14, MUTED, false);
        } else {
            LinearLayout labels = purchaseTableLine(0);
            purchaseTableCell(labels, "Дата", 1.1f, false, true);
            purchaseTableCell(labels, "Цена, USD", 1f, true, true);
            purchaseTableCell(labels, "Кол-во", 1f, true, true);
            purchaseTableCell(labels, "Вложено", 1f, true, true);
            table.addView(labels);
            View rule = new View(this);
            rule.setBackgroundColor(LINE);
            table.addView(rule, new LinearLayout.LayoutParams(-1, Math.max(1, dp(1) * 3 / 4)));
            if(records.size()>12) {
                table.addView(primaryButton("+  Добавить покупку", () -> showPurchase(null)));
                showRows(records.size(),i->purchaseRow(records.get(i),i));
                return;
            }
            for (int i=0;i<records.size();i++) table.addView(purchaseRow(records.get(i),i));
        }
        table.addView(primaryButton("+  Добавить покупку", () -> showPurchase(null)));
        addMountainFooter();
    }

    private View purchaseRow(Portfolio.Purchase purchase,int index) {
                String symbol = asset(purchase.coin).symbol;
                String date = Portfolio.displayDate(purchase.date);
                String price = money(purchase.price);
                String quantity = quantity(purchase.quantity);
                String invested = money(purchase.invested);
                LinearLayout row = purchaseTableLine(0);
                row.setMinimumHeight(dp(56));
                LinearLayout first = new LinearLayout(this);
                first.setOrientation(LinearLayout.VERTICAL);
                first.setPadding(dp(2), dp(6), dp(2), dp(6));
                first.addView(text(symbol, 14, INK, true));
                first.addView(text(date, 12, MUTED, false));
                row.addView(first, new LinearLayout.LayoutParams(0, -2, 1.1f));
                purchaseTableCell(row, price, 1f, true, false);
                purchaseTableCell(row, quantity, 1f, true, false);
                purchaseTableCell(row, invested, 1f, true, false);
                row.setFocusable(true);
                row.setContentDescription(symbol + ", " + date + ". Цена " + price
                        + ". Количество " + quantity + ". Фактически инвестировано "
                        + invested + ". Действия с покупкой");
                row.setOnClickListener(v -> purchaseActions(purchase));
                LinearLayout entry = new LinearLayout(this);
                entry.setOrientation(LinearLayout.VERTICAL);
                entry.addView(row);
                View line = new View(this);
                line.setBackgroundColor(LINE);
                entry.addView(line, new LinearLayout.LayoutParams(-1, Math.max(1, dp(1) * 3 / 4)));
                return entry;
    }

    private LinearLayout purchaseTableLine(int color) {
        LinearLayout row = horizontal();
        row.setPadding(dp(4), dp(3), dp(4), dp(3));
        row.setBackground(tableRowSurface(color));
        return row;
    }

    private void purchaseTableCell(LinearLayout row, String value, float weight, boolean right, boolean label) {
        TextView cell = label ? overline(value) : text(value, 13, INK, !right);
        if (!label && !right) cell.setLineSpacing(dp(2), 1f);
        cell.setGravity(right ? Gravity.RIGHT : Gravity.LEFT);
        cell.setPadding(dp(2), dp(6), dp(2), dp(6));
        row.addView(cell, new LinearLayout.LayoutParams(0, -2, weight));
    }

    private static String plural(int n, String one, String few, String many) {
        if (I18n.getEnglish()) return n == 1 ? one : many;
        int mod10 = n % 10, mod100 = n % 100;
        if (mod10 == 1 && mod100 != 11) return one;
        if (mod10 >= 2 && mod10 <= 4 && (mod100 < 12 || mod100 > 14)) return few;
        return many;
    }

    private void showPurchaseTableOrder() {
        String uid = activeUid;
        long generation = accountGeneration;
        accountDialogBuilder().setTitle("Порядок покупок")
                .setSingleChoiceItems(new String[]{"Сначала новые", "Сначала старые"},
                        purchasesNewestFirst ? 0 : 1, (dialog, index) -> {
                            dialog.dismiss();
                            if (!sameSession(uid, generation)) return;
                            purchasesNewestFirst = index == 0;
                            render();
                        }).setNegativeButton("Закрыть", null).show();
    }
    private void addPurchaseRow(LinearLayout parent,Portfolio.Purchase purchase,boolean showCoin){LinearLayout box=card(parent);box.setPadding(dp(14),dp(12),dp(14),dp(12));LinearLayout top=horizontal();if(showCoin){top.addView(coinIcon(asset(purchase.coin),34));TextView symbol=text(asset(purchase.coin).symbol,14,INK,true);symbol.setPadding(dp(9),0,dp(8),0);top.addView(symbol);}TextView date=text(Portfolio.displayDate(purchase.date),13,MUTED,false);top.addView(date,new LinearLayout.LayoutParams(0,-2,1));top.addView(text(money(purchase.invested),16,INK,true));box.addView(top);addText(box,"Цена "+money(purchase.price)+" · Количество "+quantity(purchase.quantity),12,MUTED,false);box.setOnClickListener(v->purchaseActions(purchase));box.setFocusable(true);box.setContentDescription(asset(purchase.coin).symbol+", "+Portfolio.displayDate(purchase.date)+". Цена "+money(purchase.price)+". Количество "+quantity(purchase.quantity)+". Фактически инвестировано "+money(purchase.invested)+". Изменить или удалить покупку");}
    private void renderSettings() {
        LinearLayout header = horizontal();
        addIcon(header, "back", "К портфелю", this::returnToPreviousScreen);
        header.addView(settingsGlyph("settings", PURPLE), new LinearLayout.LayoutParams(dp(30), dp(32)));
        header.addView(text("Настройки", 22, INK, true), new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(new EyeControlView(), new LinearLayout.LayoutParams(dp(48), dp(48)));
        content.addView(header);

        String appearance = AuroraTheme.getMode(this);
        String themeLabel = "light".equals(appearance) ? "Светлая"
                : "dark".equals(appearance) ? "Тёмная" : "Авто · системная тема";
        settingsRow("sun", "Внешний вид", themeLabel, this::showAppearanceSettings);
        settingsRow("coins", "Данные и источники", "Текущие котировки, история", this::showPriceSettings);
        settingsRow("exchange", "Биржи", exchangesSubtitle(), ()->{selectedSection="exchanges";render();});
        String language=I18n.mode(this);
        settingsRow("globe", "Язык", I18n.EN.equals(language)?"English":I18n.RU.equals(language)?"Русский":"Как в системе", this::showLanguageSettings);
        settingsRow("bell", "Уведомления", DailySummary.enabled(this)&&DailySummary.permitted(this)
                ? "Ежедневная сводка в "+DailySummary.time(this) : "Выключены", this::showNotificationSettings);
        settingsRow("cloud", "Резервная копия", "Автокопии и JSON", this::showBackupSettings);
        cloudStatus = settingsRow("check", "Аккаунт и синхронизация", "", this::showAccountSettings);
        updateCloudStatus();
        String version = currentVersionName();
        settingsRow("info", "О приложении", "Coinfolio " + version, () ->
                accountDialogBuilder().setTitle("Coinfolio")
                        .setMessage("Coinfolio 3.2 — Vogue Edition\n" + I18n.t("Версия ", "Version ") + version + "\n\n"
                                + I18n.t("Личный портфель: криптовалюта и другие активы. Данные хранятся в вашем аккаунте, ключи бирж — только на телефоне.",
                                         "A personal portfolio of crypto and other assets. Data stays in your account; exchange keys stay on this phone.")
                                + "\n\nFinance meets Art.")
                        .setPositiveButton("Закрыть", null).show());
        addMountainFooter();
    }

    /** «Язык»: Russian, English or the phone's language. Applies at once to every screen. */
    private void showLanguageSettings(){
        String[] modes={I18n.RU,I18n.EN,I18n.SYSTEM};
        // Language names stay in their own language, so they can be found in either.
        CharSequence[] labels={"Русский","English",I18n.getEnglish()?"As on the phone":"Как в системе"};
        int selected=java.util.Arrays.asList(modes).indexOf(I18n.mode(this));
        new AlertDialog.Builder(this).setTitle(I18n.getEnglish()?"Interface language":"Язык интерфейса")
                .setSingleChoiceItems(labels,selected,(d,index)->{
                    d.dismiss();
                    if(index==selected)return;
                    I18n.setMode(this,modes[index]);
                    PortfolioWidget.updateAll(this);
                    recreate();
                }).setNegativeButton(I18n.getEnglish()?"Cancel":"Отмена",null).show();
    }

    private static final int NOTIFICATIONS=4107;

    /** «Уведомления»: only the daily summary, at a time the user chooses. */
    private void showNotificationSettings(){
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(20),dp(6),dp(20),dp(6));
        Switch daily=new Switch(this);daily.setText("Ежедневная сводка");daily.setTextColor(INK);daily.setMinHeight(dp(48));
        daily.setChecked(DailySummary.enabled(this)&&DailySummary.permitted(this));
        box.addView(daily,new LinearLayout.LayoutParams(-1,-2));
        addText(box,"Раз в день: как изменился портфель за сутки и какие монеты повлияли сильнее всего. "
                +"Если суммы скрыты, в уведомлении будут только проценты.",12,MUTED,false);
        Button time=button("Время: "+DailySummary.time(this),null);
        time.setOnClickListener(v->new android.app.TimePickerDialog(this,(picker,h,m)->{
            DailySummary.setTime(this,h,m);time.setText("Время: "+DailySummary.time(this));render();
        },DailySummary.time(this).getHour(),DailySummary.time(this).getMinute(),true).show());
        box.addView(time);
        daily.setOnCheckedChangeListener((b,on)->{
            if(on&&android.os.Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},NOTIFICATIONS);
            }
            DailySummary.setEnabled(this,on);render();
        });
        accountDialogBuilder().setTitle("Уведомления").setView(box).setPositiveButton("Готово",null).show();
    }

    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results){
        super.onRequestPermissionsResult(request,permissions,results);
        if(request!=NOTIFICATIONS)return;
        if(!DailySummary.permitted(this)){
            DailySummary.setEnabled(this,false);
            accountDialogBuilder().setTitle("Уведомления выключены")
                    .setMessage("Android не разрешил приложению показывать уведомления. Включить их можно в настройках телефона: Приложения → Coinfolio → Уведомления.")
                    .setPositiveButton("Понятно",null).show();
        }
        render();
    }

    private AuroraIconView settingsGlyph(String name, int color) {
        AuroraIconView icon = new AuroraIconView(this, name, color);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        icon.setClickable(false);
        icon.setFocusable(false);
        return icon;
    }

    private TextView settingsRow(String glyph, String title, String subtitle, Runnable action) {
        LinearLayout row = horizontal();
        row.setMinimumHeight(dp(56));
        row.setPadding(dp(10), dp(6), dp(11), dp(6));
        row.setBackground(tableRowSurface(0));
        row.setPadding(0, dp(10), 0, dp(10));
        row.addView(settingsGlyph(glyph, PURPLE), new LinearLayout.LayoutParams(dp(30), dp(30)));
        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.setPadding(dp(8), 0, dp(5), 0);
        labels.addView(text(title, 15, INK, true));
        TextView description = text(subtitle, 12, MUTED, false);
        description.setPadding(0, dp(3), 0, 0);
        labels.addView(description);
        row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(settingsGlyph("chevron", INK), new LinearLayout.LayoutParams(dp(20), dp(32)));
        row.setFocusable(true);
        row.setOnClickListener(v -> action.run());
        motion.press(row);
        content.addView(row, new LinearLayout.LayoutParams(-1, -2));
        hairline(content);
        return description;
    }

    /** Living Art: on/off, when it changes, categories and how strongly it shows. Saved per device. */
    private void addLivingArtSettings(LinearLayout box){
        addText(box,"Художественные изображения",19,INK,false);
        Switch enabled=new Switch(this);enabled.setText("Показывать изображения");enabled.setTextColor(INK);enabled.setMinHeight(dp(48));
        enabled.setChecked(LivingArt.enabled(this));
        enabled.setOnCheckedChangeListener((b,on)->{LivingArt.setEnabled(this,on);render();});
        box.addView(enabled,new LinearLayout.LayoutParams(-1,-2));
        String[] modes={LivingArt.MODE_LAUNCH,LivingArt.MODE_CARD,LivingArt.MODE_DAILY,LivingArt.MODE_FIXED};
        String[] labels={"Смена при запуске","Смена при открытии карточек","Смена раз в день","Постоянное изображение"};
        RadioGroup when=new RadioGroup(this);
        for(int i=0;i<modes.length;i++){
            RadioButton option=new RadioButton(this);option.setId(View.generateViewId());option.setText(labels[i]);option.setTextColor(INK);option.setMinHeight(dp(44));
            when.addView(option);
            if(modes[i].equals(LivingArt.mode(this)))when.check(option.getId());
            String mode=modes[i];
            option.setOnClickListener(v->{LivingArt.setMode(this,mode);if(LivingArt.MODE_FIXED.equals(mode))chooseFixedArt();else render();});
        }
        box.addView(when);
        addText(box,"Категории",12,MUTED,true);
        java.util.Set<String> chosen=new java.util.HashSet<>(LivingArt.categories(this));
        java.util.Set<String> available=new java.util.HashSet<>();
        for(LivingArt.Art art:LivingArt.all())available.add(art.getCategory());
        for(java.util.Map.Entry<String,String> category:LivingArt.CATEGORIES.entrySet()){
            if(!available.contains(category.getKey()))continue;  // only categories with artworks in the app
            CheckBox check=new CheckBox(this);check.setText(category.getValue());check.setTextColor(INK);check.setMinHeight(dp(44));
            check.setChecked(chosen.contains(category.getKey()));
            check.setOnCheckedChangeListener((b,on)->{if(on)chosen.add(category.getKey());else chosen.remove(category.getKey());
                LivingArt.setCategories(this,new java.util.HashSet<>(chosen));render();});
            box.addView(check);
        }
        addText(box,"Интенсивность",12,MUTED,true);
        SeekBar strength=new SeekBar(this);strength.setMax(70);strength.setProgress(LivingArt.intensity(this)-10);
        strength.setContentDescription("Интенсивность изображений");
        strength.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int value,boolean user){if(user)LivingArt.setIntensity(MainActivity.this,value+10);}
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){render();}
        });
        box.addView(strength,new LinearLayout.LayoutParams(-1,dp(48)));
    }

    private void chooseFixedArt(){
        List<LivingArt.Art> arts=LivingArt.all();
        String[] names=new String[arts.size()];
        for(int i=0;i<arts.size();i++)names[i]=LivingArt.CATEGORIES.get(arts.get(i).getCategory())+" · "+(i+1);
        accountDialogBuilder().setTitle("Постоянное изображение").setItems(names,(d,index)->{
            LivingArt.setFixed(this,arts.get(index).getName());render();}).setNegativeButton("Закрыть",null).show();
    }

    private void showAppearanceSettings() {
        String[] modes={"light","dark","system"};
        LinearLayout appearance=new LinearLayout(this);
        appearance.setOrientation(LinearLayout.VERTICAL);
        appearance.setPadding(dp(20),dp(6),dp(20),dp(6));
        RadioGroup themes=new RadioGroup(this);
        themes.setOrientation(RadioGroup.VERTICAL);
        String[] labels={"Светлая","Тёмная","Авто"};
        for(int i=0;i<labels.length;i++){
            RadioButton option=new RadioButton(this);
            option.setId(View.generateViewId());
            option.setMinimumHeight(dp(48));
            option.setText(labels[i]);
            option.setTextColor(INK);
            themes.addView(option);
            if(modes[i].equals(AuroraTheme.getMode(this)))themes.check(option.getId());
        }
        appearance.addView(themes);
        Switch toggle=new Switch(this);
        toggle.setText("Анимация интерфейса");
        toggle.setTextColor(INK);
        toggle.setMinHeight(dp(48));
        toggle.setChecked(motion.preferenceEnabled());
        toggle.setOnCheckedChangeListener((button,checked)->motion.setEnabled(checked));
        appearance.addView(toggle,new LinearLayout.LayoutParams(-1,-2));
        addText(appearance,"Плавные переходы и эффекты",12,MUTED,false);
        Switch rounding=new Switch(this);
        rounding.setText("Округлять суммы");
        rounding.setTextColor(INK);
        rounding.setMinHeight(dp(48));
        rounding.setChecked(Formats.getRounded());
        rounding.setOnCheckedChangeListener((button,checked)->{
            Formats.setRounded(checked);
            getPreferences(MODE_PRIVATE).edit().putBoolean("roundAmounts",checked).apply();
            calculatedAnalytics=null;
            render();
        });
        appearance.addView(rounding,new LinearLayout.LayoutParams(-1,-2));
        addText(appearance,"$12 836 вместо $12 835,50 и −60% вместо −59,98%",12,MUTED,false);
        addText(appearance,"Валюта отображения",12,MUTED,true);
        appearance.addView(segmented(Formats.CURRENCIES,java.util.Arrays.asList(Formats.CURRENCIES).indexOf(Formats.getCurrency()),"Валюта: ",
                index->setDisplayCurrency(Formats.CURRENCIES[index])),new LinearLayout.LayoutParams(-1,-2));
        addText(appearance,"Суммы вводятся в USD и пересчитываются по текущему курсу.",12,MUTED,false);
        addLivingArtSettings(appearance);
        AlertDialog dialog=accountDialogBuilder().setTitle("Внешний вид").setView(appearance)
                .setNegativeButton("Закрыть",null).create();
        themes.setOnCheckedChangeListener((choices,id)->{
            for(int i=0;i<choices.getChildCount();i++)if(choices.getChildAt(i).getId()==id){
                dialog.dismiss();
                setAppearance(modes[i]);
                return;
            }
        });
        showAccountDialog(dialog);
    }

    private void showPriceSettings() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), 0, dp(18), dp(8));
        addText(box, "Текущие котировки · CoinGecko", 14, INK, false);
        android.widget.Switch auto = new android.widget.Switch(this);
        auto.setText("Автоматическое обновление");
        auto.setChecked(priceAuto);
        auto.setMinHeight(dp(48));
        box.addView(auto);
        Button interval = button(I18n.t("Каждые " + priceMinutes + " мин", "Every " + priceMinutes + " min"), () -> {});
        interval.setOnClickListener(v -> accountDialogBuilder().setTitle("Интервал обновления")
                .setItems(new String[]{"5 минут","15 минут","30 минут","60 минут"}, (dialog,index) -> {
                    priceMinutes = new int[]{5,15,30,60}[index];
                    getPreferences(MODE_PRIVATE).edit().putInt("priceMinutes",priceMinutes).apply();
                    interval.setText(I18n.t("Каждые " + priceMinutes + " мин", "Every " + priceMinutes + " min"));
                    loadQuotes();
                }).show());
        interval.setEnabled(priceAuto);
        box.addView(interval);
        auto.setOnCheckedChangeListener((view,enabled) -> {
            priceAuto=enabled;
            getPreferences(MODE_PRIVATE).edit().putBoolean("autoMarketPrices",enabled).apply();
            interval.setEnabled(enabled);
            handler.removeCallbacks(ticker);
            if(enabled)loadQuotes();
        });
        dialogPriceStatus = text("", 12, MUTED, false);
        box.addView(dialogPriceStatus);
        updatePriceStatus();
        box.addView(button("Обновить котировки", () -> refreshQuotes(true)));
        AlertDialog dialog = accountDialogBuilder().setTitle("Данные и источники").setView(box)
                .setNegativeButton("Закрыть", null)
                .setPositiveButton("История цен", (d, w) -> openHistory()).create();
        dialog.setOnDismissListener(d -> dialogPriceStatus = null);
        showAccountDialog(dialog);
    }

    private void showBackupSettings() {
        String folderAction = backups != null && backups.hasFolder() ? "Отключить папку" : "Выбрать папку для копий";
        showSettingsActions("Резервная копия", backups == null ? null : backups.error(),
                new String[]{"Локальные версии", "Экспорт в Excel", "Экспорт JSON", "Импорт JSON", folderAction},
                new Runnable[]{this::showLocalVersions, this::exportExcel, this::exportFile, this::importFile, this::chooseBackupFolder});
    }

    private void showLocalVersions() {
        if (!requireRevealed() || !requireLedgerReady() || backups == null) return;
        LocalBackups store = backups;
        String uid = activeUid;
        long generation = accountGeneration;
        io.execute(() -> {
            File[] versions = store.versions();
            handler.post(() -> {
                if (!sameSession(uid, generation) || balancesHidden) return;
                if (versions.length == 0) { toast("Локальных копий пока нет."); return; }
                String[] dates = new String[versions.length];
                java.text.DateFormat format = java.text.DateFormat.getDateTimeInstance();
                for (int i = 0; i < versions.length; i++) dates[i] = format.format(new Date(versions[i].lastModified()));
                accountDialogBuilder().setTitle("Восстановить локальную копию")
                        .setItems(dates, (dialog, index) -> {
                            if (!sameSession(uid, generation) || !requireRevealed()) return;
                            readImport(Uri.fromFile(versions[index]), store);
                        }).setNegativeButton("Отмена", null).show();
            });
        });
    }

    private void chooseBackupFolder() {
        if (backups == null) return;
        if (backups.hasFolder()) {
            backups.setFolder(null);
            toast("Копирование в выбранную папку отключено.");
            return;
        }
        String uid = activeUid;
        long generation = accountGeneration;
        accountDialogBuilder().setTitle("Копировать JSON в выбранную папку?")
                .setMessage("Файлы содержат суммы и покупки. Разрешите запись в отдельную папку. Если Google Drive не предлагает папку, его можно выбрать через «Экспорт JSON».")
                .setNegativeButton("Отмена", null).setPositiveButton("Выбрать папку", (d, w) -> {
                    if (!sameSession(uid, generation)) return;
                    folderRequestUid = uid;
                    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                            | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                    startActivityForResult(intent, BACKUP_FOLDER);
                }).show();
    }

    private void showAccountSettings() {
        FirebaseUser user = auth.getCurrentUser();
        String email = user == null || user.getEmail() == null ? "Личный аккаунт" : user.getEmail();
        showSettingsActions("Аккаунт и синхронизация", email,
                new String[]{"Выйти из аккаунта"}, new Runnable[]{this::signOut});
    }

    private void showSettingsActions(String title, String message, String[] labels, Runnable[] actions) {
        String uid = activeUid;
        long generation = accountGeneration;
        AlertDialog.Builder builder = accountDialogBuilder().setTitle(title)
                .setItems(labels, (dialog, index) -> {
                    if (sameSession(uid, generation)) actions[index].run();
                }).setNegativeButton("Закрыть", null);
        if (message != null) builder.setTitle(title + "\n" + message);
        builder.show();
    }

    private String currentVersionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (android.content.pm.PackageManager.NameNotFoundException ignored) {
            return "";
        }
    }
    private void loadDisplayPreferences(){String saved=getPreferences(MODE_PRIVATE).getString("portfolioSort",PortfolioAnalytics.SORT_SHARE);portfolioSort=PortfolioAnalytics.SORT_RANK.equals(saved)?PortfolioAnalytics.SORT_RANK:PortfolioAnalytics.SORT_SHARE;analyticsPercent=getPreferences(MODE_PRIVATE).getBoolean("analyticsPercent",false);balancesHidden=getPreferences(MODE_PRIVATE).getBoolean("balancesHidden",false);Formats.setRounded(getPreferences(MODE_PRIVATE).getBoolean("roundAmounts",false));Formats.setCurrency(getPreferences(MODE_PRIVATE).getString("displayCurrency","USD"));loadFiatRates();portfolioChart=savedChart("chartPortfolio",PORTFOLIO_CHARTS,PerformanceChartView.Type.VALUE);coinChart=savedChart("chartCoin",COIN_CHARTS,PerformanceChartView.Type.PRICE);}
    private void loadFiatRates(){
        try{
            String raw=getPreferences(MODE_PRIVATE).getString("fiatRates",null);if(raw==null)return;
            JSONObject json=new JSONObject(raw);Map<String,Double> rates=new HashMap<>();
            for(java.util.Iterator<String> it=json.keys();it.hasNext();){String k=it.next();double v=json.optDouble(k,Double.NaN);if(v>0)rates.put(k,v);}
            Formats.setRates(rates);
        }catch(JSONException ignored){}
    }

    private void saveFiatRates(Map<String,Double> rates){
        boolean changed=!rates.equals(Formats.getRates());
        Formats.setRates(new HashMap<>(rates));
        getPreferences(MODE_PRIVATE).edit().putString("fiatRates",new JSONObject(rates).toString()).apply();
        if(changed&&!"USD".equals(Formats.getCurrency())&&displaysValuation()&&!refreshAnalyticsInPlace())render();
    }

    private void setDisplayCurrency(String code){
        Formats.setCurrency(code);
        getPreferences(MODE_PRIVATE).edit().putString("displayCurrency",code).apply();
        calculatedAnalytics=null;
        if(Formats.rate()==null)toast("Курс "+code+" ещё не загружен — суммы пока в USD.");
        render();
    }

    private PerformanceChartView.Type savedChart(String key,PerformanceChartView.Type[] allowed,PerformanceChartView.Type fallback){
        String saved=getPreferences(MODE_PRIVATE).getString(key,fallback.name());
        for(PerformanceChartView.Type type:allowed)if(type.name().equals(saved))return type;
        return fallback;
    }
    private PortfolioAnalytics.Snapshot analyticsSnapshot(){if(calculatedAnalytics==null)calculatedAnalytics=PortfolioAnalytics.calculate(currentHoldings(),quotes,marketRanks);return calculatedAnalytics;}
    private String percent(Double value){return balancesHidden?PRIVATE_VALUE:value==null?"—":Formats.percent(value);}
    private String signedMoney(Double value){return balancesHidden?PRIVATE_VALUE:value==null?"—":Formats.signedMoney(value);}
    private String signedPercent(Double value){return balancesHidden?PRIVATE_VALUE:value==null?"—":Formats.signedPercent(value);}
    private void openAsset(String coin){assetHistoryCoin=null;selectedSection="portfolio";if(!Objects.equals(selectedCoinId,coin)){assetTab="overview";assetDetailsExpanded=false;}selectedCoinId=coin;render();}
    private List<View> visibleAssetRows(){
        List<View> result=new ArrayList<>();
        ViewGroup list=rowsList==null?portfolioRows:rowsList;
        if(list==null)return result;
        android.graphics.Rect visible=new android.graphics.Rect();
        for(int i=0;i<list.getChildCount();i++){
            View row=list.getChildAt(i);
            if(row instanceof FrameLayout && ((FrameLayout)row).getChildCount()==1)
                row=((FrameLayout)row).getChildAt(0);
            if(row.getTag(R.id.aurora_coin_row)!=null&&row.getGlobalVisibleRect(visible))result.add(row);
        }
        return result;
    }

    private static int screenY(View row){
        int[] at=new int[2];row.getLocationOnScreen(at);return at[1];
    }

    private void selectSort(String value){if(value.equals(portfolioSort))return;
        if(motion.enabled()&&portfolioScrollState==AbsListView.OnScrollListener.SCROLL_STATE_IDLE){
            Map<String,Integer> positions=new HashMap<>();
            for(View row:visibleAssetRows())positions.put((String)row.getTag(R.id.aurora_coin_row),screenY(row));
            positionsBeforeSort=positions;
        }
        portfolioSort=value;getPreferences(MODE_PRIVATE).edit().putString("portfolioSort",value).apply();render();}
    private void addSortControls(LinearLayout parent){
        addText(parent,"Сортировка активов",12,MUTED,false);LinearLayout choices=new LinearLayout(this);choices.setOrientation(LinearLayout.HORIZONTAL);
        Button share=selectionButton((PortfolioAnalytics.SORT_SHARE.equals(portfolioSort)?"✓ ":"")+"По доле ↓",PortfolioAnalytics.SORT_SHARE.equals(portfolioSort),()->selectSort(PortfolioAnalytics.SORT_SHARE));
        Button rank=selectionButton((PortfolioAnalytics.SORT_RANK.equals(portfolioSort)?"✓ ":"")+"По рейтингу ↑",PortfolioAnalytics.SORT_RANK.equals(portfolioSort),()->selectSort(PortfolioAnalytics.SORT_RANK));
        LinearLayout.LayoutParams shareParams=new LinearLayout.LayoutParams(0,-2,1);shareParams.setMargins(0,0,dp(6),0);choices.addView(share,shareParams);choices.addView(rank,new LinearLayout.LayoutParams(0,-2,1));parent.addView(choices);
    }
    private void selectBarUnit(boolean percent){if(percent==analyticsPercent)return;analyticsPercent=percent;getPreferences(MODE_PRIVATE).edit().putBoolean("analyticsPercent",percent).apply();render();}
    private String symbols(List<String> ids){List<String> names=new ArrayList<>();for(String id:ids)names.add(asset(id).symbol);return String.join(", ",names);}
    private void renderAnalytics() {
        LinearLayout title=horizontal();
        title.addView(text("Аналитика",23,INK,true),new LinearLayout.LayoutParams(0,-2,1));
        title.addView(new EyeControlView(),new LinearLayout.LayoutParams(dp(48),dp(48)));
        content.addView(title);
        if(!ledgerReady()){addText(content,"Загружаем портфель…",14,MUTED,false);return;}
        AnalyticsHost host=analyticsHost();
        host.detach();
        host.update(analyticsState(analyticsSnapshot()),palette);
        content.addView(host.getSummary(),new LinearLayout.LayoutParams(-1,-2));
        LinearLayout history=new LinearLayout(this);history.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(-1,-2);hp.topMargin=dp(22);
        content.addView(history,hp);
        addText(history,"История портфеля",21,INK,true);
        addAutomaticChart(history,null);
        content.addView(host.getDetails(),new LinearLayout.LayoutParams(-1,-2));
    }

    private AnalyticsHost analyticsHost(){
        if(analyticsHost==null)analyticsHost=new AnalyticsHost(this,new AnalyticsActions(){
            @Override public void openCoin(String id){if(Portfolio.validCoinId(id))openAsset(id);}
            @Override public void bindLogo(ImageView image,TextView fallback,String id,String glyph){logos.bind(image,fallback,id,glyph);}
            @Override public android.graphics.Bitmap cachedLogo(String id){return logos.cached(id);}
            @Override public void loadLogo(String id,kotlin.jvm.functions.Function1<? super android.graphics.Bitmap,kotlin.Unit> done){logos.load(id,b->done.invoke(b));}
        });
        return analyticsHost;
    }

    private AnalyticsState analyticsState(PortfolioAnalytics.Snapshot data){
        List<AnalyticsCoin> coins=new ArrayList<>();
        for(PortfolioAnalytics.Row row:data.rows){
            Portfolio.Asset a=asset(row.coin);
            coins.add(new AnalyticsCoin(row.coin,a.symbol,a.name,a.glyph,row.invested==null?0:row.invested,
                    row.value,row.profit,row.profitPercent,row.sharePercent,row.investedSharePercent));
        }
        List<String> missing=new ArrayList<>();
        for(String coin:data.missingQuotes)missing.add(asset(coin).symbol);
        // Time-weighted return since the first purchase, from the prepared all-time portfolio chart.
        Double portfolioReturn=null;
        PreparedChart chart=readyCharts.get("portfolio");
        PerformanceSeries.Frame all=chart==null?null:chart.frames.get(PerformanceSeries.H_ALL);
        if(all!=null)portfolioReturn=all.twr(all.lastValued());
        return new AnalyticsState(balancesHidden,data.invested,data.complete?data.totalValue:null,
                data.complete?data.totalProfit:null,coins,missing,portfolioReturn);
    }

    /** New quotes on the analytics tab update the Compose state in place, without a rebuild. */
    private boolean refreshAnalyticsInPlace(){
        if(!"analytics".equals(selectedSection)||selectedCoinId!=null||assetHistoryCoin!=null)return false;
        if(analyticsHost==null||!analyticsHost.isShowing()||!ledgerReady())return false;
        analyticsHost.update(analyticsState(analyticsSnapshot()),palette);
        return true;
    }



    private void addValueBar(LinearLayout panel,String label,Double value,double scale,int color) {
        LinearLayout line=horizontal();line.addView(text(label,12,MUTED,false),new LinearLayout.LayoutParams(dp(70),-2));
        ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        bar.setMax(10000);bar.setProgress(balancesHidden||value==null||scale<=0?0:(int)Math.round(value/scale*10000));
        bar.setProgressTintList(ColorStateList.valueOf(color));bar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        line.addView(bar,new LinearLayout.LayoutParams(0,dp(6),1));
        TextView number=text(value==null?"—":money(value),12,INK,true);number.setPadding(dp(5),0,0,0);
        line.addView(number);panel.addView(line);
    }

    private Portfolio.Asset asset(String id){Portfolio.Asset a=customAssets.get(id);return a!=null?a:Portfolio.asset(id);}
    private List<Portfolio.Asset> allAssets(){LinkedHashMap<String,Portfolio.Asset> all=new LinkedHashMap<>();for(Portfolio.Asset a:Portfolio.ASSETS)all.put(a.id,a);all.putAll(customAssets);for(Portfolio.Purchase p:purchases)if(!all.containsKey(p.coin))all.put(p.coin,Portfolio.asset(p.coin));for(Portfolio.BalanceOperation o:balanceOperations)if(!all.containsKey(o.coin))all.put(o.coin,Portfolio.asset(o.coin));return new ArrayList<>(all.values());}
    private void returnToPreviousScreen(){backwardMotion=true;if(assetHistoryCoin!=null){selectedCoinId=assetHistoryCoin;assetHistoryCoin=null;selectedSection="portfolio";render();}else{assetHistoryCoin=null;selectedCoinId=null;selectedSection="portfolio";render();}}
    @Override public void onBackPressed(){if(assetHistoryCoin!=null||selectedCoinId!=null||!"portfolio".equals(selectedSection))returnToPreviousScreen();else super.onBackPressed();}
    /** Coin screen: an editorial header, then «Обзор» (figures and one chart) or «Операции» (one ledger). */
    private void renderAsset(String id){
        Portfolio.Asset definition=asset(id);
        if(!"overview".equals(assetTab)&&!"operations".equals(assetTab))assetTab="overview";
        LinearLayout heading=horizontal();addIcon(heading,"back","К портфелю",this::returnToPreviousScreen);
        heading.addView(new View(this),new LinearLayout.LayoutParams(0,1,1));
        heading.addView(new EyeControlView(),new LinearLayout.LayoutParams(dp(48),dp(48)));content.addView(heading);

        Portfolio.Holding h=ledgerReady()?holding(id):null;
        Double value=h==null?null:holdingValue(h),q=quotes.get(id);
        Double profit=h==null?null:h.totalProfit(value);
        Double change=profit==null||h==null||!(h.grossCost>0)?null:profit/h.grossCost*100;
        int tone=profit==null?MUTED:profit<0?NEGATIVE:POSITIVE;

        LinearLayout hero=horizontal();hero.setGravity(Gravity.TOP);
        LinearLayout names=new LinearLayout(this);names.setOrientation(LinearLayout.VERTICAL);
        names.addView(overline(definition.name));
        TextView symbol=text(definition.symbol,38,INK,false);symbol.setSingleLine(true);symbol.setEllipsize(android.text.TextUtils.TruncateAt.END);
        names.addView(symbol);
        Integer rank=marketRanks.get(id);
        TextView about=text(rank==null?"Цена "+unitPrice(q):"#"+rank+" по капитализации · цена "+unitPrice(q),12,MUTED,false);
        about.setTypeface(VogueTheme.displayItalic(this));about.setTextSize(15);
        names.addView(about);
        hero.addView(names,new LinearLayout.LayoutParams(0,-2,1));
        hero.addView(coinIcon(definition,64));
        LinearLayout heroBlock=new LinearLayout(this);heroBlock.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams heroParams=new LinearLayout.LayoutParams(-1,-2);heroParams.topMargin=dp(6);
        heroBlock.addView(hero,heroParams);
        FrameLayout heroFrame=new ArtFrame(heroBlock);
        LivingArt.Art coinArt=LivingArt.pick(this,"coin",id,palette.dark);
        if(coinArt!=null)heroFrame.addView(new LivingArtView(this,coinArt,true),new FrameLayout.LayoutParams(Math.round(getResources().getDisplayMetrics().widthPixels*.55f),-1,Gravity.END|Gravity.TOP));
        heroFrame.addView(heroBlock,new FrameLayout.LayoutParams(-1,-2));
        content.addView(heroFrame);
        View accent=new View(this);accent.setBackgroundColor(palette.gold);
        LinearLayout.LayoutParams accentParams=new LinearLayout.LayoutParams(dp(36),dp(2));accentParams.setMargins(0,dp(12),0,dp(12));
        heroBlock.addView(accent,accentParams);

        heroBlock.addView(overline("Стоимость позиции"));
        String displayed=!ledgerReady()?"Загрузка…":money(value==null&&h==null?0:value==null?Double.NaN:value);
        TextView amount=text(displayed,36,INK,false);amount.setSingleLine(true);
        amount.setAutoSizeTextTypeUniformWithConfiguration(20,46,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        heroBlock.addView(amount,new LinearLayout.LayoutParams(-1,dp(60)));
        LinearLayout resultLine=horizontal();
        TextView pill=text((profit==null?"":profit<0?"↘ ":"↗ ")+signedPercent(change),13,tone,true);
        pill.setPadding(dp(10),dp(4),dp(10),dp(4));
        if(profit!=null&&!balancesHidden)pill.setBackground(lightSurface(profit<0?palette.dangerBackground:palette.successBackground,profit<0?palette.dangerBackground:palette.successBackground,0,14));
        resultLine.addView(pill);
        TextView absolute=text(signedMoney(profit)+" за всё время",13,MUTED,false);absolute.setPadding(dp(10),0,0,0);
        resultLine.addView(absolute);
        heroBlock.addView(resultLine);

        LinearLayout tabs=segmented(new String[]{"Обзор","Операции"},"operations".equals(assetTab)?1:0,"Вкладка: ",index->{assetTab=index==1?"operations":"overview";render();});
        LinearLayout.LayoutParams tabParams=new LinearLayout.LayoutParams(-1,-2);tabParams.topMargin=dp(20);
        content.addView(tabs,tabParams);
        if("operations".equals(assetTab)){renderAssetOperations(id,definition,h);return;}

        LinearLayout.LayoutParams gap=new LinearLayout.LayoutParams(-1,-2);gap.topMargin=dp(14);
        if(h!=null){
            hairline(content);
            LinearLayout grid=new LinearLayout(this);grid.setOrientation(LinearLayout.VERTICAL);
            figureRow(grid,"Количество",quantity(h.quantity),INK,"Текущая цена",unitPrice(q),INK);
            String result=h.realized!=0?"Реализовано продажами":"Прибыль / убыток";
            String resultValue=h.realized!=0?signedMoney(h.realized):signedMoney(profit);
            int resultColor=h.realized!=0?(h.realized<0?NEGATIVE:POSITIVE):tone;
            // Break-even differs from the average buy price only through fees and adjustments;
            // under a 10% difference one figure (the average buy price) says it all.
            boolean same=!Double.isFinite(h.average)||!Double.isFinite(h.tradeAverage)||h.tradeAverage<=0
                    ||Math.abs(h.average-h.tradeAverage)<h.tradeAverage*0.10;
            if(same){
                figureRow(grid,"Вложено",money(h.cost),INK,"Средняя цена покупки",unitPrice(h.tradeAverage),INK);
                figureRow(grid,result,resultValue,resultColor,h.realized!=0?"Прибыль / убыток":"Доходность",
                        h.realized!=0?signedMoney(profit):signedPercent(change),tone);
            }else{
                figureRow(grid,"Вложено",money(h.cost),INK,"Средняя цена покупки",unitPrice(h.tradeAverage),INK);
                figureRow(grid,"Безубыточность",unitPrice(h.average),INK,result,resultValue,resultColor);
            }
            content.addView(grid);
            if(!h.balanceValid)addText(content,"Отрицательный остаток. Проверьте операции.",12,NEGATIVE,false);
        } else addText(content,ledgerReady()?"Актив без покупок":"Загружаем портфель…",14,MUTED,false);

        LinearLayout chart=new LinearLayout(this);chart.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams chartParams=new LinearLayout.LayoutParams(-1,-2);chartParams.topMargin=dp(20);
        content.addView(chart,chartParams);
        addText(chart,"История",21,INK,true);
        addAutomaticChart(chart,id);

        LinearLayout actions=horizontal();
        actions.addView(primaryButton("Купить",()->showPurchaseFor(null,id)),new LinearLayout.LayoutParams(0,-2,1));
        Button more=button("Операция",()->showOperationMenu(id));
        LinearLayout.LayoutParams moreParams=new LinearLayout.LayoutParams(0,-2,1);moreParams.setMargins(dp(10),0,0,0);
        actions.addView(more,moreParams);
        LinearLayout.LayoutParams actionParams=new LinearLayout.LayoutParams(-1,-2);actionParams.topMargin=dp(16);
        content.addView(actions,actionParams);
    }

    private void showOperationMenu(String id){
        accountDialogBuilder().setTitle(asset(id).symbol+" · Операция")
                .setItems(new String[]{"Продать","Обменять на другую монету","Начисление (стейкинг, аирдроп)","Списать комиссию","Указать фактический остаток"},(d,index)->{
                    if(index==0)showSale(null,id);else if(index==1)showSwap(id);else if(index==2)showIncome(null,id);else showBalanceOperation(null,id,index==3);})
                .setNegativeButton("Закрыть",null).show();
    }

    /** Two figures side by side with a thin rule below: the coin's statement. */
    private void figureRow(LinearLayout grid,String leftLabel,String left,int leftColor,String rightLabel,String right,int rightColor){
        LinearLayout row=horizontal();
        for(int i=0;i<2;i++){
            LinearLayout cell=new LinearLayout(this);cell.setOrientation(LinearLayout.VERTICAL);cell.setPadding(0,dp(10),dp(8),dp(10));
            cell.addView(overline(i==0?leftLabel:rightLabel));
            TextView number=text(i==0?left:right,15,i==0?leftColor:rightColor,true);number.setPadding(0,dp(4),0,0);
            cell.addView(number);
            row.addView(cell,new LinearLayout.LayoutParams(0,-2,1));
        }
        grid.addView(row);
        hairline(grid);
    }

    /** All operations of one coin in one ledger, newest first. */
    private void renderAssetOperations(String id,Portfolio.Asset definition,Portfolio.Holding h){
        LinearLayout.LayoutParams gap=new LinearLayout.LayoutParams(-1,-2);gap.topMargin=dp(16);
        if(h!=null){
            LinearLayout grid=new LinearLayout(this);grid.setOrientation(LinearLayout.VERTICAL);
            hairline(grid);
            figureRow(grid,"Куплено",quantity(h.purchasedQuantity),INK,"Продано",quantity(h.soldQuantity),INK);
            figureRow(grid,"Комиссии",quantity(h.feeQuantity),INK,"Корректировки",signedQuantity(h.adjustmentQuantity),INK);
            content.addView(grid,gap);
        }
        List<Object> rows=new ArrayList<>();
        for(Portfolio.Purchase p:purchases)if(p.coin.equals(id))rows.add(p);
        for(Portfolio.BalanceOperation o:balanceOperations)if(o.coin.equals(id))rows.add(o);
        rows.sort((a,b)->{
            String da=a instanceof Portfolio.Purchase?((Portfolio.Purchase)a).date:((Portfolio.BalanceOperation)a).date;
            String db=b instanceof Portfolio.Purchase?((Portfolio.Purchase)b).date:((Portfolio.BalanceOperation)b).date;
            return db.compareTo(da);
        });
        LinearLayout actions=horizontal();
        actions.addView(primaryButton("Купить",()->showPurchaseFor(null,id)),new LinearLayout.LayoutParams(0,-2,1));
        Button more=button("Операция",()->showOperationMenu(id));
        LinearLayout.LayoutParams moreParams=new LinearLayout.LayoutParams(0,-2,1);moreParams.setMargins(dp(10),0,0,0);
        actions.addView(more,moreParams);
        LinearLayout.LayoutParams actionParams=new LinearLayout.LayoutParams(-1,-2);actionParams.setMargins(0,dp(12),0,dp(6));
        content.addView(actions,actionParams);
        if(rows.isEmpty()){addText(content,"Операций по этой монете пока нет.",14,MUTED,false);return;}
        for(Object row:rows){
            if(row instanceof Portfolio.Purchase){
                Portfolio.Purchase p=(Portfolio.Purchase)row;
                boolean swap=p.id.startsWith("swap_");
                String from=swap?swapSource(p.id):null;
                ledgerRow(swap?"Обмен":"Покупка",Portfolio.displayDate(p.date),"+"+quantity(p.quantity),
                        swap?(from==null?"":I18n.t("из ","from ")+from+" · ")+I18n.t("сделка ","trade ")+money(p.invested):I18n.t("по ","at ")+unitPrice(p.price)+I18n.t(" · вложено "," · invested ")+money(p.invested),
                        INK,()->purchaseActions(p));
            }else{
                Portfolio.BalanceOperation o=(Portfolio.BalanceOperation)row;
                String detail=o.id.startsWith("swap_")?(o.note.isEmpty()?"":o.note)+" · сделка "+money(o.proceeds)
                        :o.isSale()?I18n.t("по ","at ")+unitPrice(o.price)+I18n.t(" · получено "," · received ")+money(o.proceeds)
                        :o.isIncome()?I18n.t("по ","at ")+unitPrice(o.price)+I18n.t(" · доход "," · income ")+money(o.proceeds)
                        :(o.note.isEmpty()?"":balancesHidden?PRIVATE_VALUE:o.note);
                ledgerRow(operationTitle(o),Portfolio.displayDate(o.date),signedQuantity(o.quantity),detail,
                        o.quantity<0?MUTED:INK,()->balanceOperationActions(o));
            }
        }
    }

    /** One ledger line: type and date on the left, amount and detail on the right, a thin rule below. */
    private LinearLayout ledgerRow(String title,String date,String amount,String detail,int amountColor,Runnable open){
        LinearLayout row=horizontal();row.setPadding(0,dp(10),0,dp(10));row.setMinimumHeight(dp(56));
        LinearLayout left=new LinearLayout(this);left.setOrientation(LinearLayout.VERTICAL);
        left.addView(text(title,14,INK,true));left.addView(text(date,12,MUTED,false));
        row.addView(left,new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout right=new LinearLayout(this);right.setOrientation(LinearLayout.VERTICAL);right.setGravity(Gravity.END);
        TextView sum=text(amount,14,amountColor,true);sum.setGravity(Gravity.END);right.addView(sum);
        if(!detail.isEmpty()){TextView more=text(detail,12,MUTED,false);more.setGravity(Gravity.END);right.addView(more);}
        row.addView(right,new LinearLayout.LayoutParams(-2,-2));
        row.setFocusable(true);row.setBackground(tableRowSurface(0));motion.press(row);row.setOnClickListener(v->open.run());
        row.setContentDescription(title+" "+date+". "+amount+". Изменить или удалить");
        content.addView(row);
        hairline(content);
        return row;
    }

    private View assetHeroEmblem(Portfolio.Asset definition){
        if("ethereum".equals(definition.id)){ImageView emblem=new ImageView(this);emblem.setImageResource(R.drawable.aurora_eth_emblem);emblem.setScaleType(ImageView.ScaleType.FIT_CENTER);emblem.setContentDescription("Эмблема Ethereum");return emblem;}
        FrameLayout frame=new FrameLayout(this);FrameLayout logo=coinIcon(definition,84);FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(dp(84),dp(84),Gravity.CENTER);frame.addView(logo,lp);return frame;
    }
    private void assetMetricCell(LinearLayout parent,String label,String value,int color){LinearLayout cell=new LinearLayout(this);cell.setOrientation(LinearLayout.VERTICAL);cell.setPadding(dp(4),dp(8),dp(4),dp(8));cell.addView(text(label,10,MUTED,false));TextView amount=text(value,15,color,true);LinearLayout.LayoutParams amountParams=new LinearLayout.LayoutParams(-1,-2);amountParams.setMargins(0,dp(5),0,0);cell.addView(amount,amountParams);parent.addView(cell,new LinearLayout.LayoutParams(0,-2,1));}
    private void assetMetricPair(LinearLayout panel,String leftLabel,String left,String rightLabel,String right){LinearLayout row=horizontal();assetMetricCell(row,leftLabel,left,INK);assetMetricCell(row,rightLabel,right,INK);panel.addView(row);}

    private void addAssetValueControl(LinearLayout parent,Portfolio.Asset definition,String coin,Double value,double cost){parent.addView(button("История "+definition.symbol,()->openAssetHistory(coin)));}
    private TextView tableCell(String value,int width,boolean heading){TextView cell=text(value,heading?12:14,heading?MUTED:INK,heading);cell.setPadding(dp(9),dp(16),dp(9),dp(16));cell.setLayoutParams(new TableRow.LayoutParams(dp(width),-2));return cell;}
    private void purchaseActions(Portfolio.Purchase purchase){if(!requireRevealed())return;if(purchase.id.startsWith("swap_")){swapActions(purchase.id);return;}String uid=activeUid;long generation=accountGeneration;accountDialogBuilder().setTitle(asset(purchase.coin).symbol+" · "+Portfolio.displayDate(purchase.date)).setItems(new String[]{"Изменить покупку","Удалить покупку"},(d,index)->{if(!sameSession(uid,generation))return;if(index==0)showPurchase(purchase);else confirmDelete(purchase);}).setNegativeButton("Закрыть",null).show();}
    private void chooseAsset(java.util.function.Consumer<Portfolio.Asset> picked){
        String uid=activeUid;long generation=accountGeneration;List<Portfolio.Asset> available=allAssets();LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(18),dp(12),dp(18),dp(12));
        Spinner spinner=new Spinner(this);ArrayAdapter<Portfolio.Asset> adapter=new ArrayAdapter<Portfolio.Asset>(this,android.R.layout.simple_spinner_item,available){
            @Override public View getView(int position,View reused,ViewGroup parent){return assetRow(getItem(position),15,false);}
            @Override public View getDropDownView(int position,View reused,ViewGroup parent){LinearLayout row=assetRow(getItem(position),14,true);row.setPadding(dp(12),dp(6),dp(12),dp(6));return row;}
        };spinner.setAdapter(adapter);box.addView(spinner);
        AlertDialog dialog=accountDialogBuilder().setTitle("Выберите монету").setView(box).setPositiveButton("Продолжить",(d,w)->{if(sameSession(uid,generation))picked.accept(available.get(spinner.getSelectedItemPosition()));}).setNeutralButton("Добавить монету",(d,w)->{if(sameSession(uid,generation))showAddCoin(picked);}).setNegativeButton("Отмена",null).create();showAccountDialog(dialog);
    }
    private void showAddCoin(java.util.function.Consumer<Portfolio.Asset> picked){
        if(repository==null)return;String uid=activeUid;long generation=accountGeneration;
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(18),dp(10),dp(18),dp(10));
        EditText query=input(box,"Название или тикер монеты","",InputType.TYPE_CLASS_TEXT);TextView status=text("",13,MUTED,false);box.addView(status);
        LinearLayout results=new LinearLayout(this);results.setOrientation(LinearLayout.VERTICAL);
        Button search=button("Найти",()->{});box.addView(search);box.addView(results);ScrollView container=new ScrollView(this);container.addView(box);
        AlertDialog dialog=accountDialogBuilder().setTitle("Добавить монету").setView(container).setNegativeButton("Закрыть",null).setNeutralButton("Ввести вручную",(d,w)->{if(sameSession(uid,generation))confirmAsset(null,picked);}).create();
        search.setOnClickListener(v->{String term=query.getText().toString().trim();if(term.isEmpty()){status.setText("Введите название или тикер.");return;}search.setEnabled(false);results.removeAllViews();status.setText("Ищем монеты…");
            io.execute(()->{try{List<Portfolio.Asset> found=CoinGeckoClient.search(term);handler.post(()->{if(!sameSession(uid,generation)||!dialog.isShowing())return;search.setEnabled(true);status.setText(found.isEmpty()?"Монеты не найдены":"");for(Portfolio.Asset a:found){LinearLayout result=assetRow(a,14,true);result.setPadding(dp(8),dp(10),dp(8),dp(10));result.setBackground(background(palette.raised));result.setClickable(true);result.setFocusable(true);result.setContentDescription("Выбрать "+a.name+", "+a.symbol+", ID "+a.id);result.setOnClickListener(v2->{if(sameSession(uid,generation)){dialog.dismiss();confirmAsset(a,picked);}});results.addView(result);}});}catch(IOException ex){handler.post(()->{if(!sameSession(uid,generation)||!dialog.isShowing())return;search.setEnabled(true);status.setText(ex.getMessage());});}});
        });showAccountDialog(dialog);
    }
    private void confirmAsset(Portfolio.Asset proposed,java.util.function.Consumer<Portfolio.Asset> picked){
        if(repository==null)return;String uid=activeUid;long generation=accountGeneration;
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(18),dp(10),dp(18),dp(10));
        LinearLayout preview=new LinearLayout(this);preview.setOrientation(LinearLayout.VERTICAL);box.addView(preview);
        if(proposed!=null)preview.addView(assetRow(proposed,17,false));
        EditText id=input(box,"ID CoinGecko",proposed==null?"":proposed.id,InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        EditText name=input(box,"Название монеты",proposed==null?"":proposed.name,InputType.TYPE_CLASS_TEXT);
        EditText symbol=input(box,"Тикер",proposed==null?"":proposed.symbol,InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        TextView error=text("",12,0xffc84d62,false);box.addView(error);ScrollView container=new ScrollView(this);container.addView(box);
        AlertDialog dialog=accountDialogBuilder().setTitle("Данные монеты").setView(container).setPositiveButton("Добавить",null).setNegativeButton("Отмена",null).create();
        final Runnable[] previewUpdate={null};
        id.addTextChangedListener(watch(()->{
            if(previewUpdate[0]!=null)handler.removeCallbacks(previewUpdate[0]);
            preview.removeAllViews();
            String exactId=id.getText().toString().trim().toLowerCase(Locale.ROOT);
            if(!Portfolio.validCoinId(exactId))return;
            previewUpdate[0]=()->{if(sameSession(uid,generation)&&dialog.isShowing()){
                String label=name.getText().toString().trim();String ticker=symbol.getText().toString().trim().toUpperCase(Locale.ROOT);
                preview.removeAllViews();preview.addView(assetRow(new Portfolio.Asset(exactId,ticker.isEmpty()?exactId:ticker,label.isEmpty()?"Монета":label,"◈"),17,false));
            }};
            handler.postDelayed(previewUpdate[0],800);
        }));
        dialog.setOnDismissListener(d->{if(previewUpdate[0]!=null)handler.removeCallbacks(previewUpdate[0]);});
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{if(!sameSession(uid,generation)){dialog.dismiss();return;}
            try{Portfolio.Asset a=new Portfolio.Asset(id.getText().toString().trim().toLowerCase(Locale.ROOT),symbol.getText().toString().trim().toUpperCase(Locale.ROOT),name.getText().toString().trim(),"◈");Portfolio.validateAsset(a);Portfolio.Asset previous=customAssets.put(a.id,a);render();
                operation(done->repository.upsertAsset(a,problem->{if(sameSession(uid,generation)&&problem!=null){if(previous==null)customAssets.remove(a.id);else customAssets.put(a.id,previous);render();}done.done(problem);}));dialog.dismiss();if(picked!=null)picked.accept(a);
            }catch(IllegalArgumentException ex){error.setText(ex.getMessage());}
        }));showAccountDialog(dialog);
    }
    private void updateCloudStatus(){
        if(cloudStatus==null)return;
        String readError=purchasesError!=null?purchasesError:assetsError!=null?assetsError:balanceError;
        if(readError!=null||cloudError!=null){cloudStatus.setText(balancesHidden?"Ошибка облака. Проверьте подключение и доступ к данным.":"Ошибка облака: "+(readError!=null?readError:cloudError));cloudStatus.setTextColor(NEGATIVE);}
        else if(pendingWrites||assetsPendingWrites||operationsPendingWrites||outstanding>0){cloudStatus.setText("◷ Сохраняем…");cloudStatus.setTextColor(PURPLE);}
        else if(!purchasesLoaded||!assetsLoaded||!operationsLoaded){cloudStatus.setText("◷ Загружаем портфель…");cloudStatus.setTextColor(MUTED);}
        else if(fromCache||assetsFromCache||operationsFromCache){cloudStatus.setText("◷ Подключаемся…");cloudStatus.setTextColor(MUTED);}
        else{cloudStatus.setText("✓ Синхронизировано");cloudStatus.setTextColor(POSITIVE);}
    }
    private void operation(java.util.function.Consumer<CloudRepository.Completion> action){
        if(repository==null)return;
        String uid=activeUid;long generation=accountGeneration;invalidateHistoricalLedger();outstanding++;cloudError=null;updateCloudStatus();
        try{action.accept(error->{if(!sameSession(uid,generation))return;outstanding=Math.max(0,outstanding-1);if(error!=null){cloudError=error;toast(privateMessage("Не удалось сохранить: "+error));}updateCloudStatus();queueLedgerBackup();});}
        catch(RuntimeException ex){outstanding=Math.max(0,outstanding-1);cloudError=ex.getMessage();updateCloudStatus();toast(privateMessage("Ошибка: "+ex.getMessage()));}
    }
    private EditText input(LinearLayout box,String label,String value,int type){addText(box,label,13,MUTED,false);EditText field=new NumberField(this);field.setSingleLine();field.setInputType(type);field.setTextColor(INK);field.setHintTextColor(MUTED);field.setMinHeight(dp(52));field.setMinimumHeight(dp(52));field.setPadding(dp(12),dp(10),dp(12),dp(10));field.setBackground(interactiveSurface(palette.raised,palette.raised,LINE));field.setText(value);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,dp(3),0,dp(10));box.addView(field,lp);return field;}
    private boolean sameAccount(String uid){FirebaseUser signed=auth==null?null:auth.getCurrentUser();return !isFinishing()&&!isDestroyed()&&repository!=null&&uid!=null&&signed!=null&&uid.equals(signed.getUid())&&uid.equals(activeUid);}
    private boolean sameSession(String uid,long generation){return generation==accountGeneration&&sameAccount(uid);}
    private void showPurchase(Portfolio.Purchase existing){
        if(!requireRevealed()||repository==null||!requireLedgerReady())return;
        if(existing!=null){showPurchaseFor(existing,existing.coin);return;}
        if(selectedCoinId!=null){showPurchaseFor(null,selectedCoinId);return;}
        chooseAsset(a->showPurchaseFor(null,a.id));
    }
    private void showPurchaseFor(Portfolio.Purchase existing,String coinId){
        if(!requireRevealed()||repository==null||!requireLedgerReady())return;
        String dialogUid=activeUid;long dialogGeneration=accountGeneration;
        android.app.Dialog dialog = new android.app.Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(12), dp(6), dp(12), dp(8));
        box.setTag("aurora.purchasePage");
        box.setFocusableInTouchMode(true);
        LinearLayout heading = horizontal();
        addIcon(heading, "back", "Закрыть форму", dialog::dismiss);
        heading.addView(text(existing == null ? "Добавить покупку" : "Изменить покупку", 21, INK, true),
                new LinearLayout.LayoutParams(0, -2, 1));
        box.addView(heading);
        Portfolio.Asset definition = asset(coinId);
        LinearLayout selection = purchaseFormRow(box);
        selection.addView(coinIcon(definition, 38));
        TextView coin = text(definition.name + " · " + definition.symbol, 15, INK, true);
        coin.setPadding(dp(11), 0, 0, 0);
        selection.addView(coin, new LinearLayout.LayoutParams(0, -2, 1));

        LinearLayout dateRow = purchaseFormRow(box);
        EditText date = purchaseFormField(dateRow, "calendar", "Дата покупки",
                Portfolio.displayDate(existing == null ? LocalDate.now().toString() : existing.date),
                InputType.TYPE_CLASS_TEXT);
        date.setHint("ДД-ММ-ГГГГ");
        addIcon(dateRow, "calendar", "Выбрать дату", () -> {
            LocalDate d = LocalDate.now();
            try { d = LocalDate.parse(Portfolio.parseDisplayDate(date.getText().toString().trim())); }
            catch (IllegalArgumentException ignored) {}
            DatePickerDialog picker = new DatePickerDialog(this,
                    (v, y, m, day) -> date.setText(String.format(Locale.ROOT, "%02d-%02d-%04d", day, m + 1, y)),
                    d.getYear(), d.getMonthValue() - 1, d.getDayOfMonth());
            picker.getDatePicker().setMaxDate(System.currentTimeMillis());
            showAccountDialog(picker);
        });
        int decimal = InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL;
        EditText price = purchaseFormField(purchaseFormRow(box), "currency", "Цена за 1 " + definition.symbol + " (USD)",
                existing == null ? "" : Double.toString(existing.price), decimal);
        EditText qty = purchaseFormField(purchaseFormRow(box), "coins", "Количество (" + definition.symbol + ")",
                existing == null ? "" : Double.toString(existing.quantity), decimal);
        EditText amount = purchaseFormField(purchaseFormRow(box), "fee", "Вложено с комиссией (USD)",
                existing == null ? "" : Double.toString(existing.invested), decimal);
        TextView calculation=text("",12,MUTED,false);box.addView(calculation);
        final boolean[] manual={existing!=null},programmatic={false};
        Runnable recalculate=()->{
            try{double nominal=number(price)*number(qty);if(!Double.isFinite(nominal))return;
                if(!manual[0]){programmatic[0]=true;amount.setText(Double.toString(nominal));programmatic[0]=false;}
                double actual=number(amount);calculation.setText("Цена × количество: "+money(nominal)+"\nРазница с вложенной суммой: "+money(actual-nominal));
            }catch(IllegalArgumentException ignored){calculation.setText("");}
        };
        TextWatcher tradeWatcher=watch(recalculate);price.addTextChangedListener(tradeWatcher);qty.addTextChangedListener(tradeWatcher);
        amount.addTextChangedListener(watch(()->{if(!programmatic[0]){manual[0]=true;recalculate.run();}}));
        box.addView(button("Подставить цену × количество",()->{manual[0]=false;recalculate.run();}));
        if(existing!=null)recalculate.run();
        TextView error = text("", 12, NEGATIVE, false);
        error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        box.addView(error);
        LinearLayout actions = horizontal();
        actions.addView(button("Отмена", dialog::dismiss), new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams saveParams = new LinearLayout.LayoutParams(0, -2, 1.25f);
        saveParams.leftMargin = dp(8);
        actions.addView(primaryButton(existing == null ? "✓  Добавить" : "✓  Сохранить", () -> {
            if(!dialog.isShowing())return;
            if(!sameSession(dialogUid,dialogGeneration)){dialog.dismiss();return;}
            try{Portfolio.Purchase purchase=new Portfolio.Purchase(existing==null?UUID.randomUUID().toString():existing.id,coinId,number(qty),number(price),Portfolio.parseDisplayDate(date.getText().toString().trim()),number(amount));Portfolio.validate(purchase);if(!requireLedgerReady())return;validateBalances(changedPurchases(purchase,null),balanceOperations);requestedBackupEdits.put(purchase.id,purchase);operation(done->repository.upsert(purchase,done));dialog.dismiss();}
            catch(IllegalArgumentException ex){error.setText(ex instanceof NumberFormatException?"Укажите корректную цену, количество и вложенную сумму.":ex.getMessage());}
        }), saveParams);
        box.addView(actions);
        box.addView(new View(this), new LinearLayout.LayoutParams(-1, 0, 1));

        ScrollView formScroll = new ScrollView(this);
        formScroll.setFillViewport(true);
        formScroll.addView(box);
        dialog.setContentView(formScroll);
        Window window = dialog.getWindow();
        if (window != null) window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        box.requestFocus();
        showAccountDialog(dialog);
        if (window != null) window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    private LinearLayout purchaseFormRow(LinearLayout box) {
        LinearLayout row = horizontal();
        row.setMinimumHeight(dp(52));
        row.setPadding(dp(10), dp(2), dp(10), dp(2));
        row.setTag("aurora.purchaseRow");
        row.setBackground(referenceSurface(16));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(6);
        box.addView(row, params);
        return row;
    }

    private EditText purchaseFormField(LinearLayout row, String icon, String title, String value, int type) {
        AuroraIconView glyph = settingsGlyph(icon, PURPLE);
        glyph.setTag("aurora.purchaseGlyph");
        row.addView(glyph, new LinearLayout.LayoutParams(dp(30), dp(30)));
        TextView label = text(title, 13, INK, false);
        label.setPadding(dp(7), 0, dp(3), 0);
        row.addView(label, new LinearLayout.LayoutParams(0, -2, 1.15f));
        EditText field = new NumberField(this);
        field.setId(View.generateViewId());
        field.setTag("aurora.purchaseField");
        field.setSingleLine(true);
        field.setInputType(type);
        field.setTextSize(15);
        field.setTextColor(INK);
        field.setHintTextColor(MUTED);
        field.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        field.setPadding(0, dp(4), 0, dp(4));
        field.setMinimumHeight(dp(48));
        field.setBackgroundColor(Color.TRANSPARENT);
        field.setText(value);
        label.setLabelFor(field.getId());
        row.addView(field, new LinearLayout.LayoutParams(0, -2, 1.3f));
        // A tap anywhere on the row edits the value, with the cursor after the last digit.
        View.OnClickListener edit = v -> {
            field.requestFocus();
            field.setSelection(field.length());
            android.view.inputmethod.InputMethodManager keyboard = getSystemService(android.view.inputmethod.InputMethodManager.class);
            if (keyboard != null) keyboard.showSoftInput(field, 0);
        };
        label.setOnClickListener(edit);
        row.setOnClickListener(edit);
        return field;
    }
    private double number(EditText field){String raw=field.getText().toString().trim().replace(" ","").replace("\u00a0","").replace("\u202f","");if(raw.indexOf('.')>=0&&raw.indexOf(',')>=0)raw=raw.replace(",","");return Double.parseDouble(raw.replace(',','.'));}
    private TextWatcher watch(Runnable after){return new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int count,int afterCount){}public void onTextChanged(CharSequence s,int st,int before,int count){}public void afterTextChanged(Editable e){after.run();}};}
    private void confirmDelete(Portfolio.Purchase p){
        if(!requireRevealed()||!requireLedgerReady())return;String uid=activeUid;long generation=accountGeneration;
        accountDialogBuilder().setTitle("Удалить покупку?").setMessage("Покупка будет удалена с телефона и из облака. Восстановление — из JSON-копии.").setNegativeButton("Отмена",null).setPositiveButton("Удалить",(d,w)->{if(sameSession(uid,generation)&&requireLedgerReady())try{validateBalances(changedPurchases(null,p.id),balanceOperations);requestedBackupEdits.put(p.id,null);operation(done->repository.delete(p.id,done));}catch(IllegalArgumentException ex){toast(ex.getMessage());}}).show();
    }
    private void balanceOperationActions(Portfolio.BalanceOperation o){
        if(o.id.startsWith("swap_")){swapActions(o.id);return;}
        if(!requireRevealed())return;String uid=activeUid;long generation=accountGeneration;accountDialogBuilder().setTitle(operationTitle(o)+" · "+Portfolio.displayDate(o.date)).setItems(new String[]{"Изменить операцию","Удалить операцию"},(d,index)->{if(!sameSession(uid,generation))return;if(index==0){if(o.isSale())showSale(o,o.coin);else if(o.isIncome())showIncome(o,o.coin);else showBalanceOperation(o,o.coin,"fee".equals(o.type));}else confirmDeleteBalanceOperation(o);}).setNegativeButton("Закрыть",null).show();
    }
    private void confirmDeleteBalanceOperation(Portfolio.BalanceOperation o){
        if(!requireRevealed()||!requireLedgerReady())return;String uid=activeUid;long generation=accountGeneration;
        accountDialogBuilder().setTitle("Удалить операцию?").setMessage("Изменение "+signedQuantity(o.quantity)+" "+asset(o.coin).symbol+" будет отменено. История покупок и вложенная сумма сохранятся.").setNegativeButton("Отмена",null).setPositiveButton("Удалить",(d,w)->{if(sameSession(uid,generation)&&requireLedgerReady())try{List<Portfolio.BalanceOperation> candidate=changedOperations(null,o.id);validateBalances(purchases,candidate);operation(done->repository.deleteBalanceOperation(o.id,done));}catch(IllegalArgumentException ex){toast(ex.getMessage());}}).show();
    }
    private void showBalanceOperation(Portfolio.BalanceOperation existing,String coinId,boolean fee){
        if(!requireRevealed()||repository==null||!requireLedgerReady())return;String uid=activeUid;long generation=accountGeneration;Portfolio.Asset definition=asset(coinId);boolean actualBalance=existing==null&&!fee;
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(20),dp(8),dp(20),dp(8));addAssetTitle(box,definition,17);
        EditText date=input(box,"Дата, ДД-ММ-ГГГГ",Portfolio.displayDate(existing==null?LocalDate.now().toString():existing.date),InputType.TYPE_CLASS_TEXT);
        box.addView(button("Выбрать дату",()->{LocalDate selected=LocalDate.now();try{selected=LocalDate.parse(Portfolio.parseDisplayDate(date.getText().toString().trim()));}catch(IllegalArgumentException ignored){}DatePickerDialog picker=new DatePickerDialog(this,(view,y,m,day)->date.setText(String.format(Locale.ROOT,"%02d-%02d-%04d",day,m+1,y)),selected.getYear(),selected.getMonthValue()-1,selected.getDayOfMonth());picker.getDatePicker().setMaxDate(System.currentTimeMillis());showAccountDialog(picker);}));
        String label=fee?"Списать монет, "+definition.symbol:actualBalance?"Фактический остаток, "+definition.symbol:"Изменение количества со знаком + или −, "+definition.symbol;
        String value=existing!=null?Double.toString(fee?-existing.quantity:existing.quantity):actualBalance?Double.toString(currentQuantity(coinId)):"";
        EditText amount=input(box,label,value,InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL|(!fee&&!actualBalance?InputType.TYPE_NUMBER_FLAG_SIGNED:0));
        EditText note=input(box,"Комментарий",existing==null?"":existing.note,InputType.TYPE_CLASS_TEXT);
        TextView preview=text("",13,INK,true);box.addView(preview);TextView error=text("",12,0xffc84d62,false);box.addView(error);
        Runnable updatePreview=()->{try{double entered=number(amount);if(!Double.isFinite(entered))throw new IllegalArgumentException();double current=currentQuantity(coinId),delta=actualBalance?Portfolio.quantityDifference(entered,current):fee?-entered:entered;double after=existing==null?current+delta:current-existing.quantity+delta;preview.setText("Сейчас: "+quantity(current)+" "+definition.symbol+"\nИзменение: "+signedQuantity(delta)+"\nПосле операции: "+quantity(after));}catch(IllegalArgumentException ex){preview.setText("Укажите количество монет.");}};
        amount.addTextChangedListener(watch(updatePreview));updatePreview.run();ScrollView container=new ScrollView(this);container.addView(box);
        AlertDialog dialog=accountDialogBuilder().setTitle(fee?(existing==null?"Списать комиссию":"Изменить комиссию"):actualBalance?"Указать фактический остаток":"Изменить корректировку").setView(container).setNegativeButton("Отмена",null).setPositiveButton(actualBalance?"Проверить разницу":"Сохранить",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(!sameSession(uid,generation)){dialog.dismiss();return;}if(!requireLedgerReady())return;
            try{double entered=number(amount);if(!Double.isFinite(entered))throw new IllegalArgumentException("Укажите конечное число монет.");if(fee&&entered<=0)throw new IllegalArgumentException("Комиссия должна быть больше нуля.");if(actualBalance&&(entered<0||entered>Portfolio.MAX_INPUT))throw new IllegalArgumentException("Фактический остаток должен быть от 0 до 10¹⁵ монет.");
                double before=currentQuantity(coinId),delta=actualBalance?Portfolio.quantityDifference(entered,before):fee?-entered:entered;if(actualBalance&&delta==0)throw new IllegalArgumentException("Остаток уже соответствует указанному. Корректировка не требуется.");
                Portfolio.BalanceOperation o=new Portfolio.BalanceOperation(existing==null?UUID.randomUUID().toString():existing.id,coinId,fee?"fee":"adjustment",delta,Portfolio.parseDisplayDate(date.getText().toString().trim()),note.getText().toString().trim());Portfolio.validate(o);validateBalances(purchases,changedOperations(o,null));updatePreview.run();
                if(actualBalance){accountDialogBuilder().setTitle("Применить корректировку?").setMessage("Текущий остаток: "+quantity(before)+" "+definition.symbol+"\nФактический остаток: "+quantity(entered)+"\nЗапишем изменение: "+signedQuantity(delta)+"\nВложенная сумма останется прежней.").setNegativeButton("Назад",null).setPositiveButton("Применить",(confirmation,which)->{if(!sameSession(uid,generation)||!requireLedgerReady())return;try{if(Double.compare(currentQuantity(coinId),before)!=0)throw new IllegalArgumentException("Остаток изменился. Проверьте разницу ещё раз.");validateBalances(purchases,changedOperations(o,null));operation(done->repository.upsertBalanceOperation(o,done));dialog.dismiss();}catch(IllegalArgumentException ex){error.setText(ex.getMessage());}}).show();}
                else{operation(done->repository.upsertBalanceOperation(o,done));dialog.dismiss();}
            }catch(IllegalArgumentException ex){error.setText(ex instanceof NumberFormatException?"Укажите корректное количество монет.":ex.getMessage());}
        }));showFormDialog(dialog);
    }
    /** Ticker of the coin given away in the swap with this id, if known. */
    private String swapSource(String id){
        for(Portfolio.BalanceOperation o:balanceOperations)if(o.id.equals(id))return asset(o.coin).symbol;
        return null;
    }

    /** A swap is one sale and one purchase sharing an id: it is shown and deleted as one. */
    private void swapActions(String id){
        String uid=activeUid;long generation=accountGeneration;
        accountDialogBuilder().setTitle("Обмен").setMessage("Обмен хранится как продажа одной монеты и покупка другой на ту же сумму. Чтобы изменить его, удалите и запишите заново.")
                .setNegativeButton("Закрыть",null).setPositiveButton("Удалить обмен",(d,w)->{
                    if(!sameSession(uid,generation)||!requireLedgerReady())return;
                    try{
                        List<Portfolio.Purchase> buys=changedPurchases(null,id);
                        List<Portfolio.BalanceOperation> ops=changedOperations(null,id);
                        validateBalances(buys,ops);
                        operation(done->repository.delete(id,error->{if(error!=null)done.done(error);else repository.deleteBalanceOperation(id,done);}));
                    }catch(IllegalArgumentException ex){toast(ex.getMessage());}
                }).show();
    }

    /** Swap A → B: a sale of A at the deal value and a purchase of B for the same value, saved together. */
    private void showSwap(String coinId){
        if(!requireRevealed()||repository==null||!requireLedgerReady())return;
        String uid=activeUid;long generation=accountGeneration;Portfolio.Asset from=asset(coinId);
        Portfolio.Asset[] to={null};
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(20),dp(8),dp(20),dp(8));
        addText(box,"Отдаёте "+from.symbol,19,INK,false);
        int decimal=InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL;
        EditText date=input(box,"Дата, ДД-ММ-ГГГГ",Portfolio.displayDate(LocalDate.now().toString()),InputType.TYPE_CLASS_TEXT);
        EditText given=input(box,"Отдано, "+from.symbol,"",decimal);
        Button target=button("Выбрать монету, которую получаете",()->{});
        box.addView(target);
        EditText received=input(box,"Получено монет","",decimal);
        EditText value=input(box,"Стоимость сделки, USD","",decimal);
        TextView preview=text("",13,INK,true);box.addView(preview);TextView error=text("",12,0xffc84d62,false);box.addView(error);
        boolean[] valueEdited={false},filling={false};
        Runnable update=()->{
            try{
                double give=number(given);Double quote=quotes.get(coinId);
                if(!valueEdited[0]&&quote!=null&&Double.isFinite(give*quote)){filling[0]=true;value.setText(String.format(Locale.ROOT,"%.2f",give*quote));filling[0]=false;}
                double deal=number(value);
                Portfolio.Holding h=holding(coinId);
                double cost=h==null||!(h.quantity>0)?0:h.cost*Math.min(1,give/h.quantity);
                preview.setText("Остаток "+from.symbol+": "+quantity(h==null?0:h.quantity)+" → "+quantity((h==null?0:h.quantity)-give)
                        +"\nПрибыль по "+from.symbol+" при обмене: "+signedMoney(deal-cost)
                        +(to[0]==null?"":"\nСебестоимость "+to[0].symbol+": "+money(deal)));
            }catch(IllegalArgumentException ex){preview.setText("Укажите количества и стоимость сделки.");}
        };
        target.setOnClickListener(v->chooseAsset(picked->{to[0]=picked;target.setText("Получаете: "+picked.symbol);received.setHint("Получено, "+picked.symbol);update.run();}));
        given.addTextChangedListener(watch(update));received.addTextChangedListener(watch(update));
        value.addTextChangedListener(watch(()->{if(!filling[0])valueEdited[0]=true;update.run();}));
        update.run();
        ScrollView container=new ScrollView(this);container.addView(box);
        AlertDialog dialog=accountDialogBuilder().setTitle("Обмен "+from.symbol).setView(container).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(!sameSession(uid,generation)){dialog.dismiss();return;}if(!requireLedgerReady())return;
            try{
                if(to[0]==null)throw new IllegalArgumentException("Выберите монету, которую получаете.");
                if(to[0].id.equals(coinId))throw new IllegalArgumentException("Выберите другую монету.");
                double give=number(given),get=number(received),deal=number(value);
                if(!(give>0)||!(get>0))throw new IllegalArgumentException("Количества должны быть больше нуля.");
                if(!(deal>=0))throw new IllegalArgumentException("Укажите стоимость сделки.");
                String id="swap_"+UUID.randomUUID().toString().replace("-","");
                String when=Portfolio.parseDisplayDate(date.getText().toString().trim());
                Portfolio.BalanceOperation out=Portfolio.BalanceOperation.sale(id,coinId,give,deal/give,deal,when,"на "+to[0].symbol);
                Portfolio.Purchase in=new Portfolio.Purchase(id,to[0].id,get,deal/get,when,deal);
                Portfolio.validate(out);Portfolio.validate(in);
                List<Portfolio.Purchase> buys=changedPurchases(in,null);
                validateBalances(buys,changedOperations(out,null));
                List<Portfolio.Asset> extra=new ArrayList<>();
                if(!customAssets.containsKey(to[0].id)&&Portfolio.asset(to[0].id)!=null&&!Portfolio.ASSETS.contains(Portfolio.asset(to[0].id)))extra.add(to[0]);
                operation(done->repository.importPortfolio(java.util.Collections.singletonList(in),extra,java.util.Collections.singletonList(out),done));
                dialog.dismiss();
            }catch(IllegalArgumentException ex){error.setText(ex instanceof NumberFormatException?"Проверьте числа.":ex.getMessage());}
        }));showFormDialog(dialog);
    }

    /** Income: staking, earn, airdrop. The coins' value at receipt is their cost basis and is income. */
    private void showIncome(Portfolio.BalanceOperation existing,String coinId){
        if(!requireRevealed()||repository==null||!requireLedgerReady())return;
        String uid=activeUid;long generation=accountGeneration;Portfolio.Asset definition=asset(coinId);
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(20),dp(8),dp(20),dp(8));addAssetTitle(box,definition,17);
        int decimal=InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL;
        Double quote=quotes.get(coinId);
        EditText date=input(box,"Дата, ДД-ММ-ГГГГ",Portfolio.displayDate(existing==null?LocalDate.now().toString():existing.date),InputType.TYPE_CLASS_TEXT);
        EditText amount=input(box,"Получено, "+definition.symbol,existing==null?"":Double.toString(existing.quantity),decimal);
        EditText price=input(box,"Цена за 1 "+definition.symbol+" в день начисления, USD",existing!=null?Double.toString(existing.price):quote!=null?Double.toString(quote):"",decimal);
        EditText note=input(box,"Источник (стейкинг, Earn, аирдроп)",existing==null?"":existing.note,InputType.TYPE_CLASS_TEXT);
        TextView preview=text("",13,INK,true);box.addView(preview);TextView error=text("",12,0xffc84d62,false);box.addView(error);
        Runnable update=()->{try{preview.setText("Доход: "+money(number(amount)*number(price))+"\nЭто же — себестоимость полученных монет.");}catch(IllegalArgumentException ex){preview.setText("Укажите количество и цену.");}};
        amount.addTextChangedListener(watch(update));price.addTextChangedListener(watch(update));update.run();
        ScrollView container=new ScrollView(this);container.addView(box);
        AlertDialog dialog=accountDialogBuilder().setTitle(existing==null?"Начисление "+definition.symbol:"Изменить начисление").setView(container).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(!sameSession(uid,generation)){dialog.dismiss();return;}if(!requireLedgerReady())return;
            try{
                double q=number(amount),unit=number(price);
                Portfolio.BalanceOperation o=Portfolio.BalanceOperation.income(existing==null?UUID.randomUUID().toString():existing.id,coinId,q,unit,q*unit,
                        Portfolio.parseDisplayDate(date.getText().toString().trim()),note.getText().toString().trim());
                Portfolio.validate(o);validateBalances(purchases,changedOperations(o,null));
                operation(done->repository.upsertBalanceOperation(o,done));dialog.dismiss();
            }catch(IllegalArgumentException ex){error.setText(ex instanceof NumberFormatException?"Проверьте количество и цену.":ex.getMessage());}
        }));showFormDialog(dialog);
    }

    private static String operationTitle(Portfolio.BalanceOperation o){
        if(o.id.startsWith("swap_"))return "Обмен";
        return o.isSale()?"Продажа":o.isIncome()?"Начисление":"fee".equals(o.type)?"Комиссия":"Корректировка";
    }

    /** Sale form: quantity, price, USD actually received (after the exchange fee), date and note. */
    private void showSale(Portfolio.BalanceOperation existing,String coinId){
        if(!requireRevealed()||repository==null||!requireLedgerReady())return;
        String uid=activeUid;long generation=accountGeneration;Portfolio.Asset definition=asset(coinId);
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(20),dp(8),dp(20),dp(8));addAssetTitle(box,definition,17);
        EditText date=input(box,"Дата, ДД-ММ-ГГГГ",Portfolio.displayDate(existing==null?LocalDate.now().toString():existing.date),InputType.TYPE_CLASS_TEXT);
        box.addView(button("Выбрать дату",()->{LocalDate selected=LocalDate.now();try{selected=LocalDate.parse(Portfolio.parseDisplayDate(date.getText().toString().trim()));}catch(IllegalArgumentException ignored){}DatePickerDialog picker=new DatePickerDialog(this,(view,y,m,day)->date.setText(String.format(Locale.ROOT,"%02d-%02d-%04d",day,m+1,y)),selected.getYear(),selected.getMonthValue()-1,selected.getDayOfMonth());picker.getDatePicker().setMaxDate(System.currentTimeMillis());showAccountDialog(picker);}));
        int decimal=InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL;
        Double quote=quotes.get(coinId);
        EditText amount=input(box,"Продано, "+definition.symbol,existing==null?"":Double.toString(existing.soldQuantity()),decimal);
        EditText price=input(box,"Цена за 1 "+definition.symbol+", USD",existing!=null?Double.toString(existing.price):quote!=null?Double.toString(quote):"",decimal);
        EditText received=input(box,"Получено на счёт, USD (после комиссии биржи)",existing==null?"":Double.toString(existing.proceeds),decimal);
        EditText note=input(box,"Комментарий",existing==null?"":existing.note,InputType.TYPE_CLASS_TEXT);
        TextView preview=text("",13,INK,true);box.addView(preview);TextView error=text("",12,0xffc84d62,false);box.addView(error);
        boolean[] receivedEdited={existing!=null};
        boolean[] filling={false};
        Runnable updatePreview=()->{
            try{
                double sold=number(amount),unit=number(price);
                if(!receivedEdited[0]&&Double.isFinite(sold*unit)){filling[0]=true;received.setText(Formats.getRounded()?String.format(Locale.ROOT,"%.0f",sold*unit):String.format(Locale.ROOT,"%.2f",sold*unit));filling[0]=false;}
                double proceeds=number(received);
                Portfolio.Holding before=holding(coinId);
                double held=before==null?0:before.quantity+(existing==null?0:existing.soldQuantity());
                double basis=before==null?0:before.cost;
                if(existing!=null&&held>0){/* editing: approximate the basis before this sale */basis=before.cost+existing.soldQuantity()*(before.quantity>0?before.cost/before.quantity:0);}
                double cost=held>0?basis*Math.min(1,sold/held):0;
                preview.setText("Остаток: "+quantity(held)+" → "+quantity(held-sold)+" "+definition.symbol
                        +"\nСебестоимость проданного: "+money(cost)+" (по средней цене)"
                        +"\nПрибыль по сделке: "+signedMoney(proceeds-cost));
            }catch(IllegalArgumentException ex){preview.setText("Укажите количество, цену и полученную сумму.");}
        };
        amount.addTextChangedListener(watch(updatePreview));price.addTextChangedListener(watch(updatePreview));
        received.addTextChangedListener(watch(()->{if(!filling[0])receivedEdited[0]=true;updatePreview.run();}));
        updatePreview.run();
        ScrollView container=new ScrollView(this);container.addView(box);
        AlertDialog dialog=accountDialogBuilder().setTitle(existing==null?"Продажа "+definition.symbol:"Изменить продажу").setView(container).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(!sameSession(uid,generation)){dialog.dismiss();return;}if(!requireLedgerReady())return;
            try{
                double sold=number(amount),unit=number(price),proceeds=number(received);
                if(!(sold>0))throw new IllegalArgumentException("Количество проданных монет должно быть больше нуля.");
                Portfolio.BalanceOperation o=Portfolio.BalanceOperation.sale(existing==null?UUID.randomUUID().toString():existing.id,coinId,sold,unit,proceeds,Portfolio.parseDisplayDate(date.getText().toString().trim()),note.getText().toString().trim());
                Portfolio.validate(o);validateBalances(purchases,changedOperations(o,null));
                operation(done->repository.upsertBalanceOperation(o,done));dialog.dismiss();
            }catch(IllegalArgumentException ex){error.setText(ex instanceof NumberFormatException?"Проверьте числа: количество, цену и сумму.":ex.getMessage());}
        }));showFormDialog(dialog);
    }

    private void signOut(){
        if(pendingWrites||assetsPendingWrites||operationsPendingWrites||outstanding>0){accountDialogBuilder().setTitle("Есть несохранённые изменения").setMessage("Дождитесь сохранения. Выход сейчас может прервать отправку изменений.").setPositiveButton("Понятно",null).show();return;}
        accountDialogBuilder().setTitle("Выйти из аккаунта?").setMessage("Портфель останется в вашем аккаунте. Для следующего входа потребуется интернет.").setNegativeButton("Отмена",null).setPositiveButton("Выйти",(d,w)->{googleClient().signOut();auth.signOut();}).show();
    }
    private void exportFile(){
        if(!exportReady()){toast("Дождитесь загрузки покупок, монет и комиссий без ошибок перед экспортом.");return;}
        final String uid=activeUid;final long generation=accountGeneration;
        accountDialogBuilder().setTitle("Экспортировать реальные данные?").setMessage("JSON содержит реальные суммы, количества и комментарии, даже если они скрыты. Локальная история в копию не входит.").setNegativeButton("Отмена",null).setPositiveButton("Экспортировать",(d,w)->{if(!sameSession(uid,generation)||!exportReady())return;fileRequestUid=activeUid;fileRequestKind=EXPORT;Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("application/json");i.putExtra(Intent.EXTRA_TITLE,"coinfolio-v3-"+LocalDate.now()+".json");startActivityForResult(i,EXPORT);}).show();
    }
    private void importFile(){if(!requireRevealed()||!requireLedgerReady())return;fileRequestUid=activeUid;fileRequestKind=IMPORT;Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("*/*");i.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"application/json","text/plain","application/octet-stream"});startActivityForResult(i,IMPORT);}
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if (request == BACKUP_FOLDER) {
            String uid = folderRequestUid;
            folderRequestUid = null;
            if (result != RESULT_OK || data == null || data.getData() == null || !sameAccount(uid)) return;
            int flags = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
            try {
                getContentResolver().takePersistableUriPermission(data.getData(), flags);
                backups.setFolder(data.getData());
                toast("Папка подключена.");
            } catch (SecurityException denied) { toast("Для автокопий нужен постоянный доступ к папке."); }
            return;
        }
        if(request==LOGIN){if(data==null)return;try{GoogleSignInAccount account=GoogleSignIn.getSignedInAccountFromIntent(data).getResult(ApiException.class);String token=account.getIdToken();if(token==null){toast("Google не вернул токен входа.");return;}auth.signInWithCredential(GoogleAuthProvider.getCredential(token,null)).addOnFailureListener(e->toast("Ошибка входа: "+e.getLocalizedMessage()));}catch(ApiException e){toast(e.getStatusCode()==10?"Настройка Google-входа не завершена: проверьте SHA-1 в Firebase и обновите google-services.json.":"Не удалось войти через Google (код "+e.getStatusCode()+").");}return;}
        if(request!=EXPORT&&request!=IMPORT&&request!=EXCEL)return;
        String requestUid=fileRequestUid;int requestKind=fileRequestKind;fileRequestUid=null;fileRequestKind=0;
        if(result!=RESULT_OK||data==null||data.getData()==null)return;
        if(requestUid==null||requestKind!=request){toast("Запрос файла не восстановлен. Повторите импорт или экспорт.");return;}
        Uri uri=data.getData();int permissionFlags=data.getFlags()&(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        try{takeUriPermission(uri,permissionFlags);}catch(SecurityException ignored){}
        deferredFileUid=requestUid;deferredFileKind=request;deferredFileUri=uri;resumeFileRequest();
    }
    /** The flags come from the result Intent, masked to the read/write grants it actually carries. */
    @android.annotation.SuppressLint("WrongConstant")
    private void takeUriPermission(Uri uri,int readWriteFlags){getContentResolver().takePersistableUriPermission(uri,readWriteFlags);}
    /** SAF can return after recreation, before Firebase listeners have delivered a full snapshot. */
    private void resumeFileRequest(){
        if(deferredFileUri==null||auth==null||isFinishing()||isDestroyed())return;
        FirebaseUser signed=auth.getCurrentUser();
        if(signed==null||!signed.getUid().equals(deferredFileUid)){clearDeferredFileRequest();toast("Аккаунт изменился. Войдите в тот же аккаунт и повторите импорт или экспорт.");return;}
        if(!Objects.equals(activeUid,deferredFileUid)||repository==null)return;
        if(purchasesError!=null||assetsError!=null||balanceError!=null){clearDeferredFileRequest();toast("Данные загружены с ошибкой. После исправления повторите импорт или экспорт.");return;}
        if(deferredFileKind==IMPORT&&balancesHidden){clearDeferredFileRequest();toast("Сначала покажите суммы кнопкой с глазом, затем повторите импорт.");return;}
        if(!ledgerReady())return;
        Uri uri=deferredFileUri;int kind=deferredFileKind;clearDeferredFileRequest();
        if(kind==EXPORT){if(!exportReady()){toast("Проверьте ошибку сохранения и повторите экспорт.");return;}writeExport(uri);}
        else if(kind==IMPORT)readImport(uri);
        else if(kind==EXCEL)writeExcel(uri);
    }

    private void chooseExport(){
        accountDialogBuilder().setTitle("Экспорт").setItems(new String[]{"Excel (.xlsx) — таблицы для просмотра","JSON — резервная копия для импорта"},
                (d,index)->{if(index==0)exportExcel();else exportFile();}).setNegativeButton("Отмена",null).show();
    }

    private void exportExcel(){
        if(!exportReady()){toast("Дождитесь загрузки покупок, монет и комиссий без ошибок перед экспортом.");return;}
        fileRequestUid=activeUid;fileRequestKind=EXCEL;
        Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        String book=activeBook==null?"":"-"+bookName(activeBook).replaceAll("[^\\p{L}\\p{N}]+","_");
        i.putExtra(Intent.EXTRA_TITLE,"Coinfolio"+book+"-"+java.time.LocalDate.now()+".xlsx");
        startActivityForResult(i,EXCEL);
    }

    /** Workbook: positions, purchases, operations, other assets — real amounts in USD. */
    private void writeExcel(Uri uri){
        String uid=activeUid;long generation=accountGeneration;
        List<XlsxExport.Sheet> sheets=new ArrayList<>();
        PortfolioAnalytics.Snapshot data;
        try{data=analyticsSnapshot();}catch(IllegalArgumentException ex){toast(ex.getMessage());return;}
        boolean en=I18n.getEnglish();
        List<List<Object>> rows=new ArrayList<>();
        for(PortfolioAnalytics.Row r:PortfolioAnalytics.sorted(data,PortfolioAnalytics.SORT_SHARE)){
            Portfolio.Asset a=asset(r.coin);Portfolio.Holding h=r.holding;
            rows.add(java.util.Arrays.asList(a.name,a.symbol,h==null?null:h.quantity,quotes.get(r.coin)==null?null:new XlsxExport.Money(quotes.get(r.coin)),
                    h==null?null:new XlsxExport.Money(h.cost),r.value==null?null:new XlsxExport.Money(r.value),
                    r.profit==null?null:new XlsxExport.Money(r.profit),r.profitPercent==null?null:Math.round(r.profitPercent*100)/100.0,
                    h==null?null:new XlsxExport.Money(h.realized),h!=null&&h.quantity==0?(en?"sold":"продана"):""));
        }
        sheets.add(new XlsxExport.Sheet(en?"Positions":"Позиции",en?java.util.Arrays.asList("Coin","Ticker","Quantity","Price, USD","Invested, USD","Value, USD","Profit, USD","Return, %","Realised, USD","Status")
                :java.util.Arrays.asList("Монета","Тикер","Количество","Цена, USD","Вложено, USD","Стоимость, USD","Прибыль, USD","Доходность, %","Реализовано, USD","Статус"),
                new ArrayList<>(rows),java.util.Arrays.asList(22,10,16,14,16,16,16,14,16,10)));
        rows.clear();
        List<Portfolio.Purchase> buys=new ArrayList<>(purchases);buys.sort((x,y)->x.date.compareTo(y.date));
        for(Portfolio.Purchase p:buys){Portfolio.Asset a=asset(p.coin);
            rows.add(java.util.Arrays.asList(java.time.LocalDate.parse(p.date),a.name,a.symbol,p.quantity,new XlsxExport.Money(p.price),new XlsxExport.Money(p.invested),
                    p.id.startsWith("swap_")?(en?"swap":"обмен"):(en?"purchase":"покупка")));}
        sheets.add(new XlsxExport.Sheet(en?"Purchases":"Покупки",en?java.util.Arrays.asList("Date","Coin","Ticker","Quantity","Price, USD","Invested, USD","Kind")
                :java.util.Arrays.asList("Дата","Монета","Тикер","Количество","Цена, USD","Вложено, USD","Вид"),new ArrayList<>(rows),java.util.Arrays.asList(12,22,10,16,14,16,10)));
        rows.clear();
        List<Portfolio.BalanceOperation> ops=new ArrayList<>(balanceOperations);ops.sort((x,y)->x.date.compareTo(y.date));
        for(Portfolio.BalanceOperation o:ops){Portfolio.Asset a=asset(o.coin);
            rows.add(java.util.Arrays.asList(java.time.LocalDate.parse(o.date),operationTitle(o),a.name,a.symbol,o.quantity,
                    o.isPriced()?new XlsxExport.Money(o.price):null,o.isPriced()?new XlsxExport.Money(o.proceeds):null,o.note));}
        sheets.add(new XlsxExport.Sheet(en?"Operations":"Операции",en?java.util.Arrays.asList("Date","Type","Coin","Ticker","Quantity","Price, USD","Amount, USD","Note")
                :java.util.Arrays.asList("Дата","Тип","Монета","Тикер","Количество","Цена, USD","Сумма, USD","Комментарий"),new ArrayList<>(rows),java.util.Arrays.asList(12,14,22,10,16,14,16,30)));
        rows.clear();
        for(Portfolio.OtherAsset o:otherAssets){Double usd=Formats.toUsd(o.value,o.currency);
            rows.add(java.util.Arrays.asList(o.name,new XlsxExport.Money(o.value),o.currency,usd==null?null:new XlsxExport.Money(usd)));}
        if(!rows.isEmpty())sheets.add(new XlsxExport.Sheet(en?"Other assets":"Другие активы",en?java.util.Arrays.asList("Name","Value","Currency","Value, USD")
                :java.util.Arrays.asList("Название","Стоимость","Валюта","Стоимость, USD"),new ArrayList<>(rows),java.util.Arrays.asList(26,16,10,16)));
        io.execute(()->{
            try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                if(out==null)throw new IOException();
                XlsxExport.write(out,new ArrayList<>(sheets));
                handler.post(()->{if(sameSession(uid,generation))toast(I18n.t("Таблица Excel сохранена","Excel workbook saved"));});
            }catch(Exception e){handler.post(()->{if(sameSession(uid,generation))toast("Не удалось записать копию. Выберите другой файл.");});}
        });
    }
    private void clearDeferredFileRequest(){deferredFileUid=null;deferredFileKind=0;deferredFileUri=null;}
    private void writeExport(Uri uri){
        String uid=activeUid;long generation=accountGeneration;List<Portfolio.Purchase> snapshot=new ArrayList<>(purchases);List<Portfolio.Asset> definitions=new ArrayList<>(customAssets.values());List<Portfolio.BalanceOperation> operationSnapshot=new ArrayList<>(balanceOperations);
        io.execute(()->{try{JSONObject root=new BackupJson(snapshot,definitions,operationSnapshot).encode(java.time.Instant.now().toString());
            if(!sameSession(uid,generation))return;try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException();out.write(root.toString(2).getBytes(StandardCharsets.UTF_8));}handler.post(()->{if(sameSession(uid,generation))toast("JSON-копия с покупками и комиссиями сохранена");});
        }catch(Exception e){handler.post(()->{if(sameSession(uid,generation))toast("Не удалось записать копию. Выберите другой файл.");});}});
    }
    private void validateMergedImport(List<Portfolio.Purchase> imported,List<Portfolio.BalanceOperation> importedOperations){
        Map<String,Portfolio.Purchase> merged=new LinkedHashMap<>();for(Portfolio.Purchase p:purchases)merged.put(p.id,p);for(Portfolio.Purchase p:imported)merged.put(p.id,p);
        Map<String,Portfolio.BalanceOperation> mergedOperations=new LinkedHashMap<>();for(Portfolio.BalanceOperation o:balanceOperations)mergedOperations.put(o.id,o);for(Portfolio.BalanceOperation o:importedOperations)mergedOperations.put(o.id,o);
        validateBalances(new ArrayList<>(merged.values()),new ArrayList<>(mergedOperations.values()));
    }
    private void readImport(Uri uri){readImport(uri,null);}
    private void readImport(Uri uri, LocalBackups internal){
        if(!requireRevealed()||!requireLedgerReady())return;String uid=activeUid;long generation=accountGeneration;
        io.execute(()->{try{if(internal!=null)internal.verify(new File(uri.getPath()));String raw;try(InputStream stream=getContentResolver().openInputStream(uri)){if(stream==null)throw new IOException();ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[8192];int n;while((n=stream.read(buffer))!=-1){if(out.size()+n>5_000_000)throw new IOException("Файл больше 5 МБ");out.write(buffer,0,n);}raw=out.toString("UTF-8");}
            BackupJson decoded = BackupJson.decode(raw);
            List<Portfolio.Purchase> imported = decoded.purchases;
            List<Portfolio.Asset> importedAssets = decoded.assets;
            List<Portfolio.BalanceOperation> importedOperations = decoded.operations;
            handler.post(()->{if(!sameSession(uid,generation)||!requireRevealed()||!requireLedgerReady())return;try{validateMergedImport(imported,importedOperations);}catch(IllegalArgumentException ex){toast(privateMessage("Импорт не выполнен: "+ex.getMessage()));return;}
                accountDialogBuilder().setTitle("Импортировать портфель?").setMessage("Покупок: "+imported.size()+". Комиссий и корректировок: "+importedOperations.size()+".\nСовпадающие записи обновятся, остальные добавятся. Текущие операции и локальная история не удаляются.").setNegativeButton("Отмена",null).setPositiveButton("Импортировать",(d,w)->{if(!sameSession(uid,generation)||!requireRevealed()||!requireLedgerReady())return;try{validateMergedImport(imported,importedOperations);operation(done->repository.importPortfolio(imported,importedAssets,importedOperations,done));}catch(IllegalArgumentException ex){toast(privateMessage("Импорт не выполнен: "+ex.getMessage()));}}).show();
            });
        }catch(Exception e){handler.post(()->{if(sameSession(uid,generation))toast(privateMessage("Импорт не выполнен: "+(e.getMessage()==null?"проверьте JSON-файл":e.getMessage())));});}});
    }
    private void loadQuoteCache() {
        quoteCachePending = true;
        String uid = activeUid;
        long generation = accountGeneration;
        io.execute(() -> {
            try {
                JSONObject saved = new JSONObject(getPreferences(MODE_PRIVATE).getString("quotes", "{}"));
                Map<String, Double> prices = new HashMap<>();
                Map<String, Integer> ranks = new HashMap<>();
                JSONObject values = saved.optJSONObject("values");
                if (values != null) for (Iterator<String> it = values.keys(); it.hasNext();) {
                    String id = it.next();
                    Object source = values.get(id);
                    if (!(source instanceof Number) || !Portfolio.validCoinId(id)) continue;
                    double price = ((Number)source).doubleValue();
                    if (Double.isFinite(price) && price > 0) prices.put(id,price);
                }
                JSONObject storedRanks = saved.optJSONObject("ranks");
                if (storedRanks != null) for (Iterator<String> it = storedRanks.keys(); it.hasNext();) {
                    String id = it.next();
                    Object source = storedRanks.get(id);
                    if (!(source instanceof Number) || !Portfolio.validCoinId(id)) continue;
                    double rank = ((Number)source).doubleValue();
                    if (rank > 0 && rank <= Integer.MAX_VALUE && rank == Math.rint(rank)) ranks.put(id,(int)rank);
                }
                long at = saved.optLong("time",0);
                handler.post(() -> {
                    if (!sameSession(uid,generation) || quoteTime > 0 || prices.isEmpty()) return;
                    quotes.clear(); quotes.putAll(prices);
                    marketRanks.clear(); marketRanks.putAll(ranks);
                    quoteTime = at;
                    calculatedAnalytics = null;
                    render();
                });
            } catch (JSONException invalid) { /* The next response replaces a damaged cache. */ }
            finally {
                handler.post(() -> {
                    if (sameSession(uid,generation)) { quoteCachePending=false; loadQuotes(); }
                });
            }
        });
    }
    private void updatePriceStatus(){if(priceStatus==null&&dialogPriceStatus==null)return;String when=quoteTime>0?new java.text.SimpleDateFormat(I18n.getEnglish()?"d MMM HH:mm":"dd.MM HH:mm",I18n.getEnglish()?Locale.ENGLISH:Locale.getDefault()).format(new Date(quoteTime)):"";String message=priceBusy?"Обновляем цены…":priceError!=null?(balancesHidden?"Не удалось обновить цены.":priceError):quoteTime>0?(QuoteRefreshPolicy.remaining(System.currentTimeMillis(),quoteTime,priceMinutes)==0?"Цены устарели · ":"Цены: ")+when:"Цены не загружены";if(!priceBusy&&priceError!=null&&quoteTime>0)message+=" · Цены: "+when;if(priceStatus!=null)priceStatus.setText(message);if(dialogPriceStatus!=null)dialogPriceStatus.setText(message);}
    private Set<String> quoteIds(){Set<String> ids=new LinkedHashSet<>();for(Portfolio.Purchase p:purchases)ids.add(p.coin);for(Portfolio.BalanceOperation o:balanceOperations)ids.add(o.coin);return ids;}
    private void loadQuotes(){ refreshQuotes(false); }
    private void refreshQuotes(boolean manual){
        if(!foregroundActive||priceBusy||quoteCachePending||isDestroyed()||!ledgerReady())return;
        Set<String> ids=quoteIds();if(ids.isEmpty())return;
        long now = android.os.SystemClock.elapsedRealtime();
        long wall = System.currentTimeMillis();
        long elapsed = ids.equals(lastQuoteIds) && lastQuoteAttempt >= 0 ? now-lastQuoteAttempt : Long.MAX_VALUE;
        if (!QuoteRefreshPolicy.shouldFetch(manual,priceAuto,quotes.keySet().containsAll(ids),wall,quoteTime,priceMinutes,elapsed)) {
            schedulePrices(Math.max(QuoteRefreshPolicy.remaining(wall,quoteTime,priceMinutes),priceMinutes*60_000L-elapsed));
            updatePriceStatus();
            return;
        }
        schedulePrices(priceMinutes*60_000L);
        lastQuoteAttempt = now;
        lastQuoteIds = ids;
        String requestUid=activeUid;long generation=accountGeneration;priceBusy=true;updatePriceStatus();if(priceButton!=null)priceButton.setEnabled(false);
        io.execute(()->{CoinGeckoClient.MarketSnapshot fresh=null;String failure=null;try{fresh=CoinGeckoClient.markets(ids);}catch(IOException ex){failure=ex.getMessage();}
            // Coins CoinGecko did not price (or all of them, if it failed): public Binance/OKX tickers.
            Set<String> unpriced=new HashSet<>(ids);if(fresh!=null)unpriced.removeAll(fresh.prices.keySet());
            if(!unpriced.isEmpty()){Map<String,Double> extra=ExchangePrices.prices(unpriced);
                if(!extra.isEmpty()){Map<String,Double> prices=new HashMap<>(fresh==null?Collections.emptyMap():fresh.prices);prices.putAll(extra);
                    fresh=new CoinGeckoClient.MarketSnapshot(prices,fresh==null?Collections.emptyMap():fresh.ranks);if(failure!=null&&extra.keySet().containsAll(ids))failure=null;}}
            // Display-currency rates ride along with the quotes; a failure keeps the cached ones.
            try{Map<String,Double> fiat=CoinGeckoClient.fiatRates();if(!fiat.isEmpty())handler.post(()->saveFiatRates(fiat));}catch(IOException ignored){}
            final CoinGeckoClient.MarketSnapshot loaded=fresh;final String problem=failure;
            handler.post(()->{if(!sameSession(requestUid,generation))return;priceBusy=false;Set<String> currentIds=quoteIds();
                if(!ids.equals(currentIds)){loadQuotes();return;}
                priceError=problem;
                if(loaded!=null&&loaded.prices.isEmpty())priceError="Нет свежих котировок";
                boolean changed=loaded!=null&&!loaded.prices.isEmpty()&&(!quotes.equals(loaded.prices)||!marketRanks.equals(loaded.ranks));
                if(loaded!=null&&!loaded.prices.isEmpty()){quotes.clear();quotes.putAll(loaded.prices);marketRanks.clear();marketRanks.putAll(loaded.ranks);if(changed)calculatedAnalytics=null;quoteTime=System.currentTimeMillis();List<String> missing=analyticsSnapshot().missingQuotes;if(!missing.isEmpty())priceError=I18n.t("Нет котировок: "+symbols(missing)+". Ни CoinGecko, ни Binance, ни OKX сейчас не дают цену "+(missing.size()==1?"этой монеты":"этих монет")+" (делистинг, неверный ID CoinGecko или сбой источника). Пока цены нет, монета не входит в стоимость портфеля.",  // ru-only: the English half follows
                        "No quotes: "+symbols(missing)+". Neither CoinGecko nor Binance nor OKX gives a price for "+(missing.size()==1?"this coin":"these coins")+" right now (delisting, a wrong CoinGecko ID or a source outage). Until a price appears, the coin is left out of the portfolio value.");
                    try{JSONObject cache=new JSONObject();cache.put("time",quoteTime);cache.put("values",new JSONObject(loaded.prices));cache.put("ranks",new JSONObject(loaded.ranks));getPreferences(MODE_PRIVATE).edit().putString("quotes",cache.toString()).apply();}catch(JSONException ignored){}
                    if(problem==null){saveFreshHistory(loaded.prices,ids,quoteTime);}}
                updatePriceStatus();
                if(priceButton!=null)priceButton.setEnabled(true);
                if(changed&&displaysValuation()&&!refreshAnalyticsInPlace())requestRender();});
        });
    }

    private void updateHistoryInputs() {
        if(historicalInputsDirty){
            historicalInputsDirty=false;
            invalidateHistoricalLedger();
        }
    }

    private void invalidateHistoricalLedger() {
        historicalRevision++;
        if(chartCalculation!=null)chartCalculation.cancel(true);
        pendingChart=null;
        readyCharts.clear();
        cancelHistoryDownload();
    }

    private void cancelHistoryDownload() {
        HistoricalPriceClient.Cancellation token=historyDownload;
        historyDownload=null;
        runningHistoryKey=null;
        if(token!=null)CompletableFuture.runAsync(token::cancel);
    }

    private boolean historyConnected() {
        android.net.ConnectivityManager manager=getSystemService(android.net.ConnectivityManager.class);
        return manager!=null && manager.getActiveNetwork()!=null;
    }

    private String historyKey(long at){return historicalRevision+"/"+at/3_600_000L;}

    private void requestAutomaticHistory() {
        if(!foregroundActive || backups==null && historyGatewayOverride==null)return;
        long now=chartClock.getAsLong();
        boolean online=historyGatewayOverride!=null || historyConnected();
        String key=historyKey(now);
        if(historyDownload!=null || key.equals(downloadedHistoryKey)&&historyOffline==!online)return;
        HistoricalPriceClient.Cancellation token=new HistoricalPriceClient.Cancellation();
        historyDownload=token;runningHistoryKey=key;
        String uid=activeUid;
        long generation=accountGeneration;
        String account=backups!=null?backups.account:new LocalBackups(this,uid).account;
        List<Portfolio.Purchase> buys=new ArrayList<>(purchases);
        List<Portfolio.BalanceOperation> operations=new ArrayList<>(balanceOperations);
        boolean hourlyFirst="1d".equals(historicalHorizon);
        historyOffline=!online;historyPages=0;
        QuoteBook published=new QuoteBook(dailyHistory,hourlyHistory);
        AutomaticHistory.Gateway gateway=historyGatewayOverride==null?AutomaticHistory.providers(token):historyGatewayOverride;
        handler.postDelayed(()->{
            if(!sameSession(uid,generation)||historyDownload!=token)return;
            cancelHistoryDownload();
            downloadedHistoryKey=key;
            historyStatus=AutomaticHistory.Status.CONTINUE;
            historyRetryAt=0;
            if(scopeInView!=null)requestRender();
        },AutomaticHistory.MAX_SESSION_MILLIS+22_000);
        historicalExecutor.execute(()->{
            AutomaticHistory.Outcome outcome=new AutomaticHistory.Outcome();
            try(HistoryQuoteStore store=new HistoryQuoteStore(getApplicationContext(), account)){
                token.check();
                store.importPrevious(getApplicationContext());
                Map<String,Long> starts=AutomaticHistory.starts(buys,operations);
                AutomaticHistory loader=new AutomaticHistory(store,gateway);
                publishHistoryBook(loader,starts,now,uid,generation,token,published);
                if(online){
                    long[] nextPublish={android.os.SystemClock.elapsedRealtime()+900};
                    int[] pages={0};
                    outcome=loader.refresh(starts,now,hourlyFirst,()->{
                        pages[0]++;
                        long tick=android.os.SystemClock.elapsedRealtime();
                        if(tick<nextPublish[0])return;
                        nextPublish[0]=tick+5000;
                        int loaded=pages[0];
                        handler.post(()->{
                            if(token!=historyDownload||!sameSession(uid,generation))return;
                            historyPages=loaded;
                            if(historyProgressLabel!=null)historyProgressLabel.setText(historyProgress());
                        });
                        publishHistoryBook(loader,starts,now,uid,generation,token,published);
                    },token);
                    publishHistoryBook(loader,starts,now,uid,generation,token,published);
                }
            }catch(IOException | RuntimeException failure){outcome.status=AutomaticHistory.Status.RETRY;}
            AutomaticHistory.Outcome completed=outcome;
            handler.post(()->{
                if(!sameSession(uid,generation)||token!=historyDownload||token.isCancelled())return;
                historyDownload=null;runningHistoryKey=null;
                downloadedHistoryKey=key;
                historyStatus=completed.status;historyRetryAt=completed.retryAt;
                if(scopeInView!=null)requestRender();
            });
        });
    }

    private String historyProgress(){
        return historyPages==0?"Проверяем кэш и котировки…":"Загружаем историю · проверено пакетов: "+historyPages;
    }

    private void showHistoryStatus(LinearLayout panel,PerformanceSeries.Frame frame,boolean hourly) {
        PerformanceSeries.Point first=frame.firstValued();
        if(first==null)addText(panel,hourly?"За 24 часа пока нет котировок. Дневная история — в 7д."
                :"За выбранный период пока нет котировок",12,MUTED,false);
        java.util.Set<String> estimated=new java.util.TreeSet<>(),excluded=new java.util.TreeSet<>();
        int estimatedPoints=0,excludedPoints=0;
        for(PerformanceSeries.Point p:frame.points){
            if(!p.estimated.isEmpty()){estimatedPoints++;estimated.addAll(p.estimated);}
            if(!p.excluded.isEmpty()){excludedPoints++;excluded.addAll(p.excluded);}
        }
        if(excludedPoints>0)addText(panel,I18n.t("Нет котировок для "+symbols(new ArrayList<>(excluded))+" в "+excludedPoints
                +" "+(hourly?"ч.":"дн.")+" — эти дни посчитаны без них (и стоимость, и вложения).",
                "No quotes for "+symbols(new ArrayList<>(excluded))+" in "+excludedPoints+" "+(hourly?"h":"d")
                +" — those days are counted without them (both value and invested)."),12,MUTED,false);
        else if(estimatedPoints>0)addText(panel,"Пропуски котировок до 7 дней заполнены последней известной ценой ("
                +symbols(new ArrayList<>(estimated))+").",11,MUTED,false);
        if(!hourly&&first!=null)addText(panel,"Источники: Binance, Coinbase, CoinGecko · дни по UTC",11,MUTED,false);
        if(historyDownload!=null&&!historyOffline){
            historyProgressLabel=text(historyProgress(),11,MUTED,false);panel.addView(historyProgressLabel);
            return;
        }
        String status;
        if(historyOffline)status="Без сети · сохранённая история";
        else switch(historyStatus){
            case LIMIT: status="Лимит API. Следующая попытка после "+historyTime(historyRetryAt);break;
            case RETRY: status="Источник временно недоступен. Загруженные даты сохранены.";break;
            case CONTINUE: status="Часть диапазонов ещё не проверена. Загруженные даты сохранены.";break;
            default:
                addText(panel,excludedPoints>0?"Доступные котировки загружены":"История загружена",11,MUTED,false);
                return;
        }
        addText(panel,status,11,MUTED,false);
        panel.addView(button("Повторить загрузку",()->{
            if(historyStatus==AutomaticHistory.Status.LIMIT&&System.currentTimeMillis()<historyRetryAt){
                toast("Следующая попытка после "+historyTime(historyRetryAt));return;
            }
            downloadedHistoryKey=null;render();
        }));
    }

    private String historyAxisTime(long at,boolean hourly) {
        java.text.SimpleDateFormat format=I18n.getEnglish()?new java.text.SimpleDateFormat(hourly?"d MMM HH:mm":"d MMM yyyy",Locale.ENGLISH):new java.text.SimpleDateFormat(hourly?"dd.MM HH:mm":"dd.MM.yyyy",Locale.ROOT);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return format.format(new Date(at));
    }

    private static final class QuoteBook {
        Map<String,Map<String,Double>> days;
        Map<String,Map<Long,Double>> hours;
        QuoteBook(Map<String,Map<String,Double>> days,Map<String,Map<Long,Double>> hours){
            this.days=days; this.hours=hours;
        }
    }

    private void publishHistoryBook(AutomaticHistory loader,Map<String,Long> starts,long now,
                                    String uid,long generation,HistoricalPriceClient.Cancellation token,
                                    QuoteBook published) {
        Map<String,Map<String,Double>> daily=loader.daily(starts,now);
        Map<String,Map<Long,Double>> hourly=loader.hourly(starts,now);
        if(daily.equals(published.days)&&hourly.equals(published.hours))return;
        published.days=daily;published.hours=hourly;
        handler.post(()->{
            if(!sameSession(uid,generation)||token!=historyDownload||token.isCancelled())return;
            dailyHistory=daily;hourlyHistory=hourly;pricesRevision++;
            if(scopeInView!=null)requestRender();
        });
    }

    private PreparedChart prepareChart(String scope,String coin) {
        long now=chartClock.getAsLong();
        String key=scope+"/"+historicalRevision+"/"+pricesRevision+"/"+now/3_600_000+"/"+quoteTime;
        PreparedChart previous=readyCharts.get(scope);
        if(previous!=null&&previous.key.equals(key) || key.equals(pendingChart))return previous;
        if(chartCalculation!=null)chartCalculation.cancel(true);
        pendingChart=key;
        List<Portfolio.Purchase> buys=new ArrayList<>(purchases);
        List<Portfolio.BalanceOperation> operations=new ArrayList<>(balanceOperations);
        Map<String,Map<String,Double>> daily=dailyHistory;
        Map<String,Map<Long,Double>> hourly=hourlyHistory;
        Map<String,Double> live=new HashMap<>(quotes);
        long at=quoteTime,version=historicalRevision,generation=accountGeneration;
        String uid=activeUid;
        chartCalculation=reconstructionExecutor.submit(()->{
            Map<String,PerformanceSeries.Frame> frames=new HashMap<>();
            try{
                PerformanceSeries series=PerformanceSeries.build(buys,operations,daily,hourly,live,at,now,coin);
                for(String horizon:HISTORY_HORIZONS)frames.put(horizon,series.frame(horizon));
            }catch(java.util.concurrent.CancellationException cancelled){return;}
            catch(RuntimeException invalid){
                android.util.Log.w("AuroraHistory","Could not prepare chart",invalid);
                frames.clear();
            }
            handler.post(()->{
                if(!sameSession(uid,generation)||version!=historicalRevision||!key.equals(pendingChart))return;
                pendingChart=null;
                readyCharts.put(scope,new PreparedChart(key,frames));
                if(scope.equals(scopeInView))requestRender();
            });
        });
        return previous;
    }

    private void addAutomaticChart(LinearLayout panel,String coin) {
        addHistoricalHorizons(panel);
        if(!compactChart)addChartTypes(panel,coin);
        if(balancesHidden){addText(panel,"История скрыта",13,MUTED,false);return;}
        if(!ledgerReady()){addText(panel,"Загружаем портфель…",13,MUTED,false);return;}
        String scope=coin==null?"portfolio":"asset/"+coin;
        scopeInView=scope;
        if(!purchases.isEmpty() || !balanceOperations.isEmpty())requestAutomaticHistory();
        PreparedChart ready=prepareChart(scope,coin);
        if(ready==null){
            addText(panel,"Подготавливаем историю…",12,MUTED,false);
            return;
        }
        PerformanceSeries.Frame frame=ready.frames.get(historicalHorizon);
        if(frame==null){addText(panel,"Не удалось рассчитать историю",13,NEGATIVE,false);return;}
        PerformanceChartView.Type type=compactChart?PerformanceChartView.Type.VALUE:coin==null?portfolioChart:coinChart;
        if(type==PerformanceChartView.Type.PROFIT&&profitPercent&&!compactChart)type=PerformanceChartView.Type.RETURN;
        if(frame.firstValued()!=null)renderHistoryFrame(panel,frame,coin,scope+"/"+historicalHorizon,type);
        if(!compactChart)showHistoryStatus(panel,frame,frame.hourly);
    }

    /** A full-width segmented control: equal cells, the selected one filled with the primary colour. */
    private LinearLayout segmented(String[] labels,int selected,String descriptionPrefix,java.util.function.IntConsumer onSelect){
        LinearLayout row=horizontal();
        row.setBackground(lightSurface(palette.raised,palette.raised,0,12));
        row.setPadding(dp(3),dp(3),dp(3),dp(3));
        for(int i=0;i<labels.length;i++){
            int index=i;boolean on=i==selected;
            TextView option=text(labels[i],12,on?palette.primaryText:MUTED,on);
            option.setGravity(Gravity.CENTER);option.setMinimumHeight(dp(40));option.setSelected(on);option.setFocusable(true);
            option.setContentDescription(descriptionPrefix+labels[i]+(on?", выбрано":""));
            option.setBackground(on?lightSurface(palette.accent,palette.accent,0,10):null);
            motion.press(option);
            option.setOnClickListener(v->{if(index!=selected){v.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);onSelect.accept(index);}});
            row.addView(option,new LinearLayout.LayoutParams(0,dp(40),1));
        }
        return row;
    }

    private void addHistoricalHorizons(LinearLayout panel) {
        int selected=Math.max(0,java.util.Arrays.asList(HISTORY_HORIZONS).indexOf(historicalHorizon));
        LinearLayout row=segmented(HISTORY_LABELS,selected,"Период: ",index->{historicalHorizon=HISTORY_HORIZONS[index];render();});
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(8);
        panel.addView(row,lp);
    }

    private void addChartTypes(LinearLayout panel,String coin) {
        PerformanceChartView.Type[] types=coin==null?PORTFOLIO_CHARTS:COIN_CHARTS;
        PerformanceChartView.Type current=coin==null?portfolioChart:coinChart;
        String[] labels=new String[types.length];int selected=0;
        for(int i=0;i<types.length;i++){labels[i]=chartTitle(types[i]);if(types[i]==current)selected=i;}
        LinearLayout line=horizontal();
        LinearLayout row=segmented(labels,selected,"График: ",index->{
            PerformanceChartView.Type type=types[index];
            if(coin==null){portfolioChart=type;getPreferences(MODE_PRIVATE).edit().putString("chartPortfolio",type.name()).apply();}
            else{coinChart=type;getPreferences(MODE_PRIVATE).edit().putString("chartCoin",type.name()).apply();}
            render();
        });
        line.addView(row,new LinearLayout.LayoutParams(0,-2,1));
        if(current==PerformanceChartView.Type.PROFIT){
            LinearLayout units=segmented(new String[]{"$","%"},profitPercent?1:0,"Единицы прибыли: ",index->{
                profitPercent=index==1;getPreferences(MODE_PRIVATE).edit().putBoolean("profitPercent",profitPercent).apply();render();});
            LinearLayout.LayoutParams up=new LinearLayout.LayoutParams(dp(96),-2);up.leftMargin=dp(8);
            line.addView(units,up);
        }
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(8);
        panel.addView(line,lp);
    }

    private static String chartTitle(PerformanceChartView.Type type){
        switch(type){
            case PROFIT:return "Прибыль";
            case RETURN:return "Доходность";
            case BARS:return "Периоды";
            case PRICE:return "Цена";
            default:return "Стоимость";
        }
    }


    private void renderHistoryFrame(LinearLayout panel,PerformanceSeries.Frame frame,String coin,
                                    String selectionKey,PerformanceChartView.Type type){
        LinearLayout headings=horizontal();
        TextView stamp=text("",12,MUTED,true);
        stamp.setGravity(Gravity.CENTER_VERTICAL);
        headings.addView(stamp,new LinearLayout.LayoutParams(0,dp(48),1));
        View dayPicker=icon("calendar","Выбрать дату",()->{});
        headings.addView(dayPicker,new LinearLayout.LayoutParams(dp(48),dp(48)));
        dayPicker.setVisibility(frame.hourly||type==PerformanceChartView.Type.BARS?View.GONE:View.VISIBLE);
        TextView value=text("",20,INK,true),detail=text("",12,MUTED,false);
        detail.setLineSpacing(0,1.15f);
        if(!compactChart){panel.addView(headings);panel.addView(value);panel.addView(detail);}
        long selected=chartDates.getOrDefault(selectionKey,0L);
        String symbol=coin==null?"":" "+asset(coin).symbol;
        PerformanceChartView chart=new PerformanceChartView(this,frame,type,palette,selected,(point,bar)->{
            if(point!=null)stamp.setTag(point.at);
            if(bar!=null){
                stamp.setText(barTitle(bar));
                value.setText(signedMoney(bar.profit));
                value.setTextColor(bar.profit<0?NEGATIVE:POSITIVE);
                detail.setText(point==null?"":"На конец периода: "+pointFacts(point,frame,coin,symbol));
                return;
            }
            if(point==null)return;
            stamp.setText(point.live?"Сейчас · "+historyTime(point.at):historyAxisTime(point.at,frame.hourly));
            Double profit=point.profit();
            switch(type){
                case PROFIT:value.setText(profit==null?"Нет оценки":signedMoney(profit));
                    value.setTextColor(profit==null?MUTED:profit<0?NEGATIVE:POSITIVE);break;
                case RETURN:value.setText(point.roi()==null?"Нет оценки":signedPercent(point.roi()));
                    value.setTextColor(point.roi()==null?MUTED:point.roi()<0?NEGATIVE:POSITIVE);break;
                case PRICE:value.setText(point.price==null?"Нет цены":unitPrice(point.price));value.setTextColor(INK);break;
                default:value.setText(point.value==null?"Нет оценки":money(point.value));value.setTextColor(INK);
            }
            detail.setText(pointFacts(point,frame,coin,symbol));
        });
        chart.setOnClickListener(view->{if(stamp.getTag()!=null)chartDates.put(selectionKey,(long)stamp.getTag());});
        dayPicker.setOnClickListener(view->{
            if(stamp.getTag()==null)return;
            java.time.LocalDate date=java.time.Instant.ofEpochMilli((long)stamp.getTag()).atOffset(java.time.ZoneOffset.UTC).toLocalDate();
            DatePickerDialog picker=new DatePickerDialog(this,(dp,y,m,d)->{
                long at=(java.time.LocalDate.of(y,m+1,d).toEpochDay()+1)*86_400_000L-1;
                chartDates.put(selectionKey,at);
                render();
            },date.getYear(),date.getMonthValue()-1,date.getDayOfMonth());
            picker.getDatePicker().setMinDate(localCalendarDate(frame.points.get(0).at));
            picker.getDatePicker().setMaxDate(localCalendarDate(frame.points.get(frame.points.size()-1).at));
            showAccountDialog(picker);
        });
        LinearLayout.LayoutParams chartParams=new LinearLayout.LayoutParams(-1,dp(220));
        chartParams.topMargin=dp(6);
        panel.addView(chart,chartParams);
        chart.setOnTouchListener((view,event)->{
            if(event.getActionMasked()==android.view.MotionEvent.ACTION_DOWN)motion.finishChart(chart);
            return false;
        });
        if(!compactChart)addText(panel,chartExplanation(type),11,MUTED,false);
        String signature=selectionKey+"/"+type;
        boolean newContent=!signature.equals(displayedChartSignature);
        displayedChartSignature=signature;
        displayedChart=chart;displayedChartKey=selectionKey;
        String scope=selectionKey.substring(0,selectionKey.lastIndexOf('/'));
        if(newContent&&motion.enabled()){chart.animateIn(350);motion.showChart(panel,chart,null);}
        else if(outgoingChart==null)motion.showChart(panel,chart,null);
        else if(!selectionKey.equals(outgoingChartKey)){
            boolean sameChart=outgoingChartKey.startsWith(scope+"/")&&outgoingChartKey.lastIndexOf('/')==scope.length();
            motion.showChart(panel,chart,sameChart?outgoingChart:null);
        }
    }

    private String pointFacts(PerformanceSeries.Point point,PerformanceSeries.Frame frame,String coin,String symbol){
        StringBuilder facts=new StringBuilder();
        facts.append("Стоимость ").append(point.value==null?"—":money(point.value))
             .append(" · Вложено ").append(point.valued()?money(point.invested):"—");
        facts.append("\nПрибыль ").append(signedMoney(point.profit())).append(" (").append(signedPercent(point.roi())).append(")");
        Double twr=frame.twr(point);
        if(twr!=null)facts.append(" · Доходность портфеля за период ").append(signedPercent(twr));
        if(coin!=null){
            facts.append("\nОстаток ").append(point.quantity==null?"—":quantity(point.quantity)+symbol)
                 .append(" · Цена ").append(unitPrice(point.price));
            facts.append("\nСредняя цена покупки ").append(unitPrice(point.average))
                 .append(" · Безубыточность ").append(unitPrice(point.breakEven()));
        }
        if(!point.estimated.isEmpty())facts.append("\nПо последней известной цене: ").append(shortSymbols(point.estimated));
        if(!point.excluded.isEmpty())facts.append("\nБез учёта (нет котировок): ").append(shortSymbols(point.excluded));
        return facts.toString();
    }

    /** At most five tickers, then "и ещё N". */
    private String shortSymbols(List<String> ids){
        if(ids.size()<=5)return symbols(ids);
        return symbols(ids.subList(0,5))+" и ещё "+(ids.size()-5);
    }

    private String barTitle(PerformanceSeries.Bar bar){
        java.time.LocalDate d=bar.start;
        switch(bar.unit){
            case "day":return "Прибыль за "+Portfolio.displayDate(d.toString());
            case "week":return "Прибыль за неделю с "+Portfolio.displayDate(d.toString());
            case "quarter":return I18n.t("Прибыль за "+((d.getMonthValue()-1)/3+1)+" кв. "+d.getYear(),"Profit for Q"+((d.getMonthValue()-1)/3+1)+" "+d.getYear());
            default:return "Прибыль за "+d.getMonth().getDisplayName(java.time.format.TextStyle.FULL_STANDALONE,new Locale("ru"))+" "+d.getYear();
        }
    }

    private static String chartExplanation(PerformanceChartView.Type type){
        switch(type){
            case PROFIT:return "Прибыль = стоимость − вложено. Докупки не дают скачков.";
            case RETURN:return "Прибыль в процентах от вложенных денег. Докупки не дают скачков.";
            case BARS:return "Сколько портфель заработал или потерял в каждом периоде.";
            case PRICE:return "Точки — ваши покупки. Цена выше линии безубыточности — позиция в плюсе.";
            default:return "Пунктир — вложенная сумма. Зелёная зона — прибыль, красная — убыток.";
        }
    }

    private long localCalendarDate(long at) {
        return java.time.Instant.ofEpochMilli(at).atOffset(java.time.ZoneOffset.UTC).toLocalDate()
                .atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
    }
    private void toast(String value){Toast.makeText(this,I18n.tr(value),Toast.LENGTH_LONG).show();}
}
