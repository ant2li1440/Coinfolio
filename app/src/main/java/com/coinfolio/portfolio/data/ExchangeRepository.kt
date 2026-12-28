package com.coinfolio.portfolio.data

import android.content.Context
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.Texts
import java.util.concurrent.ConcurrentHashMap
import java.util.function.Consumer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The exchange calls the screen makes; the tests use fakes. Both block and save what they load. */
interface ExchangeGateway {
    fun connect(context: Context, exchange: String, credentials: Exchanges.Credentials)
    fun refresh(context: Context, exchange: String)

    /** One reading of the exchange's trades into what is kept of it; true when there is more to read right away. */
    fun readTrades(context: Context, exchange: String): Boolean = false

    /** One reading of the exchange's deposits and withdrawals, as [readTrades] is one of its trades. */
    fun readTransfers(context: Context, exchange: String): Boolean = false
}

/** The real Binance and OKX read-only APIs. */
object LiveExchanges : ExchangeGateway {
    override fun connect(context: Context, exchange: String, credentials: Exchanges.Credentials) {
        Exchanges.connect(context, exchange, credentials)
    }

    override fun refresh(context: Context, exchange: String) {
        Exchanges.refresh(context, exchange)
    }

    override fun readTrades(context: Context, exchange: String): Boolean =
        ExchangeHistories.readTrades(context, exchange)

    override fun readTransfers(context: Context, exchange: String): Boolean =
        ExchangeHistories.readTransfers(context, exchange)
}

/**
 * Connecting an exchange key and reloading balances, off the main thread. Each call ends with
 * the message to show: null on success, the exchange's own explanation, or a general one. After balances are read,
 * the exchange's trades and transfers are read as well ([readTrades]), which says nothing.
 */
class ExchangeRepository(
    context: Context,
    private val gateway: ExchangeGateway = LiveExchanges,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val app = context.applicationContext

    /** The exchanges whose trades are being read. */
    private val reading: MutableSet<String> = ConcurrentHashMap.newKeySet()

    suspend fun connect(exchange: String, credentials: Exchanges.Credentials): String? =
        attempt(Texts.get(app, R.string.key_not_checked)) {
            gateway.connect(app, exchange, credentials)
        }

    suspend fun refresh(exchange: String): String? =
        attempt(Texts.get(app, R.string.exchange_answer_unreadable)) {
            gateway.refresh(app, exchange)
        }

    /**
     * [connect] in [scope]: [done] gets the message, unless [scope] is cancelled first; [ended] runs either
     * way, after [done].
     */
    fun connectIn(scope: CoroutineScope, exchange: String, credentials: Exchanges.Credentials,
                  done: Consumer<String?>, ended: Runnable): Job =
        scope.launch {
            val message = try {
                connect(exchange, credentials).also(done::accept)
            } finally {
                ended.run()
            }
            if (message == null) readTrades(exchange)
        }

    /** [refresh] in [scope], answered as [connectIn]. */
    fun refreshIn(scope: CoroutineScope, exchange: String, done: Consumer<String?>, ended: Runnable): Job =
        scope.launch {
            val message = try {
                refresh(exchange).also(done::accept)
            } finally {
                ended.run()
            }
            if (message == null) readTrades(exchange)
        }

    /**
     * Reads what [exchange] has not told yet of its trades, and then of its deposits and withdrawals, into what is
     * kept of it: a few requests at a time with a pause between, as the exchanges limit how often they are asked,
     * until the reading has caught up. Does nothing while such a reading of the exchange is under way. A refusal ends
     * either quietly: what was read is kept, and the next reading goes on from there.
     */
    suspend fun readTrades(exchange: String): Unit = withContext(io) {
        if (!reading.add(exchange)) return@withContext
        try {
            untilRefused { while (gateway.readTrades(app, exchange)) delay(TRADES_PAUSE_MILLIS) }
            untilRefused { while (gateway.readTransfers(app, exchange)) delay(TRANSFERS_PAUSE_MILLIS) }
        } finally {
            reading.remove(exchange)
        }
    }

    private suspend fun untilRefused(read: suspend () -> Unit) {
        try {
            read()
        } catch (e: CancellationException) {
            throw e
        } catch (ignored: Exception) {
            // Asked again after the next reading of the balances.
        }
    }

    private suspend fun attempt(general: String?, call: () -> Unit): String? = withContext(io) {
        try {
            call()
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exchanges.ExchangeException) {
            e.message
        } catch (e: Exception) {
            general
        }
    }

    private companion object {
        /**
         * Between two readings of trades. Binance counts a request for trades as 20 of the 6000 it allows a minute,
         * and a reading makes five; OKX allows ten requests in two seconds, and a reading makes three.
         */
        const val TRADES_PAUSE_MILLIS = 2_000L

        /**
         * Between two readings of transfers: Binance counts a request for withdrawals as 18 000 of the 180 000 it
         * allows an account a minute, and a reading makes one.
         */
        const val TRANSFERS_PAUSE_MILLIS = 7_000L
    }
}
