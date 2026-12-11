package com.coinfolio.portfolio

import android.app.Dialog
import android.content.Context
import android.content.DialogInterface
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams
import android.view.Window
import android.view.WindowManager
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ComposeView
import com.coinfolio.portfolio.ui.kit.KitDialogButton
import com.coinfolio.portfolio.ui.kit.KitDialogChoices
import com.coinfolio.portfolio.ui.kit.KitDialogFrame
import com.coinfolio.portfolio.ui.kit.KitDialogLook
import com.coinfolio.portfolio.ui.kit.KitDialogParts
import com.coinfolio.portfolio.ui.kit.KitDialogWindow
import com.coinfolio.portfolio.ui.kit.ownWindowByActivity
import java.util.function.BooleanSupplier

/**
 * A dialog of a title, a message, a list of choices or a form, and buttons, drawn by Compose (KitDialogFrame) as the
 * platform's AlertDialog drew it, in a window of the same theme (the theme's alertDialogTheme), so it opens, sits on
 * screen and closes as that did. A tap on a button tells its listener and then closes the dialog, each on a later
 * turn of the main thread, as AlertDialog does (a button given an action of its own runs it instead: a form's check);
 * so does a tap on a row of a list of actions, and one on a row of a list to pick one of checks the row and tells the
 * listener, leaving the dialog open. A button held while [motion] (the app's motion) is on shrinks a little. What it
 * shows is set from outside Compose, so each change is written in a snapshot of its own and applied at once (as
 * KitLineText writes what a line says); it is drawn in the next frame.
 */
@Suppress("TooManyFunctions") // its setters are AlertDialog's, so the dialogs are set up alike
class KitDialog(context: Context, private val motion: BooleanSupplier) : Dialog(context, alertTheme(context)) {
    private var title by mutableStateOf<String?>(null)
    private var form by mutableStateOf<View?>(null)
    private var message by mutableStateOf<String?>(null)
    private val labels = mutableStateMapOf<Int, String>()
    private val unusable = mutableStateMapOf<Int, Boolean>()
    private val listeners = HashMap<Int, DialogInterface.OnClickListener?>()
    private val actions = HashMap<Int, Runnable>()
    private var rows by mutableStateOf<List<String>?>(null)
    private var checked by mutableStateOf<Int?>(null)
    private var picked: DialogInterface.OnClickListener? = null
    private var look by mutableStateOf(KitDialogLook(Color.BLACK, Color.BLACK, Color.GRAY))
    private val handler = Handler(Looper.getMainLooper())

    /**
     * Whether the window is as wide as what it shows, as a dialog's window is: the platform lays such a window out
     * first at its preferred dialog width, so a title wider than that goes on two lines (TitleFit). A form shown
     * across the screen (AccountDialogs.showForm) is not: its title has all of the screen, as AlertDialog's has there.
     * Read from the window's own layout as it changes (onWindowAttributesChanged).
     */
    private lateinit var wraps: MutableState<Boolean>

    init {
        // As AlertDialog's window: the dialog draws its own title.
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        wraps = mutableStateOf(window?.attributes?.width == LayoutParams.WRAP_CONTENT)
    }

    /** The window's layout changed: a form set across the screen gives its title all of it from the next frame. */
    override fun onWindowAttributesChanged(params: WindowManager.LayoutParams) {
        super.onWindowAttributesChanged(params)
        // Told from Dialog's own constructor too, before this dialog's fields are set: init reads the window then.
        if (!::wraps.isInitialized) return
        Snapshot.withMutableSnapshot { wraps.value = params.width == LayoutParams.WRAP_CONTENT }
    }

    override fun setTitle(title: CharSequence?) {
        super.setTitle(title)
        Snapshot.withMutableSnapshot { this.title = title?.toString() }
    }

    /** The text under the title. */
    fun setMessage(message: CharSequence?) {
        Snapshot.withMutableSnapshot { this.message = message?.toString() }
    }

    /**
     * The button in the place [which] (DialogInterface.BUTTON_POSITIVE, _NEGATIVE or _NEUTRAL) says [label]; a tap
     * tells [listener], if any, and closes the dialog.
     */
    fun setButton(which: Int, label: CharSequence, listener: DialogInterface.OnClickListener?) {
        require(which in PLACES) { "No place $which for a button" }
        listeners[which] = listener
        Snapshot.withMutableSnapshot { labels[which] = label.toString() }
    }

    /**
     * The list of choices: its [rows]; [checked] is the row checked in a list to pick one of (-1 when none is), or
     * null for a list of actions. A tap on a row tells [listener], if any, which: on a row of a list of actions it then
     * closes the dialog; on a row of a list to pick one of, it checks the row first and the dialog stays open.
     */
    fun setChoices(rows: Array<out CharSequence>, checked: Int?, listener: DialogInterface.OnClickListener?) {
        picked = listener
        Snapshot.withMutableSnapshot {
            this.rows = rows.map(CharSequence::toString)
            this.checked = checked
        }
    }

    /**
     * The form under the title, in place of a message or a list: [view], its fields, as AlertDialog.setView shows it
     * (KitDialogForm).
     */
    fun setView(view: View) {
        Snapshot.withMutableSnapshot { form = view }
    }

    /** The form set by [setView], or null: it is in the window only once Compose has laid the dialog out. */
    val formView: View? get() = form

    /**
     * A tap on the button in the place [which] runs [action] at once, instead of telling the button's listener and
     * closing the dialog, as a listener set on AlertDialog's own button does: a form checks what was typed, and
     * closes the dialog itself once it is right.
     */
    fun setButtonAction(which: Int, action: Runnable) {
        require(which in PLACES) { "No place $which for a button" }
        actions[which] = action
    }

    /** Whether the button in the place [which] can be used: one that cannot is muted and does nothing when tapped. */
    fun setButtonUsable(which: Int, usable: Boolean) {
        Snapshot.withMutableSnapshot { unusable[which] = !usable }
    }

    /** Draws the dialog in [look]'s colours from now on: as it opens, and when the theme changes (AccountDialogs). */
    fun restyle(look: KitDialogLook) {
        Snapshot.withMutableSnapshot { this.look = look }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val window = window ?: return
        // No text field: the keyboard stays as it was, as AlertDialog leaves it; a form that takes text lets it open.
        if (form?.let(::takesText) != true) {
            val keyboard = WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
            window.setFlags(keyboard, keyboard)
        }
        ownWindowByActivity(window.decorView)
        val narrowest = narrowest(context)
        val frame = ComposeView(context).apply {
            setContent { KitDialogFrame(parts(), look, motion, KitDialogWindow(narrowest, wraps.value)) }
        }
        setContentView(frame, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    private fun parts() = KitDialogParts(
        title,
        message,
        PLACES.filter { it in labels }.map { which ->
            KitDialogButton(which, labels.getValue(which), unusable[which] != true) { press(which) }
        },
        rows?.let { KitDialogChoices(it, checked, ::pick) },
        form,
    )

    /**
     * As AlertDialog's button: its listener is told on the main thread's next turn, and the dialog closes after; a
     * button that cannot be used does nothing.
     */
    private fun press(which: Int) {
        if (unusable[which] == true) return
        val action = actions[which]
        if (action != null) {
            action.run()
        } else {
            listeners[which]?.let { listener -> handler.post { listener.onClick(this, which) } }
            handler.post { dismiss() }
        }
    }

    /**
     * As AlertDialog's list: on the main thread's next turn, a row of a list to pick one of is checked and the
     * listener told; a row of a list of actions tells the listener and the dialog closes.
     */
    private fun pick(row: Int) {
        handler.post {
            val single = checked != null
            if (single) Snapshot.withMutableSnapshot { checked = row }
            picked?.onClick(this, row)
            if (!single) dismiss()
        }
    }

    /**
     * Builds a [KitDialog] as AlertDialog.Builder builds an AlertDialog: what was set, then [create] or [show]. Open,
     * so the account's dialogs can translate its texts and keep the dialogs it makes (AccountDialogs.question).
     */
    @Suppress("TooManyFunctions") // each is one of AlertDialog.Builder's, so the dialogs are built alike
    open class Builder(private val context: Context, private val motion: BooleanSupplier) {
        private var title: CharSequence? = null
        private var message: CharSequence? = null
        private var choices: Triple<Array<out CharSequence>, Int?, DialogInterface.OnClickListener?>? = null
        private var view: View? = null
        private val buttons = LinkedHashMap<Int, Pair<CharSequence, DialogInterface.OnClickListener?>>()
        private var cancelable = true
        private var dismissed: DialogInterface.OnDismissListener? = null
        private var cancelled: DialogInterface.OnCancelListener? = null

        open fun setTitle(title: CharSequence?): Builder = apply { this.title = title }

        open fun setMessage(message: CharSequence?): Builder = apply { this.message = message }

        open fun setPositiveButton(label: CharSequence, listener: DialogInterface.OnClickListener?): Builder =
            apply { buttons[DialogInterface.BUTTON_POSITIVE] = label to listener }

        open fun setNegativeButton(label: CharSequence, listener: DialogInterface.OnClickListener?): Builder =
            apply { buttons[DialogInterface.BUTTON_NEGATIVE] = label to listener }

        open fun setNeutralButton(label: CharSequence, listener: DialogInterface.OnClickListener?): Builder =
            apply { buttons[DialogInterface.BUTTON_NEUTRAL] = label to listener }

        /** A list of actions: a tap on a row tells [listener] which, and closes the dialog. */
        open fun setItems(items: Array<out CharSequence>, listener: DialogInterface.OnClickListener?): Builder =
            apply { choices = Triple(items, null, listener) }

        /**
         * A list to pick one of, the row [checkedItem] checked (none when -1): a tap on a row checks it and tells
         * [listener] which; the dialog stays open.
         */
        open fun setSingleChoiceItems(
            items: Array<out CharSequence>,
            checkedItem: Int,
            listener: DialogInterface.OnClickListener?,
        ): Builder = apply { choices = Triple(items, checkedItem, listener) }

        /** A form under the title (KitDialog.setView). */
        open fun setView(view: View): Builder = apply { this.view = view }

        fun setCancelable(cancelable: Boolean): Builder = apply { this.cancelable = cancelable }

        fun setOnDismissListener(listener: DialogInterface.OnDismissListener?): Builder =
            apply { dismissed = listener }

        fun setOnCancelListener(listener: DialogInterface.OnCancelListener?): Builder = apply { cancelled = listener }

        /** The dialog, not shown yet; closed by a tap outside it while it can be cancelled, as AlertDialog. */
        open fun create(): KitDialog = KitDialog(context, motion).also { dialog ->
            title?.let(dialog::setTitle)
            dialog.setMessage(message)
            choices?.let { (rows, checked, listener) -> dialog.setChoices(rows, checked, listener) }
            view?.let(dialog::setView)
            for ((which, button) in buttons) dialog.setButton(which, button.first, button.second)
            dialog.setCancelable(cancelable)
            if (cancelable) dialog.setCanceledOnTouchOutside(true)
            dialog.setOnCancelListener(cancelled)
            dialog.setOnDismissListener(dismissed)
        }

        open fun show(): KitDialog = create().also(KitDialog::show)
    }

    private companion object {
        /** The places of the buttons along the row, as AlertDialog has them: neutral, negative, positive. */
        val PLACES = listOf(
            DialogInterface.BUTTON_NEUTRAL,
            DialogInterface.BUTTON_NEGATIVE,
            DialogInterface.BUTTON_POSITIVE,
        )

        /**
         * Whether [view] or a view in it takes text: AlertDialog then lets the keyboard open for the dialog, as it
         * checks a view of its own.
         */
        fun takesText(view: View): Boolean = view.onCheckIsTextEditor() ||
            (view is ViewGroup && (0 until view.childCount).any { takesText(view.getChildAt(it)) })

        /**
         * The narrowest the window of a dialog in [context]'s theme can be, pixels, as DecorView makes a window as
         * wide as its content no narrower: the theme's windowMinWidthMinor across a phone held upright, its
         * windowMinWidthMajor across one held on its side; 0 where the theme names none.
         */
        fun narrowest(context: Context): Int {
            val resources = context.resources
            val upright = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
            val attribute = if (upright) android.R.attr.windowMinWidthMinor else android.R.attr.windowMinWidthMajor
            val value = TypedValue()
            if (!context.theme.resolveAttribute(attribute, value, true)) return 0
            val metrics = resources.displayMetrics
            val across = metrics.widthPixels.toFloat()
            return when (value.type) {
                TypedValue.TYPE_DIMENSION -> value.getDimension(metrics).toInt()
                TypedValue.TYPE_FRACTION -> value.getFraction(across, across).toInt()
                else -> 0
            }
        }

        /** The theme AlertDialog.Builder gives its dialog in [context]: the theme's alertDialogTheme. */
        fun alertTheme(context: Context): Int =
            TypedValue().also { context.theme.resolveAttribute(android.R.attr.alertDialogTheme, it, true) }.resourceId
    }
}
