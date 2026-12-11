package com.coinfolio.portfolio

import android.app.AlertDialog
import android.content.Context

/**
 * The platform's builder of a dialog (AlertDialog) in [context], as these dialogs gave it before Compose drew the app's
 * dialogs (KitDialog): its dialog kept and styled here. The app no longer builds a dialog so; tests compare what
 * KitDialog draws with what the platform drew, and pin how a platform dialog is styled (the app's calendar and clock
 * still are platform dialogs).
 */
internal fun AccountDialogs.builder(context: Context): AlertDialog.Builder {
    val dialogs = this
    return object : AlertDialog.Builder(context) {
        override fun create(): AlertDialog {
            dialogs.accountDialogs.removeIf { !it.isShowing }
            return super.create().also { dialogs.accountDialogs.add(it) }
        }

        override fun show(): AlertDialog = create().also(dialogs::show)
    }
}
