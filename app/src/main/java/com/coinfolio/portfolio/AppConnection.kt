package com.coinfolio.portfolio

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.annotation.StringRes
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletBook
import com.coinfolio.portfolio.data.wallets.WalletChoice
import com.coinfolio.portfolio.data.wallets.connect.Connected
import com.coinfolio.portfolio.data.wallets.connect.Protocol
import com.coinfolio.portfolio.data.wallets.connect.QrCode
import com.coinfolio.portfolio.data.wallets.connect.WalletAnswer
import com.coinfolio.portfolio.data.wallets.connect.WalletApp
import com.coinfolio.portfolio.data.wallets.connect.WalletConnector
import com.coinfolio.portfolio.ui.kit.DialogForm
import com.coinfolio.portfolio.ui.kit.FormTone
import com.coinfolio.portfolio.ui.kit.KitForm
import com.coinfolio.portfolio.ui.kit.kitQrCode
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Connects a wallet through its own app: [open] opens that app, which asks its owner whether to show the address, and
 * [showCode] draws the same question for a wallet on another phone. The answer comes with a link back to this app
 * ([back]) or over the wallet's bridge, which is listened to again each time this app is in front ([resumed]): the
 * phone may have closed it meanwhile. The address told is followed as one added by hand is, and its wallet's page
 * opens, reads it and offers to add the wallet to a portfolio. All of it is the open account's work.
 */
internal class AppConnection(private val activity: Activity, private val host: WalletsHost) {
    private val connector: WalletConnector get() = AppContainer.of(activity).walletConnector
    private val told = ToldAddress(activity, host)
    private val apps = PhoneApps(activity)
    private var listening: Job? = null
    private var asked: WalletApp? = null
    private var code: KitDialog? = null

    /** A link that led back to this app, until the account it was asked for is open. */
    private var link: Uri? = null

    /** Asks the app of [kind] for one more address of the connected wallet [owner], or for that of a new one (null). */
    fun open(app: WalletApp, owner: String?) {
        stop()
        val question = connector.begin(app, owner)
        if (apps.open(app, question)) {
            listen()
        } else {
            connector.cancel()
            missing(app)
        }
    }

    /** Draws the question for the app of a wallet on another phone, and waits for the answer until it is closed. */
    fun showCode(app: WalletApp, owner: String?) {
        stop()
        val name = app.wallet.shownTitle(activity)
        val question = connector.begin(app, owner, elsewhere = true)
        val parts = listOf(
            KitForm.note(text(R.string.qr_steps, name), NOTE_SP, FormTone.INK),
            kitQrCode(QrCode.of(question), text(R.string.qr_said, name)),
            KitForm.note(text(R.string.waiting_for_wallet, name), NOTE_SP, FormTone.MUTED),
        )
        code = host.question().setTitle(text(R.string.connect_exchange, name))
            .setForm(DialogForm(activity, parts, host.formLook()))
            .setNegativeButton(text(R.string.cancel), null)
            .setOnDismissListener { if (it === code) stop() }
            .show()
        listen()
    }

    /** The app whose answer is waited for at its bridge now, or null. */
    val waiting: WalletApp? get() = asked?.takeIf { listening?.isActive == true }

    /** Nothing is waited for any more. */
    fun stop() {
        connector.cancel()
        listening?.cancel()
        listening = null
        code.also { code = null }?.dismiss()
        host.redraw()
    }

    /** A link opened this app; one that leads back from a wallet's app is taken once [resumed]. */
    fun back(intent: Intent?) {
        val opened = intent?.data?.takeIf { intent.action == Intent.ACTION_VIEW }
        if (opened?.scheme == WalletConnector.SCHEME) link = opened
    }

    /** This app is in front with an account open: takes the answer that came with a link, or listens for one. */
    fun resumed() {
        val opened = link.also { link = null }
        val answered = opened?.let { connector.answered(it.toString(), it::getQueryParameter) }
        if (answered != null) told.take(answered) else if (connector.pending != null) listen()
    }

    private fun listen() {
        listening?.cancel()
        val app = connector.pending?.app ?: return
        asked = app
        if (app.protocol !is Protocol.Ton) return
        listening = host.sessionScope().launch {
            val answered = connector.listen()
            // Not waited for any more before the code closes, which would stop the waiting itself.
            code.also { code = null }?.dismiss()
            if (answered != null) told.take(answered)
        }.also { job -> job.invokeOnCompletion { host.redraw() } }
        host.redraw()
    }

    /** That [app] is not on this phone, with a way to install it. */
    private fun missing(app: WalletApp) {
        val name = app.wallet.shownTitle(activity)
        val elsewhere = if (app.protocol is Protocol.Ton) " " + text(R.string.app_missing_qr) else ""
        host.question().setTitle(text(R.string.app_missing_title, name))
            .setMessage(text(R.string.app_missing, name) + elsewhere)
            .setNegativeButton(text(R.string.close), null)
            .setPositiveButton(text(R.string.install)) { _, _ -> apps.install(app) }
            .show()
    }

    private fun text(@StringRes id: Int, vararg args: Any): String = Texts.get(activity, id, *args)

    private companion object {
        const val NOTE_SP = 13
    }
}

/** The wallets' apps on this phone. */
private class PhoneApps(private val activity: Activity) {
    /** Whether [link] opened [app]: in it, or, when it is installed but takes no such link, as the link itself. */
    fun open(app: WalletApp, link: String): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(link))
        return started(Intent(intent).setPackage(app.id)) || installed(app) && started(intent)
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

    private fun installed(app: WalletApp): Boolean = try {
        activity.packageManager.getPackageInfo(app.id, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }
}

/** What is done with what a wallet's app answered: its address is followed, or it is said why there is none. */
private class ToldAddress(private val activity: Activity, private val host: WalletsHost) {
    fun take(connected: Connected) {
        val name = connected.app.wallet.shownTitle(activity)
        when (val answer = connected.answer) {
            is WalletAnswer.Shown -> answer.addresses.forEach { follow(connected, it) }
            WalletAnswer.Refused -> say(name, text(R.string.app_refused, name))
            is WalletAnswer.Failed -> say(name, text(R.string.app_failed, name))
        }
    }

    private fun follow(connected: Connected, address: String) {
        val repository = AppContainer.of(activity).walletRepository
        val kind = connected.app.wallet
        val name = kind.shownTitle(activity)
        val choice = choice(kind, connected.owner)
        when (val result = repository.follow(address, "", choice, connected.app.protocol.tells)) {
            is WalletBook.Follow.Followed -> host.openWallet(result.address.owner)
            is WalletBook.Follow.AlreadyFollowed -> {
                val state = repository.state.value
                val wallet = state.wallets.first { it.id == result.address.owner }
                host.openWallet(wallet.id)
                say(name, text(R.string.already_followed, state.title(activity, wallet)))
            }
            WalletBook.Follow.TooMany -> {
                val most = WalletBook.MAX_ADDRESSES
                say(name, Texts.plural(activity, R.plurals.too_many_addresses, most, most))
            }
            else -> say(name, text(R.string.app_failed, name))
        }
    }

    /** The connected wallet [owner], if it is connected still; a new one of [kind] if not. */
    private fun choice(kind: Wallet, owner: String?): WalletChoice {
        val wallets = AppContainer.of(activity).walletRepository.state.value.wallets
        return if (wallets.any { it.id == owner }) WalletChoice.Connected(owner!!) else WalletChoice.New(kind)
    }

    private fun say(title: String, message: String) {
        host.question().setTitle(title).setMessage(message).setPositiveButton(text(R.string.understood), null).show()
    }

    private fun text(@StringRes id: Int, vararg args: Any): String = Texts.get(activity, id, *args)
}
