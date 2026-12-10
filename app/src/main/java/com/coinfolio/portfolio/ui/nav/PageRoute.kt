package com.coinfolio.portfolio.ui.nav

import com.coinfolio.portfolio.domain.Portfolio

/**
 * A page of the app named by one route, as a navigation graph names its destinations: a section («portfolio»,
 * «analytics», «history», …), a coin's page («coin/bitcoin») or a coin's value history («coin/bitcoin/history»).
 * A coin's page and its history are pages under the portfolio, so their [section] is «portfolio». A coin id is made of
 * `[a-z0-9._-]` only ([Portfolio.validCoinId]), so it needs no escaping in a route.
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

        /** The sections a route can name: the bottom tabs, then the pages under the portfolio. */
        @JvmField
        val SECTIONS = listOf(
            "portfolio", "analytics", "purchases", "settings",
            "history", "today", "insights", "exchanges", "other",
        )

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
            route in SECTIONS -> PageRoute(route)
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
