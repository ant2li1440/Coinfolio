package com.coinfolio.portfolio

import android.app.Activity
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.PersistableBundle
import androidx.annotation.StringRes
import com.coinfolio.portfolio.data.wallets.connect.Protocol
import com.coinfolio.portfolio.data.wallets.connect.QrCode
import com.coinfolio.portfolio.data.wallets.connect.WalletApp
import com.coinfolio.portfolio.ui.kit.DialogForm
import com.coinfolio.portfolio.ui.kit.FormButton
import com.coinfolio.portfolio.ui.kit.FormTone
import com.coinfolio.portfolio.ui.kit.KitForm
import com.coinfolio.portfolio.ui.kit.kitQrCode

/** What is said while a wallet is connected through its app ([AppConnection]). */
internal class ConnectionDialogs(private val activity: Activity, private val host: WalletsHost) {
    /**
     * The [question] for the app of a wallet on another phone, drawn as a code. One that takes it as a link too can be
     * given that: it is how a wallet on this phone is connected that no link opens.
     */
    fun code(app: WalletApp, question: String): KitDialog.Builder {
        val name = app.wallet.shownTitle(activity)
        val link = listOf(
            KitForm.note(text(R.string.qr_same_phone, name), NOTE_SP, FormTone.INK),
            KitForm.button(FormButton(text(R.string.copy_link), false) { copy(question) }),
        ).takeIf { app.protocol is Protocol.WalletConnect }
        val parts = listOf(
            KitForm.note(text(R.string.qr_steps, name), NOTE_SP, FormTone.INK),
            kitQrCode(QrCode.of(question), text(R.string.qr_said, name)),
        ) + link.orEmpty() + KitForm.note(text(R.string.waiting_for_wallet, name), NOTE_SP, FormTone.MUTED)
        return host.question().setTitle(text(R.string.connect_exchange, name))
            .setForm(DialogForm(activity, parts, host.formLook()))
            .setNegativeButton(text(R.string.cancel), null)
    }

    /** That [app] is not on this phone, with a way to [install] it and, first, to [scan] an address without it. */
    fun missing(app: WalletApp, install: () -> Unit, scan: () -> Unit) {
        val name = app.wallet.shownTitle(activity)
        if (AddressScan.possible(activity)) {
            host.question().setTitle(text(R.string.app_missing_title, name))
                .setMessage(text(R.string.app_missing_scan, name))
                .setNegativeButton(text(R.string.close), null)
                .setNeutralButton(text(R.string.install)) { _, _ -> install() }
                .setPositiveButton(text(R.string.scan_address)) { _, _ -> scan() }
                .show()
            return
        }
        val elsewhere = if (app.protocol.remote) " " + text(R.string.app_missing_qr) else ""
        host.question().setTitle(text(R.string.app_missing_title, name))
            .setMessage(text(R.string.app_missing, name) + elsewhere)
            .setNegativeButton(text(R.string.close), null)
            .setPositiveButton(text(R.string.install)) { _, _ -> install() }
            .show()
    }

    /** The message [id] about [app]. */
    fun message(app: WalletApp, @StringRes id: Int) {
        host.question().setTitle(app.wallet.shownTitle(activity)).setMessage(text(id))
            .setPositiveButton(text(R.string.understood), null).show()
    }

    /** Copies [question] for a wallet to paste; the phone does not show it over the screen: it is a key of its own. */
    private fun copy(question: String) {
        val clip = ClipData.newPlainText(text(R.string.app_name), question)
        clip.description.extras = PersistableBundle().apply { putBoolean(SENSITIVE, true) }
        activity.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
    }

    private fun text(@StringRes id: Int, vararg args: Any): String = Texts.get(activity, id, *args)

    private companion object {
        const val NOTE_SP = 13

        /** [ClipDescription.EXTRA_IS_SENSITIVE], which earlier versions of Android have no name for but know. */
        const val SENSITIVE = "android.content.extra.IS_SENSITIVE"
    }
}
