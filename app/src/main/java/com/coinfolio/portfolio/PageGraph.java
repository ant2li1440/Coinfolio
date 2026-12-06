package com.coinfolio.portfolio;

import com.coinfolio.portfolio.data.*;
import com.coinfolio.portfolio.ui.settings.SettingsViewModel;
import androidx.lifecycle.ViewModelProvider;
import com.coinfolio.portfolio.ui.analytics.AnalyticsViewModel;
import com.coinfolio.portfolio.ui.asset.AssetTab;
import com.coinfolio.portfolio.ui.asset.AssetViewModel;
import com.coinfolio.portfolio.ui.portfolio.PortfolioViewModel;
import com.coinfolio.portfolio.ui.purchases.PurchasesViewModel;
import com.coinfolio.portfolio.domain.*;
import android.app.AlertDialog;
import android.view.View;
import android.widget.*;
import com.google.firebase.auth.*;
import java.util.*;

/**
 * Builds the pages and their parts once, wiring each to the activity through its Host. The pages
 * themselves stay unaware of MainActivity; this is the one place that knows both sides.
 */
final class PageGraph {
    private final MainActivity a;

    PageGraph(MainActivity a) {
        this.a = a;
    }

    /** The top of each page; created with the activity. */
    private PageHeader header;

    PageHeader header(){
        if(header!=null)return header;
        header=new PageHeader(a,a.kit,new PageHeader.Host(){
            @Override public boolean signedIn(){return a.auth!=null&&a.auth.getCurrentUser()!=null;}
            @Override public boolean subpage(){return a.nav.subpage();}
            @Override public boolean home(){return a.nav.home();}
            @Override public void toggleTheme(){AuroraTheme.toggle(a);a.look.applyAppearance(true);}
            @Override public void toggleSearch(){
                a.nav.open("portfolio");
                PortfolioViewModel pm=a.models.portfolioModel();
                pm.setSearchVisible(!pm.getSearchVisible());
                a.render();
                homePage().focusSearch();
            }
            @Override public View eye(){return a.amounts.eyeButton(false);}
            @Override public AlertDialog.Builder dialog(){return a.dialogs().builder();}
            @Override public String uid(){return a.account.activeUid;}
            @Override public long generation(){return a.account.accountGeneration;}
            @Override public boolean sameSession(String uid,long generation){
                return a.account.sameSession(uid,generation);
            }
            @Override public void openHistory(){a.go.openHistory();}
            @Override public void refreshPrices(){a.services.quoteControls().refresh(true);}
            @Override public void exportExcel(){a.services.backupActions().exportExcel();}
            @Override public void exportJson(){a.services.backupActions().exportJson();}
            @Override public void importJson(){a.services.backupActions().importJson();}
            @Override public void openSettings(){a.go.navigate("settings");}
            @Override public void back(){a.go.returnToPreviousScreen();}
        });
        return header;
    }

    /** «История портфеля» and a coin's history page; created with the activity. */
    private HistoryPage historyPage;

    HistoryPage historyPage(){
        if(historyPage==null)historyPage=new HistoryPage(a.kit,new HistoryPage.Host(){
            @Override public BalanceRecorder recorder(){return a.services.recorder();}
            @Override public Portfolio.Asset asset(String coin){return a.records.asset(coin);}
            @Override public java.util.function.BooleanSupplier session(){
                return a.account.session();
            }
            @Override public void addChart(LinearLayout panel,String coin){a.services.history().addChart(panel,coin);}
            @Override public void addRefresh(LinearLayout panel){a.services.quoteControls().addRefresh(panel);}
            @Override public AlertDialog.Builder dialog(){return a.dialogs().builder();}
        });
        return historyPage;
    }

    /** The home page; created with the activity. */
    private HomePage homePage;

    HomePage homePage(){
        if(homePage!=null)return homePage;
        homePage=new HomePage(a,a.kit,new HomePage.Host(){
            @Override public HomeSummary summary(){return homeSummary();}
            @Override public OtherAssetsScreen others(){return PageGraph.this.others();}
            @Override public PortfolioViewModel model(){return a.models.portfolioModel();}
            @Override public PortfolioRows rows(){return portfolioRows();}
            @Override public boolean ledgerReady(){return a.services.sync().ready();}
            @Override public boolean hasRecords(){
                return !a.records.purchases.isEmpty()||!a.records.balanceOperations.isEmpty();
            }
            @Override public boolean amountsHidden(){return a.amounts.balancesHidden;}
            @Override public AlertDialog.Builder dialog(){return a.dialogs().builder();}
            @Override public ListView list(){return a.services.frame().rowsList;}
            @Override public void warmAnalytics(){analyticsPage().scheduleWarm();}
            @Override public void openExchanges(){a.nav.selectedSection="exchanges";render();}
            @Override public void render(){a.render();}
        });
        return homePage;
    }

    /** The «Биржи» page; created with the activity. */
    private ExchangesScreen exchangesScreen;

    ExchangesScreen exchanges(){
        if(exchangesScreen==null)exchangesScreen=new ExchangesScreen(a,a.kit,new ExchangesScreen.Host(){
            @Override public boolean amountsHidden(){return a.amounts.balancesHidden;}
            @Override public Map<String,Double> recordedByTicker(){
                Map<String,Double> recorded=new HashMap<>();
                try{for(PortfolioAnalytics.Row row:a.records.analyticsSnapshot().rows)if(row.holding!=null)
                    recorded.merge(a.records.asset(row.coin).symbol.toUpperCase(Locale.ROOT),row.holding.quantity,
                            Double::sum);}
                catch(IllegalArgumentException ignored){}
                return recorded;
            }
            @Override public AlertDialog.Builder dialog(){return a.dialogs().builder();}
            @Override public void showForm(AlertDialog dialog){a.dialogs().showForm(dialog);}
            @Override public long generation(){return a.account.accountGeneration;}
            @Override public boolean showingExchanges(){return "exchanges".equals(a.nav.selectedSection);}
            @Override public boolean showingHome(){return a.nav.home();}
            @Override public void render(){a.render();}
            @Override public void requestRender(){a.requestRender();}
            @Override public void post(Runnable action){a.handler.post(action);}
        });
        return exchangesScreen;
    }

    /** The top of the home page and the coins' 24-hour moves; created with the activity. */
    private HomeSummary homeSummary;

    HomeSummary homeSummary(){
        if(homeSummary==null)homeSummary=new HomeSummary(a,a.kit,a.motion,new HomeSummary.Host(){
            @Override public boolean amountsHidden(){return a.amounts.balancesHidden;}
            @Override public boolean ledgerReady(){return a.services.sync().ready();}
            @Override public PortfolioAnalytics.Snapshot snapshot(){return a.records.analyticsSnapshot();}
            @Override public Map<String,Double> quotes(){return a.models.quotes();}
            @Override public long quoteTime(){return a.models.quotesModel().getTime();}
            @Override public Portfolio.Asset asset(String coin){return a.records.asset(coin);}
            @Override public String uid(){return a.account.activeUid;}
            @Override public long now(){return a.services.history().now();}
            @Override public Double priceAt(String coin,long at){return a.services.history().priceAt(coin,at);}
            @Override public PerformanceSeries.Frame portfolioAllTime(){return a.services.history().portfolioAllTime();}
            @Override public View eye(boolean compact){return a.amounts.eyeButton(compact);}
            @Override public String bookName() {
                return BooksScreen.name(a.account.books, a.account.activeBook);
            }
            @Override public void showBooks(){a.pages.booksScreen().showList();}
            @Override public void toggleTheme(){AuroraTheme.toggle(a);a.look.applyAppearance(true);}
            @Override public void setDisplayCurrency(String code){a.currency.setDisplayCurrency(code);}
            @Override public void openHistory(){a.go.openHistory();}
            @Override public void openToday(){a.nav.selectedSection="today";a.render();}
            @Override public void openInsights(){
                a.screen.insightsFresh=true;
                a.nav.selectedSection="insights";
                a.render();
            }
        });
        return homeSummary;
    }

    /** «Сегодня» and «Анализ портфеля»; created with the activity. */
    private InsightsScreen insightsScreen;

    InsightsScreen insights(){
        if(insightsScreen==null)insightsScreen=new InsightsScreen(a,a.kit,a.motion,new InsightsScreen.Host(){
            @Override public boolean amountsHidden(){return a.amounts.balancesHidden;}
            @Override public String assetName(String coin){return a.records.asset(coin).name;}
            @Override public void openAsset(String coin){a.go.openAsset(coin);}
        });
        return insightsScreen;
    }

    /** «Другие активы», their home row and the coins sold out; created with the activity. */
    private OtherAssetsScreen otherAssetsScreen;

    OtherAssetsScreen others(){
        if(otherAssetsScreen!=null)return otherAssetsScreen;
        otherAssetsScreen=new OtherAssetsScreen(a,a.kit,a.motion,new OtherAssetsScreen.Host(){
            @Override public boolean amountsHidden(){return a.amounts.balancesHidden;}
            @Override public boolean ledgerReady(){return a.services.sync().ready();}
            @Override public List<Portfolio.OtherAsset> otherAssets(){return a.records.otherAssets;}
            @Override public PortfolioAnalytics.Snapshot snapshot(){
                try{return a.records.analyticsSnapshot();}catch(IllegalArgumentException ex){return null;}
            }
            @Override public Portfolio.Asset asset(String coin){return a.records.asset(coin);}
            @Override public void openOperations(String coin){
                a.go.openAsset(coin);a.models.assetModel().setTab(AssetTab.OPERATIONS);a.render();
            }
            @Override public void openOtherAssets(){a.nav.selectedSection="other";a.render();}
            @Override public void render(){a.render();}
            @Override public boolean canEdit(){
                return a.amounts.requireRevealed()&&a.account.repository!=null&&a.requireLedgerReady();
            }
            @Override public java.util.function.BooleanSupplier session(){
                return a.account.session();
            }
            @Override public void save(Portfolio.OtherAsset asset){
                a.operation(done->a.account.repository.upsertOtherAsset(asset,done));
            }
            @Override public void delete(String id){a.operation(done->a.account.repository.deleteOtherAsset(id,done));}
            @Override public AlertDialog.Builder dialog(){return a.dialogs().builder();}
            @Override public void showForm(AlertDialog dialog){a.dialogs().showForm(dialog);}
        });
        return otherAssetsScreen;
    }

    /** The «Портфели» dialogs; created with the activity. */
    private BooksScreen booksScreen;

    BooksScreen booksScreen(){
        if(booksScreen==null)booksScreen=new BooksScreen(a,a.kit,new BooksScreen.Host(){
            @Override public List<CloudRepository.Book> books(){return a.account.books;}
            @Override public String activeBook(){return a.account.activeBook;}
            @Override public CloudRepository repository(){return a.account.repository;}
            @Override public boolean requireRevealed(){return a.amounts.requireRevealed();}
            @Override public java.util.function.BooleanSupplier session(){
                return a.account.session();
            }
            @Override public void open(String id){a.switcher.openBook(id);}
            @Override public void operation(java.util.function.Consumer<CloudRepository.Completion> action){
                a.operation(action);
            }
            @Override public AlertDialog.Builder dialog(){return a.dialogs().builder();}
            @Override public void toast(String message){a.toast(message);}
            @Override public void post(Runnable action){a.handler.post(action);}
        });
        return booksScreen;
    }

    /** The asset rows of the home page; created with the activity. */
    private PortfolioRows portfolioRows;

    PortfolioRows portfolioRows(){
        if(portfolioRows==null)portfolioRows=new PortfolioRows(a,a.kit,a.motion,new PortfolioRows.Host(){
            @Override public boolean amountsHidden(){return a.amounts.balancesHidden;}
            @Override public boolean ledgerReady(){return a.services.sync().ready();}
            @Override public PortfolioAnalytics.Snapshot snapshot(){return a.records.analyticsSnapshot();}
            @Override public PortfolioViewModel model(){return a.models.portfolioModel();}
            @Override public Portfolio.Asset asset(String coin){return a.records.asset(coin);}
            @Override public Map<String,Double> quotes(){return a.models.quotes();}
            @Override public BalanceRecorder.AssetHistoryState history(String coin) {
                return a.services.recorder().forAsset(coin);
            }
            @Override public String privateMessage(String message){return a.amounts.privateMessage(message);}
            @Override public ListView list(){return a.services.frame().rowsList;}
            @Override public void showRows(int count,java.util.function.IntFunction<View> makeRow){
                a.services.frame().showRows(count,makeRow,a.nav.home()?0:a.kit.dp(2));
            }
            @Override public View screenRoot(){return a.services.frame().screenRoot;}
            @Override public boolean scrollIdle(){return a.services.frame().listIdle();}
            @Override public void openAsset(String coin){a.go.openAsset(coin);}
            @Override public void render(){a.render();}
        });
        return portfolioRows;
    }

    /** «Покупки»; created with the activity. */
    private PurchasesPage purchasesPage;

    PurchasesPage purchasesPage(){
        if(purchasesPage==null)purchasesPage=new PurchasesPage(a,a.kit,new PurchasesPage.Host(){
            @Override public boolean amountsHidden(){return a.amounts.balancesHidden;}
            @Override public boolean ledgerReady(){return a.services.sync().ready();}
            @Override public List<Portfolio.Purchase> purchases(){return a.records.purchases;}
            @Override public Portfolio.Asset asset(String coin){return a.records.asset(coin);}
            @Override public PurchasesViewModel model(){return a.models.purchasesModel();}
            @Override public View eye(){return a.amounts.eyeButton(false);}
            @Override public void back(){a.go.returnToPreviousScreen();}
            @Override public void chooseExport(){a.services.backupActions().chooseExport();}
            @Override public void addPurchase(){a.services.forms().showPurchase(null);}
            @Override public void purchaseActions(Portfolio.Purchase purchase) {
                a.services.forms().purchaseActions(purchase);
            }
            @Override public void showComposePage(View page){a.services.frame().showComposePage(page);}
            @Override public java.util.function.BooleanSupplier session(){
                return a.account.session();
            }
            @Override public AlertDialog.Builder dialog(){return a.dialogs().builder();}
            @Override public void render(){a.render();}
        });
        return purchasesPage;
    }

    /** «Настройки»; created with the activity. */
    private AccountDialogs dialogs;

    /** The open account's dialogs; created on first use. */
    AccountDialogs dialogs() {
        if (dialogs == null) dialogs = new AccountDialogs(a, a.kit, a.motion, () -> a.amounts.balancesHidden);
        return dialogs;
    }

    private SettingsPage settingsPage;

    SettingsPage settingsPage() {
        if (settingsPage != null) return settingsPage;
        settingsPage = new SettingsPage(a, a.kit, a.motion, new SettingsPage.Host() {
            @Override public SettingsViewModel settings() { return a.models.settings(); }
            @Override public View eye() { return a.amounts.eyeButton(false); }
            @Override public void back() { a.go.returnToPreviousScreen(); }
            @Override public void shown() { a.updateCloudStatus(); }
            @Override public void openPrices() { a.services.quoteControls().showSettings(); }
            @Override public void openExchanges() {
                a.nav.selectedSection = "exchanges";
                render();
            }
            @Override public void openBackups() { a.services.backupActions().showSettings(); }
            @Override public String email() {
                FirebaseUser user = a.auth.getCurrentUser();
                return user == null ? null : user.getEmail();
            }
            @Override public void signOut() { a.signIn.signOut(); }
            @Override public java.util.function.BooleanSupplier session() {
                return a.account.session();
            }
            @Override public AlertDialog.Builder dialog() { return a.dialogs().builder(); }
            @Override public void show(AlertDialog dialog) { a.dialogs().show(dialog); }
            @Override public void render() { a.render(); }
            @Override public void setAppearance(String mode) { a.look.setAppearance(mode); }
            @Override public void setDisplayCurrency(String code) { a.currency.setDisplayCurrency(code); }
            @Override public void formatChanged() {
                a.records.forgetAnalytics();
                a.render();
            }
        });
        return settingsPage;
    }

    /** «Аналитика»; created with the activity. */
    private AnalyticsPage analyticsPage;

    AnalyticsPage analyticsPage() {
        if (analyticsPage != null) return analyticsPage;
        analyticsPage = new AnalyticsPage(a, a.kit, a.logos, a.handler, new AnalyticsPage.Host() {
            @Override public boolean ledgerReady() { return a.services.sync().ready(); }
            @Override public boolean amountsHidden() { return a.amounts.balancesHidden; }
            @Override public PortfolioAnalytics.Snapshot snapshot() { return a.records.analyticsSnapshot(); }
            @Override public AnalyticsViewModel model() {
                return new ViewModelProvider(a).get(AnalyticsViewModel.class);
            }
            @Override public Portfolio.Asset asset(String coin) { return a.records.asset(coin); }
            @Override public PerformanceSeries.Frame portfolioAllTime() {
                return a.services.history().portfolioAllTime();
            }
            @Override public boolean showing() {
                return a.nav.showing("analytics");
            }
            @Override public boolean home() { return a.nav.home(); }
            @Override public boolean touching() { return a.renders.touching(); }
            @Override public View eye() { return a.amounts.eyeButton(false); }
            @Override public void addChart(LinearLayout panel) { a.services.history().addChart(panel, null); }
            @Override public void openAsset(String coin) { a.go.openAsset(coin); }
        });
        return analyticsPage;
    }

    /** One coin's page; created with the activity. */
    private CoinPage coinPage;

    CoinPage coinPage(){
        if(coinPage==null)coinPage=new CoinPage(a,a.kit,new CoinPage.Host(){
            @Override public boolean amountsHidden(){return a.amounts.balancesHidden;}
            @Override public boolean ledgerReady(){return a.services.sync().ready();}
            @Override public Portfolio.Asset asset(String coin){return a.records.asset(coin);}
            @Override public Portfolio.Holding holding(String coin){return a.records.holding(coin);}
            @Override public Double holdingValue(Portfolio.Holding h){return a.records.holdingValue(h);}
            @Override public Map<String,Double> quotes(){return a.models.quotes();}
            @Override public Map<String,Integer> ranks(){return a.models.quotesModel().getRanks();}
            @Override public List<Portfolio.Purchase> purchases(){return a.records.purchases;}
            @Override public List<Portfolio.BalanceOperation> operations(){return a.records.balanceOperations;}
            @Override public AssetViewModel model(){return a.models.assetModel();}
            @Override public View eye(){return a.amounts.eyeButton(false);}
            @Override public void back(){a.go.returnToPreviousScreen();}
            @Override public void addChart(LinearLayout panel,String coin){a.services.history().addChart(panel,coin);}
            @Override public OperationForms forms(){return a.services.forms();}
            @Override public AlertDialog.Builder dialog(){return a.dialogs().builder();}
            @Override public void render(){a.render();}
        });
        return coinPage;
    }

    /** Choosing or adding the coin of an operation; created with the activity. */
    private CoinPicker coinPicker;

    CoinPicker coinPicker(){
        if(coinPicker==null)coinPicker=new CoinPicker(a,a.kit,new CoinPicker.Host(){
            @Override public java.util.function.BooleanSupplier session(){
                return a.account.session();
            }
            @Override public boolean canSave(){return a.account.repository!=null;}
            @Override public List<Portfolio.Asset> assets(){return a.records.allAssets();}
            @Override public Map<String,Portfolio.Asset> customAssets(){return a.records.customAssets;}
            @Override public void save(Portfolio.Asset asset,java.util.function.Consumer<String> answered){
                a.operation(done->a.account.repository.upsertAsset(asset,problem->{
                    answered.accept(problem);
                    done.done(problem);
                }));
            }
            @Override public AlertDialog.Builder dialog(){return a.dialogs().builder();}
            @Override public void show(AlertDialog dialog){a.dialogs().show(dialog);}
            @Override public void render(){a.render();}
        });
        return coinPicker;
    }
}
