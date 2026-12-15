package com.coinfolio.portfolio

import com.coinfolio.portfolio.data.UsageLog
import com.coinfolio.portfolio.ui.kit.KitFieldState

/**
 * What the usage statistics hear of the purchase form, when the person agreed to send them (UsageLog): that it opened
 * for a new purchase or to edit one ([kind]), that the purchase was saved, and, when the form was closed without it,
 * where it stopped. That is the name of the first field left empty or unreadable, and whether saving was tried. Never
 * what was typed: no amounts, no coin, no date.
 */
internal class PurchaseFormStats(private val usage: UsageLog, private val kind: String) {
    private var saved = false

    /** The form opened (not again after a recreation: the form then only goes on). */
    fun opened() = usage.event(OPEN, mapOf(KIND to kind))

    /** The purchase was saved: the form closes after it, and no stop is told. */
    fun saved() {
        saved = true
        usage.event(SAVE, mapOf(KIND to kind))
    }

    /**
     * The form closed: unless the purchase was saved, where it stopped. [fields] are the fields to fill, by name in
     * the order of the form; [triedSave] is whether saving was tried.
     */
    fun closed(fields: Map<String, KitFieldState>, triedSave: Boolean) {
        if (saved) return
        val stop = fields.entries.firstOrNull { !readable(it.key, it.value) }?.key ?: ALL_FILLED
        usage.event(ABANDON, mapOf(KIND to kind, STOPPED_AT to stop, TRIED_SAVE to if (triedSave) YES else NO))
    }

    private fun readable(name: String, field: KitFieldState): Boolean = try {
        if (name == DATE) FormParts.date(field) else FormParts.number(field)
        true
    } catch (ignored: IllegalArgumentException) {
        false
    }

    companion object {
        const val OPEN = "purchase_form_open"
        const val SAVE = "purchase_form_save"
        const val ABANDON = "purchase_form_abandon"
        const val KIND = "kind"
        const val STOPPED_AT = "stopped_at"
        const val TRIED_SAVE = "tried_save"
        const val NEW = "new"
        const val EDIT = "edit"
        const val DATE = "date"
        const val ALL_FILLED = "none"
        private const val YES = "yes"
        private const val NO = "no"
    }
}
