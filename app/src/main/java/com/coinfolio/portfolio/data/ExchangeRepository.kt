package com.coinfolio.portfolio.data

import android.content.Context
import com.coinfolio.portfolio.I18n
import java.util.function.Consumer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The exchange calls the screen makes; the tests use fakes. Both block and save what they load. */
interface ExchangeGateway {
    fun connect(context: Context, exchange: String, credentials: Exchanges.Credentials)
    fun refresh(context: Context, exchange: String)
}

/** The real Binance and OKX read-only APIs. */
object LiveExchanges : ExchangeGateway {
    override fun connect(context: Context, exchange: String, credentials: Exchanges.Credentials) {
        Exchanges.connect(context, exchange, credentials)
    }

    override fun refresh(context: Context, exchange: String) {
        Exchanges.refresh(context, exchange)
    }
}

/**
 * Connecting an exchange key and reloading balances, off the main thread. Each call ends with
 * the message to show: null on success, the exchange's own explanation, or a general one.
 */
class ExchangeRepository(
    context: Context,
    private val gateway: ExchangeGateway = LiveExchanges,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val app = context.applicationContext

    suspend fun connect(exchange: String, credentials: Exchanges.Credentials): String? =
        attempt(I18n.t("Не удалось проверить или сохранить ключ.", "Could not check or save the key.")) {
            gateway.connect(app, exchange, credentials)
        }

    suspend fun refresh(exchange: String): String? =
        attempt(I18n.t("Не удалось прочитать ответ биржи.", "Could not read the exchange response.")) {
            gateway.refresh(app, exchange)
        }

    /**
     * [connect] in [scope]: [done] gets the message, unless [scope] is cancelled first; [ended] runs either
     * way, after [done].
     */
    fun connectIn(scope: CoroutineScope, exchange: String, credentials: Exchanges.Credentials,
                  done: Consumer<String?>, ended: Runnable): Job =
        scope.launch {
            try {
                done.accept(connect(exchange, credentials))
            } finally {
                ended.run()
            }
        }

    /** [refresh] in [scope], answered as [connectIn]. */
    fun refreshIn(scope: CoroutineScope, exchange: String, done: Consumer<String?>, ended: Runnable): Job =
        scope.launch {
            try {
                done.accept(refresh(exchange))
            } finally {
                ended.run()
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
}
