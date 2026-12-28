package com.coinfolio.portfolio.ui.nav

import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.domain.Portfolio

/**
 * A page of the app named by one route, as a navigation graph names its destinations: a section («portfolio»,
 * «analytics», «history», …), a coin's page («coin/bitcoin») or a coin's value history («coin/bitcoin/history»).
 * A coin's page and its history are pages under the portfolio, so their [section] is «portfolio». A coin id is made of
 * `[a-z0-9._-]` only ([Portfolio.validCoinId]), so it needs no escaping in a route. The page of an exchange is a
 * section of its own («exchange/binance»): the exchanges are a fixed few ([Exchanges.ALL]).
 */
data class PageRoute(
    /** A bottom tab or a page under the portfolio; «portfolio» for a coin's page and its history. */
    val section: String,
    /** The coin whose page is on display, or null. */
    val coin: String? = null,
    /** The coin whose value history is on display, or null. */
    val historyCoin: String? = null,
) {
    /** The route as text. */
    val route: String
        get() = when {
            historyCoin != null -> COIN_PREFIX + historyCoin + HISTORY_SUFFIX
            coin != null -> COIN_PREFIX + coin
            else -> section
        }

    companion object {
        /** A coin's page, with the coin as the route's argument, as a navigation graph declares it. */
        const val COIN = "coin/{coin}"

        /** A coin's value history, with the coin as the route's argument. */
        const val COIN_HISTORY = "coin/{coin}/history"

        /** The argument of [COIN] and [COIN_HISTORY]: the coin's id. */
        const val COIN_ARGUMENT = "coin"

        /** The home page: the first page of the app, under every page but the sign-in page. */
        const val START = "portfolio"

        /** The sign-in page: not a section, and alone, as no page is under it or over it. */
        const val SIGN_IN = "signin"

        private const val EXCHANGE_PREFIX = "exchange/"

        /** The pages of the exchanges, one each: what each holds. */
        private val EXCHANGE_PAGES = Exchanges.ALL.map { EXCHANGE_PREFIX + it }

        private const val CONNECT_PREFIX = "connect/"

        /** The pages that connect a wallet, one for each kind of wallet. */
        private val CONNECT_PAGES = Wallet.entries.map { CONNECT_PREFIX + it.id }

        /** The argument of a connected wallet's route: the wallet's id in the book, a number. */
        const val WALLET_ARGUMENT = "wallet"

        /** The route pattern of a connected wallet's page. */
        const val WALLET = "wallet/{$WALLET_ARGUMENT}"

        private const val WALLET_PREFIX = "wallet/"

        /**
         * The sections a route can name: the bottom tabs, the pages under the portfolio («exchanges» is where
         * exchanges and wallets are connected), then the page of each exchange and the page that connects each kind of
         * wallet. The page of a connected wallet is a section too, with a route of its own pattern ([WALLET]).
         */
        @JvmField
        val SECTIONS = listOf(
            "portfolio", "analytics", "purchases", "settings",
            "history", "today", "insights", "exchanges", "other", "staking", "rewards", "security",
            "nfts", "nfts_apart", "nft", "unlocks", "unlock", "sections",
        ) + EXCHANGE_PAGES + CONNECT_PAGES

        /** The section that is the page of [exchange] (binance: «exchange/binance»). */
        @JvmStatic
        fun exchange(exchange: String): String = EXCHANGE_PREFIX + exchange

        /** The exchange whose page [section] is; null for any other section. */
        @JvmStatic
        fun exchangeOf(section: String?): String? =
            section?.takeIf { it in EXCHANGE_PAGES }?.removePrefix(EXCHANGE_PREFIX)

        /** The section that is the page of the connected wallet [id]: «wallet/3». */
        @JvmStatic
        fun wallet(id: String): String = WALLET_PREFIX + id

        /** The connected wallet whose page [section] is; null for any other section. */
        @JvmStatic
        fun walletOf(section: String?): String? = section?.takeIf { it.startsWith(WALLET_PREFIX) }
            ?.removePrefix(WALLET_PREFIX)?.takeIf { id -> id.isNotEmpty() && id.all { it in '0'..'9' } }

        /** The section that is the page that connects a wallet of [wallet]'s kind: «connect/metamask». */
        @JvmStatic
        fun connect(wallet: Wallet): String = CONNECT_PREFIX + wallet.id

        /** The kind of wallet that the page [section] connects; null for any other section. */
        @JvmStatic
        fun connectOf(section: String?): Wallet? =
            section?.takeIf { it in CONNECT_PAGES }?.let { Wallet.of(it.removePrefix(CONNECT_PREFIX)) }

        private const val COIN_PREFIX = "coin/"
        private const val HISTORY_SUFFIX = "/history"

        /**
         * The route of what is on display: the value history of [historyCoin], else the page of [coin], else
         * [section].
         */
        @JvmStatic
        fun of(section: String?, coin: String?, historyCoin: String?): String = when {
            historyCoin != null -> PageRoute("portfolio", historyCoin = historyCoin).route
            coin != null -> PageRoute("portfolio", coin = coin).route
            else -> section.orEmpty()
        }

        /**
         * The routes of the pages under [route], the page itself last, as Back goes through them: a section is over the
         * home page, a coin's page too, and a coin's value history over its page. A route that names no page is drawn
         * where the home page is ([START]).
         */
        @JvmStatic
        fun stack(route: String): List<String> {
            if (route == SIGN_IN) return listOf(SIGN_IN)
            val page = parse(route)
            return when {
                page == null || route == START -> listOf(START)
                page.historyCoin != null -> listOf(START, PageRoute(START, coin = page.historyCoin).route, route)
                else -> listOf(START, route)
            }
        }

        /** The page [route] names; null for a route that names no page of the app (or a coin id that is not valid). */
        @JvmStatic
        fun parse(route: String?): PageRoute? = when {
            route == null -> null
            route in SECTIONS || walletOf(route) != null -> PageRoute(route)
            route.startsWith(COIN_PREFIX) -> coinPage(route.removePrefix(COIN_PREFIX))
            else -> null
        }

        /** The coin's page or value history that [rest], a route after «coin/», names; null for an id not valid. */
        private fun coinPage(rest: String): PageRoute? {
            val history = rest.endsWith(HISTORY_SUFFIX)
            val coin = if (history) rest.removeSuffix(HISTORY_SUFFIX) else rest
            return when {
                !Portfolio.validCoinId(coin) -> null
                history -> PageRoute("portfolio", historyCoin = coin)
                else -> PageRoute("portfolio", coin = coin)
            }
        }
    }
}

/** Which sections are on display again after the screen was made anew (Navigator.restore). */
object PageReturn {
    /** The sections that show all they have to show once the screen is made again. */
    private val ALWAYS =
        setOf(PageRoute.START, "analytics", "purchases", "settings", "history", "exchanges", "security") +
            setOf("staking", "rewards", "unlocks", "unlock", "sections")

    /**
     * Whether [section] is on display again: the phone turned, or the system ended the app while a wallet's app was
     * open over it.
     */
    @JvmStatic
    fun to(section: String?): Boolean = section in ALWAYS || PageRoute.exchangeOf(section) != null ||
        PageRoute.connectOf(section) != null || PageRoute.walletOf(section) != null ||
        coin(section) != null

    /** The coin whose page [route] is («coin/bitcoin»), as a page under another one is kept; null for any other. */
    @JvmStatic
    fun coin(route: String?): String? = PageRoute.parse(route)?.coin
}
