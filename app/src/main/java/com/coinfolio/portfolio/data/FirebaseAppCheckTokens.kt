package com.coinfolio.portfolio.data

import com.google.android.gms.tasks.Tasks
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * App Check tokens from Firebase, with Play Integrity. Firebase starts checking the app (installs the provider) only
 * when a token is first asked for, that is only in a build that has the price proxy's address. A token comes only
 * when App Check is set up for the app in the Firebase console; until then there is none and the proxy is not asked.
 */
object FirebaseAppCheckTokens : AppCheckTokens {
    private const val WAIT_SECONDS = 10L

    private var started = false

    override fun token(): String? = try {
        val appCheck = FirebaseAppCheck.getInstance()
        synchronized(this) {
            if (!started) appCheck.installAppCheckProviderFactory(PlayIntegrityAppCheckProviderFactory.getInstance())
            started = true
        }
        Tasks.await(appCheck.getAppCheckToken(false), WAIT_SECONDS, TimeUnit.SECONDS).token.takeIf { it.isNotEmpty() }
    } catch (ignored: IllegalStateException) {
        null // no Firebase in this process
    } catch (ignored: ExecutionException) {
        null
    } catch (ignored: TimeoutException) {
        null
    } catch (ignored: InterruptedException) {
        Thread.currentThread().interrupt()
        null
    }
}
