package com.coinfolio.portfolio;

import com.coinfolio.portfolio.ui.kit.FormLook;
import com.coinfolio.portfolio.ui.login.LoginHost;
import com.coinfolio.portfolio.ui.login.Onboarding;
import com.coinfolio.portfolio.data.UsageLog;
import com.coinfolio.portfolio.data.wallets.WalletPlaces;
import com.coinfolio.portfolio.data.wallets.WalletsState;
import com.coinfolio.portfolio.ui.quotes.QuotesViewModel;
import com.coinfolio.portfolio.domain.*;
import android.content.Intent;
import android.net.Uri;
import com.google.firebase.auth.*;
import java.util.*;

/**
 * Builds the long-lived parts behind the pages once: the screen frame, sign-in, ledger sync and
 * balance records, operation forms, backups and file requests, quotes, history and charts. Each is
 * wired to the activity through its Host; this is the one place that knows both sides.
 */
final class ServiceGraph {
    private final MainActivity a;

    ServiceGraph(MainActivity a) {
        this.a = a;
    }

    /** The shell, the page root and its scroll, list or Compose page. */
    private ScreenFrame frame;

    ScreenFrame frame() {
        if (frame != null) return frame;
        frame = new ScreenFrame(a, a.kit, a.motion, new ScreenFrame.Host() {
            @Override public void navigate(String section) { a.go.navigate(section); }
            @Override public void addPurchase() { a.go.addPurchaseFromNavigation(); }
            @Override public void refreshPrices() { a.services.quoteControls().refresh(true); }
            @Override public boolean home() { return a.nav.home(); }
            @Override public void scrolling() { a.motion.settle(); }
        });
        return frame;
    }

    /** Export and import files asked of the system picker; created with the activity. */
    private FileRequests files;

    FileRequests files(){
        if(files!=null)return files;
        files=new FileRequests(a,new FileRequests.Host(){
            @Override public String openUid(){return a.account.activeUid;}
            @Override public String signedInUid(){
                FirebaseUser user=a.auth.getCurrentUser();
                return user==null?null:user.getUid();
            }
            @Override public boolean alive(){return a.auth!=null&&!a.isFinishing()&&!a.isDestroyed();}
            @Override public boolean ledgerOpen(){return a.account.repository!=null;}
            @Override public boolean readFailed(){return sync().readFailed();}
            @Override public boolean amountsHidden(){return a.amounts.balancesHidden;}
            @Override public boolean ledgerReady(){return a.services.sync().ready();}
            @Override public boolean exportReady(){return a.services.sync().exportReady();}
            @Override public void writeExport(Uri uri,String detail){
                a.services.backupActions().writeExport(uri,detail);
            }
            @Override public void readImport(Uri uri){a.services.backupActions().readImport(uri,null);}
            @Override public void writeExcel(Uri uri){a.services.backupActions().writeExcel(uri);}
            @Override public void readTrades(Uri uri){a.services.backupActions().trades.read(uri);}
            @Override public void writeGains(Uri uri,int kind,String choice){
                a.services.backupActions().gains.getFiles().write(uri,kind,choice);
            }
            @Override public void keepAccess(Uri uri,int flags){a.results.keepAccess(uri,flags);}
            @Override public void toast(String message){a.toast(message);}
        });
        return files;
    }

    /** Stages the ledger in the local backup; created with the activity. */
    private BackupStager backupStager;

    BackupStager backupStager() {
        if (backupStager != null) return backupStager;
        backupStager = new BackupStager(a.timers, new BackupStager.Host() {
            @Override public boolean ready() {
                return a.services.sync().ready() && a.account.sameAccount(a.account.activeUid);
            }
            @Override public boolean confirmed() { return a.services.sync().confirmed(); }
            @Override public List<Portfolio.Purchase> purchases() { return a.records.purchases; }
            @Override public Collection<Portfolio.Asset> assets() { return a.records.customAssets.values(); }
            @Override public List<Portfolio.BalanceOperation> operations() { return a.records.balanceOperations; }
        });
        return backupStager;
    }

    private LoginHost loginHost;

    LoginHost loginHost() {
        if (loginHost == null) loginHost = new LoginHost(a.signIn.loginModel(),
                () -> {
                    a.signIn.start();
                    return kotlin.Unit.INSTANCE;
                },
                () -> {
                    a.signIn.askEmail();
                    return kotlin.Unit.INSTANCE;
                },
                message -> { a.toast(message); return kotlin.Unit.INSTANCE; },
                onboarding(),
                () -> {
                    a.pages.settingsPage().dialogs().openPrivacyPolicy();
                    return kotlin.Unit.INSTANCE;
                });
        return loginHost;
    }

    private Onboarding onboarding;

    /** What the screens tell about the app's use: nothing until the user agrees (AppContainer.usage). */
    UsageLog usage() {
        return AppContainer.of(a).getUsage();
    }

    /** The cards shown before the first sign-in on this phone (ui/login/Onboarding.kt). */
    Onboarding onboarding() {
        if (onboarding == null) onboarding = Onboarding.of(a);
        return onboarding;
    }

    /** Sync state of the open portfolio's ledger; created with the activity. */
    private LedgerSync ledgerSync;

    LedgerSync sync(){
        if(ledgerSync!=null)return ledgerSync;
        OpenLedger records=a.records;
        ledgerSync=new LedgerSync(records.purchases,records.balanceOperations,records.customAssets,records.otherAssets,
                a.account.books,
                new LedgerSync.Host(){
            @Override public String activeBook(){return a.account.activeBook;}
            @Override public void openBook(String id){a.switcher.openBook(id);}
            /**
             * An exchange counted in a portfolio deleted since is left without one: the open portfolio takes it. A
             * wallet counted in one is counted in none.
             */
            @Override public void booksKnown(List<String> ids){
                com.coinfolio.portfolio.data.Exchanges.keepBooks(a,ids);
                AppContainer.of(a).getWalletRepository().change(book->{
                    WalletPlaces.keepBooks(book,ids);
                    return ids;
                });
            }
            @Override public boolean onHome(){return a.nav.home();}
            @Override public void render(){a.render();}
            @Override public void requestRender(){a.requestRender();}
            @Override public void snapshot(boolean contents, boolean anyChange) {
                a.events.onLedgerSnapshot(contents, anyChange);
            }
            @Override public void invalidateHistory(){a.services.history().invalidate();}
            @Override public void statusChanged(){a.updateCloudStatus();}
            @Override public void written(){backupStager().queue();}
            @Override public java.util.function.BooleanSupplier session(){
                return a.account.session();
            }
            @Override public void toast(String message){a.toast(message);}
            @Override public String privateMessage(String message){return a.amounts.privateMessage(message);}
            @Override public String text(int id,Object... args){return Texts.get(a,id,args);}
        });
        return ledgerSync;
    }

    /** The balance history kept on the device; created with the activity. */
    private BalanceRecorder balanceRecorder;

    BalanceRecorder recorder(){
        if(balanceRecorder==null)balanceRecorder=new BalanceRecorder(a,new BalanceRecorder.Host(){
            @Override public String uid(){return a.account.activeUid;}
            @Override public String storeKey(String uid){return a.account.storeKey(uid);}
            @Override public java.util.function.BooleanSupplier session(){
                return a.account.session();
            }
            @Override public LocalBackups backups(){return a.account.backups;}
            @Override public void changed(){a.events.observationsChanged();}
        });
        return balanceRecorder;
    }

    /** The operation forms and their edit / delete menus; created with the activity. */
    private OperationForms operationForms;

    OperationForms forms(){
        if(operationForms==null)operationForms=new OperationForms(a,a.kit,new OperationForms.Host(){
            @Override public boolean amountsHidden(){return a.amounts.balancesHidden;}
            @Override public boolean requireRevealed(){return a.amounts.requireRevealed();}
            @Override public boolean requireLedgerReady(){return a.requireLedgerReady();}
            @Override public boolean signedIn(){return a.account.repository!=null;}
            @Override public java.util.function.BooleanSupplier session(){
                return a.account.session();
            }
            @Override public kotlinx.coroutines.CoroutineScope sessionScope(){return a.account.scope();}
            @Override public Portfolio.Asset asset(String coin){return a.records.asset(coin);}
            @Override public Portfolio.Holding holding(String coin){return a.records.holding(coin);}
            @Override public Double quote(String coin){return a.models.quotes().get(coin);}
            @Override public String selectedCoin(){return a.nav.selectedCoinId;}
            @Override public List<Portfolio.Purchase> purchases(){return a.records.purchases;}
            @Override public List<Portfolio.BalanceOperation> operations(){return a.records.balanceOperations;}
            @Override public void checkBalances(List<Portfolio.Purchase> buys,List<Portfolio.BalanceOperation> ops){
                a.records.validateBalances(buys,ops);
            }
            /** [coin] is one that a connected wallet alone gave the app: it is saved with its first purchase. */
            private boolean fromWallet(String coin){
                WalletsState wallets=AppContainer.of(a).getWalletRepository().getState().getValue();
                return !a.records.customAssets.containsKey(coin)&&Portfolio.listed(coin)==null
                        &&WalletPlaces.ticker(wallets,coin)!=null;
            }
            @Override public void savePurchase(Portfolio.Purchase purchase){
                backupStager().requestSave(purchase);
                if(!fromWallet(purchase.coin))a.operation(done->a.account.repository.upsert(purchase,done));
                else a.operation(done->a.account.repository.importPortfolio(
                        java.util.Collections.singletonList(purchase),
                        java.util.Collections.singletonList(asset(purchase.coin)),
                        java.util.Collections.emptyList(),done));
            }
            @Override public void deletePurchase(String id){
                backupStager().requestDelete(id);a.operation(done->a.account.repository.delete(id,done));
            }
            @Override public void saveOperation(Portfolio.BalanceOperation o){
                a.operation(done->a.account.repository.upsertBalanceOperation(o,done));
            }
            @Override public void deleteOperation(String id){
                a.operation(done->a.account.repository.deleteBalanceOperation(id,done));
            }
            @Override public void saveSwap(Portfolio.Purchase in,Portfolio.BalanceOperation out){
                // A coin from the search that is not yet in the portfolio is saved with the swap.
                List<Portfolio.Asset> extra=new ArrayList<>();Portfolio.Asset known=Portfolio.asset(in.coin);
                if(!a.records.customAssets.containsKey(in.coin)&&known!=null&&!Portfolio.ASSETS.contains(known))
                    extra.add(asset(in.coin));
                a.operation(done->a.account.repository.importPortfolio(java.util.Collections.singletonList(in),extra,
                        java.util.Collections.singletonList(out),done));
            }
            @Override public void deleteSwap(String id){
                a.operation(done->a.account.repository.delete(id,error->{
                    if(error!=null)done.done(error);
                    else a.account.repository.deleteBalanceOperation(id,done);
                }));
            }
            @Override public void chooseAsset(java.util.function.Consumer<Portfolio.Asset> picked){
                a.pages.coinPicker().choose(picked);
            }
            @Override public void chooseAsset(android.os.Bundle kept,
                                              java.util.function.Consumer<Portfolio.Asset> picked){
                a.pages.coinPicker().choose(kept,picked);
            }
            @Override public void reopenChoice(String kind,android.os.Bundle args,
                                               java.util.function.Consumer<Portfolio.Asset> picked){
                a.pages.coinPicker().reopen(kind,args,picked);
            }
            @Override public void chooseAsset(android.os.Bundle kept,
                                              java.util.function.Consumer<Portfolio.Asset> picked,Runnable other){
                a.pages.coinPicker().choose(kept,picked,other);
            }
            @Override public void reopenChoice(String kind,android.os.Bundle args,
                                               java.util.function.Consumer<Portfolio.Asset> picked,Runnable other){
                a.pages.coinPicker().reopen(kind,args,picked,other);
            }
            @Override public void addOtherAsset(){a.pages.others().showEditor(null);}
            @Override public KitDialog.Builder question(){return a.dialogs().question();}
            @Override public void showForm(android.app.Dialog dialog){a.dialogs().showForm(dialog);}
            @Override public void show(android.app.Dialog dialog){a.dialogs().show(dialog);}
            @Override public void toast(String message){a.toast(message);}
            @Override public FormMemory forms(){return a.formMemory;}
        });
        return operationForms;
    }

    /** JSON and Excel copies, import and the local versions; created with the activity. */
    private BackupActions backupActions;

    BackupActions backupActions(){
        if(backupActions==null)backupActions=new BackupActions(a,new BackupActions.Host(){
            @Override public boolean requireRevealed(){return a.amounts.requireRevealed();}
            @Override public boolean requireLedgerReady(){return a.requireLedgerReady();}
            @Override public boolean exportReady(){return a.services.sync().exportReady();}
            @Override public java.util.function.BooleanSupplier session(){
                return a.account.session();
            }
            @Override public kotlinx.coroutines.CoroutineScope sessionScope(){return a.account.scope();}
            @Override public boolean amountsHidden(){return a.amounts.balancesHidden;}
            @Override public String bookName() {
                return a.account.activeBook == null ? null : BooksScreen.name(a, a.account.books, a.account.activeBook);
            }
            @Override public List<Portfolio.Purchase> purchases(){return a.records.purchases;}
            @Override public List<Portfolio.BalanceOperation> operations(){return a.records.balanceOperations;}
            @Override public Collection<Portfolio.Asset> customAssets(){return a.records.customAssets.values();}
            @Override public List<Portfolio.OtherAsset> otherAssets(){return a.records.otherAssets;}
            @Override public PortfolioAnalytics.Snapshot snapshot(){return a.records.analyticsSnapshot();}
            @Override public Portfolio.Asset asset(String coin){return a.records.asset(coin);}
            @Override public Double quote(String coin){return a.models.quotes().get(coin);}
            @Override public void checkBalances(List<Portfolio.Purchase> buys,List<Portfolio.BalanceOperation> ops){
                a.records.validateBalances(buys,ops);
            }
            @Override public void importPortfolio(List<Portfolio.Purchase> buys,List<Portfolio.Asset> assets,
                                                  List<Portfolio.BalanceOperation> ops){
                a.operation(done->a.account.repository.importPortfolio(buys,assets,ops,done));
            }
            @Override public LocalBackups backups(){return a.account.backups;}
            @Override public void requestFile(int kind,Intent intent){
                files().asked(kind);a.results.pickFile(kind,intent);
            }
            @Override public void requestFile(int kind,Intent intent,String detail){
                files().asked(kind,detail);a.results.pickFile(kind,intent);
            }
            @Override public void requestFolder(Intent intent){
                a.folder.request(intent);
            }
            @Override public KitDialog.Builder question(){return a.dialogs().question();}
            @Override public FormLook formLook(){return a.kit.formLook();}
            @Override public void showForm(KitDialog dialog){a.dialogs().showForm(dialog);}
            @Override public void showActions(String title,String message,String[] labels,Runnable[] actions){
                a.pages.settingsPage().showActions(title,message,labels,actions);
            }
            @Override public void toast(String message){a.toast(message);}
            @Override public String privateMessage(String message){return a.amounts.privateMessage(message);}
            @Override public DisplayLedger.Display display(){return a.currency.display();}
        });
        return backupActions;
    }

    /** The quote refresh, its status line, button and settings; created with the activity. */
    private QuoteControls quoteControls;

    QuoteControls quoteControls(){
        if(quoteControls==null)quoteControls=new QuoteControls(a,a.kit,new QuoteControls.Host(){
            @Override public QuotesViewModel model(){return a.models.quotesModel();}
            @Override public boolean active(){return a.foregroundActive&&!a.isDestroyed();}
            @Override public boolean ledgerReady(){return a.services.sync().ready();}
            @Override public boolean amountsHidden(){return a.amounts.balancesHidden;}
            @Override public List<Portfolio.Purchase> purchases(){return a.records.countedPurchases();}
            @Override public List<Portfolio.BalanceOperation> operations(){return a.records.countedOperations();}
            @Override public java.util.function.BooleanSupplier session(){
                return a.account.session();
            }
            @Override public void saveFiat(Map<String,Double> rates){a.currency.saveFiatRates(rates);}
            @Override public void quotesChanged(){a.records.forgetAnalytics();}
            @Override public List<String> missingQuotes(){return a.records.countedSnapshot().missingQuotes;}
            @Override public String symbols(List<String> ids){return a.records.symbols(ids);}
            @Override public void saveFresh(Map<String,Double> prices,Set<String> requested,long at){
                a.events.saveFreshHistory(prices,requested,at);
            }
            @Override public void shown(boolean changed){
                if(changed&&a.currency.displaysValuation()&&!a.pages.analyticsPage().refreshInPlace())a.requestRender();
            }
            @Override public void render(){a.render();}
            @Override public void retryHistory(){history().retry();}
            @Override public void openHistory(){a.go.openHistory();}
            @Override public void saveAuto(boolean on){a.models.settings().setAutoPrices(on);}
            @Override public void saveMinutes(int minutes){a.models.settings().setPriceMinutes(minutes);}
            @Override public KitDialog.Builder question(){return a.dialogs().question();}
        });
        return quoteControls;
    }

    /** Past prices, the value charts and their switches; created with the activity. */
    private HistoryCharts historyCharts;

    HistoryCharts history(){
        if(historyCharts==null)historyCharts=new HistoryCharts(a,a.kit,new HistoryCharts.Host(){
            @Override public boolean foreground(){return a.foregroundActive;}
            @Override public boolean amountsHidden(){return a.amounts.balancesHidden;}
            @Override public boolean percentsHidden(){return a.amounts.percentsHidden();}
            @Override public boolean ledgerReady(){return a.services.sync().ready();}
            @Override public java.util.function.BooleanSupplier session(){
                return a.account.session();
            }
            @Override public LocalBackups backups(){return a.account.backups;}
            @Override public String uid(){return a.account.activeUid;}
            // The charts count what the pages count: the stored records and what the exchanges add.
            @Override public List<Portfolio.Purchase> purchases(){return a.records.countedPurchases();}
            @Override public List<Portfolio.BalanceOperation> operations(){return a.records.countedOperations();}
            @Override public Map<String,Double> quotes(){return a.records.countedQuotes();}
            @Override public long quoteTime(){return a.models.quotesModel().getTime();}
            @Override public String symbols(List<String> ids){return a.records.symbols(ids);}
            @Override public ChartPanel chart(){return ServiceGraph.this.chart();}
            @Override public android.content.SharedPreferences preferences(){
                return a.getPreferences(android.content.Context.MODE_PRIVATE);
            }
            @Override public void render(){a.render();}
            @Override public void requestRender(){a.requestRender();}
            @Override public void toast(String message){a.toast(message);}
            @Override public DisplayLedger.Display display(){return a.currency.display();}
            @Override public int dayRatesRevision(){return a.currency.dayRatesRevision();}
            @Override public HistoryCharts.Held held(String coin){return a.pages.heldPrice(coin);}
        });
        return historyCharts;
    }

    /** The value history's frame on screen; created with the activity. */
    private ChartPanel chartPanel;

    ChartPanel chart(){
        if(chartPanel==null)chartPanel=new ChartPanel(a,a.kit,a.motion,new ChartPanel.Host(){
            @Override public boolean amountsHidden(){return a.amounts.balancesHidden;}
            @Override public boolean percentsHidden(){return a.amounts.percentsHidden();}
            @Override public String symbols(List<String> ids){return a.records.symbols(ids);}
            @Override public String symbol(String coin){return a.records.asset(coin).symbol;}
            @Override public void render(){a.render();}
            @Override public void show(android.app.Dialog dialog){a.dialogs().show(dialog);}
        });
        return chartPanel;
    }

    /** The activity is going away: stops the history work, if the history charts were ever built. */
    /** True when the portfolio has loaded; otherwise asks the user to wait. */
    boolean requireLedgerReady() {
        if (sync().ready()) return true;
        a.toast(Texts.get(a, R.string.wait_for_portfolio));
        return false;
    }

    void destroy(){
        if(historyCharts!=null)historyCharts.destroy();
    }
}
