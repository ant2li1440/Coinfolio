package com.coinfolio.portfolio;

import com.coinfolio.portfolio.data.*;
import com.coinfolio.portfolio.ui.settings.SettingsViewModel;
import androidx.lifecycle.ViewModelProvider;
import com.coinfolio.portfolio.ui.analytics.AnalyticsPlace;
import com.coinfolio.portfolio.ui.analytics.AnalyticsViewModel;
import com.coinfolio.portfolio.ui.asset.AssetViewModel;
import com.coinfolio.portfolio.ui.kit.HeadingEye;
import com.coinfolio.portfolio.ui.kit.PageContent;
import com.coinfolio.portfolio.ui.kit.PagePart;
import com.coinfolio.portfolio.ui.kit.RevealsTop;
import com.coinfolio.portfolio.ui.nav.PageRoute;
import com.coinfolio.portfolio.ui.portfolio.PortfolioViewModel;
import com.coinfolio.portfolio.ui.purchases.PurchasesViewModel;
import com.coinfolio.portfolio.domain.*;
import android.app.Dialog;
import com.google.firebase.auth.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/**
 * Builds the pages and their parts once, wiring each to the activity through its Host. The pages
 * themselves stay unaware of MainActivity; this is the one place that knows both sides.
 */
final class PageGraph {
    private final MainActivity a;

    /** The home page and the parts reached from it; built there, handed out here under the same names. */
    private final HomeGraph home;

    PageGraph(MainActivity a) {
        this.a = a;
        home = new HomeGraph(a);
    }

    /** The line of [coin] in the open portfolio's list of assets; null when it has none or cannot be calculated. */
    AssetLine line(String coin) {
        try {
            for (AssetLine line : home.assets().getLines()) if (coin.equals(line.getCoin())) return line;
        } catch (IllegalArgumentException ex) {
            // The figures cannot be calculated: the page says so itself, and says nothing of the exchanges.
        }
        return null;
    }

    /**
     * Where the open portfolio's value is held: its records and each exchange counted in it, by the exchange's name.
     * None when the figures cannot be calculated: the page says so itself.
     */
    List<AnalyticsPlace> places() {
        List<AnalyticsPlace> places = new ArrayList<>();
        try {
            for (Place place : Places.of(home.assets())) {
                String name = place.exchange == null ? null : Holders.title(a, place.exchange);
                places.add(new AnalyticsPlace(name, place.value, place.share));
            }
        } catch (IllegalArgumentException ex) {
            // Nothing is said of the places while the records cannot be counted.
        }
        return places;
    }

    /**
     * What the exchanges counted in the open portfolio price one [coin] at, as of the oldest of their readings; null
     * when none holds it with a price.
     */
    HistoryCharts.Held heldPrice(String coin) {
        AssetLine line = line(coin);
        Double price = line == null ? null : line.getHeldPrice();
        if (price == null) return null;
        long at = Long.MAX_VALUE;
        for (String exchange : line.getExchanges()) {
            Long read = Holders.readAt(a, exchange);
            if (read != null) at = Math.min(at, read);
        }
        return at == Long.MAX_VALUE ? null : new HistoryCharts.Held(price, at);
    }

    HomePage homePage() { return home.homePage(); }
    HomeSummary homeSummary() { return home.homeSummary(); }
    PortfolioRows portfolioRows() { return home.portfolioRows(); }
    OtherAssetsScreen others() { return home.others(); }
    InsightsScreen insights() { return home.insights(); }
    ExchangesScreen exchanges() { return home.exchanges(); }
    StakingScreen staking() { return home.staking(); }
    NftScreen nfts() { return home.nfts(); }
    NftMemory nftMemory() { return home.nftMemory; }
    UnlocksScreen unlocks() { return home.unlocks(); }
    SectionsScreen sections() { return home.sections(); }
    UnlockMemory unlockMemory() { return home.unlockMemory; }

    OwnStakeForm ownStakes() { return home.ownStakes(); }
    WalletsScreen wallets() { return home.wallets(); }
    ConnectionsScreen connections() { return home.connections(); }
    ConnectionsMemory connectionsMemory() { return home.connectionsMemory; }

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
            @Override public HeadingEye eye(){return a.amounts.headingEye();}
            @Override public KitDialog.Builder question(){return a.dialogs().question();}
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
            @Override public void importTrades(){a.services.backupActions().trades.choose();}
            @Override public void openSettings(){a.go.navigate("settings");}
            @Override public void back(){a.go.returnToPreviousScreen();}
        });
        return header;
    }

    /** «История портфеля» and a coin's history page; created with the activity. */
    private HistoryPage historyPage;

    HistoryPage historyPage(){
        if(historyPage==null)historyPage=new HistoryPage(a,a.kit,new HistoryPage.Host(){
            @Override public BalanceRecorder recorder(){return a.services.recorder();}
            @Override public Portfolio.Asset asset(String coin){return a.records.asset(coin);}
            @Override public java.util.function.BooleanSupplier session(){
                return a.account.session();
            }
            @Override public PagePart history(String coin,List<HistoryStatus> after,int top){
                HistoryPanel panel=a.services.history().card(coin,after);
                panel.top(top);
                return panel;
            }
            @Override public HistoryStatus refresh(){return a.services.quoteControls().refreshLines();}
            @Override public KitDialog.Builder question(){return a.dialogs().question();}
        });
        return historyPage;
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
            @Override public KitDialog.Builder question(){return a.dialogs().question();}
            @Override public void toast(String message){a.toast(message);}
            @Override public void post(Runnable action){a.timers.post(action);}
            @Override public FormMemory forms(){return a.formMemory;}
            @Override public void showTotal(){BooksTotalDialog.of(a).show();}
        });
        return booksScreen;
    }

    /** «Покупки»; created with the activity. */
    private PurchasesPage purchasesPage;

    PurchasesPage purchasesPage(){
        if(purchasesPage==null)purchasesPage=new PurchasesPage(a,a.kit,new PurchasesPage.Host(){
            @Override public boolean amountsHidden(){return a.amounts.balancesHidden;}
            @Override public boolean ledgerReady(){return a.services.sync().ready();}
            @Override public List<Portfolio.Purchase> purchases(){return a.records.purchases;}
            @Override public List<Portfolio.Purchase> shownPurchases(){
                return a.records.shownStoredLedger().purchases;
            }
            @Override public Portfolio.Asset asset(String coin){return a.records.asset(coin);}
            @Override public PurchasesViewModel model(){return a.models.purchasesModel();}
            @Override public HeadingEye eye(){return a.amounts.headingEye();}
            @Override public void back(){a.go.returnToPreviousScreen();}
            @Override public void chooseExport(){a.services.backupActions().chooseExport();}
            @Override public void addPurchase(){a.services.forms().showPurchase(null);}
            @Override public void purchaseActions(Portfolio.Purchase purchase) {
                a.services.forms().purchaseActions(purchase);
            }
            @Override public void showPage(PageContent page, RevealsTop top){
                a.services.frame().showPage(page, top);
            }
            @Override public java.util.function.BooleanSupplier session(){
                return a.account.session();
            }
            @Override public KitDialog.Builder question(){return a.dialogs().question();}
            @Override public void render(){a.render();}
        });
        return purchasesPage;
    }

    /** «Настройки»; created with the activity. */
    private AccountDialogs dialogs;

    /** The open account's dialogs; created on first use. */
    AccountDialogs dialogs() {
        if (dialogs == null) dialogs = new AccountDialogs(a, a.kit, a.motion, a.amounts::percentsHidden);
        return dialogs;
    }

    private SettingsPage settingsPage;
    private AccountDeletionDialogs accountDeletion;

    /** «Удалить аккаунт и все данные», made when first chosen. */
    private AccountDeletionDialogs accountDeletion() {
        if (accountDeletion != null) return accountDeletion;
        accountDeletion = new AccountDeletionDialogs(a, a.kit, new AccountDeletionDialogs.Host() {
            @Override public KitDialog.Builder question() { return a.dialogs().question(); }
            @Override public void showForm(Dialog dialog) { a.dialogs().showForm(dialog); }
            @Override public boolean saving() { return a.services.sync().saving(); }
            @Override public String email() {
                FirebaseUser user = a.auth.getCurrentUser();
                return user == null ? null : user.getEmail();
            }
            @Override public void signOut() { a.signIn.signOutNow(); }
            @Override public void openBackups() { a.services.backupActions().showSettings(); }
            @Override public kotlinx.coroutines.CoroutineScope sessionScope() { return a.account.scope(); }
        }, AppContainer.of(a).getAccountDeletion());
        return accountDeletion;
    }

    /** «Безопасность», made when first opened. */
    private SecurityScreen security;

    SecurityScreen security() {
        if (security == null) {
            security = new SecurityScreen(a, a.kit, () -> settingsPage().dialogs().openPrivacyPolicy());
        }
        return security;
    }

    SettingsPage settingsPage() {
        if (settingsPage != null) return settingsPage;
        settingsPage = new SettingsPage(a, a.kit, a.motion, new SettingsPage.Host() {
            @Override public SettingsViewModel settings() { return a.models.settings(); }
            @Override public HeadingEye eye() { return a.amounts.headingEye(); }
            @Override public void back() { a.go.returnToPreviousScreen(); }
            @Override public void shown() { a.updateCloudStatus(); }
            @Override public void openPrices() { a.services.quoteControls().showSettings(); }
            @Override public void openExchanges() {
                a.nav.selectedSection = "exchanges";
                render();
            }
            @Override public void openSections() {
                a.nav.openOver(SectionsScreen.PAGE);
                render();
            }
            @Override public void openSecurity() {
                a.nav.openOver("security");
                render();
            }
            @Override public void openBackups() { a.services.backupActions().showSettings(); }
            @Override public String email() {
                FirebaseUser user = a.auth.getCurrentUser();
                return user == null ? null : user.getEmail();
            }
            @Override public void signOut() { a.signIn.signOut(); }
            @Override public void deleteAccount() { accountDeletion().start(); }
            @Override public java.util.function.BooleanSupplier session() {
                return a.account.session();
            }
            @Override public KitDialog.Builder question() { return a.dialogs().question(); }
            @Override public void show(Dialog dialog) { a.dialogs().show(dialog); }
            @Override public void render() { a.render(); }
            @Override public void setAppearance(String mode) { a.look.setAppearance(mode); }
            @Override public void setDisplayCurrency(String code) { a.currency.setDisplayCurrency(code); }
            @Override public void formatChanged() {
                a.records.forgetAnalytics();
                a.render();
            }
            @androidx.annotation.RequiresApi(33)
            @Override public void askNotifications() { a.results.askNotifications(); }
            @Override public AlertForms alerts() { return PageGraph.this.alerts(); }
        });
        return settingsPage;
    }

    /** The alert forms (a coin's from its page, the list from «Уведомления»); created with the activity. */
    private AlertForms alertForms;

    AlertForms alerts(){
        if(alertForms==null)alertForms=new AlertForms(a,a.kit::formLook,new AlertForms.Host(){
            @Override public KitDialog.Builder question(){return a.dialogs().question();}
            @Override public void showForm(Dialog dialog){a.dialogs().showForm(dialog);}
            @androidx.annotation.RequiresApi(33)
            @Override public void askNotifications(){a.results.askNotifications();}
        });
        return alertForms;
    }

    /** The form that corrects an estimate of an exchange's records; created with the activity. */
    private EstimateForms estimateForms;

    EstimateForms estimates(){
        if(estimateForms==null)estimateForms=new EstimateForms(a,a.kit::formLook,new EstimateForms.Host(){
            @Override public KitDialog.Builder question(){return a.dialogs().question();}
            @Override public void showForm(Dialog dialog){a.dialogs().showForm(dialog);}
            @Override public HeldRecords held(){return a.records.held();}
            @Override public String symbol(String coin){return a.records.asset(coin).symbol;}
            @Override public boolean requireRevealed(){return a.amounts.requireRevealed();}
        });
        return estimateForms;
    }

    /** «Аналитика»; created with the activity. */
    private AnalyticsPage analyticsPage;

    AnalyticsPage analyticsPage() {
        if (analyticsPage != null) return analyticsPage;
        analyticsPage = new AnalyticsPage(a, a.kit, a.logos, a.timers, new AnalyticsPage.Host() {
            @Override public boolean ledgerReady() { return a.services.sync().ready(); }
            @Override public boolean amountsHidden() { return a.amounts.balancesHidden; }
            @Override public boolean percentsHidden() { return a.amounts.percentsHidden(); }
            @Override public PortfolioAnalytics.Snapshot snapshot() { return a.records.shownSnapshot(); }
            @Override public int atTodaysRate() { return a.records.shownAtTodaysRate(); }
            @Override public AnalyticsViewModel model() {
                return new ViewModelProvider(a).get(AnalyticsViewModel.class);
            }
            @Override public boolean motion() { return a.motion.enabled(); }
            @Override public Portfolio.Asset asset(String coin) { return a.records.asset(coin); }
            @Override public PerformanceSeries.Frame portfolioAllTime() {
                return a.services.history().portfolioAllTime();
            }
            @Override public List<MonthProfit> months() { return a.services.history().months(); }
            @Override public List<AnalyticsPlace> places() { return PageGraph.this.places(); }
            @Override public boolean showing() {
                return a.nav.showing("analytics");
            }
            @Override public boolean home() { return a.nav.home(); }
            @Override public boolean touching() { return a.renders.touching(); }
            @Override public HeadingEye eye() { return a.amounts.headingEye(); }
            @Override public PagePart history(String title, int top, BooleanSupplier shown) {
                HistoryPanel panel = a.services.history().panel(null, title, Collections.emptyList());
                panel.top(top);
                panel.shownWhen(shown);
                return panel;
            }
            @Override public void openAsset(String coin) { a.go.openAsset(coin); }
        });
        return analyticsPage;
    }

    /** One coin's page; created with the activity. */
    private CoinPage coinPage;

    CoinPage coinPage(){
        if(coinPage==null)coinPage=new CoinPage(a,a.kit,new CoinPage.Host(){
            @Override public boolean amountsHidden(){return a.amounts.balancesHidden;}
            @Override public boolean percentsHidden(){return a.amounts.percentsHidden();}
            @Override public boolean ledgerReady(){return a.services.sync().ready();}
            @Override public Portfolio.Asset asset(String coin){return a.records.asset(coin);}
            @Override public Portfolio.Holding holding(String coin){return a.records.shownHolding(coin);}
            @Override public Double holdingValue(Portfolio.Holding h){return a.records.holdingValue(h);}
            @Override public Map<String,Double> quotes(){return a.records.countedQuotes();}
            @Override public Map<String,Integer> ranks(){return a.models.quotesModel().getRanks();}
            // The coin's operations are the stored ones and those worked out of the exchanges' histories.
            @Override public List<Portfolio.Purchase> purchases(){return a.records.countedPurchases();}
            @Override public List<Portfolio.BalanceOperation> operations(){return a.records.countedOperations();}
            @Override public List<Portfolio.Purchase> shownPurchases(){return a.records.shownLedger().purchases;}
            @Override public List<Portfolio.BalanceOperation> shownOperations(){
                return a.records.shownLedger().operations;
            }
            @Override public HeldRecords held(){return a.records.held();}
            @Override public AssetViewModel model(){return a.models.assetModel();}
            @Override public HeadingEye eye(){return a.amounts.headingEye();}
            @Override public void back(){a.go.returnToPreviousScreen();}
            @Override public PagePart history(String coin,String title,int top){
                HistoryPanel panel=a.services.history().panel(coin,title,Collections.emptyList());
                panel.top(top);
                return panel;
            }
            @Override public OperationForms forms(){return a.services.forms();}
            @Override public KitDialog.Builder question(){return a.dialogs().question();}
            @Override public void render(){a.render();}
            @Override public AlertForms alerts(){return PageGraph.this.alerts();}
            @Override public EstimateForms estimates(){return PageGraph.this.estimates();}
            @Override public OwnStakeForm ownStakes(){return PageGraph.this.ownStakes();}
            @Override public boolean backToExchange(){return a.nav.overExchange();}
            @Override public AssetLine line(String coin){return PageGraph.this.line(coin);}
            @Override public PagePart unlocks(String coin){return PageGraph.this.unlocks().entryOf(coin);}
            @Override public void openExchange(String exchange){
                a.nav.open(Holders.page(exchange));
                a.render();
            }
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
            @Override public kotlinx.coroutines.CoroutineScope sessionScope(){return a.account.scope();}
            @Override public boolean canSave(){return a.account.repository!=null;}
            @Override public List<Portfolio.Asset> assets(){return a.records.allAssets();}
            @Override public Map<String,Portfolio.Asset> customAssets(){return a.records.customAssets;}
            @Override public void save(Portfolio.Asset asset,java.util.function.Consumer<String> answered){
                a.operation(done->a.account.repository.upsertAsset(asset,problem->{
                    answered.accept(problem);
                    done.done(problem);
                }));
            }
            @Override public KitDialog.Builder question(){return a.dialogs().question();}
            @Override public void show(Dialog dialog){a.dialogs().show(dialog);}
            @Override public void render(){a.render();}
            @Override public FormMemory forms(){return a.formMemory;}
        });
        return coinPicker;
    }
}
