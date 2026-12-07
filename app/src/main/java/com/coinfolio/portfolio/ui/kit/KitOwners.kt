package com.coinfolio.portfolio.ui.kit

import android.content.Context
import android.content.ContextWrapper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.findViewTreeViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/** The activity [this] context is, or wraps; null when it is none. */
private tailrec fun Context.activity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/**
 * Gives the window [view] is on the lifecycle, view models and saved state of the activity the view belongs to,
 * where the window has none of its own. A page's window has them; a dialog's window and a spinner's list (a window
 * of its own) have none, and Compose cannot compose on such a window. Once given, Compose composes there by the
 * activity, as on its pages, with the window's own recomposer, which ends when the window closes. Call it once the
 * view is on its window; a view whose context is no activity changes nothing.
 */
fun ownWindowByActivity(view: View) {
    val activity = view.context.activity() ?: return
    val window = view.rootView
    if (window.findViewTreeLifecycleOwner() == null) window.setViewTreeLifecycleOwner(activity)
    if (window.findViewTreeViewModelStoreOwner() == null) window.setViewTreeViewModelStoreOwner(activity)
    if (window.findViewTreeSavedStateRegistryOwner() == null) window.setViewTreeSavedStateRegistryOwner(activity)
}
