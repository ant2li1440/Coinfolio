package com.coinfolio.portfolio

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.annotation.VisibleForTesting
import com.coinfolio.portfolio.data.AccountDeletion
import com.coinfolio.portfolio.data.AppLock
import com.coinfolio.portfolio.data.AuthGateway
import com.coinfolio.portfolio.data.BackupFiles
import com.coinfolio.portfolio.data.CoinSearch
import com.coinfolio.portfolio.data.CrashReports
import com.coinfolio.portfolio.data.CredentialGoogleAccounts
import com.coinfolio.portfolio.data.DayPriceSearch
import com.coinfolio.portfolio.data.DealRateSearch
import com.coinfolio.portfolio.data.ExchangeRepository
import com.coinfolio.portfolio.data.FirebaseAuthGateway
import com.coinfolio.portfolio.data.FirebaseCrashReports
import com.coinfolio.portfolio.data.FirebaseUsageStats
import com.coinfolio.portfolio.data.FxHistory
import com.coinfolio.portfolio.data.GoogleAccounts
import com.coinfolio.portfolio.data.HeldRecordsRepository
import com.coinfolio.portfolio.data.LiveQuoteSources
import com.coinfolio.portfolio.data.OwnStakeBook
import com.coinfolio.portfolio.data.PhoneKey
import com.coinfolio.portfolio.data.PreferenceText
import com.coinfolio.portfolio.data.PriceChain
import com.coinfolio.portfolio.data.PriceProvider
import com.coinfolio.portfolio.data.QuoteSources
import com.coinfolio.portfolio.data.QuotesRepository
import com.coinfolio.portfolio.data.RewardBook
import com.coinfolio.portfolio.data.SealedText
import com.coinfolio.portfolio.data.SettingsRepository
import com.coinfolio.portfolio.data.SignInLinkAddress
import com.coinfolio.portfolio.data.SignInLinkEmail
import com.coinfolio.portfolio.data.StoredSignInLinkEmail
import com.coinfolio.portfolio.data.UsageLog
import com.coinfolio.portfolio.data.UsageStats
import com.coinfolio.portfolio.data.alerts.AlertBook
import com.coinfolio.portfolio.data.imports.ColumnMemory
import com.coinfolio.portfolio.data.imports.ImportPrices
import com.coinfolio.portfolio.data.nft.HttpPictureWeb
import com.coinfolio.portfolio.data.nft.NftBook
import com.coinfolio.portfolio.data.nft.NftPictures
import com.coinfolio.portfolio.data.nft.NftReader
import com.coinfolio.portfolio.data.nft.NftSource
import com.coinfolio.portfolio.data.nft.PictureFiles
import com.coinfolio.portfolio.data.nft.PictureWeb
import com.coinfolio.portfolio.data.unlocks.UnlockBook
import com.coinfolio.portfolio.data.unlocks.UnlockSources
import com.coinfolio.portfolio.data.wallets.AddressReader
import com.coinfolio.portfolio.data.wallets.AddressSource
import com.coinfolio.portfolio.data.wallets.HttpWalletTransport
import com.coinfolio.portfolio.data.wallets.PatientTransport
import com.coinfolio.portfolio.data.wallets.TokenCatalogue
import com.coinfolio.portfolio.data.wallets.WalletBook
import com.coinfolio.portfolio.data.wallets.WalletHistories
import com.coinfolio.portfolio.data.wallets.WalletPricing
import com.coinfolio.portfolio.data.wallets.WalletRepository
import com.coinfolio.portfolio.data.wallets.connect.AppCard
import com.coinfolio.portfolio.data.wallets.connect.SocketLine
import com.coinfolio.portfolio.data.wallets.connect.TonBridge
import com.coinfolio.portfolio.data.wallets.connect.WalletConnector
import com.coinfolio.portfolio.data.wallets.connect.WalletRelay
import com.coinfolio.portfolio.data.wallets.connect.WalletServers
import com.coinfolio.portfolio.data.wallets.moves.MoveReader
import com.coinfolio.portfolio.data.wallets.moves.MoveTeller
import com.coinfolio.portfolio.data.wallets.moves.SilentTeller
import com.coinfolio.portfolio.data.wallets.moves.WalletMoves
import com.coinfolio.portfolio.data.wallets.ownIn
import com.google.firebase.auth.FirebaseAuth
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asExecutor

/**
 * The app's shared objects, created once per process and handed to screens and workers.
 * Kept by hand instead of a DI framework while the app is small.
 */
@Suppress("TooManyFunctions") // each but one is a test's way to replace one shared object; that one builds two alike
class AppContainer(context: Context) {
    private val app = context.applicationContext

    val settings: SettingsRepository by lazy { SettingsRepository(app, { crashReports }, { usageStats }) }

    /** The lock of the app: one for the process, so the app opened once is open for all its screens. */
    val appLock: AppLock by lazy { AppLock.of(app) }

    /** Asks the phone, over a screen of the app, whether its owner is there. */
    var ownerCheck: (ComponentActivity) -> OwnerCheck = { PhoneOwnerCheck(it) }
        private set

    /** Tests, where no phone can tell its owner, put an answer of their own here. */
    @VisibleForTesting fun replaceOwnerCheck(check: (ComponentActivity) -> OwnerCheck) { ownerCheck = check }

    private val firebaseCrashReports: CrashReports by lazy { FirebaseCrashReports(app) }
    private var crashReportsOverride: CrashReports? = null

    /** Where crash reports go once the user agrees in the settings: Firebase Crashlytics. */
    val crashReports: CrashReports get() = crashReportsOverride ?: firebaseCrashReports

    /** The unit tests' app puts a stand-in here before the app tells it the settings' choice. */
    @VisibleForTesting fun replaceCrashReports(reports: CrashReports) { crashReportsOverride = reports }

    private val firebaseUsageStats: UsageStats by lazy { FirebaseUsageStats(app) }
    private var usageStatsOverride: UsageStats? = null

    /** Where statistics of the app's use go once the user agrees in the settings: Google Analytics for Firebase. */
    val usageStats: UsageStats get() = usageStatsOverride ?: firebaseUsageStats

    /** The unit tests' app puts a stand-in here before the app tells it the settings' choice. */
    @VisibleForTesting fun replaceUsageStats(stats: UsageStats) { usageStatsOverride = stats }

    /** What the screens tell about the app's use: nothing until the user agrees. */
    val usage: UsageLog by lazy { UsageLog({ usageStats }) { settings.usageStatsOn() } }

    /** Work that must finish even when the screen that started it is closed; answers on the main thread. */
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /**
     * Local balance history (BalanceHistoryStore, HistoryQuoteStore): loads and writes in one queue,
     * one at a time and in order, in [scope], so a write is never cut short by leaving a screen.
     */
    val historyDisk: SerialWork = SerialWork.io()

    private val liveFiles: BackupFiles by lazy { BackupFiles(app.contentResolver) }
    private var filesOverride: BackupFiles? = null

    /** The user's JSON and Excel copies, read and written off the main thread. */
    val files: BackupFiles get() = filesOverride ?: liveFiles

    /** Tests that decide when the disk answers put their own copies here. */
    @VisibleForTesting fun replaceFiles(files: BackupFiles) { filesOverride = files }

    private val liveExchanges: ExchangeRepository by lazy { ExchangeRepository(app) }
    private var exchangesOverride: ExchangeRepository? = null

    /** Binance and OKX keys and balances. */
    val exchanges: ExchangeRepository get() = exchangesOverride ?: liveExchanges

    /** Tests that must not reach the exchanges put a fake here before the screen asks for it. */
    @VisibleForTesting fun replaceExchanges(repository: ExchangeRepository) { exchangesOverride = repository }

    private val liveHeldRecords: HeldRecordsRepository by lazy { HeldRecordsRepository(app, wallets = wallets::ownIn) }
    private var heldRecordsOverride: HeldRecordsRepository? = null

    /** What the exchanges counted in the open portfolio add to its records, worked out of their histories. */
    val heldRecords: HeldRecordsRepository get() = heldRecordsOverride ?: liveHeldRecords

    /** Tests that must not leave the main thread or look prices up put theirs here before a session starts. */
    @VisibleForTesting fun replaceHeldRecords(repository: HeldRecordsRepository) { heldRecordsOverride = repository }

    private val liveCoinSearch: CoinSearch by lazy { CoinSearch() }
    private var coinSearchOverride: CoinSearch? = null

    /** Coin search of the add-coin dialog. */
    val coinSearch: CoinSearch get() = coinSearchOverride ?: liveCoinSearch

    /** Tests that must not reach CoinGecko put a fake here before the dialog searches. */
    @VisibleForTesting fun replaceCoinSearch(search: CoinSearch) { coinSearchOverride = search }

    private val liveDealRates: DealRateSearch by lazy { DealRateSearch() }
    private var dealRatesOverride: DealRateSearch? = null

    /** The rate the purchase form fills in for a purchase in another currency. */
    val dealRates: DealRateSearch get() = dealRatesOverride ?: liveDealRates

    /** Tests that must not reach CoinGecko put a fake here before the purchase form asks for a rate. */
    @VisibleForTesting fun replaceDealRates(search: DealRateSearch) { dealRatesOverride = search }

    private val liveDayPrices: DayPriceSearch by lazy { DayPriceSearch() }
    private var dayPricesOverride: DayPriceSearch? = null

    /** The price the swap form fills in for the coin received on the day of the swap. */
    val dayPrices: DayPriceSearch get() = dayPricesOverride ?: liveDayPrices

    /** Tests that must not reach the network put a fake here before the swap form asks for a price. */
    @VisibleForTesting fun replaceDayPrices(search: DayPriceSearch) { dayPricesOverride = search }

    private val liveFxHistory: FxHistory by lazy { FxHistory(File(app.cacheDir, "fx-rates")) }
    private var fxHistoryOverride: FxHistory? = null

    /**
     * The daily rates of the display currency (Frankfurter), for amounts at the rates of their days. In the cache:
     * public data, fetched again when the system clears it.
     */
    val fxHistory: FxHistory get() = fxHistoryOverride ?: liveFxHistory

    /** The unit tests' app puts one without the network here; a test may put its own rates. */
    @VisibleForTesting fun replaceFxHistory(history: FxHistory) { fxHistoryOverride = history }

    private var logoWebOverride: LogoWeb? = null

    /** Where the addresses of the coins' logos are asked: CoinGecko. */
    val logoWeb: LogoWeb get() = logoWebOverride ?: LiveLogoWeb

    /** The unit tests' app puts one without the network here; a test may put its own answers. */
    @VisibleForTesting fun replaceLogoWeb(web: LogoWeb) { logoWebOverride = web }

    private val liveImportPrices: ImportPrices by lazy { ImportPrices.live() }
    private var importPricesOverride: ImportPrices? = null

    /** The USD prices of the days a trades file's trades were made; asked for each file, nothing kept. */
    val importPrices: ImportPrices get() = importPricesOverride ?: liveImportPrices

    /** Tests that must not reach the network put prices of their own here before a trades file is read. */
    @VisibleForTesting fun replaceImportPrices(prices: ImportPrices) { importPricesOverride = prices }

    /** The columns the user said trades files hold, for the next file named the same; on this device only. */
    val tradeColumns: ColumnMemory by lazy { ColumnMemory(PreferenceText(app, "trade_import", "columns")) }

    /** The public addresses followed on this phone and what they showed; forgotten when another account signs in. */
    val wallets: WalletBook by lazy {
        val book = SealedText(PreferenceText(app, WALLETS, "book")) { SealedText.phoneKey(WALLETS) }
        WalletBook(book, WalletHistories(File(app.filesDir, "wallet-history")))
    }

    /** The coins the user has marked as staked; kept encrypted on this phone, forgotten with the account. */
    val ownStakes: OwnStakeBook by lazy {
        OwnStakeBook(SealedText(PreferenceText(app, STAKES, "book")) { SealedText.phoneKey(STAKES) })
    }

    private val liveRewards: RewardBook by lazy { RewardBook.live(app) }
    private var rewardsOverride: RewardBook? = null

    /** What the earn products of the exchanges brought lately, in memory; forgotten with the account. */
    val rewards: RewardBook get() = rewardsOverride ?: liveRewards

    /** Tests that must not reach the exchanges put a fake here before the page asks for the rewards. */
    @VisibleForTesting fun replaceRewards(book: RewardBook) { rewardsOverride = book }

    /** Forgets the marked coins and destroys the key they were encrypted with. */
    fun forgetOwnStakes() {
        ownStakes.forgetAll()
        runCatching { PhoneKey(STAKES).forget() }
    }

    /**
     * Destroys the key the addresses and the connection were encrypted with, once both are forgotten: a copy of the
     * app's files made before says nothing to anybody. The next address followed makes a new one.
     */
    fun forgetWalletsKey() {
        runCatching { PhoneKey(WALLETS).forget() }
    }

    /** Asks the wallets' apps for public addresses; the connection under way is kept encrypted, like the addresses. */
    val walletConnector: WalletConnector get() = walletConnectorOverride ?: liveWalletConnector
    private val liveWalletConnector: WalletConnector by lazy {
        val app = BuildConfig.APPLICATION_ID
        val relay = BuildConfig.WALLETCONNECT_PROJECT_ID.takeIf { it.isNotEmpty() }
            ?.let { project -> WalletRelay(WalletRelay.LIVE, project, app) { url -> SocketLine(url) } }
        walletConnector(Dispatchers.IO, WalletServers(relay) { url -> TonBridge(url, HttpWalletTransport()) })
    }
    private var walletConnectorOverride: WalletConnector? = null

    /** What the camera is asked to read and what it read. */
    internal val addressScan = AddressScan()

    /** The camera that wallets' QR codes are read with; tests, which have none, put one of their own here. */
    @set:VisibleForTesting
    internal var codeCamera: CodeCamera = PhoneCamera

    /** Tests that must not reach the servers the wallets answer at put [servers] of their own here. */
    @VisibleForTesting
    fun replaceWalletServers(io: CoroutineDispatcher, servers: WalletServers) {
        walletConnectorOverride = walletConnector(io, servers)
    }

    private fun walletConnector(io: CoroutineDispatcher, servers: WalletServers) =
        WalletConnector(
            SealedText(PreferenceText(app, WALLETS, "connection")) { SealedText.phoneKey(WALLETS) },
            AppCard(
                "Capitaro",
                "Crypto portfolio tracker, read only",
                WALLET_SITE,
                WALLET_SITE + "icon.png",
                WALLET_SITE + "tonconnect-manifest.json",
            ),
            io,
            servers = servers,
        )

    /** The price and portfolio alerts set on this phone (checked by [PriceAlertWork]); forgotten with the account. */
    val alerts: AlertBook by lazy { AlertBook(PreferenceText(app, ALERTS, "book")) }

    /** The tokens looked for at the followed addresses, from the app's own list; read when an address first is. */
    val tokenCatalogue: TokenCatalogue by lazy {
        TokenCatalogue { app.assets.open("wallet_tokens.txt").bufferedReader().use { it.readText() } }
    }

    private val liveWalletRepository: WalletRepository by lazy {
        val nodes = PatientTransport(HttpWalletTransport())
        val reader = AddressReader(nodes, tokenCatalogue, threads = Dispatchers.IO.asExecutor())
        walletRepository(reader::read, { ids -> PriceChain.ask(currentQuoteSources.providers, ids) }, Dispatchers.IO)
    }
    private var walletRepositoryOverride: WalletRepository? = null

    /**
     * The followed addresses with their refresh: each network's public node is asked straight from the phone, and the
     * coins' prices come from the providers the portfolio's prices come from.
     */
    val walletRepository: WalletRepository get() = walletRepositoryOverride ?: liveWalletRepository

    private val liveWalletMoves: WalletMoves by lazy {
        // Patience of its own: a service that will not tell transactions now may still be asked for the balances.
        walletMoves(MoveReader(PatientTransport(HttpWalletTransport()), tokenCatalogue), Dispatchers.IO)
    }
    private var walletMovesOverride: WalletMoves? = null

    /** The last transfers of the followed addresses, asked of the same public nodes. */
    val walletMoves: WalletMoves get() = walletMovesOverride ?: liveWalletMoves

    private val liveUnlocks: UnlockBook by lazy {
        unlocks(LiveUnlocks(app) { currentQuoteSources }, Dispatchers.IO, System::currentTimeMillis)
    }
    private var unlocksOverride: UnlockBook? = null

    /** The published schedules of tokens to be unlocked, the same for everybody. */
    val unlocks: UnlockBook get() = unlocksOverride ?: liveUnlocks

    private fun unlocks(sources: UnlockSources, io: CoroutineDispatcher, clock: () -> Long) =
        UnlockBook(sources, File(app.filesDir, "unlocks.json"), io, clock)

    /** Tests that must not reach the site or CoinGecko put [sources] and a [clock] of their own here. */
    @VisibleForTesting
    fun replaceUnlocks(sources: UnlockSources, io: CoroutineDispatcher, clock: () -> Long) {
        unlocksOverride = unlocks(sources, io, clock)
    }

    private val liveNfts: NftBook by lazy {
        nfts(NftReader(PatientTransport(HttpWalletTransport(maxBytes = NftReader.ANSWER_BYTES))), Dispatchers.IO)
    }
    private var nftsOverride: NftBook? = null

    /** The collectibles of the followed addresses, in memory; where the user wants them shown is kept encrypted. */
    val nfts: NftBook get() = nftsOverride ?: liveNfts

    private fun nfts(source: NftSource, io: CoroutineDispatcher) =
        NftBook(source, SealedText(PreferenceText(app, WALLETS, "nfts")) { SealedText.phoneKey(WALLETS) }, io)

    private val livePictures: NftPictures by lazy { nftPictures(HttpPictureWeb, Dispatchers.IO) }
    private var picturesOverride: NftPictures? = null

    /** The collectibles' pictures, asked of the hosts of [HttpPictureWeb] alone. */
    val nftPictures: NftPictures get() = picturesOverride ?: livePictures

    private fun nftPictures(web: PictureWeb, io: CoroutineDispatcher) =
        NftPictures(web, PictureFiles(File(app.cacheDir, "nft-pictures")), io)

    /** Tests that must not reach the networks: [source] tells the collectibles and [web] their pictures, on [io]. */
    @VisibleForTesting
    fun replaceNfts(source: NftSource, web: PictureWeb, io: CoroutineDispatcher) {
        nftsOverride = nfts(source, io)
        picturesOverride = nftPictures(web, io)
    }

    private fun walletMoves(teller: MoveTeller, io: CoroutineDispatcher) =
        WalletMoves(teller, wallets.histories, tokenCatalogue::coin, io)

    /**
     * Tests that must not reach the nodes or the price providers: the followed addresses, as this phone keeps them,
     * are read by [source] and priced by [pricing], on [io]; [moves] tells their last transfers, or nobody does.
     */
    @VisibleForTesting
    fun replaceWalletNetwork(
        source: AddressSource,
        pricing: WalletPricing,
        io: CoroutineDispatcher,
        moves: MoveTeller = SilentTeller,
    ) {
        walletRepositoryOverride = walletRepository(source, pricing, io)
        walletMovesOverride = walletMoves(moves, io)
    }

    private fun walletRepository(source: AddressSource, pricing: WalletPricing, io: CoroutineDispatcher) =
        WalletRepository(wallets, PreferenceText(app, WALLETS, "prices"), source, pricing, io = io)

    @Volatile private var quoteSources: QuoteSources = LiveQuoteSources

    /** Asks whichever sources are current at each refresh, so a test can swap them at any time. */
    private val currentQuoteSources = object : QuoteSources {
        override val providers: List<PriceProvider> get() = quoteSources.providers
        override fun fiatRates() = quoteSources.fiatRates()
    }

    val quotes: QuotesRepository by lazy { QuotesRepository(app, currentQuoteSources) }

    /** The price providers in the order the app asks them; WorkManager's refresh asks the same ones. */
    val priceProviders: List<PriceProvider> get() = currentQuoteSources.providers

    /** Tests that must not reach CoinGecko or the exchanges put fakes here; the next refresh uses them. */
    @VisibleForTesting fun replaceQuoteSources(sources: QuoteSources) { quoteSources = sources }

    /** Where a sign-in link sent by email leads: the project's Hosting domain, as the manifest's signInLinkHost. */
    val signInLinkAddress: SignInLinkAddress by lazy {
        SignInLinkAddress("${app.getString(R.string.project_id)}.firebaseapp.com", app.packageName)
    }

    private val firebaseAuth: AuthGateway by lazy {
        FirebaseAuthGateway({ FirebaseAuth.getInstance() }, signInLinkAddress)
    }
    private var authOverride: AuthGateway? = null

    /** Firebase is reached only when a sign-in starts. */
    val auth: AuthGateway get() = authOverride ?: firebaseAuth

    /** Tests that must not reach Firebase put a fake here before the screen asks for it. */
    @VisibleForTesting fun replaceAuth(gateway: AuthGateway) { authOverride = gateway }

    private val liveAccountDeletion: AccountDeletion by lazy { AccountDeletion.live(app) }
    private var accountDeletionOverride: AccountDeletion? = null

    /** Deleting the account: Firebase is reached only when a deletion starts. */
    val accountDeletion: AccountDeletion get() = accountDeletionOverride ?: liveAccountDeletion

    /** Tests put a deletion over fakes here, so nothing is deleted and the test's process is not wiped. */
    @VisibleForTesting fun replaceAccountDeletion(deletion: AccountDeletion) { accountDeletionOverride = deletion }

    private val credentialAccounts: GoogleAccounts by lazy {
        CredentialGoogleAccounts(app, app.getString(R.string.default_web_client_id))
    }
    private var accountsOverride: GoogleAccounts? = null

    /** The phone's Google accounts, asked only when a sign-in starts. */
    val googleAccounts: GoogleAccounts get() = accountsOverride ?: credentialAccounts

    /** Tests that must not reach Google put a fake here before the screen asks for it. */
    @VisibleForTesting fun replaceGoogleAccounts(accounts: GoogleAccounts) { accountsOverride = accounts }

    /** The address a sign-in link was last sent to, until the link signs in. */
    val signInLinkEmail: SignInLinkEmail by lazy { StoredSignInLinkEmail(app) }

    companion object {
        /** The preferences file of the followed addresses and their coins' prices, on this phone only. */
        private const val WALLETS = "coinfolio_wallets_v1"
        private const val STAKES = "coinfolio_stakes_v1"

        /** The app's own page (site/): what the wallets show of the app that asks them for an address. */
        private const val WALLET_SITE = "https://ant2li1440.github.io/Coinfolio/"

        /** The preferences file of the alerts, on this phone only. */
        private const val ALERTS = "coinfolio_alerts_v1"

        /** The container of the running process. */
        @JvmStatic fun of(context: Context): AppContainer =
            (context.applicationContext as CoinfolioApplication).container
    }
}
