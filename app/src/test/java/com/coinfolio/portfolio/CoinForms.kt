package com.coinfolio.portfolio

import android.app.Dialog
import android.os.Looper
import androidx.activity.ComponentActivity
import com.coinfolio.portfolio.data.DayPrice
import com.coinfolio.portfolio.data.DayPriceSearch
import com.coinfolio.portfolio.data.DealRateSearch
import com.coinfolio.portfolio.data.DealRates
import com.coinfolio.portfolio.data.PriceSource
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.UserTexts
import java.io.IOException
import java.util.function.BooleanSupplier
import java.util.function.Consumer
import kotlinx.coroutines.test.StandardTestDispatcher
import org.robolectric.Shadows.shadowOf

/**
 * The forms of a coin (OperationForms) as the app shows them on [activity], for tests: those of its balance
 * (showBalanceOperation), the sale (showSale), income (showIncome), the swap for another coin (showSwap) and the
 * purchase (showPurchase). Bitcoin held at [HELD] coins that cost [COST], quoted today at [QUOTE], the coin on screen;
 * the ledger ready, every operation a form writes kept in [saved], every swap in [swaps] and every purchase in
 * [purchases] (no balance is checked: what a form does is tested, not the ledger's rules). The coin a form asks to be
 * chosen is chosen with [pick]. Its dialogs are the app's (AccountDialogs: styled, full screen). The form open is kept
 * in [memory], as the activity keeps it across a recreation, and [reopen] opens it again. The rate of a purchase in
 * another currency is asked of a CoinGecko of the test's own ([rates]), which answers only when the test lets it
 * ([answerRates]): no form reaches the network.
 */
class CoinForms(private val activity: ComponentActivity) {
    /** Each operation written. */
    val saved = mutableListOf<Portfolio.BalanceOperation>()

    /** Each swap written: the purchase of the coin received and the sale of the coin given, under one id. */
    val swaps = mutableListOf<Pair<Portfolio.Purchase, Portfolio.BalanceOperation>>()

    /** Each purchase written. */
    val purchases = mutableListOf<Portfolio.Purchase>()

    /** The purchases the portfolio holds, as the ledger has them: none unless a test puts them here. */
    val ledger = mutableListOf<Portfolio.Purchase>()

    /** The operations the portfolio holds, as the ledger has them: none unless a test puts them here. */
    val ledgerOperations = mutableListOf<Portfolio.BalanceOperation>()

    /** The id of each purchase, operation and swap deleted, in turn: «purchase buy1», «operation fee1», «swap …». */
    val deleted = mutableListOf<String>()

    /** The open form and what is typed in it, as the activity keeps them across a recreation. */
    val memory = FormMemory()

    /** The rates CoinGecko has, by «currency day» («EUR 2026-03-15»): USD for one unit; none for any other. */
    val rates = mutableMapOf<String, Double>()

    /** Each rate CoinGecko was asked for, as «currency day», in turn (asked when it answers: [answerRates]). */
    val ratesAsked = mutableListOf<String>()

    /** The closes the price sources have, by «coin day» («ethereum 2026-05-20»): USD for one coin; none for others. */
    val closes = mutableMapOf<String, Double>()

    /** Each close asked for, as «coin day», in turn (asked when the sources answer: [answerRates]). */
    val closesAsked = mutableListOf<String>()

    /** Today's quotes the portfolio has, by coin: Bitcoin's at [QUOTE] unless a test puts others here. */
    val quotes = mutableMapOf(COIN to QUOTE)

    /** Where CoinGecko is asked for a rate: it answers only when the test lets it ([answerRates]). */
    private val coinGecko = StandardTestDispatcher()

    /** The open account, whose work the rates asked for are; [AccountSession.next] would cancel it. */
    private val account = AccountSession(activity) { null }

    init {
        AppContainer.of(activity).replaceDealRates(
            DealRateSearch({ currency, day ->
                val asked = "$currency $day"
                ratesAsked += asked
                val usd = rates[asked] ?: throw IOException(UserTexts.get(R.string.deal_rate_unknown, currency))
                DealRates.Rate(usd, day, PriceSource.COINGECKO)
            }, coinGecko),
        )
        AppContainer.of(activity).replaceDayPrices(
            DayPriceSearch({ coin, day ->
                val asked = "$coin $day"
                closesAsked += asked
                DayPrice(closes[asked] ?: throw IOException("No close of $asked"), day)
            }, coinGecko),
        )
    }

    /** CoinGecko answers every rate, and the price sources every close, asked for so far, and the forms hear it. */
    fun answerRates() {
        coinGecko.scheduler.runCurrent()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Whom to tell of the coin chosen, as the coin picker a form opened tells it ([pick]); null when none is open. */
    private var choosing: Consumer<Portfolio.Asset>? = null

    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))

    // No logos: the coin's sign shows its letter, as before a logo comes (a logo fetched would come at any time).
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity).apply { close() }) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val dialogs = AccountDialogs(activity, kit, motion) { false }

    private val forms = OperationForms(activity, kit, object : OperationForms.Host {
        override fun amountsHidden() = false
        override fun requireRevealed() = true
        override fun requireLedgerReady() = true
        override fun signedIn() = true
        override fun session() = BooleanSupplier { true }
        override fun sessionScope() = account.scope()
        override fun asset(coin: String): Portfolio.Asset = Portfolio.asset(coin)
        override fun holding(coin: String) = if (coin == COIN) Portfolio.Holding(COIN, HELD, COST) else null
        override fun quote(coin: String): Double? = quotes[coin]
        override fun selectedCoin() = COIN
        override fun purchases(): List<Portfolio.Purchase> = ledger
        override fun operations(): List<Portfolio.BalanceOperation> = ledgerOperations
        override fun checkBalances(
            purchases: List<Portfolio.Purchase>,
            operations: List<Portfolio.BalanceOperation>,
        ) = Unit

        override fun savePurchase(purchase: Portfolio.Purchase) {
            purchases += purchase
        }

        override fun deletePurchase(id: String) {
            deleted += "purchase $id"
        }

        override fun saveOperation(operation: Portfolio.BalanceOperation) {
            saved += operation
        }

        override fun deleteOperation(id: String) {
            deleted += "operation $id"
        }

        override fun saveSwap(`in`: Portfolio.Purchase, out: Portfolio.BalanceOperation) {
            swaps += `in` to out
        }
        override fun deleteSwap(id: String) {
            deleted += "swap $id"
        }
        override fun chooseAsset(picked: Consumer<Portfolio.Asset>) {
            choosing = picked
        }
        override fun question(): KitDialog.Builder = dialogs.question()
        override fun showForm(dialog: Dialog) = dialogs.showForm(dialog)
        override fun show(dialog: Dialog) = dialogs.show(dialog)
        override fun toast(message: String) = Unit
        override fun forms() = memory
    })

    /** Shows the form of [existing] (null: a new fee if [fee], else the actual balance) of Bitcoin. */
    fun show(existing: Portfolio.BalanceOperation?, fee: Boolean) = forms.showBalanceOperation(existing, COIN, fee)

    /** Shows the form of the sale [existing] (null: a new sale) of Bitcoin. */
    fun sale(existing: Portfolio.BalanceOperation?) = forms.showSale(existing, COIN)

    /** Shows the form of the income [existing] (null: a new income) of Bitcoin. */
    fun income(existing: Portfolio.BalanceOperation?) = forms.showIncome(existing, COIN)

    /** Shows the form of a swap of Bitcoin for another coin. */
    fun swap() = forms.showSwap(COIN)

    /** Shows the form of the purchase [existing] (null: a new purchase of Bitcoin, the coin on screen). */
    fun purchase(existing: Portfolio.Purchase?) = forms.showPurchase(existing)

    /**
     * Shows what can be done with the purchase [purchase] («Изменить покупку», «Удалить покупку»;
     * a swap's: «Обмен»).
     */
    fun purchaseActions(purchase: Portfolio.Purchase) = forms.purchaseActions(purchase)

    /** Shows what can be done with the operation [operation] («Изменить операцию», «Удалить операцию»). */
    fun operationActions(operation: Portfolio.BalanceOperation) = forms.operationActions(operation)

    /** Opens the form kept in [memory] before a recreation again, as the activity does once the ledger is ready. */
    fun reopen() = memory.reopen(forms::reopen)

    /** Whether a form asked for a coin to be chosen (the coin picker open) and none has been yet. */
    val choosingCoin: Boolean get() = choosing != null

    /** The coin [id] chosen in the coin picker a form opened: the form is told of it. */
    fun pick(id: String) {
        val told = checkNotNull(choosing) { "No coin is being chosen" }
        choosing = null
        told.accept(Portfolio.asset(id))
    }

    /** The app in [theme], as Appearance hands the palette to the kit. */
    fun theme(theme: String) {
        AuroraTheme.setMode(activity, theme)
        kit.setPalette(AuroraTheme.palette(activity))
    }

    /** The theme changed under the forms on screen: they take its colours, as the app has them do. */
    fun restyle() = dialogs.restyle()

    /** Closes every form and dialog shown. */
    fun dismissAll() = dialogs.dismissAll()

    companion object {
        const val COIN = "bitcoin"
        const val HELD = 0.5
        const val COST = 20_000.0
        const val QUOTE = 60_000.0

        /** A fee written before: 0.001 BTC on 15 March 2026, for the network. */
        val FEE = Portfolio.BalanceOperation("fee1", COIN, "fee", -0.001, "2026-03-15", "сеть")

        /** An adjustment written before: +0.01 BTC on 15 March 2026, after a check. */
        val ADJUSTMENT = Portfolio.BalanceOperation("adj1", COIN, "adjustment", 0.01, "2026-03-15", "сверка")

        /** A sale written before: 0.1 BTC at $50,000 on 15 March 2026, $4,990 received, on Binance. */
        val SALE = Portfolio.BalanceOperation.sale("sale1", COIN, 0.1, 50_000.0, 4_990.0, "2026-03-15", "Binance")

        /** Income written before: 0.02 BTC on 15 March 2026 at $50,000 (worth $1,000), from Earn. */
        val INCOME = Portfolio.BalanceOperation.income("inc1", COIN, 0.02, 50_000.0, 1_000.0, "2026-03-15", "Earn")

        /** A purchase written before: 0.1 BTC on 15 March 2026 at $50,000, $5,010 paid with the fees. */
        val PURCHASE = Portfolio.Purchase("buy1", COIN, 0.1, 50_000.0, "2026-03-15", 5_010.0)
    }
}
