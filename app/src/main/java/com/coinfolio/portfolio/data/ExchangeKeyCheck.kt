package com.coinfolio.portfolio.data

import android.content.SharedPreferences
import com.coinfolio.portfolio.data.Exchanges.ExchangeException
import com.coinfolio.portfolio.data.Exchanges.KeyNotReadOnly

/**
 * Whether a connected exchange's key still only reads. It was refused otherwise when it was connected, but its owner,
 * or whoever got into their account, can give it more at the exchange later: it is asked again once a day, and a key
 * that may do more than read is used for nothing until that is taken back or another key is connected. When each was
 * last asked is kept in [store].
 */
internal class ExchangeKeyCheck(
    private val store: SharedPreferences,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** The key of [exchange] was just found to only read. */
    fun passed(exchange: String) = store.edit().putLong(KEY + exchange, clock()).apply()

    /**
     * Asks [client] again when a day went by; throws [KeyNotReadOnly] when the key may do more. An exchange that does
     * not answer now is asked again the next time: the reading that follows says what is wrong.
     */
    fun again(exchange: String, client: Exchanges.Client) {
        if (clock() - store.getLong(KEY + exchange, 0) in 0 until DAY) return
        try {
            client.verify()
            passed(exchange)
        } catch (more: KeyNotReadOnly) {
            throw more
        } catch (ignored: ExchangeException) {
            // Asked again the next time.
        }
    }

    private companion object {
        const val KEY = "checked/"
        const val DAY = 24 * 60 * 60 * 1000L
    }
}
