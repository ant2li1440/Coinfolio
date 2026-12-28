package com.coinfolio.portfolio.ui.nav

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraph
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.DialogNavigator
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.createGraph
import androidx.navigation.navArgument
import com.coinfolio.portfolio.ui.kit.PageContent

/**
 * The app's pages as one navigation graph: every route of [PageRoute] (each section, a coin's page and its value
 * history, a connected wallet's page) and the sign-in page is a destination, drawn where the page is ([Host]).
 *
 * Where the user is stays the app's to say (its navigator, which Back goes through first): [show] puts the graph's
 * back stack where the page shown is, as [PageRoute.stack] lays it out, and the page on top of it draws what it is
 * given, drawn afresh for each page given. The graph never moves by itself: not even on Back, which the app takes
 * itself (see BackNavigation) and the graph is never told of ([Host]).
 */
class PageNav(context: Context) {
    /** A page shown at [route]: what it [page] shows. */
    private class Shown(val route: String, val page: PageContent)

    private val shown = mutableStateOf<Shown?>(null)

    /** The routes of the graph's back stack, the page shown last: put there by [show] alone, so known here. */
    private val routes = ArrayList<String>()

    /**
     * The graph's controller: its back stack is where the page shown is ([show]). It draws pages and dialogs, as the
     * controller a NavHost remembers for itself does.
     */
    val controller = NavHostController(context).apply {
        navigatorProvider.addNavigator(ComposeNavigator())
        navigatorProvider.addNavigator(DialogNavigator())
    }

    private val graph: NavGraph

    /**
     * Where the graph would take Back from, if it were ever pressed there: a dispatcher of its own that nothing
     * presses, so the screen's Back is the app's alone and the graph's stack moves only as [show] puts it.
     */
    private val noBack: OnBackPressedDispatcherOwner

    init {
        val activity = activityOf(context)
        noBack = object : OnBackPressedDispatcherOwner {
            override val onBackPressedDispatcher = OnBackPressedDispatcher()
            override val lifecycle: Lifecycle get() = activity.lifecycle
        }
        // The graph's pages live and keep their state as the screen does; set before the graph, as a NavHost sets them.
        controller.setLifecycleOwner(activity)
        controller.setViewModelStore(activity.viewModelStore)
        graph = controller.createGraph(startDestination = PageRoute.START) {
            for (route in PageRoute.SECTIONS + PageRoute.SIGN_IN) composable(route) { Destination(it) }
            val coin = listOf(navArgument(PageRoute.COIN_ARGUMENT) { type = NavType.StringType })
            composable(PageRoute.COIN, coin) { Destination(it) }
            composable(PageRoute.COIN_HISTORY, coin) { Destination(it) }
            val wallet = listOf(navArgument(PageRoute.WALLET_ARGUMENT) { type = NavType.StringType })
            composable(PageRoute.WALLET, wallet) { Destination(it) }
        }
        controller.graph = graph
        routes += PageRoute.START
    }

    /** What the page shows; null before it is given any. */
    val page: PageContent? get() = shown.value?.page

    /** The routes of the graph's back stack, the page shown last: as [PageRoute.stack] lays out the page shown. */
    val stack: List<String> get() = routes.toList()

    /** The route of the page shown: where the graph's back stack is; the home page before any page is shown. */
    val route: String get() = stack.lastOrNull() ?: PageRoute.START

    /**
     * Shows [page] at [route] (none: nothing is drawn until a page is given): the graph's back stack is put where
     * [route] is, at once. Told from outside Compose, so the page is written in a snapshot of its own and applied at
     * once (see SyncLine).
     */
    fun show(route: String, page: PageContent?) {
        val stack = PageRoute.stack(route)
        go(stack)
        Snapshot.withMutableSnapshot { shown.value = page?.let { Shown(stack.last(), it) } }
    }

    /** The graph's back stack becomes [target]: the pages it shares with it stay, the others go or are opened. */
    private fun go(target: List<String>) {
        val now = stack
        if (now == target) return
        routes.clear()
        routes += target
        val kept = now.zip(target).takeWhile { (was, will) -> was == will }.size
        if (kept == 0) {
            // Nothing in common: the back stack starts anew from the first page.
            controller.navigate(target.first()) { popUpTo(graph.id) { inclusive = true } }
        } else {
            repeat(now.size - kept) { controller.popBackStack() }
        }
        for (next in target.drop(maxOf(kept, 1))) controller.navigate(next)
    }

    /**
     * The graph, drawn by Compose: the page on top of its back stack. Nothing moves as it changes ([show]), and Back
     * is not the graph's to take ([noBack]).
     */
    @Composable
    fun Host(modifier: Modifier = Modifier) {
        CompositionLocalProvider(LocalOnBackPressedDispatcherOwner provides noBack) {
            NavHost(
                controller,
                graph,
                modifier,
                enterTransition = { EnterTransition.None },
                exitTransition = { ExitTransition.None },
                popEnterTransition = { EnterTransition.None },
                popExitTransition = { ExitTransition.None },
            )
        }
    }

    /** The page at [entry]'s route: drawn while the graph shows it, as given at that route ([show]). */
    @Composable
    private fun AnimatedContentScope.Destination(entry: NavBackStackEntry) {
        val now = shown.value
        // A page the graph leaves draws nothing in the frame it is left in: the page now shown is drawn instead.
        if (transition.targetState == EnterExitState.Visible && now != null && now.route == routeOf(entry)) {
            // Each page is drawn afresh, remembering nothing of the page before it, as a new View for each page did.
            key(now.page) { now.page.Content() }
        }
    }

    private companion object {
        /** The arguments of the route patterns: a coin's and a wallet's. */
        val ARGUMENTS = listOf(PageRoute.COIN_ARGUMENT, PageRoute.WALLET_ARGUMENT)

        /** The route [entry] is at, its argument filled in; null for an entry with no route. */
        fun routeOf(entry: NavBackStackEntry): String? {
            val pattern = entry.destination.route ?: return null
            return ARGUMENTS.fold(pattern) { route, name ->
                entry.arguments?.getString(name)?.let { route.replace("{$name}", it) } ?: route
            }
        }

        /** The activity [context] is, or wraps. */
        fun activityOf(context: Context): ComponentActivity {
            var at = context
            while (at !is ComponentActivity) at = (at as ContextWrapper).baseContext
            return at
        }
    }
}
