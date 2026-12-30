package com.coinfolio.portfolio

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.connect.Protocol
import com.coinfolio.portfolio.data.wallets.connect.WalletApp
import com.coinfolio.portfolio.data.wallets.connect.WalletConnector
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Connects a wallet through its own app: [open] opens that app, which asks its owner whether to show the address, and
 * [showCode] draws the same question for a wallet on another phone. The answer comes with a link back to this app
 * ([back]) or waits at a server, which is listened to again each time this app is in front ([resumed]): the phone may
 * have closed it meanwhile. The addresses told are followed as those added by hand are, and their wallet's page opens,
 * reads them and offers to add the wallet to a portfolio. All of it is the open account's work.
 *
 * A wallet on a computer needs no app here: [scan] reads the address from the code it shows, which [follow] takes.
 */
internal class AppConnection(
    private val activity: Activity,
    private val host: WalletsHost,
    private val follow: FollowForm = FollowForm(activity, host),
) {
    private val connector: WalletConnector get() = AppContainer.of(activity).walletConnector
    private val told = ToldAddress(activity, host)
    private val say = ConnectionDialogs(activity, host)
    private val apps = PhoneApps(activity)
    private val scanned get() = AppContainer.of(activity).addressScan
    private var listening: Job? = null

    /** The question on its way to the server where the wallet looks for it. */
    private var leaving: Job? = null
    private var asked: WalletApp? = null
    private var code: KitDialog? = null

    /** A link that led back to this app, until the account it was asked for is open. */
    private var link: Uri? = null

    /** Asks the app of [kind] for one more address of the connected wallet [owner], or for that of a new one (null). */
    fun open(app: WalletApp, owner: String?) {
        stop()
        // Its answer is not sealed for this app: another one that opens the same links could read it.
        if (app.protocol == Protocol.Trezor && !apps.alone()) return say.message(app, R.string.app_link_taken)
        val question = connector.begin(app, owner)
        announced(app) {
            if (apps.open(app, question)) {
                listen()
            } else {
                stop()
                say.missing(app, { apps.install(app) }) { scan(app.wallet, owner) }
            }
        }
    }

    /** Has the camera read an address of the connected wallet [owner], one of [kind], or of a new one (null). */
    fun scan(kind: Wallet, owner: String?) {
        stop()
        scanned.begin(kind, owner)
        activity.startActivity(ScanActivity.intent(activity))
    }

    /** Draws the question for the app of a wallet on another phone, and waits for the answer until it is closed. */
    fun showCode(app: WalletApp, owner: String?) {
        stop()
        val question = connector.begin(app, owner, elsewhere = true)
        code = say.code(app, question).setOnDismissListener { if (it === code) stop() }.show()
        announced(app) { listen() }
    }

    /** The app whose answer is waited for at its server now, or null. */
    val waiting: WalletApp? get() = asked?.takeIf { listening?.isActive == true || leaving?.isActive == true }

    /** Whether the wallet's own [app] is on this phone. */
    fun here(app: WalletApp): Boolean = apps.installed(app)

    /** Nothing is waited for any more. */
    fun stop() {
        connector.cancel()
        listOfNotNull(leaving, listening).forEach { it.cancel() }
        leaving = null
        listening = null
        code.also { code = null }?.dismiss()
        host.redraw()
    }

    /** A link opened this app; one that leads back from a wallet's app is taken once [resumed]. */
    fun back(intent: Intent?) {
        val opened = intent?.data?.takeIf { intent.action == Intent.ACTION_VIEW }
        if (opened?.scheme == WalletConnector.SCHEME) link = opened
    }

    /**
     * This app is in front with an account open: takes the address the camera read, or the answer that came with a
     * link, or listens for one.
     */
    fun resumed() {
        scanned.take()?.let { return follow.take(it.asked.kind, it.asked.owner, it.address) }
        val opened = link.also { link = null }
        val answered = opened?.let { connector.answered(it.toString(), it::getQueryParameter) }
        if (answered != null) told.take(answered) else if (leaving?.isActive != true) listen()
    }

    /** Goes on with [then] once the question is where the wallet of [app] looks for it: at a server, or in its link. */
    private fun announced(app: WalletApp, then: () -> Unit) {
        if (app.protocol !is Protocol.WalletConnect) return then()
        asked = app
        leaving = host.sessionScope().launch {
            if (connector.announce()) {
                then()
            } else {
                stop()
                say.message(app, R.string.relay_unreachable)
            }
        }
        host.redraw()
    }

    private fun listen() {
        listening?.cancel()
        val app = connector.pending?.app ?: return
        asked = app
        if (!app.protocol.remote) return
        listening = host.sessionScope().launch {
            val answered = connector.listen()
            // Not waited for any more before the code closes, which would stop the waiting itself.
            code.also { code = null }?.dismiss()
            if (answered != null) told.take(answered)
        }.also { job -> job.invokeOnCompletion { host.redraw() } }
        host.redraw()
    }
}

/** The wallets' apps on this phone. */
private class PhoneApps(private val activity: Activity) {
    /** Whether [link] opened [app]: in it, or, when it is installed but takes no such link, as the link itself. */
    fun open(app: WalletApp, link: String): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(link))
        return started(Intent(intent).setPackage(app.id)) || installed(app) && started(intent)
    }

    /** Whether no other app on this phone opens the links that lead back to this one. */
    fun alone(): Boolean {
        val back = Intent(Intent.ACTION_VIEW, Uri.parse("${WalletConnector.SCHEME}://wallet/"))
        val takers = activity.packageManager.queryIntentActivities(back, 0)
        return takers.all { it.activityInfo.packageName == activity.packageName }
    }

    /** Opens the page of [app] in the store's app, or in a browser when there is none. */
    fun install(app: WalletApp) {
        val pages = listOf("market://details?id=", "https://play.google.com/store/apps/details?id=")
        pages.firstOrNull { started(Intent(Intent.ACTION_VIEW, Uri.parse(it + app.id))) }
    }

    private fun started(intent: Intent): Boolean = try {
        activity.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    }

    fun installed(app: WalletApp): Boolean = try {
        activity.packageManager.getPackageInfo(app.id, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }
}
