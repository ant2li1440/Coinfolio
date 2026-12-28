package com.coinfolio.portfolio

import android.app.Activity
import android.content.DialogInterface
import com.coinfolio.portfolio.data.wallets.AddressKind
import com.coinfolio.portfolio.data.wallets.HexAddress
import com.coinfolio.portfolio.data.wallets.Network
import com.coinfolio.portfolio.ui.kit.DialogForm
import com.coinfolio.portfolio.ui.kit.FormButton
import com.coinfolio.portfolio.ui.kit.FormTone
import com.coinfolio.portfolio.ui.kit.KitForm

/**
 * Asks which network an address is of when only its owner can tell: Sui, Aptos and Starknet write theirs alike, and a
 * private key looks the same, which the question says.
 */
internal class NetworkQuestion(private val activity: Activity, private val host: WalletsHost) {
    /** Tells [chosen] the network chosen; runs [cancelled] when none was: what was pasted may have been a key. */
    fun ask(cancelled: () -> Unit, chosen: (AddressKind) -> Unit) {
        lateinit var dialog: KitDialog
        val networks = HexAddress.KINDS.flatMap { Network.of(it) }.map { network ->
            KitForm.button(
                FormButton(network.title, false) {
                    dialog.dismiss()
                    chosen(network.kind)
                },
            )
        }
        val note = KitForm.note(Texts.get(activity, R.string.which_network_note), NOTE_SP, FormTone.INK)
        dialog = host.question().setTitle(Texts.get(activity, R.string.which_network))
            .setForm(DialogForm(activity, listOf(note) + networks, host.formLook()))
            .setNegativeButton(Texts.get(activity, R.string.cancel), null)
            .setOnCancelListener { cancelled() }
            .show()
        dialog.setButtonAction(DialogInterface.BUTTON_NEGATIVE) { dialog.cancel() }
    }

    private companion object {
        const val NOTE_SP = 13
    }
}
