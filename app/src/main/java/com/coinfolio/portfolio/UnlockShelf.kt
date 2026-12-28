package com.coinfolio.portfolio

import android.content.Context
import com.coinfolio.portfolio.data.unlocks.UnlockCoin
import com.coinfolio.portfolio.data.unlocks.UnlockFigures
import java.time.LocalDate
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** What the calendar of unlocks knows now, for its pages: the coins, whose they are, and their figures. */
internal class UnlockShelf(private val context: Context, private val host: UnlocksHost) {
    private val book get() = AppContainer.of(context).unlocks
    private var reading: Job? = null

    /** Every coin of the calendar. */
    val all: List<UnlockCoin> get() = book.state.value.base.coins

    /** Those the open portfolio holds. */
    val mine: List<UnlockCoin> get() = host.held().let { held -> all.filter { it.id in held } }

    /** The day the schedules were last compared with their sources. */
    val checked: LocalDate get() = book.state.value.base.checked

    val today: LocalDate get() = book.today

    fun coin(id: String?): UnlockCoin? = all.firstOrNull { it.id == id }

    fun figures(coin: UnlockCoin): UnlockFigures? = book.state.value.figures[coin.id]

    /** Asks for what was not asked for lately; the page is drawn again when the answer changes it. */
    fun ask() {
        val book = book
        if (reading?.isActive == true || !book.stale()) return
        reading = host.scope().launch {
            val before = book.state.value
            book.read()
            if (book.state.value !== before) host.redraw()
        }
    }
}
