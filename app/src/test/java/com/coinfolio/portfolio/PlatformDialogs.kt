package com.coinfolio.portfolio

import android.app.AlertDialog
import android.content.Context
import android.content.DialogInterface
import android.view.View

/**
 * The platform's builder of a dialog (AlertDialog) in [context], as these dialogs gave it before Compose drew the app's
 * dialogs (KitDialog): its texts translated, its dialog kept and styled here. The app no longer builds a dialog so;
 * tests compare what KitDialog draws with what the platform drew, and pin how a platform dialog is styled (the app's
 * calendar and clock still are platform dialogs).
 */
internal fun AccountDialogs.builder(context: Context): AlertDialog.Builder {
    val dialogs = this
    return object : AlertDialog.Builder(context) {
        override fun setTitle(title: CharSequence?): AlertDialog.Builder = super.setTitle(I18n.tr(title))

        override fun setMessage(message: CharSequence?): AlertDialog.Builder = super.setMessage(I18n.tr(message))

        override fun setPositiveButton(label: CharSequence?, listener: DialogInterface.OnClickListener?):
            AlertDialog.Builder = super.setPositiveButton(I18n.tr(label), listener)

        override fun setNegativeButton(label: CharSequence?, listener: DialogInterface.OnClickListener?):
            AlertDialog.Builder = super.setNegativeButton(I18n.tr(label), listener)

        override fun setNeutralButton(label: CharSequence?, listener: DialogInterface.OnClickListener?):
            AlertDialog.Builder = super.setNeutralButton(I18n.tr(label), listener)

        override fun setItems(items: Array<CharSequence>?, listener: DialogInterface.OnClickListener?):
            AlertDialog.Builder = super.setItems(I18n.tr(items), listener)

        override fun setSingleChoiceItems(
            items: Array<CharSequence>?,
            checked: Int,
            listener: DialogInterface.OnClickListener?,
        ): AlertDialog.Builder = super.setSingleChoiceItems(I18n.tr(items), checked, listener)

        override fun setMultiChoiceItems(
            items: Array<CharSequence>?,
            checked: BooleanArray?,
            listener: DialogInterface.OnMultiChoiceClickListener?,
        ): AlertDialog.Builder = super.setMultiChoiceItems(I18n.tr(items), checked, listener)

        override fun setView(view: View?): AlertDialog.Builder {
            I18n.translateTree(view)
            return super.setView(view)
        }

        override fun create(): AlertDialog {
            dialogs.accountDialogs.removeIf { !it.isShowing }
            return super.create().also { dialogs.accountDialogs.add(it) }
        }

        override fun show(): AlertDialog = create().also(dialogs::show)
    }
}
