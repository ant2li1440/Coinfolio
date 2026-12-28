package com.coinfolio.portfolio

import android.app.Activity
import android.content.DialogInterface
import android.os.Bundle
import androidx.annotation.StringRes
import com.coinfolio.portfolio.data.wallets.AddressKind
import com.coinfolio.portfolio.data.wallets.FollowedAddress
import com.coinfolio.portfolio.data.wallets.Refusal
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletBook
import com.coinfolio.portfolio.data.wallets.WalletGroup
import com.coinfolio.portfolio.data.wallets.WalletRepository
import com.coinfolio.portfolio.ui.kit.DialogForm
import com.coinfolio.portfolio.ui.kit.FormPart
import com.coinfolio.portfolio.ui.kit.FormTint
import com.coinfolio.portfolio.ui.kit.FormTone
import com.coinfolio.portfolio.ui.kit.KitFieldState
import com.coinfolio.portfolio.ui.kit.KitForm
import com.coinfolio.portfolio.ui.kit.KitKeyboard
import com.coinfolio.portfolio.ui.kit.KitLineText
import kotlinx.coroutines.isActive

/**
 * The forms of the wallets' tabs: follow an address as a wallet's, rename one, mark one as another wallet's, stop
 * following one. Only a public address is taken: recovery words or a private key pasted by mistake are refused and
 * wiped from the field. What is typed in the address field is never kept across a recreation (FormMemory), so it is
 * never written into the screen's saved state; the name is. A form left open while another account opened does
 * nothing. [followed] runs once an address is followed, [moved] once one is marked as a wallet of a tab.
 */
internal class WalletForms(
    private val activity: Activity,
    private val host: WalletsHost,
    private val followed: () -> Unit,
    private val moved: (WalletGroup) -> Unit,
) {
    private val repository: WalletRepository get() = AppContainer.of(activity).walletRepository

    /** The form that follows a new address as an address of [wallet]. */
    fun follow(wallet: Wallet) {
        val kept = host.forms().open(
            KIND,
            Bundle().apply {
                putString(FORM, FOLLOW)
                putString(WALLET, wallet.id)
            },
        )
        val address = KitFieldState("")
        val name = kept.field("name", "")
        val tint = FormTint(FormTone.NEGATIVE)
        val status = KitLineText()
        if (kept.reopened()) {
            tint.tone = FormTone.MUTED
            status.setText(text(R.string.address_not_kept))
        }
        val dialog = dialog(
            wallet.followLabel(activity),
            R.string.follow,
            listOf(
                KitForm.note(text(R.string.follow_address_steps), NOTE_SP, FormTone.INK),
                KitForm.note(text(R.string.never_secret), SMALL_SP, FormTone.MUTED),
                KitForm.field(text(R.string.address_hint), address, FormParts.NO_WORDS, KitKeyboard.VISIBLE_PASSWORD),
                KitForm.field(text(R.string.address_name_hint), name, FormParts.NO_WORDS, KitKeyboard.SENTENCES),
                KitForm.line(status, SMALL_SP, tint, false),
            ),
        )
        val session = host.sessionScope()
        fun add(told: AddressKind?) {
            val result = if (session.isActive) repository.follow(address.text, name.text, wallet, told) else null
            if (result == null || result is WalletBook.Follow.Followed) {
                dialog.dismiss()
                host.redraw()
                if (result != null) followed()
            } else {
                val refused = (result as? WalletBook.Follow.NotAnAddress)?.refusal
                if (refused in SECRETS) address.fill("")
                if (refused == Refusal.UNCLEAR) NetworkQuestion(activity, host).ask({ address.fill("") }, ::add)
                tint.tone = FormTone.NEGATIVE
                status.setText(if (refused == Refusal.UNCLEAR) null else refusal(result))
            }
        }
        dialog.setButtonAction(DialogInterface.BUTTON_POSITIVE) { add(null) }
        host.showForm(dialog)
        kept.shown(dialog)
    }

    /** The form that names [address] anew; an empty name shows the address cut short. */
    fun rename(address: FollowedAddress) {
        val kept = host.forms().open(KIND, Bundle().apply { putString(FORM, RENAME + address.id) })
        val name = kept.field("name", address.name)
        val status = KitLineText()
        val dialog = dialog(
            text(R.string.address_name),
            R.string.save,
            listOf(
                KitForm.note(address.shown(), SMALL_SP, FormTone.MUTED),
                KitForm.field(text(R.string.address_name_hint), name, FormParts.NO_WORDS, KitKeyboard.SENTENCES),
                KitForm.line(status, SMALL_SP, FormTint(FormTone.NEGATIVE), false),
            ),
        )
        val session = host.sessionScope()
        dialog.setButtonAction(DialogInterface.BUTTON_POSITIVE) {
            if (session.isActive && name.text.trim().length > WalletBook.MAX_NAME) {
                status.setText(longest())
            } else {
                if (session.isActive) repository.rename(address.id, name.text)
                dialog.dismiss()
                host.redraw()
            }
        }
        host.showForm(dialog)
        kept.shown(dialog)
    }

    /**
     * Asks which wallet [address] is of, the one it is marked as checked: the wallet tapped is its wallet from then
     * on, and the page is told that wallet's tab.
     */
    fun move(address: FollowedAddress) {
        val session = host.sessionScope()
        val wallets = Wallet.entries
        val titles = wallets.map { it.shownTitle(activity) }.toTypedArray()
        host.question().setTitle(text(R.string.which_wallet))
            .setSingleChoiceItems(titles, wallets.indexOf(address.wallet)) { dialog, index ->
                dialog.dismiss()
                if (session.isActive && repository.mark(address.id, wallets[index])) moved(wallets[index].group)
                host.redraw()
            }
            .setNegativeButton(text(R.string.cancel), null)
            .show()
    }

    /** Asks before [address] stops being followed: it and what it showed are then forgotten on this phone. */
    fun forget(address: FollowedAddress) {
        val session = host.sessionScope()
        host.question().setTitle(text(R.string.stop_following_address, address.title()))
            .setMessage(text(R.string.stop_following_message))
            .setNegativeButton(text(R.string.cancel), null)
            .setPositiveButton(text(R.string.stop_following)) { _, _ ->
                if (session.isActive) repository.forget(address.id)
                host.redraw()
            }
            .show()
    }

    /**
     * Opens the form kept before a recreation again: the follow form of the wallet it was for, or the rename form of a
     * followed address.
     */
    fun reopen(args: Bundle) {
        val form = args.getString(FORM).orEmpty()
        if (form == FOLLOW) follow(Wallet.of(args.getString(WALLET)))
        if (form.startsWith(RENAME)) {
            val id = form.removePrefix(RENAME)
            repository.state.value.addresses.firstOrNull { it.id == id }?.let { rename(it) }
        }
    }

    private fun dialog(title: String, @StringRes positive: Int, form: List<FormPart>): KitDialog =
        host.question().setTitle(title).setForm(DialogForm(activity, form, host.formLook()))
            .setNegativeButton(text(R.string.cancel), null).setPositiveButton(text(positive), null).create()

    /** Why [result] did not follow the address, as the form says it. */
    private fun refusal(result: WalletBook.Follow): String = when (result) {
        is WalletBook.Follow.NotAnAddress -> text(said(result.refusal))
        is WalletBook.Follow.AlreadyFollowed -> text(R.string.already_followed)
        WalletBook.Follow.NameTooLong -> longest()
        WalletBook.Follow.TooMany ->
            Texts.plural(activity, R.plurals.too_many_addresses, WalletBook.MAX_ADDRESSES, WalletBook.MAX_ADDRESSES)
        is WalletBook.Follow.Followed -> ""
    }

    @StringRes private fun said(refusal: Refusal): Int = when (refusal) {
        Refusal.EMPTY -> R.string.refused_empty
        Refusal.SECRET_WORDS -> R.string.refused_secret_words
        Refusal.PRIVATE_KEY -> R.string.refused_private_key
        Refusal.EXTENDED_KEY -> R.string.refused_extended_key
        Refusal.TEST_NETWORK -> R.string.refused_test_network
        Refusal.HIDDEN -> R.string.refused_hidden
        Refusal.CHECKSUM -> R.string.refused_checksum
        Refusal.UNCLEAR -> R.string.which_network_note
        Refusal.UNKNOWN -> R.string.refused_unknown
    }

    private fun text(@StringRes id: Int, vararg args: Any): String = Texts.get(activity, id, *args)

    /** That a name is longer than a name can be. */
    private fun longest(): String =
        Texts.plural(activity, R.plurals.address_name_too_long, WalletBook.MAX_NAME, WalletBook.MAX_NAME)

    companion object {
        /**
         * The kind of the forms here in FormMemory, and which form it was: follow, with the wallet it follows an
         * address of, or rename and the address's id.
         */
        const val KIND = "wallet"
        private const val FORM = "form"
        private const val WALLET = "wallet"
        private const val FOLLOW = "follow"
        private const val RENAME = "rename:"

        /** Refusals of a text that gives the wallet away: it is wiped from the field at once. */
        private val SECRETS = setOf(Refusal.SECRET_WORDS, Refusal.PRIVATE_KEY)

        private const val NOTE_SP = 13
        private const val SMALL_SP = 12
    }
}
