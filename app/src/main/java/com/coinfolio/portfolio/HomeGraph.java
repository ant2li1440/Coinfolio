package com.coinfolio.portfolio;

import com.coinfolio.portfolio.data.CloudRepository;
import com.coinfolio.portfolio.data.Exchanges;
import com.coinfolio.portfolio.data.imports.Tickers;
import com.coinfolio.portfolio.data.wallets.Wallet;
import com.coinfolio.portfolio.data.wallets.WalletPlace;
import com.coinfolio.portfolio.data.wallets.WalletPlaces;
import com.coinfolio.portfolio.data.wallets.WalletRecords;
import com.coinfolio.portfolio.data.wallets.WalletsState;
import com.coinfolio.portfolio.domain.ExchangeBalance;
import com.coinfolio.portfolio.ui.exchanges.ExchangesColors;
import com.coinfolio.portfolio.ui.kit.ButtonLook;
import com.coinfolio.portfolio.ui.kit.DrawnRow;
import com.coinfolio.portfolio.ui.kit.FormLook;
import com.coinfolio.portfolio.ui.kit.HeadingEye;
import com.coinfolio.portfolio.ui.kit.KitColors;
import com.coinfolio.portfolio.ui.kit.KitPages;
import com.coinfolio.portfolio.ui.kit.PagePart;
import com.coinfolio.portfolio.ui.nav.PageRoute;
import com.coinfolio.portfolio.domain.*;
import com.coinfolio.portfolio.ui.asset.AssetTab;
import com.coinfolio.portfolio.ui.portfolio.PortfolioViewModel;
import com.coinfolio.portfolio.ui.portfolio.SectionRow;
import com.coinfolio.portfolio.ui.wallets.WalletsLook;
import android.app.Dialog;
import android.graphics.Rect;
import android.widget.*;
import java.util.*;

/**
 * Builds the home page and the parts reached from it once, for PageGraph: the page, its top, the coin rows,
 * «Другие активы», «Сегодня» and «Анализ портфеля», «Биржи» and the addresses under them. Each is wired to the
 * activity through its Host, as in PageGraph; the rest of the app gets them from PageGraph under the same names.
 */
final class HomeGraph {
    private final MainActivity a;

    HomeGraph(MainActivity a) {
        this.a = a;
    }

    /** The home page; created with the activity. */
    private HomePage homePage;

    HomePage homePage(){
        if(homePage!=null)return homePage;
        homePage=new HomePage(a,a.kit,new HomePage.Host(){
            @Override public HomeSummary summary(){return homeSummary();}
            @Override public OtherAssetsScreen others(){return HomeGraph.this.others();}
            @Override public PortfolioViewModel model(){return a.models.portfolioModel();}
            @Override public PortfolioRows rows(){return portfolioRows();}
            @Override public boolean ledgerReady(){return a.services.sync().ready();}
            @Override public boolean hasRecords(){
                return a.records.hasCounted();
            }
            @Override public boolean amountsHidden(){return a.amounts.balancesHidden;}
            @Override public KitDialog.Builder question(){return a.dialogs().question();}
            @Override public RowsList list(){return a.services.frame().rowsList;}
            @Override public Rect padding(){return a.services.frame().padding();}
            @Override public void warmAnalytics(){a.pages.analyticsPage().scheduleWarm();}
            @Override public List<SectionRow> wallets(){return HomeGraph.this.wallets().homeRows();}
            @Override public PagePart staking(){return HomeGraph.this.staking().entry();}
            @Override public PagePart nfts(){return HomeGraph.this.nfts().entry();}
            @Override public PagePart unlocks(){return HomeGraph.this.unlocks().entry();}
            @Override public boolean shows(HomeSection section){return HomeGraph.this.sections().shows(section);}
            @Override public PagePart allSections(){return HomeGraph.this.sections().link();}
            /** «Биржи и кошельки»: where exchanges and wallets are connected. */
            @Override public void openExchangeSettings(){a.nav.selectedSection="exchanges";render();}
            @Override public void refreshExchanges(){exchanges().refreshStale();}
            @Override public void refreshCountedExchanges(){
                exchanges().refreshCounted();
                if(!WalletPlaces.walletsIn(HomeGraph.this.wallets().getShown(),a.account.activeBook).isEmpty())
                    HomeGraph.this.wallets().refreshStale();
            }
            @Override public String otherBookNote(String exchange){
                return ExchangesScreen.otherBookNote(a,a.account.books,exchange,a.account.activeBook);
            }
            @Override public void openExchange(String exchange){
                a.nav.selectedSection=PageRoute.exchange(exchange);
                render();
            }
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
            @Override public com.coinfolio.portfolio.domain.CoinOfTicker coins(){
                return new Tickers(a.records.ownAssets())::coin;
            }
            @Override public void openAsset(String coin){a.go.openAsset(coin);}
            @Override public KitDialog.Builder question(){return a.dialogs().question();}
            @Override public void showForm(Dialog dialog){a.dialogs().showForm(dialog);}
            @Override public kotlinx.coroutines.CoroutineScope sessionScope(){return a.account.scope();}
            @Override public String activeBook(){return a.account.activeBook;}
            @Override public List<CloudRepository.Book> books(){return a.account.books;}
            @Override public boolean showingExchanges(){
                return "exchanges".equals(a.nav.selectedSection)||a.nav.exchange()!=null||a.nav.showing("staking");
            }
            @Override public boolean showingHome(){return a.nav.home();}
            @Override public void render(){a.render();}
            @Override public void requestRender(){a.requestRender();}
            @Override public void post(Runnable action){a.timers.post(action);}
            @Override public FormMemory forms(){return a.formMemory;}
        });
        return exchangesScreen;
    }

    /** «Стейкинг» and its row on the home page; created with the activity. */
    private StakingScreen stakingScreen;

    StakingScreen staking(){
        if(stakingScreen==null)stakingScreen=new StakingScreen(a,a.kit,new StakingHost(){
            @Override public boolean amountsHidden(){return a.amounts.balancesHidden;}
            @Override public boolean ledgerReady(){return a.services.sync().ready();}
            @Override public String book(){return a.account.activeBook;}
            @Override public WalletsLook look(){return pageLook();}
            @Override public com.coinfolio.portfolio.domain.CoinOfTicker coins(){
                return new Tickers(a.records.ownAssets())::coin;
            }
            @Override public void openAsset(String coin){a.go.openAsset(coin);}
            @Override public void open(String section){
                a.nav.openOver(section);
                a.render();
            }
            @Override public Double price(String coin){return a.records.countedQuotes().get(coin);}
            @Override public Map<String,Double> held(){return heldCoins();}
            @Override public OwnStakeForm ownStakes(){return HomeGraph.this.ownStakes();}
            @Override public kotlinx.coroutines.CoroutineScope scope(){return a.account.scope();}
            @Override public void redraw(){if(a.nav.showing("rewards"))a.requestRender();}
        });
        return stakingScreen;
    }

    /** «Разделы» and the link to it on the home page; created with the activity. */
    private SectionsScreen sectionsScreen;

    SectionsScreen sections(){
        if(sectionsScreen==null)sectionsScreen=new SectionsScreen(a,new SectionsHost(){
            @Override public WalletsLook look(){return pageLook();}
            @Override public void open(String section){
                a.nav.openOver(section);
                a.render();
            }
        });
        return sectionsScreen;
    }

    /** «NFT», the page of one and their row on the home page; created with the activity. */
    private NftScreen nftScreen;

    /** Which one is open: restored with the screen before the page itself can be made. */
    final NftMemory nftMemory=new NftMemory();

    NftScreen nfts(){
        if(nftScreen==null)nftScreen=new NftScreen(a,a.kit,new NftHost(){
            @Override public WalletsLook look(){return pageLook();}
            @Override public void open(String section){
                a.nav.openOver(section);
                a.render();
            }
            @Override public void showRows(List<? extends DrawnRow> rows,PagePart footer){
                ScreenFrame frame=a.services.frame();
                frame.showRows(rows.size(),rows::get,a.kit.dp(12));
                Rect side=frame.padding();
                frame.rowsList.addFooter(KitPages.padded(footer,new Rect(side.left,0,side.right,side.bottom)));
            }
            @Override public kotlinx.coroutines.CoroutineScope scope(){return a.account.scope();}
            @Override public void redraw(){if(a.nav.nftList()||a.nav.showing("nft"))a.requestRender();}
        },nftMemory);
        return nftScreen;
    }

    /** «Разлоки токенов», the schedule of one coin and the rows that open them; created with the activity. */
    private UnlocksScreen unlocksScreen;

    /** What is open in it: restored with the screen before the page itself can be made. */
    final UnlockMemory unlockMemory=new UnlockMemory();

    UnlocksScreen unlocks(){
        if(unlocksScreen==null)unlocksScreen=new UnlocksScreen(a,a.kit,new UnlocksHost(){
            @Override public WalletsLook look(){return pageLook();}
            @Override public Set<String> held(){return heldCoins().keySet();}
            @Override public void open(String section){
                a.nav.openOver(section);
                a.render();
            }
            @Override public void browse(String address){
                a.pages.settingsPage().dialogs().openPage(R.string.unlock_source,address);
            }
            @Override public void askNotifications(){a.pages.settingsPage().requestNotifications();}
            @Override public kotlinx.coroutines.CoroutineScope scope(){return a.account.scope();}
            @Override public void redraw(){if(a.nav.unlocks())a.requestRender();}
        },unlockMemory);
        return unlocksScreen;
    }

    /** How much the open portfolio holds of each coin, by its records and its exchanges and wallets; the most first. */
    private Map<String,Double> heldCoins(){
        Map<String,Double> held=new LinkedHashMap<>();
        for(AssetLine line:assets().sorted(PortfolioAnalytics.SORT_SHARE))
            if(line.getCoin()!=null&&line.getQuantity()>0)held.put(line.getCoin(),line.getQuantity());
        return held;
    }

    /** The form that marks coins as staked; created with the activity. */
    private OwnStakeForm ownStakeForm;

    OwnStakeForm ownStakes(){
        if(ownStakeForm==null)ownStakeForm=new OwnStakeForm(a,new OwnStakeHost(){
            @Override public String book(){return a.account.activeBook;}
            @Override public List<Portfolio.Asset> held(){
                List<Portfolio.Asset> held=new ArrayList<>();
                for(String coin:heldCoins().keySet())held.add(a.records.asset(coin));
                return held;
            }
            @Override public Portfolio.Asset asset(String coin){return a.records.asset(coin);}
            @Override public double free(String coin,String but){return staking().free(coin,but);}
            @Override public boolean requireRevealed(){return a.amounts.requireRevealed();}
            @Override public KitDialog.Builder question(){return a.dialogs().question();}
            @Override public void showForm(Dialog dialog){a.dialogs().showForm(dialog);}
            @Override public FormLook formLook(){return a.kit.formLook();}
            @Override public FormMemory forms(){return a.formMemory;}
            @Override public void render(){a.render();}
        });
        return ownStakeForm;
    }

    /** How the pages of the wallets and «Стейкинг» look now. */
    private WalletsLook pageLook(){
        ViewKit kit=a.kit;
        ExchangesColors text=new ExchangesColors(kit.ink,kit.muted,kit.line,kit.positive,
                a.amounts.balancesHidden?kit.muted:kit.negative);
        return new WalletsLook(text,KitColors.from(kit.palette),kit.motion());
    }

    /** «Биржи и кошельки»: the search and the tabs of the exchanges and the wallets; created with the activity. */
    private ConnectionsScreen connectionsScreen;

    /** Its tab and search: restored with the screen before the page itself can be made. */
    final ConnectionsMemory connectionsMemory=new ConnectionsMemory();

    ConnectionsScreen connections(){
        if(connectionsScreen==null){
            connectionsScreen=new ConnectionsScreen(a,a.kit,exchanges(),wallets(),connectionsMemory);
        }
        return connectionsScreen;
    }

    /** The wallets' tabs of «Биржи и кошельки», their pages and rows of the home page; created with the activity. */
    private WalletsScreen walletsScreen;

    WalletsScreen wallets(){
        if(walletsScreen!=null)return walletsScreen;
        walletsScreen=new WalletsScreen(a,new WalletsHost(){
            @Override public boolean amountsHidden(){return a.amounts.balancesHidden;}
            @Override public WalletsLook look(){return pageLook();}
            @Override public ButtonLook buttonLook(boolean main){return a.kit.pageButtonLook(main?1:0);}
            @Override public FormLook formLook(){return a.kit.formLook();}
            @Override public KitDialog.Builder question(){return a.dialogs().question();}
            @Override public void showForm(Dialog dialog){a.dialogs().showForm(dialog);}
            @Override public kotlinx.coroutines.CoroutineScope sessionScope(){return a.account.scope();}
            @Override public void redraw(){
                if("exchanges".equals(a.nav.selectedSection)||a.nav.wallet()!=null||a.nav.connecting()!=null
                        ||a.nav.home()||a.nav.showing("staking"))a.requestRender();
            }
            @Override public FormMemory forms(){return a.formMemory;}
            @Override public OpenPortfolio portfolio(){return new AccountPortfolio(a);}
            @Override public void openWallet(String id){
                String page=PageRoute.wallet(id);
                if(a.nav.wallet()!=null||a.nav.connecting()!=null)a.nav.replace(page);
                else a.nav.openOver(page);
                a.render();
            }
            @Override public void openConnection(Wallet wallet){
                a.nav.openOver(PageRoute.connect(wallet));
                a.render();
            }
            @Override public void back(){
                a.nav.back();
                a.render();
            }
        });
        return walletsScreen;
    }

    /** The top of the home page and the coins' 24-hour moves; created with the activity. */
    private HomeSummary homeSummary;

    HomeSummary homeSummary(){
        if(homeSummary==null)homeSummary=new HomeSummary(a,a.kit,a.motion,new HomeSummary.Host(){
            @Override public boolean amountsHidden(){return a.amounts.balancesHidden;}
            @Override public boolean percentsHidden(){return a.amounts.percentsHidden();}
            @Override public boolean ledgerReady(){return a.services.sync().ready();}
            @Override public PortfolioAnalytics.Snapshot snapshot(){return a.records.shownSnapshot();}
            @Override public AssetList assets(){return HomeGraph.this.assets();}
            @Override public WalletPlace walletsPlace(){
                String book=a.account.activeBook;
                return WalletPlaces.walletsIn(HomeGraph.this.wallets().getShown(),book).isEmpty()
                        ?null:new WalletPlace(book);
            }
            @Override public Map<String,Double> walletsStored(){return a.records.held().getStored();}
            @Override public int atTodaysRate(){return a.records.shownAtTodaysRate();}
            @Override public Map<String,Double> quotes(){return a.records.countedQuotes();}
            @Override public long quoteTime(){return a.models.quotesModel().getTime();}
            @Override public String priceProblem(){return a.services.quoteControls().problem();}
            @Override public Portfolio.Asset asset(String coin){return a.records.asset(coin);}
            @Override public String uid(){return a.account.activeUid;}
            @Override public long now(){return a.services.history().now();}
            @Override public Double priceAt(String coin,long at){return a.services.history().priceAt(coin,at);}
            @Override public PerformanceSeries.Frame portfolioAllTime(){return a.services.history().portfolioAllTime();}
            @Override public HeadingEye eye(){return a.amounts.homeEye();}
            @Override public String bookName() {
                return BooksScreen.name(a, a.account.books, a.account.activeBook);
            }
            @Override public void showBooks(){a.pages.booksScreen().showList();}
            @Override public void toggleTheme(){AuroraTheme.toggle(a);a.look.applyAppearance(true);}
            @Override public void chooseDisplayCurrency(){a.currency.choose();}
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
        if(insightsScreen==null)insightsScreen=new InsightsScreen(a.kit,a.motion,new InsightsScreen.Host(){
            @Override public boolean amountsHidden(){return a.amounts.balancesHidden;}
            @Override public boolean percentsHidden(){return a.amounts.percentsHidden();}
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
                try{return a.records.shownSnapshot();}catch(IllegalArgumentException ex){return null;}
            }
            @Override public double exchangesValue(){
                try{return assets().getHeldValue();}catch(IllegalArgumentException ex){return 0;}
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
            @Override public KitDialog.Builder question(){return a.dialogs().question();}
            @Override public void showForm(Dialog dialog){a.dialogs().showForm(dialog);}
            @Override public FormMemory forms(){return a.formMemory;}
        });
        return otherAssetsScreen;
    }

    /** The asset rows of the home page; created with the activity. */
    private PortfolioRows portfolioRows;

    PortfolioRows portfolioRows(){
        if(portfolioRows==null)portfolioRows=new PortfolioRows(a,a.kit,a.motion,new PortfolioRows.Host(){
            @Override public boolean amountsHidden(){return a.amounts.balancesHidden;}
            @Override public boolean percentsHidden(){return a.amounts.percentsHidden();}
            @Override public boolean ledgerReady(){return a.services.sync().ready();}
            @Override public PortfolioAnalytics.Snapshot snapshot(){return a.records.shownSnapshot();}
            @Override public AssetList assets(){return HomeGraph.this.assets();}
            @Override public PortfolioViewModel model(){return a.models.portfolioModel();}
            @Override public boolean estimated(String coin){return a.records.held().estimates(coin);}
            @Override public Portfolio.Asset asset(String coin){return a.records.asset(coin);}
            @Override public Map<String,Double> quotes(){return a.records.countedQuotes();}
            @Override public BalanceRecorder.AssetHistoryState history(String coin) {
                return a.services.recorder().forAsset(coin);
            }
            @Override public String privateMessage(String message){return a.amounts.privateMessage(message);}
            @Override public RowsList list(){return a.services.frame().rowsList;}
            @Override public void showRows(int count,
                    java.util.function.IntFunction<com.coinfolio.portfolio.ui.kit.DrawnRow> makeRow){
                a.services.frame().showRows(count,makeRow,a.nav.home()?0:a.kit.dp(2));
            }
            @Override public int screen(){return a.services.frame().screens;}
            @Override public boolean scrollIdle(){return a.services.frame().listIdle();}
            @Override public void openAsset(String coin){a.go.openAsset(coin);}
            @Override public void openExchange(String exchange){
                a.nav.open(Holders.page(exchange));
                a.render();
            }
            @Override public KitDialog.Builder question(){return a.dialogs().question();}
            @Override public void render(){a.render();}
        });
        return portfolioRows;
    }

    /**
     * The open portfolio's assets as the home page shows them: its figures (each record at the rate of its day,
     * with the purchases and sales worked out of its exchanges' histories) and what the exchanges and the wallets
     * counted in it held when last read, each coin once: a balance those records account for is not added to them.
     * An exchange connected before exchanges were counted in portfolios is counted in this one from now on. Throws
     * IllegalArgumentException when the figures cannot be calculated.
     */
    AssetList assets(){
        PortfolioAnalytics.Snapshot recorded=a.records.shownSnapshot();
        String book=a.account.activeBook;
        Exchanges.adopt(a,book);
        Tickers tickers=new Tickers(a.records.ownAssets());
        List<ExchangeBalance> held=new java.util.ArrayList<>(Exchanges.heldIn(a,book,a.records.held()));
        WalletsState wallets=wallets().getShown();
        Map<String,Double> stored=a.records.held().getStored();
        held.addAll(WalletRecords.heldIn(wallets,book,stored));
        return AssetList.of(recorded,held,tickers::coin,
                a.models.quotesModel().getRanks(),WalletRecords.away(wallets,book,stored));
    }
}
