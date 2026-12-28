package com.coinfolio.portfolio;

import android.graphics.Rect;

import androidx.activity.ComponentActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.compose.foundation.ScrollState;

import com.coinfolio.portfolio.ui.kit.DrawnRow;
import com.coinfolio.portfolio.ui.kit.KitPages;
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
 * The frame every screen is drawn into: one Compose view ([PageView]) for the activity's life, the window's content,
 * drawing the page above the bottom tabs; the page scrolls by itself. Each render begins a new page in it, at the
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

    /** What the page and the tabs keep clear of: the system bars, the screen's cut-out and the keyboard. */
    private static final int KEPT_CLEAR = WindowInsetsCompat.Type.systemBars()
            | WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.ime();

    /** What stays at the page's bottom is this far under the page and over what is below it, in dp. */
    private static final int FOOT_TOP = 6, FOOT_BOTTOM = 8;

    private final ComponentActivity activity;
    private final ViewKit kit;
    private final AuroraMotion motion;
    private final Host host;

    /** The bottom tabs, drawn under the page by the page's view; null before the page is first shown ([attach]). */
    private BottomBar bottomBar;
    /** How many pages have been begun: each render begins one; 0 before the first. */
    int screens;
    /** The route of the page begun last ([PageRoute]): where the page is shown in the pages' navigation graph. */
    private String route = PageRoute.START;
    /** What draws the page and the tabs under it: one Compose view, made with the first page and kept. */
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
        pageView.setFoot(null);
        pageView.setPull(pull ? new PageView.Pull(palette.accent, palette.card, host::refreshPrices) : null);
    }

    /**
     * Shows the page on screen; the bottom tabs under it show [tab] selected (null: none) or are taken away unless
     * [tabsShown]. The first call makes the page's view the window's content, kept clear of the system bars, the
     * screen's cut-out and the keyboard: the window is laid out under them all (edge to edge, AuroraTheme.applyWindow).
     */
    void attach(AuroraTheme.Palette palette, boolean tabsShown, String tab) {
        if (bottomBar == null) {
            bottomBar = new BottomBar(motion::enabled, host::navigate, host::addPurchase);
            pageView.setTabs(bottomBar);
            ViewCompat.setOnApplyWindowInsetsListener(pageView, (view, insets) -> {
                Insets clear = insets.getInsets(KEPT_CLEAR);
                pageView.keepClear(clear.left, clear.top, clear.right, clear.bottom);
                return insets;
            });
            activity.setContentView(pageView);
            pageView.requestApplyInsets();
        }
        pageView.setBackgroundColor(palette.background);
        bottomBar.update(palette, tab, tabsShown);
    }

    /** The window's content, the page with the tabs under it; null before the page is first shown ([attach]). */
    PageView shell() {
        return bottomBar != null ? pageView : null;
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
            LazyRows list = new LazyRows(pageView, padding.left, this::scrollStateChanged);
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

    /** Keeps [foot] in sight at the bottom of the page, which scrolls over it, as far from its sides as its parts. */
    void showFoot(PagePart foot) {
        Rect room = new Rect(padding.left, kit.dp(FOOT_TOP), padding.right, kit.dp(FOOT_BOTTOM));
        pageView.setFoot(KitPages.padded(foot, room));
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
