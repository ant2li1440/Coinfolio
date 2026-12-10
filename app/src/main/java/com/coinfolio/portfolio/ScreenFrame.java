package com.coinfolio.portfolio;

import android.graphics.Rect;
import android.view.View;
import android.widget.LinearLayout;

import androidx.activity.ComponentActivity;
import androidx.compose.foundation.ScrollState;

import com.coinfolio.portfolio.ui.kit.DrawnRow;
import com.coinfolio.portfolio.ui.kit.PageColumn;
import com.coinfolio.portfolio.ui.kit.PageContent;
import com.coinfolio.portfolio.ui.kit.PagePart;
import com.coinfolio.portfolio.ui.kit.PageView;
import com.coinfolio.portfolio.ui.kit.RevealsTop;
import com.coinfolio.portfolio.ui.nav.BottomBar;
import com.coinfolio.portfolio.ui.nav.PageRoute;

import java.util.Collections;
import java.util.List;
import java.util.function.IntFunction;

/**
 * The frame every screen is drawn into: the app shell with the page above the bottom tabs. The page is one Compose
 * view ([PageView]) for the activity's life, which scrolls by itself; each render begins a new page in it, at the
 * page's route in the pages' navigation graph: the page's parts or, for a long home page, a list of rows with the
 * page's parts on top, pulled to refresh prices on the home page.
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
    /** How many pages have been begun: each render begins one; 0 before the first. */
    int screens;
    /** The route of the page begun last ([PageRoute]): where the page is shown in the pages' navigation graph. */
    private String route = PageRoute.START;
    /** What draws the page: one Compose view, made with the first page and kept. */
    PageView pageView;
    /** The room round the page's parts (in pixels), as the page's column of Views had round its Views. */
    private Rect padding;
    /** The rows of a long list, or null. */
    RowsList rowsList;
    /** The top row of the page, revealed as the page comes on screen. */
    private RevealsTop composeTop;
    /** The page's parts in place of the column, or null. */
    PageColumn column;
    /** How far the page drawn as one Compose view is scrolled; kept while the same page is drawn again. */
    private ScrollState columnScroll;
    private boolean listMoving;

    ScreenFrame(ComponentActivity activity, ViewKit kit, AuroraMotion motion, Host host) {
        this.activity = activity;
        this.kit = kit;
        this.motion = motion;
        this.host = host;
    }

    /**
     * Starts a new page at [route], showing nothing yet, pulled to refresh prices when [pull]. [roomy] pages get wider
     * margins.
     */
    void begin(AuroraTheme.Palette palette, boolean roomy, boolean pull, String route) {
        screens++;
        this.route = route;
        rowsList = null;
        composeTop = null;
        column = null;
        int side = kit.dp(roomy ? 16 : 12);
        padding = new Rect(side, kit.dp(roomy ? 10 : 4), side, kit.dp(roomy ? 24 : 8));
        if (pageView == null) pageView = new PageView(activity, null);
        pageView.show(route, null);
        pageView.setPull(pull ? new PageView.Pull(palette.accent, palette.card, host::refreshPrices) : null);
    }

    /**
     * Shows the page in the shell; the bottom tabs show [tab] selected (null: none) or are hidden unless
     * [tabsShown]. The shell is created, with the page in it, on the first call.
     */
    void attach(AuroraTheme.Palette palette, boolean tabsShown, String tab) {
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
            appShell.addView(pageView, new LinearLayout.LayoutParams(-1, 0, 1));
            appShell.addView(bottomNavigation, size);
            activity.setContentView(appShell);
            appShell.requestApplyInsets();
        }
        appShell.setBackgroundColor(palette.background);
        bottomNavigation.setVisibility(tabsShown ? View.VISIBLE : View.GONE);
        bottomBar.update(palette, tab);
    }

    /**
     * Shows [count] rows made by [makeRow] in a list, drawn by it, in Compose, under the page's parts
     * ([showRowsTop]); the first call on a page puts the list on the page. Rows are [rowGap] apart.
     */
    void showRows(int count, IntFunction<DrawnRow> makeRow, int rowGap) {
        list().setRows(count, makeRow, rowGap);
    }

    /**
     * The list of rows; the first call on a page puts it on the page, or, once the page shows its parts (a portfolio
     * grown long), in their place, with the parts at the list's top.
     */
    private RowsList list() {
        if (rowsList == null) {
            LazyRows list = new LazyRows(pageView, kit.dp(12), this::scrollStateChanged);
            // Until the page gives it its parts, the list's top is the page's padding.
            list.setTop(column != null ? column.getParts() : Collections.emptyList(), padding());
            pageView.show(route, list);
            rowsList = list;
            composeTop = list;
            listMoving = false;
            column = null;
        }
        return rowsList;
    }

    /** The page's [parts] over the rows of the list, with the page's padding round them, as [showColumn] has them. */
    void showRowsTop(List<PagePart> parts) {
        list().setTop(parts, padding());
    }

    /** Shows [page], drawn by Compose with [top] as its top row, on the page, in place of what it showed before. */
    void showPage(PageContent page, RevealsTop top) {
        pageView.show(route, page);
        composeTop = top;
        rowsList = null;
    }

    /** The top row of the page, or null before the page is shown. */
    RevealsTop composeTop() {
        return composeTop;
    }

    /** The room round the page's parts (in pixels): 16dp at the sides of a roomy page, 12dp of another. */
    Rect padding() {
        return new Rect(padding);
    }

    /**
     * Shows the page's [parts] one under another, with the page's padding round them;
     * [keepScroll]: the page drawn last is this one, which stays where it was scrolled to. Otherwise the page starts
     * [top] pixels down: a tab where it was left, any other page at its top (0).
     */
    void showColumn(List<PagePart> parts, boolean keepScroll, int top) {
        if (!keepScroll || columnScroll == null) columnScroll = new ScrollState(top);
        column = new PageColumn(parts, padding(), columnScroll);
        showPage(column, column);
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

    /** How far the page showing its parts ([showColumn]) is scrolled; null for any other page. */
    ScrollState columnScroll() {
        return column != null ? columnScroll : null;
    }

    /** What moves when the page changes: the page's Compose view; null before the page shows anything. */
    PageView page() {
        return pageView != null && pageView.getContent() != null ? pageView : null;
    }
}
