package com.coinfolio.portfolio;

import android.app.Activity;
import android.animation.ValueAnimator;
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
public class MainActivity extends Activity {
    private static final int LOGIN=10, EXPORT=11, IMPORT=12, HISTORICAL_IMPORT=13, BACKUP_FOLDER=14;
    private AuroraTheme.Palette palette;
    private int INK, MUTED, PURPLE, PAGE, LINE, POSITIVE, NEGATIVE;
    private String portfolioQuery="",assetTab="overview";
    private boolean searchVisible=false,assetDetailsExpanded=false,purchasesNewestFirst=true;
    private LinearLayout portfolioRows;
    private ListView rowsList;
    private void showRows(int count, java.util.function.IntFunction<View> makeRow) {
        if (rowsList == null) {
            rowsList = new ListView(this);
            rowsList.setDivider(null);
            rowsList.setItemsCanFocus(true);
            ViewGroup parent = (ViewGroup) scroll.getParent();
            int position = parent.indexOfChild(scroll);
            ViewGroup.LayoutParams params = scroll.getLayoutParams();
            parent.removeView(scroll);
            scroll.removeView(content);
            rowsList.addHeaderView(content,null,false);
            parent.addView(rowsList,position,params);
            if (parent instanceof androidx.swiperefreshlayout.widget.SwipeRefreshLayout) {
                ListView list=rowsList;
                ((androidx.swiperefreshlayout.widget.SwipeRefreshLayout)parent).setOnChildScrollUpCallback((layout,child)->list.canScrollVertically(-1));
            }
        }
        rowsList.setAdapter(new BaseAdapter() {
            public int getCount() { return count; }
            public Object getItem(int position) { return position; }
            public long getItemId(int position) { return position; }
            public View getView(int position, View recycled, ViewGroup parent) {
                FrameLayout slot = recycled instanceof FrameLayout ? (FrameLayout) recycled : new FrameLayout(MainActivity.this);
                slot.removeAllViews();
                slot.setPadding(dp(12),0,dp(12),dp(2));
                slot.addView(makeRow.apply(position));
                return slot;
            }
        });
    }

    private EditText portfolioSearch;
    private boolean themeAnimating=false;
    private String restoredUiUid;
    private String restoredCoin;
    private boolean restoreUiPending=false;
    private final List<android.app.Dialog> accountDialogs=new ArrayList<>();
    private static final ExecutorService historyIo = Executors.newSingleThreadExecutor();
    private List<Portfolio.Holding> calculatedHoldings;
    private PortfolioAnalytics.Snapshot calculatedAnalytics;
    private boolean historicalInputsDirty = true;
    private long ledgerVersion, loadingVersion=-1;
    private String holdingsError;
    private boolean preparingHoldings;
    private final Runnable ledgerChanged = this::presentLedger;

    private void presentLedger() {
        if (!preparingHoldings || !purchasesLoaded || !operationsLoaded || !assetsLoaded) {
            render(); loadQuotes(); return;
        }
        long version=ledgerVersion,generation=accountGeneration;
        String uid=activeUid;
        if(loadingVersion==version)return;
        loadingVersion=version;
        List<Portfolio.Purchase> buys=new ArrayList<>(purchases);
        List<Portfolio.BalanceOperation> operations=new ArrayList<>(balanceOperations);
        Map<String,Double> prices=new HashMap<>(quotes);
        Map<String,Integer> ranks=new HashMap<>(marketRanks);
        io.execute(()->{
            List<Portfolio.Holding> holdings;
            PortfolioAnalytics.Snapshot analytics;
            try {
                holdings=Portfolio.holdings(buys,operations);
                analytics=PortfolioAnalytics.calculate(holdings,prices,ranks);
            } catch (IllegalArgumentException error) {
                handler.post(()->{
                    if (!sameSession(uid,generation) || version!=ledgerVersion) return;
                    preparingHoldings=false;holdingsError=error.getMessage();render();
                });
                return;
            }
            handler.post(()->{
                if (!sameSession(uid,generation) || version!=ledgerVersion || !preparingHoldings) return;
                if (!prices.equals(quotes) || !ranks.equals(marketRanks)) {
                    loadingVersion=-1;
                    presentLedger();
                    return;
                }
                calculatedHoldings=holdings;
                calculatedAnalytics=analytics;
                preparingHoldings=false;
                queueLedgerBackup();
                render();loadQuotes();
            });
        });
    }
    private void onLedgerSnapshot(boolean ledgerContents, boolean anyChange) {
        if (anyChange) backupRevision++;
        if (ledgerContents) {
            ledgerVersion++;
            preparingHoldings=true;holdingsError=null;
            calculatedHoldings=Collections.emptyList();
            calculatedAnalytics=null;
            historicalInputsDirty=true;
        }
        queueLedgerBackup();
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
    private String historyPeriod=BalanceHistory.PERIOD_DAY;
    private String historyMode="reconstructed";
    private String historicalHorizon=HistoricalChartRange.HORIZON_YEAR;
    private String historicalProvider="coingecko";
    private Map<String,Map<String,Double>> historicalPrices=Collections.emptyMap();
    private String historicalSource="none",historicalKey="",historicalStatus="";
    private Map<String,String> historicalFailures=Collections.emptyMap();
    private long historicalFetchedAt=0,historicalPricesRevision=0,historicalRevision=0,historicalEpoch=0,reconstructionEpoch=0;
    private String historicalFingerprint=null;
    private boolean historicalBusy=false,historicalAdvanced=false,historicalTable=false;
    private HistoricalPriceClient.Cancellation historicalCancellation;
    private final Map<String,ReconstructionState> reconstructedHistories=new HashMap<>();
    private static final class ReconstructionState {
        final String key; HistoricalReconstruction.Result result; HistoricalChartRange.Selection range; List<HistoricalReconstruction.Bucket> buckets=Collections.emptyList(); String error;
        ReconstructionState(String key){this.key=key;}
    }
    // The quote-file picker is independent of portfolio backup import/export and is never restored across sessions.
    private String historicalFileUid,historicalFileCoin;
    private long historicalFileGeneration,historicalFileRevision,historicalFileEpoch;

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

    private final Runnable ticker=new Runnable(){public void run(){if(foregroundActive){handler.postDelayed(this,60000);loadQuotes();}}};

    @Override public void onCreate(Bundle state){
        AuroraTheme.applyThemeResource(this);
        super.onCreate(state);
        updatePalette();AuroraTheme.applyWindow(this);
        if(state!=null){folderRequestUid=state.getString("folderRequestUid");String section=state.getString("selectedSection");if("analytics".equals(section)||"history".equals(section)||"purchases".equals(section)||"settings".equals(section))selectedSection=section;restoredUiUid=state.getString("uiUid");restoredCoin=state.getString("selectedCoin");portfolioQuery=state.getString("portfolioQuery","");searchVisible=state.getBoolean("searchVisible",false);assetTab=state.getString("assetTab","overview");assetDetailsExpanded=state.getBoolean("assetDetailsExpanded",false);purchasesNewestFirst=state.getBoolean("purchasesNewestFirst",true);restoreUiPending=true;String mode=state.getString("historyMode");if("observed".equals(mode))historyMode=mode;String period=state.getString("historyPeriod");if(BalanceHistory.PERIOD_DAY.equals(period)||BalanceHistory.PERIOD_WEEK.equals(period)||BalanceHistory.PERIOD_MONTH.equals(period))historyPeriod=period;String horizon=state.getString("historicalHorizon");if(HistoricalChartRange.isSupported(horizon))historicalHorizon=horizon;fileRequestUid=state.getString("fileRequestUid");fileRequestKind=state.getInt("fileRequestKind",0);deferredFileUid=state.getString("deferredFileUid");deferredFileKind=state.getInt("deferredFileKind",0);String savedUri=state.getString("deferredFileUri");if(savedUri!=null)deferredFileUri=Uri.parse(savedUri);}
        logos=new CoinLogoLoader(getApplicationContext());

        auth=FirebaseAuth.getInstance();
        loadDisplayPreferences();
        authListener=a->switchAccount(a.getCurrentUser());
        auth.addAuthStateListener(authListener);
    }
    private GoogleSignInClient googleClient() {
        if (google == null) google = GoogleSignIn.getClient(this,
                new GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                        .requestIdToken(getString(R.string.default_web_client_id)).requestEmail().build());
        return google;
    }
    @Override protected void onSaveInstanceState(Bundle state){
        state.putString("folderRequestUid",folderRequestUid);state.putString("uiUid",activeUid);state.putString("selectedCoin",selectedCoinId);state.putString("portfolioQuery",portfolioQuery);state.putBoolean("searchVisible",searchVisible);state.putString("assetTab",assetTab);state.putBoolean("assetDetailsExpanded",assetDetailsExpanded);state.putBoolean("purchasesNewestFirst",purchasesNewestFirst);state.putString("selectedSection",selectedSection);state.putString("historyPeriod",historyPeriod);state.putString("historyMode",historyMode);state.putString("historicalHorizon",historicalHorizon);state.putString("fileRequestUid",fileRequestUid);state.putInt("fileRequestKind",fileRequestKind);state.putString("deferredFileUid",deferredFileUid);state.putInt("deferredFileKind",deferredFileKind);if(deferredFileUri!=null)state.putString("deferredFileUri",deferredFileUri.toString());super.onSaveInstanceState(state);
    }
    @Override protected void onResume(){super.onResume();foregroundActive=true;if(palette!=null&&palette.dark!=AuroraTheme.isDark(this))applyAppearance(false);handler.removeCallbacks(ticker);handler.post(ticker);}
    @Override public void onConfigurationChanged(Configuration configuration){super.onConfigurationChanged(configuration);if(palette!=null&&palette.dark!=AuroraTheme.isDark(this))applyAppearance(false);}
    @Override protected void onPause(){foregroundActive=false;cancelThemeAnimation();handler.removeCallbacks(ticker);super.onPause();}
    @Override protected void onDestroy(){cancelThemeAnimation();cancelHistoricalLoad("");clearHistoricalFileRequest();historicalKey="";reconstructionEpoch++;historicalExecutor.shutdownNow();reconstructionExecutor.shutdownNow();if(logos!=null)logos.close();if(repository!=null)repository.stop();if(authListener!=null)auth.removeAuthStateListener(authListener);handler.removeCallbacksAndMessages(null);io.shutdownNow();super.onDestroy();}
    private void switchAccount(FirebaseUser user){
        String uid=user==null?null:user.getUid();
        if(Objects.equals(uid,activeUid)&&content!=null)return;
        cancelThemeAnimation();
        final long generation=++accountGeneration;
        cancelHistoricalLoad("");clearHistoricalFileRequest();historicalKey="";historicalProvider="coingecko";historicalPrices=Collections.emptyMap();historicalSource="none";historicalFetchedAt=0;historicalFailures=Collections.emptyMap();historicalStatus="";historicalFingerprint=null;historicalRevision++;historicalPricesRevision++;reconstructionEpoch++;reconstructedHistories.clear();historicalAdvanced=false;historicalTable=false;
        for(android.app.Dialog dialog:accountDialogs)dialog.dismiss();accountDialogs.clear();
        if(activeUid!=null&&!Objects.equals(activeUid,uid)){fileRequestUid=null;fileRequestKind=0;clearDeferredFileRequest();}
        if(repository!=null){repository.stop();repository=null;}
        if(activeUid!=null||uid==null)selectedSection="portfolio";
        handler.removeCallbacks(ledgerChanged);
        ledgerVersion++;preparingHoldings=false;holdingsError=null;
        calculatedHoldings = null;
        calculatedAnalytics = null;
        historicalInputsDirty = true;
        handler.removeCallbacks(backupAfterListeners);
        backupSnapshotQueued = false;
        stagedRevision = -1;
        requestedBackupEdits.clear();
        backups = uid == null ? null : new LocalBackups(this, uid);
        if (backups != null) backups.start();
        lastQuoteAttempt=-1;lastQuoteIds=Collections.emptySet();
        activeUid=uid;purchases.clear();balanceOperations.clear();customAssets.clear();selectedCoinId=null;assetHistoryCoin=null;assetHistories.clear();purchasesLoaded=false;assetsLoaded=false;operationsLoaded=false;operationsFromCache=true;operationsPendingWrites=false;balanceError=null;purchasesError=null;pendingWrites=false;fromCache=true;assetsFromCache=true;assetsPendingWrites=false;assetsError=null;outstanding=0;cloudError=null;priceBusy=false;priceError=null;
        if(restoreUiPending&&uid!=null&&uid.equals(restoredUiUid)){selectedCoinId=Portfolio.validCoinId(restoredCoin)?restoredCoin:null;}
        else{if(restoreUiPending)selectedSection="portfolio";portfolioQuery="";searchVisible=false;assetTab="overview";assetDetailsExpanded=false;purchasesNewestFirst=true;}
        restoreUiPending=false;restoredCoin=null;restoredUiUid=null;
        historyStore=null;historyRecords=Collections.emptyList();historyWarning=null;historySaveError=null;
        if (uid != null) {
            if (quoteTime == 0) loadQuoteCache();
            historyStore = new BalanceHistoryStore(getApplicationContext(), uid);
            BalanceHistoryStore store = historyStore;
            historyIo.execute(() -> {
                BalanceHistoryStore.LoadResult saved = store.load();
                handler.post(() -> {
                    if (!sameSession(uid, generation) || historyStore != store) return;
                    historyRecords = saved.records;
                    historyWarning = saved.warning;
                    if (!saved.records.isEmpty() || saved.warning != null) refreshHistoryViews();
                });
            });
        }
        render();
        if(user!=null){
            repository=new CloudRepository(uid);
            repository.start(new CloudRepository.Observer(){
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
                @Override public void onError(String message){if(sameSession(uid,generation)){purchasesError=message;render();}}
            });
        }
    }
    private AlertDialog.Builder accountDialogBuilder(){
        return new AlertDialog.Builder(this){
            @Override public AlertDialog create(){AlertDialog dialog=super.create();accountDialogs.add(dialog);return dialog;}
            @Override public AlertDialog show(){AlertDialog dialog=super.show();if(!accountDialogs.contains(dialog))accountDialogs.add(dialog);styleDialog(dialog);return dialog;}
        };
    }
    // Darker derived Light secondary text also clears 4.5:1 on raised input and table surfaces.
    private void updatePalette(){palette=AuroraTheme.palette(this);INK=palette.text;MUTED=palette.dark?palette.muted:0xff5f6880;PURPLE=palette.accent;PAGE=palette.background;LINE=palette.border;POSITIVE=palette.positiveText;NEGATIVE=palette.negativeText;}
    private void cancelThemeAnimation(){themeAnimating=false;if(screenRoot!=null){screenRoot.animate().cancel();screenRoot.setAlpha(1f);}}
    private void applyAppearance(boolean animate){
        cancelThemeAnimation();AuroraTheme.applyThemeResource(this);updatePalette();AuroraTheme.applyWindow(this);
        if(auth!=null&&content!=null)render();
        for(android.app.Dialog dialog:new ArrayList<>(accountDialogs))if(dialog.isShowing())styleDialog(dialog);
        if(animate&&screenRoot!=null&&ValueAnimator.areAnimatorsEnabled()){final LinearLayout fresh=screenRoot;themeAnimating=true;fresh.setAlpha(.30f);fresh.animate().alpha(1f).setDuration(300).withEndAction(()->{if(fresh==screenRoot)themeAnimating=false;}).start();}
    }
    private void setAppearance(String mode){AuroraTheme.setMode(this,mode);applyAppearance(true);}
    private void showAccountDialog(android.app.Dialog dialog){dialog.show();if(!accountDialogs.contains(dialog))accountDialogs.add(dialog);styleDialog(dialog);}
    private void showFormDialog(AlertDialog dialog){showAccountDialog(dialog);Window window=dialog.getWindow();if(window!=null){window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT);window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);}}
    private void styleDialog(android.app.Dialog dialog){
        Window window=dialog.getWindow();if(window==null)return;window.setBackgroundDrawable(new ColorDrawable(palette.card));window.setStatusBarColor(PAGE);window.setNavigationBarColor(palette.card);int lightFlags=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;int flags=window.getDecorView().getSystemUiVisibility();window.getDecorView().setSystemUiVisibility(palette.dark?flags&~lightFlags:flags|lightFlags);styleDialogView(window.getDecorView());
        if(dialog instanceof AlertDialog){AlertDialog alert=(AlertDialog)dialog;for(int id:new int[]{AlertDialog.BUTTON_POSITIVE,AlertDialog.BUTTON_NEGATIVE,AlertDialog.BUTTON_NEUTRAL}){Button b=alert.getButton(id);if(b!=null){b.setTextColor(PURPLE);b.setMinHeight(dp(48));b.setMinimumHeight(dp(48));}}}
    }
    private void styleDialogView(View view){
        if(view instanceof DatePicker)return;
        Object role=view.getTag();
        if("aurora.purchasePage".equals(role))view.setBackgroundColor(PAGE);
        if("aurora.purchaseRow".equals(role))view.setBackground(referenceSurface(16));
        if("aurora.purchaseGlyph".equals(role) && view instanceof AuroraIconView)((AuroraIconView)view).setIconColor(PURPLE);
        if(view instanceof AuroraMountainView)((AuroraMountainView)view).refreshTheme();
        if(view instanceof EditText){EditText field=(EditText)view;field.setTextColor(INK);field.setHintTextColor(MUTED);if(!"aurora.purchaseField".equals(role))field.setBackground(interactiveSurface(palette.raised,palette.raised,LINE));}
        else if(view instanceof Button){Button button=(Button)view;boolean primary="aurora.primary".equals(role);button.setTextColor(primary?palette.primaryText:INK);if(primary)button.setBackground(primarySurface());else if("aurora.button".equals(role))button.setBackground(interactiveSurface(palette.card,palette.card,LINE));}
        else if(view instanceof TextView){TextView label=(TextView)view;int old=label.getCurrentTextColor();if("aurora.negative".equals(role)||old==0xffc84d62)label.setTextColor(balancesHidden?MUTED:NEGATIVE);else if("aurora.positive".equals(role)||old==0xff258665)label.setTextColor(balancesHidden?MUTED:POSITIVE);else if("aurora.muted".equals(role))label.setTextColor(MUTED);else if("aurora.accent".equals(role))label.setTextColor(PURPLE);else label.setTextColor(INK);}
        if(view instanceof ViewGroup){ViewGroup parent=(ViewGroup)view;for(int i=0;i<parent.getChildCount();i++)styleDialogView(parent.getChildAt(i));}
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private GradientDrawable background(int color){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(14));return d;}
    private TextView text(String value,int size,int color,boolean bold){TextView v=new TextView(this);v.setText(value);v.setTextSize(size);v.setIncludeFontPadding(false);int resolved=color==0xffc84d62?NEGATIVE:color==0xff258665?POSITIVE:color;v.setTextColor(balancesHidden&&(resolved==POSITIVE||resolved==NEGATIVE)?MUTED:resolved);v.setTag(resolved==POSITIVE?"aurora.positive":resolved==NEGATIVE?"aurora.negative":resolved==MUTED?"aurora.muted":resolved==PURPLE?"aurora.accent":"aurora.text");if(bold)v.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return v;}
    private void addText(LinearLayout parent,String value,int size,int color,boolean bold){TextView t=text(value,size,color,bold);t.setPadding(0,dp(5),0,dp(5));parent.addView(t);}
    private FrameLayout coinIcon(Portfolio.Asset asset,int size){
        FrameLayout badge=new FrameLayout(this);badge.setBackground(background(palette.raised));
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
    private GradientDrawable lightSurface(int from,int to,int stroke,int radius){GradientDrawable shape=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{from,to});shape.setCornerRadius(dp(radius));if(stroke!=0)shape.setStroke(dp(1),stroke);return shape;}
    private StateListDrawable interactiveSurface(int from,int to,int stroke){
        StateListDrawable states=new StateListDrawable();states.addState(new int[]{-android.R.attr.state_enabled},lightSurface(palette.raised,palette.raised,LINE,16));states.addState(new int[]{android.R.attr.state_pressed},lightSurface(palette.raised,palette.raised,PURPLE,16));states.addState(new int[]{android.R.attr.state_focused},lightSurface(from,to,PURPLE,16));states.addState(new int[]{},lightSurface(from,to,stroke,16));return states;
    }
    // A 6% black overlay on the exact light primary gradient keeps small white labels above 4.5:1.
    private int primaryFill(int color){if(palette.dark)return color;return Color.rgb(Math.round(Color.red(color)*.94f),Math.round(Color.green(color)*.94f),Math.round(Color.blue(color)*.94f));}
    private StateListDrawable primarySurface(){StateListDrawable states=new StateListDrawable();states.addState(new int[]{-android.R.attr.state_enabled},lightSurface(palette.raised,palette.raised,LINE,16));states.addState(new int[]{android.R.attr.state_pressed},lightSurface(primaryFill(palette.primaryEnd),primaryFill(palette.primaryStart),0,16));states.addState(new int[]{android.R.attr.state_focused},lightSurface(primaryFill(palette.primaryStart),primaryFill(palette.primaryEnd),PURPLE,16));states.addState(new int[]{},lightSurface(primaryFill(palette.primaryStart),primaryFill(palette.primaryEnd),0,16));return states;}
    private Button styledButton(String title,Runnable action,int kind,boolean active){
        Button b=new Button(this);b.setText(title);b.setAllCaps(false);b.setTextSize(14);b.setTypeface(Typeface.DEFAULT,Typeface.BOLD);b.setMinHeight(dp(48));b.setMinimumHeight(dp(48));b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(dp(14),dp(10),dp(14),dp(10));b.setBackgroundTintList(null);
        boolean filled=kind==1||active;int fill=palette.card;b.setTextColor(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{}},new int[]{MUTED,filled?palette.primaryText:INK}));
        b.setTag(filled?"aurora.primary":"aurora.button");b.setBackground(filled?primarySurface():interactiveSurface(fill,fill,LINE));b.setElevation(filled?dp(2):0);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,dp(4),0,dp(4));b.setLayoutParams(lp);b.setOnClickListener(v->action.run());return b;
    }
    private Button button(String title,Runnable action){return styledButton(title,action,0,false);}
    private Button primaryButton(String title,Runnable action){return styledButton(title,action,1,false);}
    private Button tealButton(String title,Runnable action){return styledButton(title,action,2,false);}
    private Button selectionButton(String title,boolean active,Runnable action){return styledButton(title,action,0,active);}
    private LinearLayout card(){return card(content);}
    private LinearLayout card(LinearLayout parent){LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(16),dp(16),dp(16),dp(16));box.setBackground(lightSurface(palette.card,palette.card,LINE,20));box.setElevation(dp(1));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,dp(12),0,0);parent.addView(box,lp);return box;}
    private StateListDrawable tableRowSurface(int normal){return interactiveSurface(normal,normal,0);}
    private AuroraIconView icon(String name,String description,Runnable action){AuroraIconView v=new AuroraIconView(this,name,PURPLE);v.setContentDescription(description);v.setBackground(interactiveSurface(palette.card,palette.card,0));v.setOnClickListener(view->action.run());return v;}
    private void addIcon(LinearLayout parent,String name,String description,Runnable action){parent.addView(icon(name,description,action),new LinearLayout.LayoutParams(dp(48),dp(48)));}
    private void divider(LinearLayout parent){View line=new View(this);line.setBackgroundColor(LINE);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(1));lp.setMargins(0,dp(6),0,dp(6));parent.addView(line,lp);}
    private LinearLayout horizontal(){LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.HORIZONTAL);row.setGravity(Gravity.CENTER_VERTICAL);return row;}
    private void metric(LinearLayout parent,String label,String value,int color){LinearLayout column=new LinearLayout(this);column.setOrientation(LinearLayout.VERTICAL);column.setPadding(dp(5),dp(6),dp(5),dp(6));addText(column,label,11,MUTED,false);addText(column,value,15,color,true);parent.addView(column,new LinearLayout.LayoutParams(0,-2,1));}
    private void metricPair(LinearLayout panel,String leftLabel,String left,String rightLabel,String right){LinearLayout row=horizontal();metric(row,leftLabel,left,INK);metric(row,rightLabel,right,INK);panel.addView(row);}
    private boolean sparklineAvailable(List<BalanceHistory.Record> records){if(balancesHidden||records==null||records.size()<2)return false;long first=records.get(0).at/86400000L;for(BalanceHistory.Record record:records)if(record.at/86400000L!=first)return true;return false;}
    private boolean isPortfolioHome(){return selectedCoinId==null&&assetHistoryCoin==null&&"portfolio".equals(selectedSection);}
    private void addBrand(){
        LinearLayout brand=horizontal();if(isPortfolioHome()||auth==null||auth.getCurrentUser()==null){ImageView logo=new ImageView(this);logo.setImageResource(R.drawable.ic_coinfolio);logo.setScaleType(ImageView.ScaleType.FIT_CENTER);logo.setContentDescription("Логотип Coinfolio");logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);LinearLayout.LayoutParams logoParams=new LinearLayout.LayoutParams(dp(32),dp(32));logoParams.setMargins(0,0,dp(8),0);brand.addView(logo,logoParams);}TextView title=text("coinfolio",23,INK,true);brand.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        addIcon(brand,palette.dark?"sun":"moon",palette.dark?"Включить светлую тему":"Включить тёмную тему",()->{AuroraTheme.toggle(this);applyAppearance(true);});
        if(auth!=null&&auth.getCurrentUser()!=null){addIcon(brand,"search","Поиск активов",()->{selectedSection="portfolio";selectedCoinId=null;assetHistoryCoin=null;searchVisible=!searchVisible;render();if(searchVisible&&portfolioSearch!=null)portfolioSearch.requestFocus();});addIcon(brand,"more","Действия портфеля",this::showOverflow);if(!isPortfolioHome())brand.addView(new EyeControlView(),new LinearLayout.LayoutParams(dp(48),dp(48)));}content.addView(brand);
    }
    private void showOverflow(){final String uid=activeUid;final long generation=accountGeneration;accountDialogBuilder().setTitle("Портфель").setItems(new String[]{"История стоимости","Обновить цены","Экспорт JSON","Импорт JSON","Настройки"},(d,index)->{if(!sameSession(uid,generation))return;if(index==0)openHistory();else if(index==1)refreshQuotes(true);else if(index==2)exportFile();else if(index==3)importFile();else navigate("settings");}).setNegativeButton("Закрыть",null).show();}
    private void addMountainHeader(String title,String subtitle){FrameLayout frame=new FrameLayout(this);AuroraMountainView mountain=new AuroraMountainView(this);mountain.setPalette(palette);mountain.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);frame.addView(mountain,new FrameLayout.LayoutParams(-1,-1));LinearLayout caption=new LinearLayout(this);caption.setOrientation(LinearLayout.VERTICAL);caption.setPadding(dp(14),dp(12),dp(12),0);if(!title.isEmpty()){addText(caption,title,18,INK,true);addText(caption,subtitle,12,MUTED,false);frame.addView(caption,new FrameLayout.LayoutParams(-1,-2));}LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(128));lp.setMargins(0,dp(4),0,0);content.addView(frame,lp);}
    private AuroraMountainView makeMountainFooterArtwork() {
        AuroraMountainView scenery = new AuroraMountainView(this);
        scenery.setFooter(true);
        return scenery;
    }

    private void addMountainFooter() {
        // Fill the unused lower screen when the list is short, then blend into page color.
        View spacer = new View(this);
        content.addView(spacer, new LinearLayout.LayoutParams(-1, 0, 1));
        content.addView(makeMountainFooterArtwork(), new LinearLayout.LayoutParams(-1, dp(150)));
    }

    private GradientDrawable referenceSurface(int radius) {
        return lightSurface(palette.dark ? palette.card : 0xfffdfdff,
                palette.dark ? 0xff0b202e : 0xfff5f4ff, LINE, radius);
    }

    private LinearLayout referencePanel(LinearLayout parent, int padding, int marginTop) {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(padding), dp(padding), dp(padding), dp(padding));
        panel.setBackground(referenceSurface(17));
        panel.setElevation(dp(palette.dark ? 0 : 2));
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
            tab.setOnClickListener(v -> onSelect.accept(index));
            rail.addView(tab, new LinearLayout.LayoutParams(0, -2, 1));
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(8);
        parent.addView(rail, params);
    }
    private String money(double n){if(balancesHidden)return PRIVATE_VALUE;if(!Double.isFinite(n))return "—";return String.format(Locale.US,Math.abs(n)>0&&Math.abs(n)<.01?"$%.8f":"$%,.2f",n);}
    private String unitPrice(Double quote) {
        if (balancesHidden) return PRIVATE_VALUE;
        if (quote == null || !Double.isFinite(quote) || quote <= 0) return "—";
        if (quote >= .01) return money(quote);
        java.math.BigDecimal precise = java.math.BigDecimal.valueOf(quote)
                .round(new java.math.MathContext(4)).stripTrailingZeros();
        String value = precise.toPlainString();
        return "$" + (value.length() <= 12 ? value : precise.toEngineeringString());
    }
    private String quantity(double n){if(balancesHidden)return PRIVATE_VALUE;if(!Double.isFinite(n))return "—";if(n!=0&&Math.abs(n)<1e-12)return java.math.BigDecimal.valueOf(n).stripTrailingZeros().toPlainString();java.text.DecimalFormat f=new java.text.DecimalFormat("0.############");return f.format(n);}
    private String signedQuantity(double n){return balancesHidden?PRIVATE_VALUE:(n>0?"+":"")+quantity(n);}
    private String privateMessage(String message){return balancesHidden?"Проверьте данные портфеля. Подробности доступны после показа сумм.":message;}
    private boolean requireRevealed(){if(!balancesHidden)return true;toast("Сначала покажите суммы.");return false;}
    private boolean ledgerReady(){return !preparingHoldings&&holdingsError==null&&purchasesLoaded&&assetsLoaded&&operationsLoaded&&purchasesError==null&&assetsError==null&&balanceError==null;}
    private boolean requireLedgerReady(){if(ledgerReady())return true;toast("Дождитесь загрузки портфеля.");return false;}
    private boolean exportReady(){return ledgerReady()&&cloudError==null;}
    private List<Portfolio.Holding> currentHoldings(){if(calculatedHoldings==null)calculatedHoldings=Portfolio.holdings(purchases,balanceOperations);return calculatedHoldings;}
    private Portfolio.Holding holding(String coin){for(Portfolio.Holding h:currentHoldings())if(h.coin.equals(coin))return h;return null;}
    private double currentQuantity(String coin){Portfolio.Holding h=holding(coin);return h==null?0:h.quantity;}
    private Double holdingValue(Portfolio.Holding h){if(!h.balanceValid)return null;if(h.quantity==0)return 0.0;Double quote=quotes.get(h.coin);if(quote==null)return null;double value=quote*h.quantity;return Double.isFinite(value)?value:null;}
    private final Set<android.app.Dialog> checkingDialogs=new HashSet<>();

    private void checkEdit(List<Portfolio.Purchase> buys,List<Portfolio.BalanceOperation> operations,
                           android.app.Dialog dialog,java.util.function.Consumer<String> rejected,Runnable accepted) {
        checkCandidate(buys,operations,null,dialog,rejected,accepted);
    }

    /** Use immutable input snapshots for validation. Only the current ledger and account may accept a result. */
    private void checkCandidate(List<Portfolio.Purchase> buys,List<Portfolio.BalanceOperation> operations,
                                BackupJson imported,android.app.Dialog dialog,
                                java.util.function.Consumer<String> rejected,Runnable accepted) {
        if (!requireLedgerReady() || !requireRevealed()) return;
        if (dialog!=null && !checkingDialogs.add(dialog)) return;
        long version=ledgerVersion,generation=accountGeneration;
        String uid=activeUid;
        List<Portfolio.Purchase> candidates=new ArrayList<>(buys);
        List<Portfolio.BalanceOperation> adjustments=new ArrayList<>(operations);
        List<Portfolio.Holding> previous=currentHoldings();
        io.execute(()->{
            Portfolio.Holding deficit=null;
            String error=null;
            try {
                if (imported!=null) {
                    Map<String,Portfolio.Purchase> merged=new LinkedHashMap<>();
                    for(Portfolio.Purchase p:candidates)merged.put(p.id,p);
                    for(Portfolio.Purchase p:imported.purchases)merged.put(p.id,p);
                    candidates.clear();candidates.addAll(merged.values());
                    Map<String,Portfolio.BalanceOperation> fees=new LinkedHashMap<>();
                    for(Portfolio.BalanceOperation o:adjustments)fees.put(o.id,o);
                    for(Portfolio.BalanceOperation o:imported.operations)fees.put(o.id,o);
                    adjustments.clear();adjustments.addAll(fees.values());
                }
                Map<String,Portfolio.Holding> before=new HashMap<>();
                for(Portfolio.Holding old:previous)before.put(old.coin,old);
                for(Portfolio.Holding h:Portfolio.holdings(candidates,adjustments)) {
                    if(h.balanceValid)continue;
                    Portfolio.Holding old=before.get(h.coin);
                    if(old==null || old.balanceValid || h.quantity<old.quantity){deficit=h;break;}
                }
            } catch (IllegalArgumentException invalid) {error=invalid.getMessage();}
            final String problem=error;
            final Portfolio.Holding bad=deficit;
            handler.post(()->{
                if(dialog!=null){checkingDialogs.remove(dialog);if(!dialog.isShowing())return;}
                if(!sameSession(uid,generation) || !requireRevealed())return;
                if(version!=ledgerVersion || !ledgerReady())rejected.accept("Портфель изменился. Проверьте данные и повторите операцию.");
                else if(problem!=null)rejected.accept(problem);
                else if(bad!=null)rejected.accept("Недостаточно "+asset(bad.coin).symbol+". После операции остаток: "+quantity(bad.quantity)+". Проверьте комиссии и покупки.");
                else accepted.run();
            });
        });
    }
    private List<Portfolio.Purchase> changedPurchases(Portfolio.Purchase replacement,String deletedId){List<Portfolio.Purchase> result=new ArrayList<>();for(Portfolio.Purchase p:purchases)if(!p.id.equals(deletedId)&&(replacement==null||!p.id.equals(replacement.id)))result.add(p);if(replacement!=null)result.add(replacement);return result;}
    private List<Portfolio.BalanceOperation> changedOperations(Portfolio.BalanceOperation replacement,String deletedId){List<Portfolio.BalanceOperation> result=new ArrayList<>();for(Portfolio.BalanceOperation o:balanceOperations)if(!o.id.equals(deletedId)&&(replacement==null||!o.id.equals(replacement.id)))result.add(o);if(replacement!=null)result.add(replacement);return result;}
    /** A real outlined eye, with a slash only while sums are hidden. No image resource needed. */
    private final class EyeControlView extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final boolean compact;
        EyeControlView(){this(false);}
        EyeControlView(boolean compact){super(MainActivity.this);this.compact=compact;setMinimumHeight(dp(48));setMinimumWidth(dp(48));setFocusable(true);setClickable(true);setBackground(compact ? new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x30854bfa),null,null) : interactiveSurface(palette.raised,palette.raised,0));setContentDescription(balancesHidden?"Показать все суммы":"Скрыть все суммы");setOnClickListener(v->{cancelThemeAnimation();balancesHidden=!balancesHidden;if(balancesHidden){cancelHistoricalLoad("");clearHistoricalFileRequest();historicalKey="";historicalAdvanced=false;historicalTable=false;reconstructionEpoch++;reconstructedHistories.clear();for(android.app.Dialog dialog:accountDialogs)dialog.dismiss();accountDialogs.clear();}getPreferences(MODE_PRIVATE).edit().putBoolean("balancesHidden",balancesHidden).apply();render();});}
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

        LinearLayout balancePanel = referencePanel(hero, 12, 0);
        GradientDrawable glass = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                palette.dark ? new int[]{0x16061521, 0xb0091e2b, 0xf0102637}
                        : new int[]{0x18ffffff, 0xbaffffff, 0xf4f7f8ff});
        glass.setCornerRadius(dp(18));
        glass.setStroke(dp(1), LINE);
        balancePanel.setElevation(0);
        balancePanel.setBackground(glass);
        LinearLayout balanceRow = horizontal();
        LinearLayout values = new LinearLayout(this);
        values.setOrientation(LinearLayout.VERTICAL);
        LinearLayout label = horizontal();
        label.addView(text("Стоимость портфеля", 13, INK, false));
        values.addView(label);
        TextView balance = text(amount, snapshot != null && !snapshot.complete && !balancesHidden ? 19 : 34, INK, true);
        balance.setMinHeight(dp(48));
        balance.setGravity(Gravity.CENTER_VERTICAL);
        balance.setFocusable(true);
        balance.setContentDescription(balancesHidden ? "Стоимость портфеля скрыта. Открыть историю стоимости"
                : amount + ". Открыть историю стоимости");
        balance.setOnClickListener(v -> openHistory());
        LinearLayout amountLine = horizontal();
        balance.setAutoSizeTextTypeUniformWithConfiguration(16, 34, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        balance.setSingleLine(true);
        amountLine.addView(balance, new LinearLayout.LayoutParams(0, dp(48), 1));
        amountLine.addView(new EyeControlView(true), new LinearLayout.LayoutParams(dp(48), dp(48)));
        values.addView(amountLine);
        TextView result = text(signedMoney(pnl) + " (" + signedPercent(change) + ")", 14, resultColor, true);
        values.addView(result);
        balanceRow.addView(values, new LinearLayout.LayoutParams(0, -2, 1));
        if (sparklineAvailable(historyRecords) && getResources().getConfiguration().screenWidthDp >= 350
                && getResources().getConfiguration().fontScale <= 1.15f) {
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
        addPortfolioMetric(metrics, "chart", "Прибыль / убыток", signedMoney(pnl), resultColor);
        addPortfolioMetric(metrics, "fee", "Доходность", signedPercent(change), resultColor);
        LinearLayout.LayoutParams metricsParams = new LinearLayout.LayoutParams(-1, -2);
        metricsParams.topMargin = dp(6);
        content.addView(metrics, metricsParams);
    }

    private void addPortfolioMetric(LinearLayout metrics, String glyph, String label, String value, int color) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER);
        cell.setPadding(dp(4), dp(7), dp(4), dp(7));
        cell.setMinimumHeight(dp(78));
        cell.setBackground(referenceSurface(15));
        cell.setElevation(dp(palette.dark ? 0 : 1));
        AuroraIconView image = new AuroraIconView(this, glyph, PURPLE);
        image.setClickable(false);
        image.setFocusable(false);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        cell.addView(image, new LinearLayout.LayoutParams(dp(24), dp(23)));
        TextView caption = text(label, 11, MUTED, false);
        caption.setGravity(Gravity.CENTER);
        cell.addView(caption);
        TextView number = text(value, 14, color, true);
        number.setGravity(Gravity.CENTER);
        number.setPadding(0, dp(2), 0, 0);
        cell.addView(number);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        if (metrics.getChildCount() > 0) params.leftMargin = dp(6);
        metrics.addView(cell, params);
    }
    private void openHistory(){assetHistoryCoin=null;selectedCoinId=null;selectedSection="history";render();}
    private AssetHistoryState historyForAsset(String coin){
        if(activeUid==null||!Portfolio.validCoinId(coin))return null;
        AssetHistoryState saved=assetHistories.get(coin);
        if(saved==null){saved=new AssetHistoryState(BalanceHistoryStore.forAsset(getApplicationContext(),activeUid,coin));assetHistories.put(coin,saved);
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
                    if (!loaded.records.isEmpty() || loaded.warning != null) refreshHistoryViews();
                });
            });
        }
        return saved;
    }
    private void openAssetHistory(String coin){if(!Portfolio.validCoinId(coin)||activeUid==null)return;selectedCoinId=coin;selectedSection="portfolio";assetHistoryCoin=coin;historyForAsset(coin);render();}
    private void selectHistoryPeriod(String period){BalanceHistory.validatePeriod(period);historyPeriod=period;render();}
    private void renderHistory(){
        if("reconstructed".equals(historyMode)){renderReconstructedHistory(null);return;}
        LinearLayout panel=card();addText(panel,"История стоимости",24,INK,true);addHistoryModes(panel);
        LinearLayout periods=new LinearLayout(this);periods.setOrientation(LinearLayout.HORIZONTAL);String[] keys={BalanceHistory.PERIOD_DAY,BalanceHistory.PERIOD_WEEK,BalanceHistory.PERIOD_MONTH},labels={"Дни","Недели","Месяцы"};
        for(int i=0;i<keys.length;i++){final String period=keys[i];Button choice=selectionButton((period.equals(historyPeriod)?"✓ ":"")+labels[i],period.equals(historyPeriod),()->selectHistoryPeriod(period));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);if(i<2)lp.setMargins(0,0,dp(5),0);periods.addView(choice,lp);}panel.addView(periods);
        if(historyWarning!=null){addText(panel,"Ошибка локальной истории. Запись приостановлена.",14,NEGATIVE,false);panel.addView(button("Начать историю заново",this::confirmClearHistory));}
        else if(balancesHidden)addText(panel,"История скрыта",15,MUTED,false);
        else{List<BalanceHistory.Bucket> buckets=BalanceHistory.aggregate(historyRecords,historyPeriod);panel.addView(new BalanceHistoryChartView(this,buckets,historyPeriod),new LinearLayout.LayoutParams(-1,dp(280)));if(!historyRecords.isEmpty()){BalanceHistory.Record last=historyRecords.get(historyRecords.size()-1);addText(panel,"Наблюдение: "+historyTime(last.at),12,MUTED,false);addText(panel,"Портфель: "+money(last.totalValue)+" · Инвестировано: "+money(last.invested),14,INK,true);}}
        if(historySaveError!=null)addText(panel,"Не удалось сохранить историю.",13,NEGATIVE,false);
        priceStatus=text("",12,MUTED,false);panel.addView(priceStatus);updatePriceStatus();priceButton=tealButton("↻ Обновить цены и историю",()->refreshQuotes(true));priceButton.setEnabled(!priceBusy);panel.addView(priceButton);
    }
    private String historyTime(long at){java.text.SimpleDateFormat format=new java.text.SimpleDateFormat("dd.MM.yyyy HH:mm 'UTC'",Locale.ROOT);format.setTimeZone(TimeZone.getTimeZone("UTC"));return format.format(new Date(at));}
    private void confirmClearHistory(){
        final String uid=activeUid;final long generation=accountGeneration;final BalanceHistoryStore store=historyStore;if(store==null)return;
        accountDialogBuilder().setTitle("Начать историю заново?").setMessage("Локальная история будет удалена безвозвратно. Покупки, комиссии и облачные данные сохранятся.").setNegativeButton("Отмена",null).setPositiveButton("Начать заново",(d,w)->{if(!sameSession(uid,generation)||store!=historyStore)return;submitHistoryWrites(Collections.singletonList(new HistoryWrite(null,store,null)));}).show();
    }
    private void renderAssetHistory(String coin){
        if("reconstructed".equals(historyMode)){renderReconstructedHistory(coin);return;}
        Portfolio.Asset definition=asset(coin);AssetHistoryState saved=historyForAsset(coin);if(saved==null)return;
        LinearLayout panel=card();addText(panel,"История стоимости · "+definition.name+" ("+definition.symbol+")",23,INK,true);addHistoryModes(panel);
        LinearLayout periods=new LinearLayout(this);periods.setOrientation(LinearLayout.HORIZONTAL);String[] keys={BalanceHistory.PERIOD_DAY,BalanceHistory.PERIOD_WEEK,BalanceHistory.PERIOD_MONTH},labels={"Дни","Недели","Месяцы"};
        for(int i=0;i<keys.length;i++){final String period=keys[i];Button choice=selectionButton((period.equals(historyPeriod)?"✓ ":"")+labels[i],period.equals(historyPeriod),()->selectHistoryPeriod(period));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);if(i<2)lp.setMargins(0,0,dp(5),0);periods.addView(choice,lp);}panel.addView(periods);
        if(saved.warning!=null){addText(panel,"Ошибка истории актива. Запись приостановлена.",14,NEGATIVE,false);panel.addView(button("Начать историю актива заново",()->confirmClearAssetHistory(coin)));}
        else if(balancesHidden)addText(panel,"История скрыта",15,MUTED,false);
        else{List<BalanceHistory.Bucket> buckets=BalanceHistory.aggregate(saved.records,historyPeriod);panel.addView(new BalanceHistoryChartView(this,buckets,historyPeriod,"Стоимость актива"),new LinearLayout.LayoutParams(-1,dp(280)));if(!saved.records.isEmpty()){BalanceHistory.Record last=saved.records.get(saved.records.size()-1);addText(panel,"Наблюдение: "+historyTime(last.at),12,MUTED,false);addText(panel,"Стоимость актива: "+money(last.totalValue)+" · Фактически инвестировано: "+money(last.invested),14,INK,true);}}
        if(saved.saveError!=null)addText(panel,"Не удалось сохранить историю актива.",13,NEGATIVE,false);
        if(ledgerReady()){Portfolio.Holding h=holding(coin);if(h!=null){Double value=holdingValue(h);addText(panel,"Текущая стоимость актива: "+(value==null?"—":money(value)),16,INK,true);addText(panel,"Фактически инвестировано: "+money(h.cost),14,INK,false);}}
        priceStatus=text("",12,MUTED,false);panel.addView(priceStatus);updatePriceStatus();priceButton=tealButton("↻ Обновить цены и историю",()->refreshQuotes(true));priceButton.setEnabled(!priceBusy);panel.addView(priceButton);
    }
    private void confirmClearAssetHistory(String coin){
        final String uid=activeUid;final long generation=accountGeneration;final AssetHistoryState saved=historyForAsset(coin);if(saved==null)return;
        Portfolio.Asset definition=asset(coin);
        accountDialogBuilder().setTitle("Начать историю актива заново?").setMessage("История "+definition.name+" ("+definition.symbol+") будет удалена безвозвратно. Покупки, комиссии и остальные истории сохранятся.").setNegativeButton("Отмена",null).setPositiveButton("Начать заново",(d,w)->{if(!sameSession(uid,generation)||assetHistories.get(coin)!=saved)return;submitHistoryWrites(Collections.singletonList(new HistoryWrite(saved,saved.store,null)));}).show();
    }
    private boolean historyLedgerConfirmed(){return ledgerReady()&&!fromCache&&!assetsFromCache&&!operationsFromCache&&!pendingWrites&&!assetsPendingWrites&&!operationsPendingWrites&&outstanding==0&&cloudError==null;}
    private final Runnable historyUi = this::render;
    private boolean displaysValuation() {
        return !"settings".equals(selectedSection) && !"purchases".equals(selectedSection);
    }
    private void refreshHistoryViews() {
        if (!displaysValuation()) return;
        handler.removeCallbacks(historyUi);
        handler.postDelayed(historyUi, 32);
    }

    private static final class HistoryWrite {
        final AssetHistoryState asset;
        final BalanceHistoryStore store;
        final BalanceHistory.Record record;
        BalanceHistoryStore.SaveResult result;
        HistoryWrite(AssetHistoryState asset, BalanceHistoryStore store, BalanceHistory.Record record) {
            this.asset = asset; this.store = store; this.record = record;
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
                    new BalanceHistory.Record(at, row.value, row.invested)));
        }
        if (priceError == null && historyStore != null && historyWarning == null && snapshot.complete
                && snapshot.totalValue != null && Double.isFinite(snapshot.totalValue) && snapshot.totalValue >= 0
                && Double.isFinite(snapshot.invested) && snapshot.invested >= 0)
            writes.add(new HistoryWrite(null, historyStore, new BalanceHistory.Record(at, snapshot.totalValue, snapshot.invested)));
        if (!writes.isEmpty()) submitHistoryWrites(writes);
    }

    private void submitHistoryWrites(List<HistoryWrite> writes) {
        String uid = activeUid;
        long generation = accountGeneration;
        historyIo.execute(() -> {
            for (HistoryWrite write : writes)
                write.result = write.record == null ? write.store.clear() : write.store.append(write.record);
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
                refreshHistoryViews();
            });
        });
    }

    private void render(){
        if(isFinishing()||isDestroyed())return;cancelThemeAnimation();updatePalette();
        boolean restoreSearchFocus=portfolioSearch!=null&&portfolioSearch.hasFocus();int searchCursor=portfolioSearch==null?0:portfolioSearch.getSelectionStart();
        priceStatus=null;priceButton=null;cloudStatus=null;portfolioRows=null;portfolioSearch=null;updateHistoricalRevision();
        int scrollY=scroll==null||!Objects.equals(lastRenderedCoin,selectedCoinId)||!Objects.equals(lastRenderedSection,selectedSection)||!Objects.equals(lastRenderedAssetHistoryCoin,assetHistoryCoin)?0:scroll.getScrollY();
        boolean samePage = Objects.equals(lastRenderedCoin,selectedCoinId) && Objects.equals(lastRenderedSection,selectedSection)
                && Objects.equals(lastRenderedAssetHistoryCoin,assetHistoryCoin);
        int oldIndex = samePage && rowsList!=null ? rowsList.getFirstVisiblePosition() : 0;
        int oldTop = samePage && rowsList!=null && rowsList.getChildAt(0)!=null ? rowsList.getChildAt(0).getTop() : 0;
        rowsList=null;
        lastRenderedCoin=selectedCoinId;lastRenderedSection=selectedSection;lastRenderedAssetHistoryCoin=assetHistoryCoin;
        screenRoot=new LinearLayout(this);screenRoot.setOrientation(LinearLayout.VERTICAL);screenRoot.setBackgroundColor(PAGE);screenRoot.setOnApplyWindowInsetsListener((view,insets)->{view.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());return insets;});backToolbar=null;backButton=null;
        FirebaseUser user = auth.getCurrentUser();
        boolean keepExistingLayout = user == null || assetHistoryCoin != null
                || (selectedCoinId == null && ("analytics".equals(selectedSection) || "history".equals(selectedSection)));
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
        setContentView(screenRoot);
        if (keepExistingLayout) addBrand();
        handler.post(this::resumeFileRequest);
        if(user==null){addMountainHeader("","");LinearLayout intro=card();addText(intro,"Все ваши активы в одном месте",23,INK,true);addText(intro,"Войдите, чтобы открыть личный портфель, покупки и историю стоимости.",14,MUTED,false);intro.addView(primaryButton("Войти через Google",()->startActivityForResult(googleClient().getSignInIntent(),LOGIN)));return;}
        if (holdingsError!=null)addText(content,privateMessage(holdingsError),14,NEGATIVE,false);
        if (keepExistingLayout) addNavigation();
        else if (isPortfolioHome()) addPortfolioNavigation();
        if(assetHistoryCoin!=null){addBackHeader("История · "+asset(assetHistoryCoin).symbol);renderAssetHistory(assetHistoryCoin);}
        else if(selectedCoinId!=null){renderAsset(selectedCoinId);}
        else if("analytics".equals(selectedSection)){renderAnalytics();}
        else if("history".equals(selectedSection)){addBackHeader("История стоимости");renderHistory();}
        else if("purchases".equals(selectedSection)){renderPurchases();}
        else if("settings".equals(selectedSection)){renderSettings();}
        else{renderPortfolio();}
        if(!"settings".equals(selectedSection)&&(purchasesError!=null||assetsError!=null||balanceError!=null||cloudError!=null||pendingWrites||assetsPendingWrites||operationsPendingWrites||outstanding>0||!purchasesLoaded||!assetsLoaded||!operationsLoaded)){cloudStatus=text("",12,MUTED,false);cloudStatus.setPadding(0,dp(12),0,dp(4));content.addView(cloudStatus);updateCloudStatus();if(purchasesError!=null||assetsError!=null||balanceError!=null||cloudError!=null)content.addView(button("Аккаунт и синхронизация",()->navigate("settings")));}
        if(restoreSearchFocus&&portfolioSearch!=null){portfolioSearch.requestFocus();portfolioSearch.setSelection(Math.max(0,Math.min(searchCursor,portfolioSearch.length())));}
        if(rowsList!=null){rowsList.setSelectionFromTop(oldIndex,oldTop);return;}
        final ScrollView renderedScroll=scroll;renderedScroll.post(()->{if(renderedScroll==scroll)renderedScroll.scrollTo(0,scrollY);});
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
        hero.addView(new AuroraMountainView(this), new FrameLayout.LayoutParams(-1, -1));
        hero.addView(foreground, new FrameLayout.LayoutParams(-1, -2));
        content.addView(hero, new LinearLayout.LayoutParams(-1, -2));
        addPortfolioBrand(foreground);
        foreground.addView(new View(this), new LinearLayout.LayoutParams(-1, dp(26)));
        addBalanceControl(foreground);
        priceStatus = text("", 11, MUTED, false);
        priceStatus.setPadding(dp(3), dp(5), 0, 0);
        content.addView(priceStatus);
        updatePriceStatus();

        LinearLayout heading=horizontal();TextView label=text("Ваши активы · "+(ledgerReady()?currentHoldings().size():"…"),18,INK,true);heading.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        addIcon(heading, "search", "Поиск в портфеле", this::togglePortfolioSearch);
        addIcon(heading,"filter","Сортировка активов",()->accountDialogBuilder().setTitle("Сортировка активов").setSingleChoiceItems(new String[]{"По доле ↓","По рейтингу ↑"},PortfolioAnalytics.SORT_RANK.equals(portfolioSort)?1:0,(d,index)->{d.dismiss();selectSort(index==0?PortfolioAnalytics.SORT_SHARE:PortfolioAnalytics.SORT_RANK);}).setNegativeButton("Закрыть",null).show());content.addView(heading);
        if(searchVisible||!portfolioQuery.isEmpty()){portfolioSearch=input(content,"Найти в портфеле",portfolioQuery,InputType.TYPE_CLASS_TEXT);portfolioSearch.setHint("Название или тикер");portfolioSearch.setContentDescription("Поиск по названию или тикеру актива");portfolioSearch.addTextChangedListener(watch(()->{portfolioQuery=portfolioSearch.getText().toString();populatePortfolioRows();}));}
        portfolioRows=new LinearLayout(this);portfolioRows.setOrientation(LinearLayout.VERTICAL);content.addView(portfolioRows);populatePortfolioRows();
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
        ImageView mark = new ImageView(this);
        mark.setImageResource(palette.dark ? R.drawable.aurora_brand_dark : R.drawable.aurora_brand_light);
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams markParams = new LinearLayout.LayoutParams(dp(40), dp(40));
        markParams.rightMargin = dp(8);
        toolbar.addView(mark, markParams);
        TextView title = text("Coinfolio", 27, INK, true);
        toolbar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        addIcon(toolbar, palette.dark ? "sun" : "moon",
                palette.dark ? "Включить светлую тему" : "Включить тёмную тему", () -> {
                    AuroraTheme.toggle(this);
                    applyAppearance(true);
                });
        addIcon(toolbar, "history", "История стоимости", this::openHistory);
        hero.addView(toolbar);
    }

    private void addPortfolioNavigation() {
        LinearLayout nav = horizontal();
        nav.setPadding(dp(4), dp(5), dp(4), dp(5));
        nav.setBackground(referenceSurface(23));
        nav.setElevation(dp(palette.dark ? 0 : 3));
        String[] sections = {"portfolio", "analytics", "add", "purchases", "settings"};
        String[] labels = {"Портфель", "Аналитика", "Добавить", "Покупки", "Настройки"};
        String[] glyphs = {"home", "chart", "add", "receipt", "settings"};
        for (int i = 0; i < sections.length; i++) {
            String section = sections[i];
            boolean add = "add".equals(section);
            boolean active = "portfolio".equals(section);
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setMinimumHeight(dp(52));
            AuroraIconView symbol = new AuroraIconView(this, glyphs[i],
                    add ? palette.primaryText : active ? PURPLE : INK);
            symbol.setClickable(false);
            symbol.setFocusable(false);
            symbol.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            if (add) {
                symbol.setBackground(lightSurface(primaryFill(palette.primaryStart), primaryFill(palette.primaryEnd), 0, 24));
                symbol.setElevation(dp(2));
            }
            item.addView(symbol, new LinearLayout.LayoutParams(dp(add ? 48 : 30), dp(add ? 48 : 27)));
            if (!add) {
                TextView label = text(labels[i], 10, active ? PURPLE : INK, active);
                label.setGravity(Gravity.CENTER);
                item.addView(label);
            }
            item.setContentDescription(labels[i]);
            item.setSelected(active);
            item.setFocusable(true);
            item.setOnClickListener(v -> { if (add) showAddMenu(); else navigate(section); });
            nav.addView(item, new LinearLayout.LayoutParams(0, -2, 1));
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(dp(12), dp(3), dp(12), dp(6));
        screenRoot.addView(nav, params);
    }
    private void populatePortfolioRows(){
        if(portfolioRows==null)return;portfolioRows.removeAllViews();if(!ledgerReady()){addText(portfolioRows,"Загружаем портфель…",14,MUTED,false);return;}
        PortfolioAnalytics.Snapshot snapshot;try{snapshot=analyticsSnapshot();}catch(IllegalArgumentException ex){addText(portfolioRows,privateMessage(ex.getMessage()),14,NEGATIVE,false);return;}
        String needle=portfolioQuery.trim().toLowerCase(Locale.ROOT);int count=0;
        List<PortfolioAnalytics.Row> filtered = new ArrayList<>();
        for (PortfolioAnalytics.Row row : PortfolioAnalytics.sorted(snapshot,portfolioSort)) {
            Portfolio.Asset a=asset(row.coin);
            if (a.name.toLowerCase(Locale.ROOT).contains(needle)||a.symbol.toLowerCase(Locale.ROOT).contains(needle)) filtered.add(row);
        }
        if(filtered.isEmpty()) addText(portfolioRows,needle.isEmpty()?"Начните с первой покупки":"Активы не найдены",16,MUTED,false);
        if(snapshot.rows.size()>12 || rowsList!=null) showRows(filtered.size(), i->portfolioRow(filtered.get(i),i+1));
        else for (PortfolioAnalytics.Row row:filtered) portfolioRows.addView(portfolioRow(row,++count));
    }

    private View portfolioRow(PortfolioAnalytics.Row row,int count) {
            Portfolio.Asset definition=asset(row.coin);
            LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(dp(9),dp(3),dp(9),dp(3));
            box.setMinimumHeight(dp(48));
            box.setBackground(interactiveSurface(palette.dark ? 0xff122c3c : 0xffffffff,
                    palette.dark ? 0xff0b202e : 0xfff7f7ff, LINE));
            LinearLayout line=horizontal();line.addView(coinIcon(definition,36));LinearLayout identity=new LinearLayout(this);identity.setOrientation(LinearLayout.VERTICAL);identity.setPadding(dp(10),0,dp(4),0);TextView assetName=text(definition.symbol,15,INK,true);assetName.setSingleLine(true);assetName.setEllipsize(android.text.TextUtils.TruncateAt.END);assetName.setPadding(0,dp(5),0,dp(5));identity.addView(assetName);TextView assetMeta=text(percent(row.sharePercent)+" · "+(row.marketRank==null?"—":"#"+row.marketRank)+" · "+definition.name,11,MUTED,false);assetMeta.setSingleLine(true);assetMeta.setEllipsize(android.text.TextUtils.TruncateAt.END);identity.addView(assetMeta);line.addView(identity,new LinearLayout.LayoutParams(0,-2,1));
            Double unitQuote = quotes.get(row.coin);
            TextView unitPrice = text(unitPrice(unitQuote), 11, MUTED, false);
            unitPrice.setContentDescription("Цена одной " + definition.symbol + ": " + unitPrice(unitQuote));
            unitPrice.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
            unitPrice.setPadding(dp(2), 0, dp(3), 0);
            line.addView(unitPrice, new LinearLayout.LayoutParams(-2, -2));
            LinearLayout values=new LinearLayout(this);values.setOrientation(LinearLayout.VERTICAL);values.setGravity(Gravity.RIGHT);TextView total=text(row.value==null?"—":money(row.value),16,INK,true);total.setGravity(Gravity.RIGHT);total.setSingleLine(true);total.setEllipsize(android.text.TextUtils.TruncateAt.END);values.addView(total);int gain=row.profit==null?MUTED:row.profit<0?NEGATIVE:POSITIVE;TextView result=text(signedMoney(row.profit)+" · "+signedPercent(row.profitPercent),11,gain,true);result.setGravity(Gravity.RIGHT);result.setSingleLine(true);result.setEllipsize(android.text.TextUtils.TruncateAt.END);values.addView(result);line.addView(values,new LinearLayout.LayoutParams(dp(getResources().getConfiguration().screenWidthDp < 360 ? 99 : 113),-2));box.addView(line);
            AssetHistoryState history=balancesHidden||getResources().getConfiguration().screenWidthDp<425?null:historyForAsset(row.coin);
            if(history!=null&&getResources().getConfiguration().screenWidthDp>=425
                    &&getResources().getConfiguration().fontScale<=1.15f&&sparklineAvailable(history.records)){
                double start=history.records.get(0).totalValue;
                double end=history.records.get(history.records.size()-1).totalValue;
                AuroraSparklineView mini=new AuroraSparklineView(this,history.records,
                        end>=start?POSITIVE:NEGATIVE,true);
                line.addView(mini,2,new LinearLayout.LayoutParams(dp(42),dp(24)));
            }
            if(!row.holding.balanceValid)addText(box,"Проверьте остаток",11,NEGATIVE,false);
            box.setOnClickListener(v->openAsset(row.coin));box.setFocusable(true);box.setContentDescription("Позиция "+count+". "+definition.name+", "+definition.symbol+". Стоимость "+(row.value==null?"недоступна":money(row.value))+". Результат "+signedMoney(row.profit)+". Открыть актив");
            return box;
    }
    private void navigate(String section){assetHistoryCoin=null;selectedCoinId=null;selectedSection=section;render();}
    private void showAddMenu(){final String uid=activeUid;final long generation=accountGeneration;accountDialogBuilder().setTitle("Добавить").setItems(new String[]{"Покупку","Монету"},(d,index)->{if(!sameSession(uid,generation))return;if(index==0)showPurchase(null);else showAddCoin(null);}).setNegativeButton("Отмена",null).show();}
    private void sortDisplayedPurchases(List<Portfolio.Purchase> records){records.sort((a,b)->{int order=a.date.compareTo(b.date);if(purchasesNewestFirst)order=-order;return order!=0?order:a.id.compareTo(b.id);});}
    private void addPurchaseSort(LinearLayout parent,int count){LinearLayout heading=horizontal();heading.addView(text("Покупки · "+count,18,INK,true),new LinearLayout.LayoutParams(0,-2,1));addIcon(heading,"filter","Порядок покупок: "+(purchasesNewestFirst?"сначала новые":"сначала старые"),()->{final String uid=activeUid;final long generation=accountGeneration;accountDialogBuilder().setTitle("Порядок покупок").setSingleChoiceItems(new String[]{"Сначала новые","Сначала старые"},purchasesNewestFirst?0:1,(d,index)->{d.dismiss();if(!sameSession(uid,generation))return;purchasesNewestFirst=index==0;render();}).setNegativeButton("Закрыть",null).show();});parent.addView(heading);}
    private void renderPurchases() {
        LinearLayout header = horizontal();
        addIcon(header, "back", "К портфелю", this::returnToPreviousScreen);
        header.addView(text("Покупки", 22, INK, true), new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(new EyeControlView(), new LinearLayout.LayoutParams(dp(48), dp(48)));
        addIcon(header, "filter", "Порядок покупок", this::showPurchaseTableOrder);
        addIcon(header, "download", "Экспорт JSON", this::exportFile);
        content.addView(header);
        if (!ledgerReady()) {
            addText(content, "Загружаем портфель…", 14, MUTED, false);
            return;
        }

        List<Portfolio.Purchase> records = new ArrayList<>(purchases);
        sortDisplayedPurchases(records);
        LinearLayout table = referencePanel(content, 8, 7);
        TextView title = text("Покупки · " + records.size(), 19, INK, true);
        title.setPadding(dp(5), dp(6), dp(5), dp(9));
        table.addView(title);
        if (records.isEmpty()) {
            addText(table, "Покупок пока нет", 14, MUTED, false);
        } else {
            LinearLayout labels = purchaseTableLine(palette.raised);
            purchaseTableCell(labels, "Дата", 1.1f, false, true);
            purchaseTableCell(labels, "Цена, USD", 1f, true, true);
            purchaseTableCell(labels, "Кол-во", 1f, true, true);
            purchaseTableCell(labels, "Вложено", 1f, true, true);
            table.addView(labels);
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
                LinearLayout row = purchaseTableLine(index % 2 == 0 ? palette.card : palette.raised);
                row.setMinimumHeight(dp(48));
                purchaseTableCell(row, date + "\n" + symbol, 1.1f, false, false);
                purchaseTableCell(row, price, 1f, true, false);
                purchaseTableCell(row, quantity, 1f, true, false);
                purchaseTableCell(row, invested, 1f, true, false);
                row.setFocusable(true);
                row.setContentDescription(symbol + ", " + date + ". Цена " + price
                        + ". Количество " + quantity + ". Фактически инвестировано "
                        + invested + ". Действия с покупкой");
                row.setOnClickListener(v -> purchaseActions(purchase));
                return row;
    }

    private LinearLayout purchaseTableLine(int color) {
        LinearLayout row = horizontal();
        row.setPadding(dp(4), dp(3), dp(4), dp(3));
        row.setBackground(tableRowSurface(color));
        return row;
    }

    private void purchaseTableCell(LinearLayout row, String value, float weight, boolean right, boolean label) {
        TextView cell = text(value, label ? 10 : 12, label ? MUTED : INK, label);
        cell.setGravity(right ? Gravity.RIGHT : Gravity.LEFT);
        cell.setPadding(dp(2), dp(4), dp(2), dp(4));
        row.addView(cell, new LinearLayout.LayoutParams(0, -2, weight));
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
        settingsRow("sun", "Оформление", themeLabel, this::showAppearanceSettings);
        settingsRow("coins", "Данные и источники", "CoinGecko, история цен", this::showPriceSettings);
        settingsRow("cloud", "Резервная копия", "Автокопии и JSON", this::showBackupSettings);
        cloudStatus = settingsRow("check", "Аккаунт и синхронизация", "", this::showAccountSettings);
        updateCloudStatus();
        String version = currentVersionName();
        settingsRow("info", "О приложении", "Coinfolio " + version, () ->
                accountDialogBuilder().setTitle("Coinfolio Aurora")
                        .setMessage("Версия " + version + "\nЛичный криптопортфель · USD")
                        .setPositiveButton("Закрыть", null).show());
        addMountainFooter();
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
        row.setBackground(interactiveSurface(palette.card, palette.dark ? palette.background2 : palette.raised, LINE));
        if (!palette.dark) row.setElevation(dp(1));
        row.addView(settingsGlyph(glyph, INK), new LinearLayout.LayoutParams(dp(34), dp(34)));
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
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(5);
        content.addView(row, params);
        return description;
    }

    private void showAppearanceSettings() {
        String[] modes = {"light", "dark", "system"};
        List<String> choices = Arrays.asList(modes);
        accountDialogBuilder().setTitle("Оформление")
                .setSingleChoiceItems(new String[]{"Светлая", "Тёмная", "Авто"},
                        choices.indexOf(AuroraTheme.getMode(this)), (dialog, index) -> {
                    dialog.dismiss();
                    setAppearance(modes[index]);
                }).setNegativeButton("Закрыть", null).show();
    }

    private void showPriceSettings() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), 0, dp(18), dp(8));
        addText(box, "Текущие котировки · CoinGecko", 14, INK, false);
        addText(box, "История · CoinGecko / Coinbase / JSON", 13, MUTED, false);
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
                new String[]{"Локальные версии", "Экспорт JSON", "Импорт JSON", folderAction},
                new Runnable[]{this::showLocalVersions, this::exportFile, this::importFile, this::chooseBackupFolder});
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
    private void loadDisplayPreferences(){String saved=getPreferences(MODE_PRIVATE).getString("portfolioSort",PortfolioAnalytics.SORT_SHARE);portfolioSort=PortfolioAnalytics.SORT_RANK.equals(saved)?PortfolioAnalytics.SORT_RANK:PortfolioAnalytics.SORT_SHARE;analyticsPercent=getPreferences(MODE_PRIVATE).getBoolean("analyticsPercent",false);balancesHidden=getPreferences(MODE_PRIVATE).getBoolean("balancesHidden",false);}
    private PortfolioAnalytics.Snapshot analyticsSnapshot(){if(calculatedAnalytics==null)calculatedAnalytics=PortfolioAnalytics.calculate(currentHoldings(),quotes,marketRanks);return calculatedAnalytics;}
    private String percent(Double value){return balancesHidden?PRIVATE_VALUE:value==null||!Double.isFinite(value)?"—":String.format(Locale.getDefault(),Math.abs(value)>0&&Math.abs(value)<.01?"%.4f%%":"%.2f%%",value);}
    private String signedMoney(Double value){return balancesHidden?PRIVATE_VALUE:value==null?"—":(value>0?"+":"")+money(value);}
    private String signedPercent(Double value){return balancesHidden?PRIVATE_VALUE:value==null?"—":(value>0?"+":"")+percent(value);}
    private void openAsset(String coin){assetHistoryCoin=null;selectedSection="portfolio";if(!Objects.equals(selectedCoinId,coin)){assetTab="overview";assetDetailsExpanded=false;}selectedCoinId=coin;render();}
    private void addNavigation(){
        LinearLayout nav=horizontal();nav.setPadding(dp(3),dp(8),dp(3),dp(8));nav.setBackground(lightSurface(palette.card,palette.card,LINE,22));String[] sections={"portfolio","analytics","add","purchases","settings"},labels={"Портфель","Аналитика","Добавить","Покупки","Настройки"},icons={"home","chart","add","receipt","settings"};
        for(int i=0;i<sections.length;i++){final String section=sections[i];LinearLayout item=new LinearLayout(this);item.setOrientation(LinearLayout.VERTICAL);item.setGravity(Gravity.CENTER);item.setMinimumHeight(dp(56));boolean active=section.equals(selectedSection)&&selectedCoinId==null&&assetHistoryCoin==null;AuroraIconView glyph=new AuroraIconView(this,icons[i],"add".equals(section)?palette.primaryText:active?PURPLE:MUTED);glyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);glyph.setClickable(false);glyph.setFocusable(false);if("add".equals(section))glyph.setBackground(lightSurface(primaryFill(palette.primaryStart),primaryFill(palette.primaryEnd),0,16));item.addView(glyph,new LinearLayout.LayoutParams(dp(48),dp(44)));if(!"add".equals(section)){TextView label=text(labels[i],11,active?PURPLE:MUTED,active);label.setGravity(Gravity.CENTER);item.addView(label);}item.setContentDescription(labels[i]);item.setFocusable(true);item.setOnClickListener(v->{if("add".equals(section))showAddMenu();else navigate(section);});nav.addView(item,new LinearLayout.LayoutParams(0,-2,1));}
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(dp(12),dp(3),dp(12),dp(8));screenRoot.addView(nav,lp);
    }
    private void selectSort(String value){if(value.equals(portfolioSort))return;portfolioSort=value;getPreferences(MODE_PRIVATE).edit().putString("portfolioSort",value).apply();render();}
    private void addSortControls(LinearLayout parent){
        addText(parent,"Сортировка активов",12,MUTED,false);LinearLayout choices=new LinearLayout(this);choices.setOrientation(LinearLayout.HORIZONTAL);
        Button share=selectionButton((PortfolioAnalytics.SORT_SHARE.equals(portfolioSort)?"✓ ":"")+"По доле ↓",PortfolioAnalytics.SORT_SHARE.equals(portfolioSort),()->selectSort(PortfolioAnalytics.SORT_SHARE));
        Button rank=selectionButton((PortfolioAnalytics.SORT_RANK.equals(portfolioSort)?"✓ ":"")+"По рейтингу ↑",PortfolioAnalytics.SORT_RANK.equals(portfolioSort),()->selectSort(PortfolioAnalytics.SORT_RANK));
        LinearLayout.LayoutParams shareParams=new LinearLayout.LayoutParams(0,-2,1);shareParams.setMargins(0,0,dp(6),0);choices.addView(share,shareParams);choices.addView(rank,new LinearLayout.LayoutParams(0,-2,1));parent.addView(choices);
    }
    private void selectBarUnit(boolean percent){if(percent==analyticsPercent)return;analyticsPercent=percent;getPreferences(MODE_PRIVATE).edit().putBoolean("analyticsPercent",percent).apply();render();}
    private String symbols(List<String> ids){List<String> names=new ArrayList<>();for(String id:ids)names.add(asset(id).symbol);return String.join(", ",names);}
    private String allocationUnavailable(PortfolioAnalytics.Snapshot snapshot){
        if(!snapshot.invalidBalances.isEmpty())return "Отрицательный остаток: "+symbols(snapshot.invalidBalances);
        if(!snapshot.missingQuotes.isEmpty())return "Нет котировок: "+symbols(snapshot.missingQuotes);
        if(snapshot.rows.isEmpty())return "Нет активов";
        if(snapshot.complete&&snapshot.totalValue!=null&&snapshot.totalValue==0)return "Текущая стоимость = 0";
        return "Нет полной оценки";
    }
    private String investedAllocationUnavailable(PortfolioAnalytics.Snapshot snapshot){
        if(snapshot.rows.isEmpty())return "Нет активов";
        if(Double.isFinite(snapshot.invested)&&snapshot.invested==0)return "Инвестировано = 0";
        return "Проверьте вложенные суммы.";
    }
    private Map<String,Integer> allocationColors(PortfolioAnalytics.Snapshot snapshot){
        int[] palette={0xff7960dc,0xff2da6a5,0xffdf9b43,0xffdf6482,0xff5a8fd4,0xffa777c4,0xff64a56a,0xffc9704c,0xff7c8b4c,0xff9b6c9e,0xff4eacbd,0xffb39a55,0xffd85f43,0xff4277b5,0xffb3578a,0xff7d9f37,0xff4b9c7a,0xffbc7844,0xff6554ae,0xffbd5a66,0xff547f84,0xff98914e,0xff9d8068,0xff626d9c};
        List<PortfolioAnalytics.Row> ordered=new ArrayList<>(snapshot.rows);ordered.sort((a,b)->a.coin.compareTo(b.coin));Map<String,Integer> colors=new HashMap<>();int index=0;
        for(PortfolioAnalytics.Row row:ordered){int color=index<palette.length?palette[index]:Color.HSVToColor(new float[]{(float)((index*137.507764)%360),.63f,.79f});colors.put(row.coin,color);index++;}return colors;
    }
    private void addAllocationChart(LinearLayout parent,List<PortfolioAnalytics.Row> rows,Map<String,Integer> colors,boolean invested,PortfolioAnalytics.Snapshot snapshot){
        addText(parent,invested?"Инвестировано":"Текущая стоимость",20,INK,true);
        if(balancesHidden){addText(parent,"Скрыто",14,MUTED,false);return;}
        boolean available=invested?snapshot.investedAllocationAvailable:snapshot.allocationAvailable;
        if(!available){addText(parent,invested?investedAllocationUnavailable(snapshot):allocationUnavailable(snapshot),14,MUTED,false);return;}
        double[] shares=new double[rows.size()];int[] segmentColors=new int[rows.size()];String[] tickers=new String[rows.size()];for(int i=0;i<rows.size();i++){PortfolioAnalytics.Row row=rows.get(i);shares[i]=invested?row.investedSharePercent:row.sharePercent;segmentColors[i]=colors.get(row.coin);tickers[i]=asset(row.coin).symbol;}
        String value=money(invested?snapshot.invested:snapshot.totalValue);
        parent.addView(new AllocationDonutView(this,shares,segmentColors,value,invested?"инвестировано":"текущая стоимость",tickers),new LinearLayout.LayoutParams(-1,dp(260)));
    }
    private void addComparisonColumn(LinearLayout row,View child,float weight,boolean first){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,weight);if(!first)lp.setMargins(dp(3),0,0,0);row.addView(child,lp);}
    private LinearLayout comparisonMetric(String amount,String share){LinearLayout column=new LinearLayout(this);column.setOrientation(LinearLayout.VERTICAL);column.setGravity(Gravity.RIGHT);TextView value=text(amount,12,INK,true);value.setGravity(Gravity.RIGHT);column.addView(value,new LinearLayout.LayoutParams(-1,-2));TextView part=text(share,10,MUTED,false);part.setGravity(Gravity.RIGHT);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,dp(2),0,0);column.addView(part,lp);return column;}
    private void addAllocationComparison(List<PortfolioAnalytics.Row> rows,Map<String,Integer> colors, boolean lazy){
        LinearLayout comparison=card();comparison.setPadding(dp(12),dp(14),dp(12),dp(12));addText(comparison,"Инвестиции и текущая стоимость",18,INK,true);addSortControls(comparison);
        LinearLayout table=new LinearLayout(this);table.setOrientation(LinearLayout.VERTICAL);table.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));
        LinearLayout heading=new LinearLayout(this);heading.setOrientation(LinearLayout.HORIZONTAL);heading.setGravity(Gravity.CENTER_VERTICAL);heading.setPadding(0,dp(6),0,dp(6));String[] titles={"МОНЕТА","ИНВЕСТИРОВАНО\nUSD · доля","ТЕКУЩАЯ\nUSD · доля"};float[] weights={.30f,.35f,.35f};
        for(int i=0;i<titles.length;i++){TextView cell=text(titles[i],10,MUTED,true);cell.setGravity(i==0?Gravity.LEFT:Gravity.RIGHT);addComparisonColumn(heading,cell,weights[i],i==0);}table.addView(heading);
        if(!lazy)for(int index=0;index<rows.size();index++) {
            table.addView(allocationRow(rows.get(index),index,colors));
            View divider=new View(this);divider.setBackgroundColor(LINE);
            table.addView(divider,new LinearLayout.LayoutParams(-1,dp(1)));
        }
        comparison.addView(table);
        if(rows.isEmpty())addText(comparison,"Пока нет активов для сравнения.",14,MUTED,false);
    }
    private View allocationRow(PortfolioAnalytics.Row row,int index,Map<String,Integer> colors){
        float[] weights={.30f,.35f,.35f};
        Portfolio.Asset definition=asset(row.coin);LinearLayout record=new LinearLayout(this);record.setOrientation(LinearLayout.HORIZONTAL);record.setGravity(Gravity.CENTER_VERTICAL);record.setMinimumHeight(dp(38));record.setPadding(0,dp(4),0,dp(4));record.setBackground(tableRowSurface(index%2==0?palette.raised:palette.card));
            LinearLayout identity=new LinearLayout(this);identity.setOrientation(LinearLayout.HORIZONTAL);identity.setGravity(Gravity.CENTER_VERTICAL);
            View swatch=new View(this);swatch.setBackground(background(colors.get(row.coin)));LinearLayout.LayoutParams swatchParams=new LinearLayout.LayoutParams(dp(5),dp(5));swatchParams.setMargins(0,0,dp(4),0);identity.addView(swatch,swatchParams);identity.addView(coinIcon(definition,22));
            TextView label=text(definition.symbol,11,INK,true);label.setContentDescription(definition.name+", "+definition.symbol);LinearLayout.LayoutParams labelParams=new LinearLayout.LayoutParams(0,-2,1);labelParams.setMargins(dp(4),0,0,0);identity.addView(label,labelParams);addComparisonColumn(record,identity,weights[0],true);
            String investedValue=row.invested==null?"—":money(row.invested),currentValue=row.value==null?"—":money(row.value);addComparisonColumn(record,comparisonMetric(investedValue,percent(row.investedSharePercent)),weights[1],false);addComparisonColumn(record,comparisonMetric(currentValue,percent(row.sharePercent)),weights[2],false);
            record.setFocusable(true);record.setContentDescription(definition.name+", "+definition.symbol+". Инвестировано "+investedValue+", доля инвестиций "+percent(row.investedSharePercent)+". Текущая стоимость "+currentValue+", текущая доля "+percent(row.sharePercent)+". Открыть актив");record.setOnClickListener(v->openAsset(row.coin));return record;
    }
    private void addHistoryPreview(String coin){
        LinearLayout panel=card();addText(panel,"История стоимости",18,INK,true);
        addHistoricalHorizons(panel);addHistoricalPeriods(panel);
        if(balancesHidden){addText(panel,"История скрыта",14,MUTED,false);return;}
        if(!ledgerReady()){addText(panel,"Загружаем портфель…",14,MUTED,false);return;}
        ReconstructionState state=reconstruction(coin);HistoricalReconstruction.Result result=state.result;boolean priced=false;
        if(state.range!=null)for(HistoricalReconstruction.Record record:state.range.records)if(record.totalValue!=null){priced=true;break;}
        if(state.error!=null)addText(panel,state.error,13,NEGATIVE,false);
        else if(result==null)addText(panel,"Рассчитываем историю…",13,MUTED,false);
        else if(priced)panel.addView(new HistoricalReconstructionChartView(this,state.buckets,historyPeriod,coin==null?"Стоимость портфеля":"Стоимость актива"),new LinearLayout.LayoutParams(-1,dp(280)));
        else addText(panel,"Нет исторических котировок за выбранный период",13,MUTED,false);
        Button load=tealButton(historicalBusy?"Загружаем цены…":"Загрузить исторические цены",()->startHistoricalLoad(coin));load.setEnabled(!historicalBusy&&historicalLedgerSafe()&&result!=null&&result.totalDays>0&&!result.coinIds.isEmpty());panel.addView(load);
        panel.addView(button("Подробнее об истории",()->{if(coin==null)openHistory();else openAssetHistory(coin);}));
    }
    private void renderAnalytics(){
        addText(content,"Аналитика",26,INK,true);addHistoryPreview(null);LinearLayout introduction=card();addText(introduction,"Результаты портфеля",20,INK,true);
        priceStatus=text("",12,MUTED,false);introduction.addView(priceStatus);updatePriceStatus();priceButton=tealButton("↻ Обновить цены",()->refreshQuotes(true));priceButton.setEnabled(!priceBusy);introduction.addView(priceButton);
        if(!ledgerReady()){addText(introduction,"Загружаем портфель…",14,MUTED,false);return;}
        PortfolioAnalytics.Snapshot snapshot;
        try{snapshot=analyticsSnapshot();}catch(IllegalArgumentException ex){addText(introduction,privateMessage("Проверьте портфель: "+ex.getMessage()),14,0xffc84d62,false);return;}

        addText(introduction,"Прибыль / убыток: "+signedMoney(snapshot.totalProfit),17,snapshot.totalProfit!=null&&snapshot.totalProfit<0?0xffc84d62:0xff258665,true);
        Map<String,Integer> colors=allocationColors(snapshot);List<PortfolioAnalytics.Row> comparisonRows=PortfolioAnalytics.sorted(snapshot,portfolioSort);
        LinearLayout investedAllocation=card();addAllocationChart(investedAllocation,comparisonRows,colors,true,snapshot);
        LinearLayout currentAllocation=card();addAllocationChart(currentAllocation,comparisonRows,colors,false,snapshot);
        boolean lazy=comparisonRows.size()>12;
        addAllocationComparison(comparisonRows,colors,lazy);
        if(balancesHidden){LinearLayout hidden=card();addText(hidden,"Прибыль и убыток по монетам",20,INK,true);addText(hidden,"Скрыто",14,MUTED,false);if(lazy)showRows(comparisonRows.size(),i->allocationRow(comparisonRows.get(i),i,colors));return;}
        LinearLayout performance=card();addText(performance,"Прибыль и убыток по монетам",20,INK,true);
        LinearLayout units=new LinearLayout(this);units.setOrientation(LinearLayout.HORIZONTAL);LinearLayout.LayoutParams usdParams=new LinearLayout.LayoutParams(0,-2,1);usdParams.setMargins(0,0,dp(6),0);units.addView(selectionButton((!analyticsPercent?"✓ ":"")+"В USD",!analyticsPercent,()->selectBarUnit(false)),usdParams);units.addView(selectionButton((analyticsPercent?"✓ ":"")+"В процентах",analyticsPercent,()->selectBarUnit(true)),new LinearLayout.LayoutParams(0,-2,1));performance.addView(units);
        List<PortfolioAnalytics.Row> bars=PortfolioAnalytics.sortPerformance(snapshot,analyticsPercent?PortfolioAnalytics.METRIC_PERCENT:PortfolioAnalytics.METRIC_USD);double maximum=0;for(PortfolioAnalytics.Row row:bars){Double value=analyticsPercent?row.profitPercent:row.profit;if(value!=null)maximum=Math.max(maximum,Math.abs(value));}
        if(bars.isEmpty())addText(performance,"Нет активов",14,MUTED,false);
        final double scale=maximum;
        if(lazy){
            content.removeView(performance);
            int count=comparisonRows.size();
            showRows(count+1+bars.size(),i->{
                if(i<count)return allocationRow(comparisonRows.get(i),i,colors);
                if(i==count){
                    if(performance.getParent() instanceof ViewGroup)((ViewGroup)performance.getParent()).removeView(performance);
                    return performance;
                }
                return performanceRow(bars.get(i-count-1),scale);
            });
        }else for(PortfolioAnalytics.Row row:bars)performance.addView(performanceRow(row,scale));
    }
    private View performanceRow(PortfolioAnalytics.Row row,double maximum){
        Portfolio.Asset definition=asset(row.coin);Double value=analyticsPercent?row.profitPercent:row.profit;int color=value==null?MUTED:value<0?NEGATIVE:POSITIVE;
            LinearLayout item=new LinearLayout(this);item.setOrientation(LinearLayout.HORIZONTAL);item.setGravity(Gravity.CENTER_VERTICAL);item.setMinimumHeight(dp(50));item.setPadding(0,dp(8),0,dp(8));item.setBackground(tableRowSurface(palette.card));
            LinearLayout identity=new LinearLayout(this);identity.setOrientation(LinearLayout.HORIZONTAL);identity.setGravity(Gravity.CENTER_VERTICAL);identity.addView(coinIcon(definition,24));TextView symbol=text(definition.symbol,11,INK,true);LinearLayout.LayoutParams symbolParams=new LinearLayout.LayoutParams(0,-2,1);symbolParams.setMargins(dp(4),0,0,0);identity.addView(symbol,symbolParams);item.addView(identity,new LinearLayout.LayoutParams(dp(70),-2));
            LinearLayout.LayoutParams barParams=new LinearLayout.LayoutParams(0,dp(28),1);barParams.setMargins(dp(5),0,dp(5),0);item.addView(new DivergingBarView(this,value,maximum),barParams);
            String primary=analyticsPercent?signedPercent(row.profitPercent):signedMoney(row.profit),secondary="("+(analyticsPercent?signedMoney(row.profit):signedPercent(row.profitPercent))+")";LinearLayout values=new LinearLayout(this);values.setOrientation(LinearLayout.VERTICAL);values.setGravity(Gravity.RIGHT);TextView top=text(primary,12,color,true);top.setGravity(Gravity.RIGHT);values.addView(top,new LinearLayout.LayoutParams(-1,-2));TextView bottom=text(secondary,10,color,false);bottom.setGravity(Gravity.RIGHT);LinearLayout.LayoutParams bottomParams=new LinearLayout.LayoutParams(-1,-2);bottomParams.setMargins(0,dp(2),0,0);values.addView(bottom,bottomParams);item.addView(values,new LinearLayout.LayoutParams(dp(96),-2));
            String visibleReason=!row.holding.balanceValid?"Проверьте остаток":row.value==null?"Нет котировки":row.profitPercent==null?(row.holding.cost==0?"Вложения = 0":"Процент недоступен"):value==null?"Нет расчёта":"";
            if(!visibleReason.isEmpty()){TextView hint=text(visibleReason,10,MUTED,false);hint.setGravity(Gravity.RIGHT);LinearLayout.LayoutParams hintParams=new LinearLayout.LayoutParams(-1,-2);hintParams.setMargins(0,dp(2),0,0);values.addView(hint,hintParams);}String result=primary+" "+secondary+(visibleReason.isEmpty()?"":". "+visibleReason);
            item.setFocusable(true);item.setContentDescription(definition.name+", результат с момента покупок: "+result+". Открыть актив");item.setOnClickListener(v->openAsset(row.coin));return item;
    }
    private Portfolio.Asset asset(String id){Portfolio.Asset a=customAssets.get(id);return a!=null?a:Portfolio.asset(id);}
    private List<Portfolio.Asset> allAssets(){LinkedHashMap<String,Portfolio.Asset> all=new LinkedHashMap<>();for(Portfolio.Asset a:Portfolio.ASSETS)all.put(a.id,a);all.putAll(customAssets);for(Portfolio.Purchase p:purchases)if(!all.containsKey(p.coin))all.put(p.coin,Portfolio.asset(p.coin));for(Portfolio.BalanceOperation o:balanceOperations)if(!all.containsKey(o.coin))all.put(o.coin,Portfolio.asset(o.coin));return new ArrayList<>(all.values());}
    private void returnToPreviousScreen(){if(assetHistoryCoin!=null){selectedCoinId=assetHistoryCoin;assetHistoryCoin=null;selectedSection="portfolio";render();}else{assetHistoryCoin=null;selectedCoinId=null;selectedSection="portfolio";render();}}
    @Override public void onBackPressed(){if(assetHistoryCoin!=null||selectedCoinId!=null||!"portfolio".equals(selectedSection))returnToPreviousScreen();else super.onBackPressed();}
    private void renderAsset(String id){
        Portfolio.Asset definition=asset(id);LinearLayout heading=horizontal();addIcon(heading,"back","К портфелю",this::returnToPreviousScreen);
        LinearLayout title=new LinearLayout(this);title.setOrientation(LinearLayout.VERTICAL);title.setPadding(dp(5),0,dp(6),0);
        TextView name=text(definition.name,20,INK,true);name.setSingleLine(true);name.setEllipsize(android.text.TextUtils.TruncateAt.END);name.setContentDescription(definition.name);title.addView(name);
        Integer rank=marketRanks.get(id);TextView subtitle=text(definition.symbol+"  ·  "+(rank==null?"Рейтинг недоступен":"#"+rank+" CoinGecko"),11,MUTED,false);LinearLayout.LayoutParams subtitleParams=new LinearLayout.LayoutParams(-1,-2);subtitleParams.setMargins(0,dp(4),0,0);title.addView(subtitle,subtitleParams);
        heading.addView(title,new LinearLayout.LayoutParams(0,-2,1));heading.addView(new EyeControlView(),new LinearLayout.LayoutParams(dp(48),dp(48)));content.addView(heading);
        Portfolio.Holding h=ledgerReady()?holding(id):null;Double value=h==null?null:holdingValue(h),q=quotes.get(id);double cost=h==null?0:h.cost;
        Double profit=value==null?null:value-cost;double rawChange=h!=null&&h.cost>0&&profit!=null?profit/h.cost*100:Double.NaN;Double change=Double.isFinite(rawChange)?rawChange:null;
        LinearLayout summary=referencePanel(content,16,8);LinearLayout hero=horizontal();LinearLayout values=new LinearLayout(this);values.setOrientation(LinearLayout.VERTICAL);values.addView(text("Стоимость актива",12,MUTED,false));
        String displayed=ledgerReady()?money(value==null&&h==null?0:value==null?Double.NaN:value):"Загрузка…";TextView amount=text(displayed,28,INK,true);amount.setMinimumHeight(dp(48));amount.setGravity(Gravity.CENTER_VERTICAL);amount.setPadding(0,dp(6),0,dp(6));amount.setFocusable(true);
        amount.setContentDescription((balancesHidden?"Стоимость актива скрыта":("Стоимость актива "+(value==null?"недоступна":money(value))))+". Открыть историю "+definition.name);amount.setOnClickListener(v->openAssetHistory(id));values.addView(amount,new LinearLayout.LayoutParams(-1,-2));values.addView(text(signedMoney(profit)+"  ("+signedPercent(change)+")",13,profit==null?MUTED:profit<0?NEGATIVE:POSITIVE,true));
        AssetHistoryState saved=balancesHidden?null:historyForAsset(id);if(saved!=null&&sparklineAvailable(saved.records)&&getResources().getConfiguration().screenWidthDp>=350&&getResources().getConfiguration().fontScale<=1.15f){AuroraSparklineView sparkline=new AuroraSparklineView(this,saved.records,palette.chartLine,true);LinearLayout.LayoutParams sparkParams=new LinearLayout.LayoutParams(-1,dp(35));sparkParams.setMargins(0,dp(7),0,0);values.addView(sparkline,sparkParams);}
        hero.addView(values,new LinearLayout.LayoutParams(0,-2,1));View emblem=assetHeroEmblem(definition);LinearLayout.LayoutParams emblemParams=new LinearLayout.LayoutParams(dp(96),dp(112));emblemParams.setMargins(dp(8),0,0,0);hero.addView(emblem,emblemParams);summary.addView(hero);
        String[] keys={"overview","purchases","history"},labels={"Обзор","Покупки","История"};int selected=0;for(int i=0;i<keys.length;i++)if(keys[i].equals(assetTab))selected=i;referenceTabs(content,labels,selected,index->{assetTab=keys[index];render();});
        if("history".equals(assetTab)){renderAssetHistory(id);return;}
        if("purchases".equals(assetTab)){List<Portfolio.Purchase> records=new ArrayList<>();for(Portfolio.Purchase p:purchases)if(p.coin.equals(id))records.add(p);sortDisplayedPurchases(records);addPurchaseSort(content,records.size());content.addView(primaryButton("Добавить покупку "+definition.symbol,()->showPurchaseFor(null,id)));for(Portfolio.Purchase purchase:records)addPurchaseRow(content,purchase,false);if(records.isEmpty())addText(content,"Покупок по этой монете пока нет.",14,MUTED,false);return;}
        LinearLayout metrics=referencePanel(content,14,10);
        if(h!=null){assetMetricPair(metrics,"Количество, "+definition.symbol,quantity(h.quantity),"Текущая цена",q==null?"—":money(q));assetMetricPair(metrics,"Инвестировано",money(h.cost),"Средняя цена покупки",money(h.tradeAverage));LinearLayout resultMetrics=horizontal();assetMetricCell(resultMetrics,"Безубыточность",money(h.average),INK);assetMetricCell(resultMetrics,"Прибыль / убыток",signedMoney(profit),profit==null?MUTED:profit<0?NEGATIVE:POSITIVE);metrics.addView(resultMetrics);if(!h.balanceValid)addText(metrics,"Отрицательный остаток. Проверьте операции.",12,NEGATIVE,false);
            Button movement=button((assetDetailsExpanded?"▾ ":"▸ ")+"Движение монет",()->{assetDetailsExpanded=!assetDetailsExpanded;render();});movement.setTextSize(12);movement.setMinHeight(dp(40));movement.setMinimumHeight(dp(40));metrics.addView(movement);if(assetDetailsExpanded){addText(metrics,"Куплено: "+quantity(h.purchasedQuantity)+" "+definition.symbol,12,MUTED,false);addText(metrics,"Комиссии: "+quantity(h.feeQuantity)+" "+definition.symbol,12,MUTED,false);addText(metrics,"Корректировки: "+signedQuantity(h.adjustmentQuantity)+" "+definition.symbol,12,MUTED,false);}}
        else addText(metrics,ledgerReady()?"Актив без покупок":"Загружаем портфель…",14,MUTED,false);
        addAssetHistoryPreview(id);
        LinearLayout actions=horizontal();Button buy=primaryButton("Добавить покупку",()->showPurchaseFor(null,id));actions.addView(buy,new LinearLayout.LayoutParams(0,-2,1));Button more=button("Операции",()->accountDialogBuilder().setTitle(definition.symbol+" · Операции").setItems(new String[]{"Списать комиссию","Указать фактический остаток"},(d,index)->showBalanceOperation(null,id,index==0)).setNegativeButton("Закрыть",null).show());LinearLayout.LayoutParams moreParams=new LinearLayout.LayoutParams(0,-2,1);moreParams.setMargins(dp(8),0,0,0);actions.addView(more,moreParams);content.addView(actions);
        List<Portfolio.BalanceOperation> operations=new ArrayList<>();for(Portfolio.BalanceOperation operation:balanceOperations)if(operation.coin.equals(id))operations.add(operation);operations.sort((a,b)->{int order=b.date.compareTo(a.date);return order!=0?order:a.id.compareTo(b.id);});if(!operations.isEmpty()){addText(content,"Комиссии и корректировки",18,INK,true);for(Portfolio.BalanceOperation operation:operations){LinearLayout row=referencePanel(content,14,8);addText(row,("fee".equals(operation.type)?"Комиссия":"Корректировка")+" · "+Portfolio.displayDate(operation.date),12,INK,true);addText(row,signedQuantity(operation.quantity)+" "+definition.symbol,15,INK,true);if(!operation.note.isEmpty())addText(row,balancesHidden?PRIVATE_VALUE:operation.note,12,MUTED,false);row.setFocusable(true);row.setOnClickListener(v->balanceOperationActions(operation));row.setContentDescription("Операция "+Portfolio.displayDate(operation.date)+". Изменить или удалить");}}
    }
    private View assetHeroEmblem(Portfolio.Asset definition){
        if("ethereum".equals(definition.id)){ImageView emblem=new ImageView(this);emblem.setImageResource(R.drawable.aurora_eth_emblem);emblem.setScaleType(ImageView.ScaleType.FIT_CENTER);emblem.setContentDescription("Эмблема Ethereum");return emblem;}
        FrameLayout frame=new FrameLayout(this);FrameLayout logo=coinIcon(definition,84);FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(dp(84),dp(84),Gravity.CENTER);frame.addView(logo,lp);return frame;
    }
    private void assetMetricCell(LinearLayout parent,String label,String value,int color){LinearLayout cell=new LinearLayout(this);cell.setOrientation(LinearLayout.VERTICAL);cell.setPadding(dp(4),dp(8),dp(4),dp(8));cell.addView(text(label,10,MUTED,false));TextView amount=text(value,15,color,true);LinearLayout.LayoutParams amountParams=new LinearLayout.LayoutParams(-1,-2);amountParams.setMargins(0,dp(5),0,0);cell.addView(amount,amountParams);parent.addView(cell,new LinearLayout.LayoutParams(0,-2,1));}
    private void assetMetricPair(LinearLayout panel,String leftLabel,String left,String rightLabel,String right){LinearLayout row=horizontal();assetMetricCell(row,leftLabel,left,INK);assetMetricCell(row,rightLabel,right,INK);panel.addView(row);}
    private void addAssetHistoryPreview(String coin){
        LinearLayout panel=referencePanel(content,12,10);LinearLayout heading=horizontal();heading.addView(text("История стоимости",17,INK,true),new LinearLayout.LayoutParams(0,-2,1));TextView details=text("Подробнее →",11,PURPLE,true);details.setGravity(Gravity.CENTER_VERTICAL);details.setMinimumHeight(dp(44));details.setPadding(dp(8),0,0,0);details.setFocusable(true);details.setContentDescription("Открыть полную историю "+asset(coin).name);details.setOnClickListener(v->openAssetHistory(coin));heading.addView(details);panel.addView(heading);
        boolean observed="observed".equals(historyMode);TextView source=text(observed?"Наблюдения на телефоне":historicalSourceText(),11,MUTED,false);LinearLayout.LayoutParams sourceParams=new LinearLayout.LayoutParams(-1,-2);sourceParams.setMargins(0,0,0,dp(8));panel.addView(source,sourceParams);
        if(!observed){String[] horizons={HistoricalChartRange.HORIZON_MONTH,HistoricalChartRange.HORIZON_QUARTER,HistoricalChartRange.HORIZON_YEAR,HistoricalChartRange.HORIZON_ALL};int selected=0;for(int i=0;i<horizons.length;i++)if(horizons[i].equals(historicalHorizon))selected=i;referenceTabs(panel,new String[]{"1М","3М","1Г","Всё"},selected,index->selectHistoricalHorizon(horizons[index]));}
        String[] periods={BalanceHistory.PERIOD_DAY,BalanceHistory.PERIOD_WEEK,BalanceHistory.PERIOD_MONTH};int selectedPeriod=0;for(int i=0;i<periods.length;i++)if(periods[i].equals(historyPeriod))selectedPeriod=i;referenceTabs(panel,new String[]{"Дни","Недели","Месяцы"},selectedPeriod,index->selectHistoryPeriod(periods[index]));
        if(balancesHidden){addText(panel,"История скрыта",14,MUTED,false);return;}
        if(!ledgerReady()){addText(panel,"Загружаем портфель…",14,MUTED,false);return;}
        if(observed){AssetHistoryState saved=historyForAsset(coin);if(saved==null||saved.records.isEmpty())addText(panel,"Наблюдения появятся после обновления цены этого актива.",12,MUTED,false);else if(saved.warning!=null)addText(panel,"Ошибка локальной истории актива. Подробности — в полной истории.",12,NEGATIVE,false);else{List<BalanceHistory.Bucket> buckets=BalanceHistory.aggregate(saved.records,historyPeriod);panel.addView(new BalanceHistoryChartView(this,buckets,historyPeriod,"Стоимость актива"),new LinearLayout.LayoutParams(-1,dp(240)));if(saved.saveError!=null)addText(panel,"Последнее наблюдение пока не сохранено.",12,NEGATIVE,false);}Button refresh=tealButton(priceBusy?"Обновляем цену…":"Обновить цену",()->refreshQuotes(true));refresh.setEnabled(!priceBusy);panel.addView(refresh);return;}
        ReconstructionState state=reconstruction(coin);HistoricalReconstruction.Result result=state.result;boolean priced=false;if(state.range!=null)for(HistoricalReconstruction.Record record:state.range.records)if(record.totalValue!=null){priced=true;break;}
        if(state.error!=null)addText(panel,state.error,12,NEGATIVE,false);else if(result==null)addText(panel,"Рассчитываем историю…",12,MUTED,false);else if(priced)panel.addView(new HistoricalReconstructionChartView(this,state.buckets,historyPeriod,"Стоимость актива"),new LinearLayout.LayoutParams(-1,dp(240)));else addText(panel,"Нет исторических котировок за выбранный период.",12,MUTED,false);
        if(!historicalStatus.isEmpty())addText(panel,historicalStatus,11,MUTED,false);Button load=tealButton(historicalBusy?"Загружаем котировки…":"Загрузить котировки",()->startHistoricalLoad(coin));load.setEnabled(!historicalBusy&&historicalLedgerSafe()&&result!=null&&result.totalDays>0&&!result.coinIds.isEmpty());panel.addView(load);
    }

    private void addAssetValueControl(LinearLayout parent,Portfolio.Asset definition,String coin,Double value,double cost){parent.addView(button("История "+definition.symbol,()->openAssetHistory(coin)));}
    private TextView tableCell(String value,int width,boolean heading){TextView cell=text(value,heading?12:14,heading?MUTED:INK,heading);cell.setPadding(dp(9),dp(16),dp(9),dp(16));cell.setLayoutParams(new TableRow.LayoutParams(dp(width),-2));return cell;}
    private void purchaseActions(Portfolio.Purchase purchase){if(!requireRevealed())return;String uid=activeUid;long generation=accountGeneration;accountDialogBuilder().setTitle(asset(purchase.coin).symbol+" · "+Portfolio.displayDate(purchase.date)).setItems(new String[]{"Изменить покупку","Удалить покупку"},(d,index)->{if(!sameSession(uid,generation))return;if(index==0)showPurchase(purchase);else confirmDelete(purchase);}).setNegativeButton("Закрыть",null).show();}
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
    private EditText input(LinearLayout box,String label,String value,int type){addText(box,label,13,MUTED,false);EditText field=new EditText(this);field.setSingleLine();field.setInputType(type);field.setTextColor(INK);field.setHintTextColor(MUTED);field.setMinHeight(dp(52));field.setMinimumHeight(dp(52));field.setPadding(dp(12),dp(10),dp(12),dp(10));field.setBackground(interactiveSurface(palette.raised,palette.raised,LINE));field.setText(value);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,dp(3),0,dp(10));box.addView(field,lp);return field;}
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
            if(!sameSession(dialogUid,dialogGeneration)){dialog.dismiss();return;}
            try{Portfolio.Purchase purchase=new Portfolio.Purchase(existing==null?UUID.randomUUID().toString():existing.id,coinId,number(qty),number(price),Portfolio.parseDisplayDate(date.getText().toString().trim()),number(amount));Portfolio.validate(purchase);if(!requireLedgerReady())return;checkEdit(changedPurchases(purchase,null),balanceOperations,dialog,error::setText,()->{
                    requestedBackupEdits.put(purchase.id,purchase);
                    operation(done->repository.upsert(purchase,done));
                    dialog.dismiss();
                });}
            catch(IllegalArgumentException ex){error.setText(ex instanceof NumberFormatException?"Укажите корректную цену, количество и вложенную сумму.":ex.getMessage());}
        }), saveParams);
        box.addView(actions);
        box.addView(new View(this), new LinearLayout.LayoutParams(-1, 0, 1));
        box.addView(makeMountainFooterArtwork(), new LinearLayout.LayoutParams(-1, dp(150)));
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
        EditText field = new EditText(this);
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
        row.addView(field, new LinearLayout.LayoutParams(0, -2, 1));
        return field;
    }
    private double number(EditText field){return Double.parseDouble(field.getText().toString().trim().replace(" ","").replace("\u00a0","").replace(',','.'));}
    private TextWatcher watch(Runnable after){return new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int count,int afterCount){}public void onTextChanged(CharSequence s,int st,int before,int count){}public void afterTextChanged(Editable e){after.run();}};}
    private void confirmDelete(Portfolio.Purchase p){
        if(!requireRevealed()||!requireLedgerReady())return;String uid=activeUid;long generation=accountGeneration;
        accountDialogBuilder().setTitle("Удалить покупку?").setMessage("Покупка будет удалена с телефона и из облака. Восстановление — из JSON-копии.").setNegativeButton("Отмена",null).setPositiveButton("Удалить",(d,w)->{if(sameSession(uid,generation))checkEdit(changedPurchases(null,p.id),balanceOperations,null,this::toast,()->{
                requestedBackupEdits.put(p.id,null);
                operation(done->repository.delete(p.id,done));
            });}).show();
    }
    private void balanceOperationActions(Portfolio.BalanceOperation o){
        if(!requireRevealed())return;String uid=activeUid;long generation=accountGeneration;accountDialogBuilder().setTitle(("fee".equals(o.type)?"Комиссия":"Корректировка")+" · "+Portfolio.displayDate(o.date)).setItems(new String[]{"Изменить операцию","Удалить операцию"},(d,index)->{if(!sameSession(uid,generation))return;if(index==0)showBalanceOperation(o,o.coin,"fee".equals(o.type));else confirmDeleteBalanceOperation(o);}).setNegativeButton("Закрыть",null).show();
    }
    private void confirmDeleteBalanceOperation(Portfolio.BalanceOperation o){
        if(!requireRevealed()||!requireLedgerReady())return;String uid=activeUid;long generation=accountGeneration;
        accountDialogBuilder().setTitle("Удалить операцию?").setMessage("Изменение "+signedQuantity(o.quantity)+" "+asset(o.coin).symbol+" будет отменено. История покупок и вложенная сумма сохранятся.").setNegativeButton("Отмена",null).setPositiveButton("Удалить",(d,w)->{if(sameSession(uid,generation))checkEdit(purchases,changedOperations(null,o.id),null,this::toast,
                    ()->operation(done->repository.deleteBalanceOperation(o.id,done)));}).show();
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
                Portfolio.BalanceOperation o=new Portfolio.BalanceOperation(existing==null?UUID.randomUUID().toString():existing.id,coinId,fee?"fee":"adjustment",delta,Portfolio.parseDisplayDate(date.getText().toString().trim()),note.getText().toString().trim());Portfolio.validate(o);updatePreview.run();
                Runnable save=()->{operation(done->repository.upsertBalanceOperation(o,done));dialog.dismiss();};
                checkEdit(purchases,changedOperations(o,null),dialog,error::setText,()->{
                    if(!actualBalance){save.run();return;}
                    accountDialogBuilder().setTitle("Применить корректировку?")
                            .setMessage("Текущий остаток: "+quantity(before)+" "+definition.symbol+"\nФактический остаток: "+quantity(entered)+"\nЗапишем изменение: "+signedQuantity(delta)+"\nВложенная сумма останется прежней.")
                            .setNegativeButton("Назад",null).setPositiveButton("Применить",(confirmation,which)->{
                                if(!sameSession(uid,generation)||!requireLedgerReady())return;
                                if(Double.compare(currentQuantity(coinId),before)!=0){
                                    error.setText("Остаток изменился. Проверьте разницу ещё раз.");return;
                                }
                                checkEdit(purchases,changedOperations(o,null),dialog,error::setText,save);
                            }).show();
                });
            }catch(IllegalArgumentException ex){error.setText(ex instanceof NumberFormatException?"Укажите корректное количество монет.":ex.getMessage());}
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
        if(request==HISTORICAL_IMPORT){receiveHistoricalPriceFile(result,data);return;}
        if(request!=EXPORT&&request!=IMPORT)return;
        String requestUid=fileRequestUid;int requestKind=fileRequestKind;fileRequestUid=null;fileRequestKind=0;
        if(result!=RESULT_OK||data==null||data.getData()==null)return;
        if(requestUid==null||requestKind!=request){toast("Запрос файла не восстановлен. Повторите импорт или экспорт.");return;}
        Uri uri=data.getData();int permissionFlags=data.getFlags()&(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        try{getContentResolver().takePersistableUriPermission(uri,permissionFlags);}catch(SecurityException ignored){}
        deferredFileUid=requestUid;deferredFileKind=request;deferredFileUri=uri;resumeFileRequest();
    }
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
    }
    private void clearDeferredFileRequest(){deferredFileUid=null;deferredFileKind=0;deferredFileUri=null;}
    private void writeExport(Uri uri){
        String uid=activeUid;long generation=accountGeneration;List<Portfolio.Purchase> snapshot=new ArrayList<>(purchases);List<Portfolio.Asset> definitions=new ArrayList<>(customAssets.values());List<Portfolio.BalanceOperation> operationSnapshot=new ArrayList<>(balanceOperations);
        io.execute(()->{try{JSONObject root=new BackupJson(snapshot,definitions,operationSnapshot).encode(java.time.Instant.now().toString());
            if(!sameSession(uid,generation))return;try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException();out.write(root.toString(2).getBytes(StandardCharsets.UTF_8));}handler.post(()->{if(sameSession(uid,generation))toast("JSON-копия с покупками и комиссиями сохранена");});
        }catch(Exception e){handler.post(()->{if(sameSession(uid,generation))toast("Не удалось записать копию. Выберите другой файл.");});}});
    }
    private void readImport(Uri uri){readImport(uri,null);}
    private void readImport(Uri uri, LocalBackups internal){
        if(!requireRevealed()||!requireLedgerReady())return;String uid=activeUid;long generation=accountGeneration;
        io.execute(()->{try{if(internal!=null)internal.verify(new File(uri.getPath()));String raw;try(InputStream stream=getContentResolver().openInputStream(uri)){if(stream==null)throw new IOException();ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[8192];int n;while((n=stream.read(buffer))!=-1){if(out.size()+n>5_000_000)throw new IOException("Файл больше 5 МБ");out.write(buffer,0,n);}raw=out.toString("UTF-8");}
            BackupJson decoded = BackupJson.decode(raw);
            handler.post(()->{
                if(!sameSession(uid,generation))return;
                java.util.function.Consumer<String> rejected=message->toast(privateMessage("Импорт не выполнен: "+message));
                checkCandidate(purchases,balanceOperations,decoded,null,rejected,()->{
                    long confirmedVersion=ledgerVersion;
                    accountDialogBuilder().setTitle("Импортировать портфель?")
                            .setMessage("Покупок: "+decoded.purchases.size()+". Комиссий и корректировок: "+decoded.operations.size()+".\nСовпадающие записи обновятся, остальные добавятся. Текущие операции и локальная история не удаляются.")
                            .setNegativeButton("Отмена",null).setPositiveButton("Импортировать",(d,w)->{
                                if(!sameSession(uid,generation)||!requireRevealed()||!requireLedgerReady())return;
                                Runnable apply=()->operation(done->repository.importPortfolio(decoded.purchases,decoded.assets,decoded.operations,done));
                                if(ledgerVersion==confirmedVersion)apply.run();
                                else checkCandidate(purchases,balanceOperations,decoded,null,rejected,apply);
                            }).show();
                });
            });
        }catch(Exception e){handler.post(()->{if(sameSession(uid,generation))toast(privateMessage("Импорт не выполнен: "+(e.getMessage()==null?"проверьте JSON-файл":e.getMessage())));});}});
    }
    private void loadQuoteCache() {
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
                    applyMarket(uid,generation,prices,ranks,at,null);
                });
            } catch (JSONException invalid) { /* A fresh market response can replace an invalid cache. */ }
        });
    }
    private void updatePriceStatus(){if(priceStatus==null&&dialogPriceStatus==null)return;String when=quoteTime>0?new java.text.SimpleDateFormat("dd.MM HH:mm",Locale.getDefault()).format(new Date(quoteTime)):"";String message=priceBusy?"Обновляем цены…":priceError!=null?(balancesHidden?"Не удалось обновить цены.":priceError):quoteTime>0?"Цены: "+when:"Цены не загружены";if(!priceBusy&&priceError!=null&&quoteTime>0)message+=" · Цены: "+when;if(priceStatus!=null)priceStatus.setText(message);if(dialogPriceStatus!=null)dialogPriceStatus.setText(message);}
    private Set<String> quoteIds(){
        Set<String> ids=new LinkedHashSet<>();
        if(ledgerReady() && calculatedHoldings!=null) {
            for(Portfolio.Holding holding:calculatedHoldings)ids.add(holding.coin);
        } else {
            for(Portfolio.Purchase p:purchases)ids.add(p.coin);
            for(Portfolio.BalanceOperation o:balanceOperations)ids.add(o.coin);
        }
        return ids;
    }

    // A null request identifies a disk-cache replay. Only a fresh network result can write history.
    private void applyMarket(String uid,long generation,Map<String,Double> prices,Map<String,Integer> ranks,
                             long at,Set<String> request) {
        if(!sameSession(uid,generation) || (request==null && quoteTime>0))return;
        List<Portfolio.Holding> holdings=currentHoldings();
        long version=ledgerVersion;
        io.execute(()->{
            PortfolioAnalytics.Snapshot valued=PortfolioAnalytics.calculate(holdings,prices,ranks);
            String saved=null;
            if(request!=null)try{
                saved=new JSONObject().put("time",at).put("values",new JSONObject(prices))
                        .put("ranks",new JSONObject(ranks)).toString();
            }catch(JSONException ignored){}
            final String cache=saved;
            handler.post(()->{
                if(!sameSession(uid,generation) || (request==null && quoteTime>0))return;
                if(request!=null && !request.equals(quoteIds())){
                    finishMarketRequest();loadQuotes();return;
                }
                if(version!=ledgerVersion || holdings!=currentHoldings()){
                    applyMarket(uid,generation,prices,ranks,at,request);return;
                }
                quotes.clear();quotes.putAll(prices);
                marketRanks.clear();marketRanks.putAll(ranks);
                calculatedAnalytics=valued;
                quoteTime=at;
                if(request!=null){
                    priceError=valued.missingQuotes.isEmpty()?null:"Нет котировок: "+symbols(valued.missingQuotes);
                    if(cache!=null)getPreferences(MODE_PRIVATE).edit().putString("quotes",cache).apply();
                    saveFreshHistory(prices,request,at);
                    finishMarketRequest();
                }else updatePriceStatus();
                if(displaysValuation())render();
            });
        });
    }
    private void finishMarketRequest(){
        priceBusy=false;updatePriceStatus();
        if(priceButton!=null)priceButton.setEnabled(true);
    }
    private void loadQuotes(){ refreshQuotes(false); }
    private void refreshQuotes(boolean manual){
        if(!foregroundActive||priceBusy||isDestroyed()||!ledgerReady())return;
        Set<String> ids=quoteIds();if(ids.isEmpty())return;
        long now = android.os.SystemClock.elapsedRealtime();
        if (!manual && ids.equals(lastQuoteIds) && lastQuoteAttempt >= 0 && now-lastQuoteAttempt < 59_000) return;
        handler.removeCallbacks(ticker);
        handler.postDelayed(ticker,60_000);
        lastQuoteAttempt = now;
        lastQuoteIds = ids;
        String requestUid=activeUid;long generation=accountGeneration;priceBusy=true;updatePriceStatus();if(priceButton!=null)priceButton.setEnabled(false);
        io.execute(()->{CoinGeckoClient.MarketSnapshot fresh=null;String failure=null;try{fresh=CoinGeckoClient.markets(ids);}catch(IOException ex){failure=ex.getMessage();}
            final CoinGeckoClient.MarketSnapshot loaded=fresh;final String problem=failure;
            handler.post(()->{
                if(!sameSession(requestUid,generation))return;
                if(!ids.equals(quoteIds())){finishMarketRequest();loadQuotes();return;}
                if(loaded==null || loaded.prices.isEmpty()){
                    priceError=problem==null?"Нет свежих котировок":problem;
                    finishMarketRequest();
                    return;
                }
                applyMarket(requestUid,generation,loaded.prices,loaded.ranks,System.currentTimeMillis(),ids);
            });
        });
    }
    private void addHistoryModes(LinearLayout panel){
        LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.HORIZONTAL);
        String[] modes={"reconstructed","observed"},labels={"По покупкам","Наблюдения"};
        for(int i=0;i<modes.length;i++){final String mode=modes[i];boolean selected=mode.equals(historyMode);Button choice=selectionButton((selected?"✓ ":"")+labels[i],selected,()->{historyMode=mode;historicalTable=false;render();});LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);if(i==0)lp.setMargins(0,0,dp(5),0);row.addView(choice,lp);}panel.addView(row);
    }
    private void addHistoricalPeriods(LinearLayout panel){
        LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.HORIZONTAL);String[] keys={BalanceHistory.PERIOD_DAY,BalanceHistory.PERIOD_WEEK,BalanceHistory.PERIOD_MONTH},labels={"Дни","Недели","Месяцы"};
        for(int i=0;i<keys.length;i++){final String period=keys[i];Button choice=selectionButton((period.equals(historyPeriod)?"✓ ":"")+labels[i],period.equals(historyPeriod),()->selectHistoryPeriod(period));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);if(i<2)lp.setMargins(0,0,dp(5),0);row.addView(choice,lp);}panel.addView(row);
    }
    private void selectHistoricalHorizon(String horizon){
        if(!HistoricalChartRange.isSupported(horizon))return;
        historicalHorizon=horizon;historicalTable=false;reconstructionEpoch++;reconstructedHistories.clear();render();
    }
    private void addHistoricalHorizons(LinearLayout panel){
        addText(panel,"Горизонт",12,MUTED,false);
        LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.HORIZONTAL);
        String[] keys={HistoricalChartRange.HORIZON_MONTH,HistoricalChartRange.HORIZON_QUARTER,HistoricalChartRange.HORIZON_YEAR,HistoricalChartRange.HORIZON_ALL},labels={"1М","3М","1Г","Всё"};
        for(int i=0;i<keys.length;i++){final String horizon=keys[i];boolean selected=horizon.equals(historicalHorizon);Button choice=selectionButton((selected?"✓ ":"")+labels[i],selected,()->selectHistoricalHorizon(horizon));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);if(i<keys.length-1)lp.setMargins(0,0,dp(5),0);row.addView(choice,lp);}panel.addView(row);
    }
    private void selectHistoricalProvider(String provider){
        if(!"coingecko".equals(provider)&&!"coinbase".equals(provider))return;
        if(provider.equals(historicalProvider)||!requireRevealed())return;
        cancelHistoricalLoad("");clearHistoricalFileRequest();historicalProvider=provider;
        historicalPrices=Collections.emptyMap();historicalSource="none";historicalFetchedAt=0;historicalFailures=Collections.emptyMap();historicalStatus="";
        historicalPricesRevision++;reconstructionEpoch++;reconstructedHistories.clear();render();
    }
    private void addHistoricalProviders(LinearLayout panel){
        addText(panel,"Источник · USD",12,MUTED,false);
        LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.HORIZONTAL);
        String[] keys={"coingecko","coinbase"},labels={"CoinGecko","Coinbase USD"};
        for(int i=0;i<keys.length;i++){final String provider=keys[i];boolean selected=provider.equals(historicalProvider);Button choice=selectionButton((selected?"✓ ":"")+labels[i],selected,()->selectHistoricalProvider(provider));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);if(i==0)lp.setMargins(0,0,dp(5),0);row.addView(choice,lp);}panel.addView(row);
        if("coinbase".equals(historicalProvider))addText(panel,"Дневное закрытие. Только USD-пары; до листинга и без сделок — пропуски.",12,MUTED,false);
    }
    private String historicalEndDate(){return java.time.LocalDate.now(java.time.ZoneOffset.UTC).minusDays(1).toString();}
    private void updateHistoricalRevision(){
        if(historicalInputsDirty){
            historicalInputsDirty=false;
            historicalFingerprint=Long.toString(historicalRevision+1);
            invalidateHistoricalLedger();
        }else if(historicalBusy&&!historicalLedgerSafe())cancelHistoricalLoad("Загрузка остановлена: операции не сохранены.");
    }
    private void invalidateHistoricalLedger(){
        historicalRevision++;reconstructionEpoch++;reconstructedHistories.clear();clearHistoricalFileRequest();cancelHistoricalLoad("Загрузка остановлена: операции изменились.");
    }
    private void cancelHistoricalLoad(String message){
        historicalEpoch++;if(historicalCancellation!=null)historicalCancellation.cancel();historicalCancellation=null;
        if(historicalBusy&&!message.isEmpty())historicalStatus=message;historicalBusy=false;
    }
    private boolean historicalLedgerSafe(){return ledgerReady()&&!pendingWrites&&!assetsPendingWrites&&!operationsPendingWrites&&outstanding==0&&cloudError==null;}
    private boolean requireHistoricalLedger(){if(!requireRevealed()||!requireLedgerReady())return false;if(!historicalLedgerSafe()){toast("Дождитесь сохранения операций.");return false;}return true;}
    private String reconstructionKey(String coin){return accountGeneration+"|"+historicalRevision+"|"+historicalPricesRevision+"|"+historicalEndDate()+"|"+(coin==null?"":coin)+"|"+historyPeriod+"|"+historicalHorizon+"|"+historicalProvider+"|"+historicalSource;}
    private ReconstructionState reconstruction(String coin){
        String scope=coin==null?"":coin,key=reconstructionKey(coin);ReconstructionState state=reconstructedHistories.get(scope);
        if(state!=null&&state.key.equals(key))return state;
        state=new ReconstructionState(key);reconstructedHistories.put(scope,state);
        final ReconstructionState target=state;final String uid=activeUid,period=historyPeriod,horizon=historicalHorizon,end=historicalEndDate(),fingerprint=historicalFingerprint;final long generation=accountGeneration,revision=historicalRevision,epoch=reconstructionEpoch;
        final List<Portfolio.Purchase> buys=new ArrayList<>(purchases);final List<Portfolio.BalanceOperation> operations=new ArrayList<>(balanceOperations);final Map<String,Map<String,Double>> prices=historicalPrices;
        reconstructionExecutor.execute(()->{
            if(Thread.currentThread().isInterrupted())return;
            HistoricalReconstruction.Result result=null;HistoricalChartRange.Selection range=null;List<HistoricalReconstruction.Bucket> buckets=Collections.emptyList();String problem=null;
            try{result=HistoricalReconstruction.reconstruct(buys,operations,prices,end,coin);range=HistoricalChartRange.select(result.records,horizon,end);buckets=HistoricalReconstruction.aggregate(range.records,period);}catch(Exception ex){problem="Не удалось рассчитать историю. Проверьте даты операций.";}
            final HistoricalReconstruction.Result loaded=result;final HistoricalChartRange.Selection selected=range;final List<HistoricalReconstruction.Bucket> aggregated=buckets;final String error=problem;
            handler.post(()->{if(!sameSession(uid,generation)||balancesHidden||epoch!=reconstructionEpoch||revision!=historicalRevision||!Objects.equals(fingerprint,historicalFingerprint)||!key.equals(reconstructionKey(coin))||reconstructedHistories.get(scope)!=target)return;target.result=loaded;target.range=selected;target.buckets=aggregated;target.error=error;render();});
        });return state;
    }
    private String historicalSourceText(){
        if("coingecko".equals(historicalSource))return "CoinGecko · USD";
        if("coinbase".equals(historicalSource))return "Coinbase · USD";
        if("file".equals(historicalSource))return "Файл · USD";
        return "Цены не загружены";
    }
    private void renderReconstructedHistory(String coin){
        LinearLayout panel=card();addText(panel,coin==null?"История стоимости":"История стоимости · "+asset(coin).name+" ("+asset(coin).symbol+")",23,INK,true);addHistoryModes(panel);
        addText(panel,historicalSourceText(),13,MUTED,false);
        addHistoricalHorizons(panel);
        addText(panel,"Шаг",12,MUTED,false);
        addHistoricalPeriods(panel);
        if(balancesHidden){addText(panel,"История скрыта",15,MUTED,false);return;}
        if(!ledgerReady()){addText(panel,"Загружаем портфель…",14,MUTED,false);return;}
        if(fromCache||assetsFromCache||operationsFromCache)addText(panel,"Операции из кэша",12,MUTED,false);
        if(!historicalLedgerSafe())addText(panel,"Дождитесь сохранения операций.",12,MUTED,false);
        ReconstructionState state=reconstruction(coin);HistoricalReconstruction.Result result=state.result;
        Button load=tealButton("↻ Загрузить цены",()->startHistoricalLoad(coin));load.setEnabled(!historicalBusy&&historicalLedgerSafe()&&result!=null&&result.totalDays>0&&!result.coinIds.isEmpty());panel.addView(load);
        if(historicalBusy)panel.addView(button("Отменить загрузку",()->{cancelHistoricalLoad("Загрузка отменена.");render();}));
        if(!historicalStatus.isEmpty())addText(panel,historicalStatus,12,MUTED,false);
        if(historicalFetchedAt>0)addText(panel,"Цены: "+historyTime(historicalFetchedAt),12,MUTED,false);
        if(!historicalFailures.isEmpty()){
            addText(panel,"Не все цены доступны: "+historicalFailures.size(),12,MUTED,false);
            final String uid=activeUid;final long generation=accountGeneration;
            panel.addView(button("Подробнее",()->{if(sameSession(uid,generation))showHistoricalFailures();}));
        }
        panel.addView(button((historicalAdvanced?"▾ ":"▸ ")+"Настройки цен",()->{if(!requireRevealed())return;historicalAdvanced=!historicalAdvanced;render();}));
        if(historicalAdvanced){
            addHistoricalProviders(panel);
            if("coingecko".equals(historicalProvider)){Button key=button(historicalKey.isEmpty()?"Указать Demo-ключ CoinGecko":"Изменить или удалить Demo-ключ",this::showHistoricalKey);key.setEnabled(!historicalBusy);panel.addView(key);addText(panel,"История CoinGecko может быть ограничена 365 днями.",12,MUTED,false);}
            Button file=button("Котировки из JSON-файла",()->importHistoricalPriceFile(coin));file.setEnabled(!historicalBusy&&historicalLedgerSafe());panel.addView(file);
        }
        if(state.error!=null){addText(panel,state.error,14,NEGATIVE,false);return;}
        if(result==null){addText(panel,"Рассчитываем историю…",14,MUTED,false);return;}
        HistoricalChartRange.Selection range=state.range;
        if(range==null||range.records.isEmpty()){addText(panel,"Нет данных за выбранный период.",14,MUTED,false);return;}
        panel.addView(new HistoricalReconstructionChartView(this,state.buckets,historyPeriod,coin==null?"Стоимость портфеля":"Стоимость актива"),new LinearLayout.LayoutParams(-1,dp(280)));
        addText(panel,"Покрытие: "+range.completeDays+" / "+range.totalDays+" дней",12,MUTED,false);
        HistoricalReconstruction.Record last=range.records.get(range.records.size()-1);addText(panel,"На "+Portfolio.displayDate(last.date)+": "+(last.totalValue==null?"Нет полной цены":money(last.totalValue))+" · Инвестировано: "+money(last.invested),14,INK,true);
        if(!last.missingCoins.isEmpty())addText(panel,"Нет котировки: "+symbols(last.missingCoins),12,MUTED,false);
        if(!last.invalidCoins.isEmpty())addText(panel,"Проверьте остаток: "+symbols(last.invalidCoins),12,MUTED,false);
        panel.addView(button((historicalTable?"▾ ":"▸ ")+"Таблица по датам (последние "+Math.min(60,state.buckets.size())+" периодов)",()->{if(!requireRevealed())return;historicalTable=!historicalTable;render();}));
        if(historicalTable)renderHistoricalTable(panel,state.buckets,coin);
    }
    private String safeHistoricalFailure(String message){
        if(message==null)return "Не удалось получить котировки.";
        String result=message;if(!historicalKey.isEmpty())result=result.replace(historicalKey,"[ключ скрыт]");return result.length()>280?result.substring(0,280)+"…":result;
    }
    private void showHistoricalFailures(){
        if(!requireRevealed()||historicalFailures.isEmpty())return;
        final String uid=activeUid;final long generation=accountGeneration;
        if(!sameSession(uid,generation))return;
        LinearLayout details=new LinearLayout(this);details.setOrientation(LinearLayout.VERTICAL);details.setPadding(dp(18),dp(12),dp(18),dp(12));
        addText(details,historicalSourceText()+" · UTC",13,MUTED,false);
        for(Map.Entry<String,String> failure:historicalFailures.entrySet())addText(details,asset(failure.getKey()).symbol+": "+safeHistoricalFailure(failure.getValue()),13,INK,false);
        ScrollView container=new ScrollView(this);container.addView(details);
        AlertDialog dialog=accountDialogBuilder().setTitle("Не все цены доступны").setView(container).setPositiveButton("Закрыть",null).create();
        dialog.setOnDismissListener(d->details.removeAllViews());
        if(sameSession(uid,generation)&&!balancesHidden)showAccountDialog(dialog);
    }
    private void renderHistoricalTable(LinearLayout panel,List<HistoricalReconstruction.Bucket> buckets,String coin){
        for(int i=Math.max(0,buckets.size()-60);i<buckets.size();i++){HistoricalReconstruction.Bucket row=buckets.get(i);LinearLayout line=new LinearLayout(this);line.setOrientation(LinearLayout.VERTICAL);line.setPadding(dp(8),dp(7),dp(8),dp(7));line.setBackgroundColor(i%2==0?palette.raised:palette.card);addText(line,row.date==null?row.key:Portfolio.displayDate(row.date),13,INK,true);addText(line,"Стоимость: "+(row.totalValue==null?"Нет полной цены":money(row.totalValue))+"\nИнвестировано: "+(row.invested==null?"—":money(row.invested))+(coin==null?"":"\nОстаток: "+(row.quantity==null?"Проверьте остаток":quantity(row.quantity))+" "+asset(coin).symbol),13,INK,false);panel.addView(line,new LinearLayout.LayoutParams(-1,-2));}
    }
    private boolean historicalRequestCurrent(String uid,long generation,long revision,String fingerprint,long epoch,String provider,HistoricalPriceClient.Cancellation cancel){return sameSession(uid,generation)&&!balancesHidden&&historicalRevision==revision&&Objects.equals(historicalFingerprint,fingerprint)&&historicalEpoch==epoch&&Objects.equals(historicalProvider,provider)&&historicalCancellation==cancel&&!cancel.isCancelled()&&historicalLedgerSafe();}
    private void startHistoricalLoad(String coin){
        if(historicalBusy||!requireHistoricalLedger())return;updateHistoricalRevision();ReconstructionState state=reconstruction(coin);HistoricalReconstruction.Result result=state.result;
        if(result==null||result.firstDate==null||result.coinIds.isEmpty()||result.totalDays==0){toast("Нет завершённых дней с операциями для загрузки.");return;}
        cancelHistoricalLoad("");clearHistoricalFileRequest();final long epoch=++historicalEpoch,generation=accountGeneration,revision=historicalRevision;final String uid=activeUid,fingerprint=historicalFingerprint,provider=historicalProvider,key="coingecko".equals(provider)?historicalKey:"";final Map<String,Map<String,Double>> previousPrices=provider.equals(historicalSource)?historicalPrices:Collections.emptyMap();final HistoricalPriceClient.Cancellation cancel=new HistoricalPriceClient.Cancellation();historicalCancellation=cancel;historicalBusy=true;historicalFailures=Collections.emptyMap();historicalStatus="Загружаем цены…";render();
        historicalExecutor.execute(()->{
            HistoricalPriceClient.Result loaded=null;String problem=null;
            try{
                if(cancel.isCancelled())return;
                HistoricalPriceClient.ProgressListener progress=(completed,total,id,message)->handler.post(()->{if(!historicalRequestCurrent(uid,generation,revision,fingerprint,epoch,provider,cancel))return;historicalStatus="Цены: "+completed+" из "+total+(id==null||id.isEmpty()?"":" · "+asset(id).symbol);render();});
                loaded="coinbase".equals(provider)?CoinbaseHistoricalPriceClient.fetchHistory(result.coinIds,result.firstDate,result.endDate,cancel,progress):HistoricalPriceClient.fetchHistory(result.coinIds,result.firstDate,result.endDate,key.isEmpty()?null:key,cancel,progress);
                if(!provider.equals(loaded.source))throw new IOException("Unexpected historical quote source");
            }catch(Exception ex){loaded=null;problem=ex instanceof java.io.InterruptedIOException?"Загрузка отменена.":"Не удалось загрузить исторические цены. Проверьте интернет, ограничения "+("coinbase".equals(provider)?"Coinbase":"CoinGecko")+" или используйте файл котировок.";}
            final HistoricalPriceClient.Result response=loaded;final String error=problem;final Map<String,Map<String,Double>> merged=response==null?null:mergedHistoricalPrices(provider.equals(response.source)?previousPrices:Collections.emptyMap(),response.prices,new HashSet<>(result.coinIds));
            handler.post(()->{if(!historicalRequestCurrent(uid,generation,revision,fingerprint,epoch,provider,cancel))return;historicalBusy=false;historicalCancellation=null;
                if(response!=null){if(merged==null){historicalStatus="Слишком много котировок. Прежние цены сохранены.";render();return;}historicalPrices=merged;historicalSource=response.source;historicalFetchedAt=response.fetchedAt;historicalFailures=response.failures;historicalStatus=response.failures.isEmpty()?"Цены загружены.":"";historicalPricesRevision++;reconstructionEpoch++;reconstructedHistories.clear();}else historicalStatus=error;render();});
        });
    }
    private Map<String,Map<String,Double>> mergedHistoricalPrices(Map<String,Map<String,Double>> base,Map<String,Map<String,Double>> incoming,Set<String> allowed){
        Map<String,Map<String,Double>> merged=new LinkedHashMap<>(base);
        for(Map.Entry<String,Map<String,Double>> entry:incoming.entrySet())if(allowed.contains(entry.getKey())){Map<String,Double> days=new LinkedHashMap<>();Map<String,Double> previous=merged.get(entry.getKey());if(previous!=null)days.putAll(previous);days.putAll(entry.getValue());merged.put(entry.getKey(),Collections.unmodifiableMap(days));}
        if(merged.size()>HistoricalReconstruction.MAX_COINS)return null;long count=0;for(Map<String,Double> days:merged.values()){count+=days.size();if(days.size()>HistoricalReconstruction.MAX_DAYS||count>HistoricalReconstruction.MAX_PRICE_POINTS)return null;}
        return Collections.unmodifiableMap(merged);
    }
    private void showHistoricalKey(){
        if(historicalBusy||!requireRevealed())return;final String uid=activeUid;final long generation=accountGeneration,dialogEpoch=historicalEpoch;LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(18),dp(12),dp(18),dp(12));
        EditText key=input(box,"Ключ CoinGecko Demo (необязательно)",historicalKey,InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);addText(box,"Ключ — в памяти до скрытия сумм или смены аккаунта.",12,MUTED,false);
        AlertDialog dialog=accountDialogBuilder().setTitle("Demo-ключ CoinGecko").setView(box).setNegativeButton("Отмена",(d,w)->key.setText("")).setNeutralButton("Удалить",(d,w)->{if(sameSession(uid,generation)&&dialogEpoch==historicalEpoch&&!balancesHidden){historicalKey="";key.setText("");render();}}).setPositiveButton("Сохранить в памяти",(d,w)->{if(!sameSession(uid,generation)||dialogEpoch!=historicalEpoch||!requireRevealed())return;String value=key.getText().toString().trim();if(value.length()>256){toast("Ключ длиннее 256 символов.");key.setText("");return;}historicalKey=value;key.setText("");render();}).create();dialog.setOnDismissListener(d->key.setText(""));showAccountDialog(dialog);
    }
    private void importHistoricalPriceFile(String coin){
        if(historicalBusy||historicalFileUid!=null||!requireHistoricalLedger())return;updateHistoricalRevision();cancelHistoricalLoad("");historicalFileUid=activeUid;historicalFileGeneration=accountGeneration;historicalFileRevision=historicalRevision;historicalFileEpoch=historicalEpoch;historicalFileCoin=coin;
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);intent.addCategory(Intent.CATEGORY_OPENABLE);intent.setType("*/*");intent.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"application/json","text/plain","application/octet-stream"});startActivityForResult(intent,HISTORICAL_IMPORT);
    }
    private void clearHistoricalFileRequest(){historicalFileUid=null;historicalFileCoin=null;historicalFileGeneration=0;historicalFileRevision=0;historicalFileEpoch=0;}
    private void receiveHistoricalPriceFile(int resultCode,Intent data){
        final String uid=historicalFileUid,coin=historicalFileCoin;final long generation=historicalFileGeneration,revision=historicalFileRevision,requestedEpoch=historicalFileEpoch;clearHistoricalFileRequest();
        if(resultCode!=RESULT_OK||data==null||data.getData()==null)return;
        if(uid==null||!sameSession(uid,generation)||revision!=historicalRevision||requestedEpoch!=historicalEpoch||!requireHistoricalLedger()){toast("Запрос котировок устарел. Повторите выбор файла для текущего аккаунта и операций.");return;}
        final Uri uri=data.getData();final String fingerprint=historicalFingerprint,provider=historicalProvider;final Set<String> allowed=coin==null?quoteIds():Collections.singleton(coin);final long epoch=++historicalEpoch;final HistoricalPriceClient.Cancellation cancel=new HistoricalPriceClient.Cancellation();historicalCancellation=cancel;historicalBusy=true;historicalStatus="Читаем файл цен…";render();
        historicalExecutor.execute(()->{HistoricalPriceClient.Result loaded=null;String problem=null;try{if(cancel.isCancelled())return;String raw;try(InputStream stream=getContentResolver().openInputStream(uri)){if(stream==null)throw new IOException();ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[8192];int n;while((n=stream.read(buffer))!=-1){if(cancel.isCancelled())return;if(out.size()+n>8*1024*1024)throw new IOException("Файл котировок больше 8 МБ.");out.write(buffer,0,n);}raw=out.toString("UTF-8");}loaded=HistoricalPriceClient.parsePriceFile(raw);}catch(Exception ex){problem="Не удалось прочитать JSON цен (до 8 МБ).";}
            final HistoricalPriceClient.Result response=loaded;final String error=problem;final Map<String,Map<String,Double>> merged=response==null?null:mergedHistoricalPrices(Collections.emptyMap(),response.prices,allowed);handler.post(()->{if(!historicalRequestCurrent(uid,generation,revision,fingerprint,epoch,provider,cancel))return;historicalBusy=false;historicalCancellation=null;
                if(response!=null){if(merged==null){historicalStatus="Слишком много котировок в файле. Прежние цены сохранены.";render();return;}historicalPrices=merged;historicalSource="file";historicalFetchedAt=0;historicalFailures=Collections.emptyMap();historicalStatus="Цены из файла загружены.";historicalPricesRevision++;reconstructionEpoch++;reconstructedHistories.clear();}else historicalStatus=error;render();});
        });
    }
    private void toast(String value){Toast.makeText(this,value,Toast.LENGTH_LONG).show();}
}
