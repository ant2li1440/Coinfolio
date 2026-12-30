package com.coinfolio.portfolio

import android.content.Context
import android.content.DialogInterface
import android.os.Bundle
import androidx.annotation.StringRes
import com.coinfolio.portfolio.data.wallets.AddressKind
import com.coinfolio.portfolio.data.wallets.Refusal
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletBook
import com.coinfolio.portfolio.data.wallets.WalletChoice
import com.coinfolio.portfolio.data.wallets.WalletRepository
import com.coinfolio.portfolio.ui.kit.DialogForm
import com.coinfolio.portfolio.ui.kit.FormTint
import com.coinfolio.portfolio.ui.kit.FormTone
import com.coinfolio.portfolio.ui.kit.KitFieldState
import com.coinfolio.portfolio.ui.kit.KitForm
import com.coinfolio.portfolio.ui.kit.KitKeyboard
import com.coinfolio.portfolio.ui.kit.KitLineText
import kotlinx.coroutines.isActive

/**
 * The form that follows an address by hand, as one of a connected wallet or of a new one, whose page it then opens.
 * Only a public address is taken: recovery words or a private key pasted by mistake are refused and wiped from the
 * field. What is typed in the address field is never kept across a recreation (FormMemory), so it is never written into
 * the screen's saved state; the name is. A form left open while another account opened does nothing. Once an
 * address is followed, its wallet's page opens, which reads it.
 */
internal class FollowForm(
    private val context: Context,
    private val host: WalletsHost,
) {
    private val repository: WalletRepository get() = AppContainer.of(context).walletRepository

    /**
     * Follows an address of a wallet of [kind]: a new one, or, when some are connected already, the one chosen of them
     * or a new one.
     */
    fun ask(kind: Wallet) = OwnerQuestion(context, host).ask(kind) { show(kind, it) }

    /**
     * Follows the address [scanned] from a wallet's QR code at once, as one of the connected wallet [id] or of a new
     * one of [kind], and opens that wallet's page. The form with the address in it opens only if there is something to
     * say or to ask; or, for null, for an address to be typed.
     */
    fun take(kind: Wallet, id: String?, scanned: String?) {
        if (!host.sessionScope().isActive) return
        val result = scanned?.let { repository.follow(it, "", choice(kind, id), null) }
        if (result is WalletBook.Follow.Followed) host.openWallet(result.address.owner) else show(kind, id, scanned)
    }

    private fun choice(kind: Wallet, id: String?) =
        if (id == null) WalletChoice.New(kind) else WalletChoice.Connected(id)

    /**
     * The form that follows an address as one of the connected wallet [id], or of a new wallet of [kind] for none; with
     * the address [scanned] in it, and what is wrong with that, if one was.
     */
    private fun show(kind: Wallet, id: String?, scanned: String? = null) {
        val kept = host.forms().open(
            WalletForms.KIND,
            Bundle().apply {
                putString(WalletForms.FORM, FORM)
                putString(WALLET, kind.id)
                putString(CONNECTED, id)
            },
        )
        val address = KitFieldState(scanned.orEmpty())
        val name = kept.field("name", "")
        val tint = FormTint(FormTone.NEGATIVE)
        val status = KitLineText()
        if (kept.reopened()) {
            tint.tone = FormTone.MUTED
            status.setText(text(R.string.address_not_kept))
        }
        val parts = listOf(
            KitForm.note(text(R.string.follow_address_steps), NOTE_SP, FormTone.INK),
            KitForm.note(text(R.string.never_secret), SMALL_SP, FormTone.MUTED),
            KitForm.field(text(R.string.address_hint), address, FormParts.NO_WORDS, KitKeyboard.VISIBLE_PASSWORD),
            KitForm.field(text(R.string.address_name_hint), name, FormParts.NO_WORDS, KitKeyboard.SENTENCES),
            KitForm.line(status, SMALL_SP, tint, false),
        )
        val dialog = host.question().setTitle(kind.followLabel(context))
            .setForm(DialogForm(context, parts, host.formLook()))
            .setNegativeButton(text(R.string.cancel), null).setPositiveButton(text(R.string.follow), null).create()
        val choice = choice(kind, id)
        val session = host.sessionScope()
        fun add(told: AddressKind?) {
            val result = if (session.isActive) repository.follow(address.text, name.text, choice, told) else null
            if (result == null || result is WalletBook.Follow.Followed) {
                dialog.dismiss()
                if (result is WalletBook.Follow.Followed) host.openWallet(result.address.owner)
            } else {
                val refused = (result as? WalletBook.Follow.NotAnAddress)?.refusal
                if (refused in Refusal.SECRETS) address.fill("")
                if (refused == Refusal.UNCLEAR) NetworkQuestion(context, host).ask({ address.fill("") }, ::add)
                tint.tone = FormTone.NEGATIVE
                status.setText(if (refused == Refusal.UNCLEAR) null else refusal(result))
            }
        }
        dialog.setButtonAction(DialogInterface.BUTTON_POSITIVE) { add(null) }
        host.showForm(dialog)
        kept.shown(dialog)
        if (scanned != null) add(null)
    }

    /**
     * Opens the form kept before a recreation with [args] again, for the wallet it was for: a new one of its kind, if
     * that one is connected no more.
     */
    fun reopen(args: Bundle) {
        val connected = repository.state.value.wallets.firstOrNull { it.id == args.getString(CONNECTED) }
        show(connected?.wallet ?: Wallet.of(args.getString(WALLET)), connected?.id)
    }

    /** Why [result] did not follow the address, as the form says it. */
    private fun refusal(result: WalletBook.Follow): String = when (result) {
        is WalletBook.Follow.NotAnAddress -> text(result.refusal.said())
        is WalletBook.Follow.AlreadyFollowed -> already(result.address.owner)
        WalletBook.Follow.NameTooLong -> context.longestWalletName()
        WalletBook.Follow.TooMany ->
            Texts.plural(context, R.plurals.too_many_addresses, WalletBook.MAX_ADDRESSES, WalletBook.MAX_ADDRESSES)
        is WalletBook.Follow.Followed -> ""
    }

    /** That the address is followed already, and of which wallet: the one [owner]. */
    private fun already(owner: String): String {
        val state = repository.state.value
        return text(R.string.already_followed, state.title(context, state.wallets.first { it.id == owner }))
    }

    private fun text(@StringRes id: Int, vararg args: Any): String = Texts.get(context, id, *args)

    companion object {
        /** The form as WalletForms keeps it (FormMemory), and what it was for: the kind of wallet and which one. */
        const val FORM = "follow"
        private const val WALLET = "wallet"
        private const val CONNECTED = "connected"

        private const val NOTE_SP = 13
        private const val SMALL_SP = 12
    }
}

/** What is said of a text that is not taken as an address for this refusal. */
@StringRes internal fun Refusal.said(): Int = when (this) {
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

/** That a name is longer than the name of a wallet or an address can be. */
internal fun Context.longestWalletName(): String =
    Texts.plural(this, R.plurals.address_name_too_long, WalletBook.MAX_NAME, WalletBook.MAX_NAME)
