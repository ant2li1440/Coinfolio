package com.coinfolio.portfolio

import android.app.Activity
import androidx.annotation.StringRes
import com.coinfolio.portfolio.data.wallets.WalletGroup
import com.coinfolio.portfolio.ui.exchanges.foundHeading
import com.coinfolio.portfolio.ui.kit.ChangingParts
import com.coinfolio.portfolio.ui.kit.KitFieldState
import com.coinfolio.portfolio.ui.kit.KitFieldWords
import com.coinfolio.portfolio.ui.kit.KitKeyboard
import com.coinfolio.portfolio.ui.kit.PagePart
import java.util.function.Consumer

/**
 * «Биржи и кошельки» (in the settings) under its heading: a search, and under it three tabs of which one is shown, the
 * exchanges (ExchangesScreen), the hardware wallets and the wallet apps (WalletsScreen). Once something is typed in
 * the search, the tabs give way to what it finds in all three, each under its heading: the exchanges and wallets
 * whose name has it, and the wallets with an address whose name or text has it.
 *
 * What is typed changes only what is under the search, so the field keeps its cursor as letters are typed; when the
 * whole page is drawn again (an address was read, an exchange connected) the new field takes the cursor back
 * ([beforeRender], [afterRender]). The tab and the search are in [memory], kept across a recreation of the screen
 * (SavedScreen); the search is emptied when the page is left.
 */
internal class ConnectionsScreen(
    private val activity: Activity,
    private val kit: ViewKit,
    private val exchanges: ExchangesScreen,
    private val wallets: WalletsScreen,
    private val memory: ConnectionsMemory,
) {
    private var search: KitFieldState? = null
    private val under = ChangingParts()

    /** Whether the page was on screen when last drawn, and whether its search had the cursor before this drawing. */
    private var onPage = false
    private var hadCursor = false

    /** The page's [parts] under its heading: the search, then what [shown] gives. Stale addresses are read again. */
    fun addTo(parts: MutableList<PagePart>) {
        wallets.refreshStale()
        val words = KitFieldWords(text(R.string.connections_find_hint), text(R.string.connections_find_said))
        parts.add(kit.fieldPart(text(R.string.connections_find), field(), words, KitKeyboard.TEXT))
        under.show(shown())
        parts.add(under)
    }

    /**
     * The tab of the wallets of [group] is the one shown from now on: an address of it is to be seen there. What is
     * searched for stays: an address marked as another wallet's among what was found is found under that wallet.
     */
    fun show(group: WalletGroup) {
        memory.tab = WalletGroup.entries.indexOf(group) + 1
    }

    /** Before the page is drawn again: whether its search has the cursor. */
    fun beforeRender() {
        hadCursor = onPage && search?.hasCursor == true
    }

    /**
     * After a drawing that [shows] this page or another: the new search field gets the cursor back if the one before
     * had it; a page that was left forgets what was searched for.
     */
    fun afterRender(shows: Boolean) {
        if (shows && hadCursor) search?.takeCursor()
        if (!shows && onPage) memory.query = ""
        onPage = shows
    }

    /** What is under the search: the tabs and the chosen one, or what the search finds once something is typed. */
    private fun shown(): List<PagePart> {
        val query = memory.query.trim()
        if (query.isNotEmpty()) return found(query)
        val tab = memory.tab
        val titles = arrayOf(text(R.string.exchanges), text(R.string.tab_hardware_wallets), text(R.string.wallet_apps))
        val tabs = kit.optionsPart(titles, tab, text(R.string.section_said)) { chosen ->
            memory.tab = chosen
            under.show(shown())
        }
        return listOf(tabs, if (tab == 0) exchanges.part() else wallets.part(WalletGroup.entries[tab - 1]))
    }

    /** What [query] finds: the exchanges, the hardware wallets and the wallet apps, each under its heading. */
    private fun found(query: String): List<PagePart> {
        val sections = listOf(
            R.string.exchanges to exchanges.found(query),
            R.string.hardware_wallets to wallets.found(WalletGroup.HARDWARE, query),
            R.string.wallet_apps to wallets.found(WalletGroup.APP, query),
        )
        val parts = sections.flatMap { (title, part) ->
            if (part == null) emptyList() else listOf(foundHeading(text(title), kit.muted), part)
        }
        return parts.ifEmpty { listOf(kit.notePart(text(R.string.connections_nothing_found), NOTE_SP, kit.muted)) }
    }

    /**
     * The search field: the one drawn before while it holds what is searched for, or a new one that does (the search
     * was emptied, or restored). What is typed in it changes what is under it at once.
     */
    private fun field(): KitFieldState = search?.takeIf { it.text == memory.query } ?: KitFieldState(
        memory.query,
        Consumer { typed ->
            memory.query = typed
            under.show(shown())
        },
    ).also { search = it }

    private fun text(@StringRes id: Int): String = Texts.get(activity, id)

    private companion object {
        const val NOTE_SP = 13
    }
}

/**
 * The tab and the search of «Биржи и кошельки», kept apart from its screen: a recreated activity gets them back
 * before the screen, and what it draws with, can be made.
 */
internal class ConnectionsMemory {
    /** The tab shown: 0 for the exchanges, then the wallets' groups in their order. */
    var tab = 0

    /** What is typed in the search. */
    var query = ""

    /** The [tab] and the [query] the screen had before it was created again; a tab there is none of is the first. */
    fun restore(tab: Int, query: String?) {
        this.tab = if (tab in 0..WalletGroup.entries.size) tab else 0
        this.query = query.orEmpty()
    }
}
