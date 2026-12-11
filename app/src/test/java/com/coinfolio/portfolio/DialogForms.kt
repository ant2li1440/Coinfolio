package com.coinfolio.portfolio

import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import com.coinfolio.portfolio.ui.kit.DialogForm
import com.coinfolio.portfolio.ui.kit.FormEdges
import com.coinfolio.portfolio.ui.kit.FormLook
import com.coinfolio.portfolio.ui.kit.FormPart
import com.coinfolio.portfolio.ui.kit.KIT_DIALOG_FORM
import java.util.function.BooleanSupplier

/**
 * The form of a dialog that shows one (KitDialog.setForm), as tests find it: where it is in the dialog's window, the
 * texts it shows and its picture cut from the window's; and a form of nothing but room, for the tests of the dialog
 * round a form. Found here, so the tests hold however the dialog puts the form in its window.
 */
object DialogForms {
    /** The tag of the room a form made by [room] holds (Modifier.testTag). */
    const val ROOM = "dialog-forms-room"

    /** Where [dialog]'s form is in its window, in the window's pixels: as wide and as high as its place is shown. */
    fun place(dialog: Dialog): Rect {
        val decor = dialog.window!!.decorView
        val place = requireNotNull(UiNodes.tagged(decor, KIT_DIALOG_FORM, whole = true).singleOrNull()) {
            "The dialog shows no form"
        }
        val window = IntArray(2).also { decor.getLocationOnScreen(it) }
        return Rect(place).apply { offset(-window[0], -window[1]) }
    }

    /** The texts [dialog]'s form shows, whether in sight or not; none when it shows no form. */
    fun texts(dialog: Dialog): List<String> = mutableListOf<String>().also { out ->
        UiNodes.walk(dialog.window!!.decorView, { _, node ->
            val text = node.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ")
            if (!text.isNullOrEmpty() && node.inForm()) out += text
        }) { }
    }

    /**
     * [dialog]'s form cut from [drawn], its window drawn: with [below] pixels more under it (what of a form that
     * scrolls itself lies out of sight below, drawn with a window laid out as high as all of it).
     */
    fun cut(drawn: Bitmap, dialog: Dialog, below: Int = 0): Bitmap {
        val place = place(dialog)
        return Bitmap.createBitmap(drawn, place.left, place.top, place.width(), place.height() + below)
    }

    /** How much of [dialog]'s form lies out of sight below, in pixels: 0 when it is all in sight. */
    fun belowSight(dialog: Dialog): Int = UiScroll.belowSight(dialog.window!!.decorView)

    /**
     * A form of nothing but room (tagged [ROOM]): [wide] pixels across as it wraps (no wider than it may be) and [high]
     * pixels high, nothing round it, and one the keyboard is let open for when [typed]: as a test gave AlertDialog an
     * empty FrameLayout at least so wide and so high, or one holding a text editor.
     */
    fun room(context: Context, look: FormLook, high: Int, wide: Int = 0, typed: Boolean = false): DialogForm =
        DialogForm(context, listOf(Room(wide, high, typed)), look, FormEdges(0, 0))

    /** Whether this node is in a dialog's form: under its place. */
    private fun SemanticsNode.inForm(): Boolean = generateSequence(parent) { it.parent }
        .any { it.config.getOrNull(SemanticsProperties.TestTag) == KIT_DIALOG_FORM }

    /** The room of a form made by [room]. */
    private class Room(private val wide: Int, private val high: Int, typed: Boolean) : FormPart(0, 0, typed) {
        @Composable
        override fun Content(look: FormLook, motion: BooleanSupplier) =
            Layout(content = {}, modifier = Modifier.testTag(ROOM), measurePolicy = RoomLayout(wide, high))
    }

    /** As wide as [wide] pixels where it may be, and [high] pixels high; as wide as [wide] as it wraps. */
    private class RoomLayout(private val wide: Int, private val high: Int) : MeasurePolicy {
        override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult =
            layout(constraints.constrainWidth(wide), constraints.constrainHeight(high)) { }

        override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) =
            wide
    }
}
