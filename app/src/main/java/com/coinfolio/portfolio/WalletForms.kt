package com.coinfolio.portfolio

import android.content.Context
import android.content.DialogInterface
import android.os.Bundle
import androidx.annotation.StringRes
import com.coinfolio.portfolio.data.wallets.ConnectedWallet
import com.coinfolio.portfolio.data.wallets.FollowedAddress
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletBook
import com.coinfolio.portfolio.data.wallets.WalletChoice
import com.coinfolio.portfolio.data.wallets.WalletRepository
import com.coinfolio.portfolio.data.wallets.renameWallet
import com.coinfolio.portfolio.ui.kit.DialogForm
import com.coinfolio.portfolio.ui.kit.FormTint
import com.coinfolio.portfolio.ui.kit.FormTone
import com.coinfolio.portfolio.ui.kit.KitForm
import com.coinfolio.portfolio.ui.kit.KitKeyboard
import com.coinfolio.portfolio.ui.kit.KitLineText
import kotlinx.coroutines.isActive

/**
 * The forms and questions of a connected wallet's page: rename the wallet or an address of it, make an address another
 * wallet's, stop following an address, disconnect the wallet. A form left open while another account opened does
 * nothing. A page whose wallet is connected no more is left. [follow] is the form that follows an address.
 */
internal class WalletForms(
    private val context: Context,
    private val host: WalletsHost,
    private val follow: FollowForm,
) {
    private val repository: WalletRepository get() = AppContainer.of(context).walletRepository

    /** The form that names [wallet] anew; an empty name shows the name of its kind. */
    fun rename(wallet: ConnectedWallet) = rename(
        RENAME_WALLET + wallet.id,
        text(R.string.wallet_name),
        wallet.wallet.shownTitle(context),
        wallet.name,
    ) { named -> repository.change { it.renameWallet(wallet.id, named) } }

    /** The form that names [address] anew; an empty name shows the address cut short. */
    fun rename(address: FollowedAddress) =
        rename(RENAME + address.id, text(R.string.address_name), address.shown(), address.name) { named ->
            repository.change { it.rename(address.id, named) }
        }

    /** The form [form] (FormMemory) titled [title] that names anew what is [named] so now, and [note] says which. */
    private fun rename(form: String, title: String, note: String, named: String, save: (String) -> Unit) {
        val kept = host.forms().open(KIND, Bundle().apply { putString(FORM, form) })
        val name = kept.field("name", named)
        val status = KitLineText()
        val parts = listOf(
            KitForm.note(note, SMALL_SP, FormTone.MUTED),
            KitForm.field(text(R.string.address_name_hint), name, FormParts.NO_WORDS, KitKeyboard.SENTENCES),
            KitForm.line(status, SMALL_SP, FormTint(FormTone.NEGATIVE), false),
        )
        val dialog = host.question().setTitle(title).setForm(DialogForm(context, parts, host.formLook()))
            .setNegativeButton(text(R.string.cancel), null).setPositiveButton(text(R.string.save), null).create()
        val session = host.sessionScope()
        dialog.setButtonAction(DialogInterface.BUTTON_POSITIVE) {
            if (session.isActive && name.text.trim().length > WalletBook.MAX_NAME) {
                status.setText(context.longestWalletName())
            } else {
                if (session.isActive) save(name.text)
                dialog.dismiss()
                host.redraw()
            }
        }
        host.showForm(dialog)
        kept.shown(dialog)
    }

    /**
     * Asks which wallet [address] is of: another connected one, or a new one of a kind. It is that wallet's from then
     * on, and that wallet's page is opened.
     */
    fun move(address: FollowedAddress) {
        val session = host.sessionScope()
        val state = repository.state.value
        val others = state.wallets.filter { it.id != address.owner }
        val choices = others.map { WalletChoice.Connected(it.id) } + Wallet.entries.map { WalletChoice.New(it) }
        val titles = others.map { state.title(context, it) } +
            Wallet.entries.map { text(R.string.new_wallet_of, it.shownTitle(context)) }
        host.question().setTitle(text(R.string.which_wallet))
            .setItems(titles.toTypedArray()) { _, index ->
                val owner = if (session.isActive) repository.change { it.move(address.id, choices[index]) } else null
                owner?.let { host.openWallet(it) }
            }
            .setNegativeButton(text(R.string.cancel), null)
            .show()
    }

    /** Asks before [address] stops being followed: it and what it showed are then forgotten on this phone. */
    fun forget(address: FollowedAddress) = ask(
        text(R.string.stop_following_address, address.title()),
        text(R.string.stop_following_message),
        R.string.stop_following,
        address.owner,
    ) { repository.forget(address.id) }

    /** Asks before [wallet] is disconnected: its addresses and what they showed are then forgotten on this phone. */
    fun disconnect(wallet: ConnectedWallet) {
        val state = repository.state.value
        val count = state.of(wallet.id).size
        ask(
            text(R.string.disconnect_exchange, state.title(context, wallet)),
            Texts.plural(context, R.plurals.disconnect_wallet_message, count, count),
            R.string.disconnect,
            wallet.id,
        ) { repository.change { it.disconnect(wallet.id) } }
    }

    /** Asks [title] with [message]; on [yes], [forget] runs, and the page of the wallet [id] is left if it is gone. */
    private fun ask(title: String, message: String, @StringRes yes: Int, id: String, forget: () -> Unit) {
        val session = host.sessionScope()
        host.question().setTitle(title).setMessage(message)
            .setNegativeButton(text(R.string.cancel), null)
            .setPositiveButton(text(yes)) { _, _ ->
                if (session.isActive) forget()
                if (session.isActive && repository.state.value.of(id).isEmpty()) host.back() else host.redraw()
            }
            .show()
    }

    /**
     * Opens the form kept before a recreation again: the follow form of the wallet it was for, or the rename form of a
     * connected wallet or a followed address.
     */
    fun reopen(args: Bundle) {
        val form = args.getString(FORM).orEmpty()
        val state = repository.state.value
        when {
            form == FollowForm.FORM -> follow.reopen(args)
            form.startsWith(RENAME) ->
                state.addresses.firstOrNull { RENAME + it.id == form }?.let { rename(it) }
            form.startsWith(RENAME_WALLET) ->
                state.wallets.firstOrNull { RENAME_WALLET + it.id == form }?.let { rename(it) }
        }
    }

    private fun text(@StringRes id: Int, vararg args: Any): String = Texts.get(context, id, *args)

    companion object {
        /**
         * The kind of the forms here in FormMemory, and which form it was: follow, or rename and the id of the address
         * or of the wallet.
         */
        const val KIND = "wallet"
        const val FORM = "form"
        private const val RENAME = "rename:"
        private const val RENAME_WALLET = "renameWallet:"

        private const val SMALL_SP = 12
    }
}
