package com.coinfolio.portfolio.ui

import java.util.IdentityHashMap

/**
 * Each stored record with the one the pages show for it (DisplayLedger: the same record at the rate of its day in the
 * display currency). [shown] comes in the order of [stored], so a record is paired with the one at its place when their
 * [id]s agree; a record without its pair, or lists that do not match, are shown as stored. Rows take their amounts from
 * the shown record and keep the stored one for editing.
 */
class ShownRecords<T : Any>(stored: List<T>, shown: List<T>, id: (T) -> String) {
    private val pairs = IdentityHashMap<T, T>()

    init {
        if (shown !== stored && shown.size == stored.size) {
            for (i in stored.indices) if (id(stored[i]) == id(shown[i])) pairs[stored[i]] = shown[i]
        }
    }

    /** What the pages show for [record]: its shown pair, or [record] itself. */
    fun of(record: T): T = pairs[record] ?: record
}
