package com.coinfolio.portfolio;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import androidx.activity.ComponentActivity;
import androidx.compose.foundation.ScrollState;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.coinfolio.portfolio.ui.kit.DrawnRow;
import com.coinfolio.portfolio.ui.kit.PageColumnView;
import com.coinfolio.portfolio.ui.kit.PagePart;
import com.coinfolio.portfolio.ui.kit.RevealsTop;
import com.coinfolio.portfolio.ui.nav.BottomBar;

import java.util.Collections;
import java.util.List;
import java.util.function.IntFunction;

/**
 * The frame every screen is drawn into: the app shell with the bottom tabs, and per render a new
 * page root holding a scrolling [content] column. A page swaps the scroll for a Compose page that
 * scrolls by itself or, for a long home page, for a list of rows with the page's parts on top.
 */
final class ScreenFrame {
    interface Host {
        void navigate(String section);
        void addPurchase();
        /** «Потяните, чтобы обновить» on the home page. */
        void refreshPrices();
        /** The home portfolio list is on display. */
        boolean home();
        /** The home list started moving: running animations are settled. */
        void scrolling();
    }

    private final ComponentActivity activity;
    private final ViewKit kit;
    private final AuroraMotion motion;
    private final Host host;

    /** The window's root: the page on top, the bottom tabs below. */
    LinearLayout appShell;
    /** The bottom tabs (a Compose view); [bottomBar] draws them. */
    View bottomNavigation;
    private BottomBar bottomBar;
    /** The page drawn by the last render. */
    LinearLayout screenRoot;
    ScrollView scroll;
    /**
     * The page's column of Views (the sign-in page); its padding is the one a page drawn by Compose has round its
     * parts, and such a page leaves it empty.
     */
    LinearLayout content;
    /** The rows of a long list, or null. */
    RowsList rowsList;
    /** The page shown instead of the scrolling column; it scrolls by itself. Null for View pages. */
    View composePage;
    /**
     * The top row of [composePage] or of the parts over [rowsList], revealed as the page comes on screen; null for
     * View pages.
     */
    private RevealsTop composeTop;
    /** The page drawn as one Compose view in place of the column, or null. */
    PageColumnView column;
    /** How far the page drawn as one Compose view is scrolled; kept while the same page is drawn again. */
    private ScrollState columnScroll;
    SwipeRefreshLayout pullPrices;
    private boolean listMoving;

    ScreenFrame(ComponentActivity activity, ViewKit kit, AuroraMotion motion, Host host) {
        this.activity = activity;
        this.kit = kit;
        this.motion = motion;
        this.host = host;
    }

    /**
     * Starts a new page: a fresh root with an empty scrolling column, wrapped in a pull-to-refresh
     * when [pull]. [roomy] pages get wider margins. Returns the previous page's root, or null.
     */
    View begin(AuroraTheme.Palette palette, boolean roomy, boolean pull) {
        View previous = screenRoot;
        rowsList = null;
        composePage = null;
        composeTop = null;
        column = null;
        screenRoot = new LinearLayout(activity);
        screenRoot.setOrientation(LinearLayout.VERTICAL);
        screenRoot.setBackgroundColor(palette.background);
        scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(palette.background);
        content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        int side = kit.dp(roomy ? 16 : 12);
        content.setPadding(side, kit.dp(roomy ? 10 : 4), side, kit.dp(roomy ? 24 : 8));
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        pullPrices = null;
        if (pull) {
            pullPrices = new SwipeRefreshLayout(activity);
            pullPrices.setColorSchemeColors(palette.accent);
            pullPrices.setProgressBackgroundColorSchemeColor(palette.card);
            pullPrices.addView(scroll);
            SwipeRefreshLayout refresh = pullPrices;
            pullPrices.setOnRefreshListener(() -> {
                refresh.setRefreshing(false);
                host.refreshPrices();
            });
            screenRoot.addView(pullPrices, new LinearLayout.LayoutParams(-1, 0, 1));
        } else {
            screenRoot.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        }
        return previous;
    }

    /**
     * Puts the new page in the shell in place of [previous]; the bottom tabs show [tab] selected
     * (null: none) or are hidden unless [tabsShown]. The shell is created on the first call.
     */
    void attach(View previous, AuroraTheme.Palette palette, boolean tabsShown, String tab) {
        if (appShell == null) {
            appShell = new LinearLayout(activity);
            appShell.setOrientation(LinearLayout.VERTICAL);
            appShell.setOnApplyWindowInsetsListener((view, insets) -> {
                view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
                return insets;
            });
            bottomBar = new BottomBar(activity, motion::enabled, host::navigate, host::addPurchase);
            bottomNavigation = bottomBar.getView();
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, kit.dp(66));
            size.setMargins(kit.dp(12), kit.dp(3), kit.dp(12), kit.dp(6));
            appShell.addView(bottomNavigation, size);
            activity.setContentView(appShell);
            appShell.requestApplyInsets();
        }
        appShell.setBackgroundColor(palette.background);
        if (previous != null) appShell.removeView(previous);
        appShell.addView(screenRoot, 0, new LinearLayout.LayoutParams(-1, 0, 1));
        bottomNavigation.setVisibility(tabsShown ? View.VISIBLE : View.GONE);
        bottomBar.update(palette, tab);
    }

    /**
     * Shows [count] rows made by [makeRow] in a list, drawn by it, in Compose, under the page's parts
     * ([showRowsTop]); the first call on a page replaces the scroll with the list. Rows are [rowGap] apart.
     */
    void showRows(int count, IntFunction<DrawnRow> makeRow, int rowGap) {
        list().setRows(count, makeRow, rowGap);
    }

    /**
     * The list of rows; the first call on a page puts it in the scroll's place, or, once the page is drawn as one
     * Compose view (a portfolio grown long), in that view's place, with the view's parts at the list's top.
     */
    private RowsList list() {
        if (rowsList == null) {
            View place = composePage != null ? composePage : scroll;
            ViewGroup parent = composePage != null ? (ViewGroup) composePage.getParent() : takeScrollPlace();
            int index = parent.indexOfChild(place);
            ViewGroup.LayoutParams size = place.getLayoutParams();
            parent.removeView(place);
            LazyRows list = new LazyRows(activity, kit.dp(12), this::scrollStateChanged);
            rowsList = list;
            composeTop = list;
            listMoving = false;
            parent.addView(list.view(), index, size);
            // Until the page gives it its parts, the list's top is the column's padding, as the empty column was.
            list.setTop(column != null ? column.getParts() : Collections.emptyList(), padding());
            composePage = null;
            column = null;
            if (parent instanceof SwipeRefreshLayout) {
                ((SwipeRefreshLayout) parent).setOnChildScrollUpCallback((layout, child) -> list.canScroll(-1));
            }
        }
        return rowsList;
    }

    /** The page's [parts] over the rows of the list, with the column's padding round them, as [showColumn] has them. */
    void showRowsTop(List<PagePart> parts) {
        list().setTop(parts, padding());
    }

    /** Puts [page], drawn by Compose with [top] as its top row, where the page's scroll was. */
    void showComposePage(View page, RevealsTop top) {
        ViewGroup parent = takeScrollPlace();
        int index = parent.indexOfChild(scroll);
        ViewGroup.LayoutParams size = scroll.getLayoutParams();
        parent.removeView(scroll);
        if (page.getParent() != null) ((ViewGroup) page.getParent()).removeView(page);
        parent.addView(page, index, size);
        composePage = page;
        composeTop = top;
    }

    /** The top row of the page drawn by Compose, or null for a page of Views. */
    RevealsTop composeTop() {
        return composeTop;
    }

    /** The padding the page's column has (in pixels), for a page drawn by Compose to have round its parts. */
    Rect padding() {
        return new Rect(content.getPaddingLeft(), content.getPaddingTop(), content.getPaddingRight(),
                content.getPaddingBottom());
    }

    /**
     * Draws the page as one Compose view of [parts] in place of the scroll, with the column's padding round them;
     * [keepScroll]: the page drawn last is this one, which stays where it was scrolled to. Otherwise the page starts
     * [top] pixels down: a tab where it was left, any other page at its top (0).
     */
    void showColumn(List<PagePart> parts, boolean keepScroll, int top) {
        if (!keepScroll || columnScroll == null) columnScroll = new ScrollState(top);
        column = new PageColumnView(activity, parts, padding(), columnScroll);
        showComposePage(column, column);
        // The home page's pull refreshes prices only at the page's top, as with the scroll.
        ScrollState scrolled = columnScroll;
        if (column.getParent() instanceof SwipeRefreshLayout) {
            ((SwipeRefreshLayout) column.getParent()).setOnChildScrollUpCallback(
                    (layout, child) -> scrolled.getValue() > 0);
        }
    }

    /** [list] started or stopped [moving]; only the current list on the home page is tracked. */
    void scrollStateChanged(RowsList list, boolean moving) {
        if (list != rowsList || !host.home()) return;
        listMoving = moving;
        if (moving) host.scrolling();
    }

    /** The home list is at rest, so rows may be rebuilt without a jump. */
    boolean listIdle() {
        return !listMoving;
    }

    /** How far the page drawn as one Compose view is scrolled; null for any other page. */
    ScrollState columnScroll() {
        return column != null ? columnScroll : null;
    }

    /** What moves when the page changes: the Compose page, the list or the scroll. */
    View page() {
        if (composePage != null) return composePage;
        return rowsList == null ? scroll : rowsList.view();
    }

    /** The scroll's parent, with the column taken out of the scroll for a new owner. */
    private ViewGroup takeScrollPlace() {
        scroll.removeView(content);
        return (ViewGroup) scroll.getParent();
    }
}
