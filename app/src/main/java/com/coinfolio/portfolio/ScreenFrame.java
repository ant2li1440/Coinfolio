package com.coinfolio.portfolio;

import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;

import androidx.activity.ComponentActivity;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.coinfolio.portfolio.ui.nav.BottomBar;

import java.util.function.IntFunction;

/**
 * The frame every screen is drawn into: the app shell with the bottom tabs, and per render a new
 * page root holding a scrolling [content] column. A page may swap the scroll for a list of rows
 * (the column becomes the list's header) or for a Compose page that scrolls by itself.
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
    /** The page's column; the first item of [rowsList] or [composePage] when one replaces [scroll]. */
    LinearLayout content;
    /** The rows of a long list, or null. */
    ListView rowsList;
    /** The page shown instead of the scrolling column; it scrolls by itself. Null for View pages. */
    View composePage;
    SwipeRefreshLayout pullPrices;
    private int listState = AbsListView.OnScrollListener.SCROLL_STATE_IDLE;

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
     * Shows [count] rows made by [makeRow] in a list below the column; the first call on a page
     * replaces the scroll with the list. Rows are [rowGap] apart.
     */
    void showRows(int count, IntFunction<View> makeRow, int rowGap) {
        if (rowsList == null) {
            ListView list = new ListView(activity);
            rowsList = list;
            list.setDivider(null);
            list.setItemsCanFocus(true);
            listState = AbsListView.OnScrollListener.SCROLL_STATE_IDLE;
            list.setOnScrollListener(new AbsListView.OnScrollListener() {
                @Override public void onScrollStateChanged(AbsListView view, int state) {
                    scrollStateChanged(view, state);
                }

                @Override public void onScroll(AbsListView view, int first, int visible, int total) {}
            });
            ViewGroup parent = takeScrollPlace();
            int index = parent.indexOfChild(scroll);
            ViewGroup.LayoutParams size = scroll.getLayoutParams();
            parent.removeView(scroll);
            // ListView can inspect an offscreen fixed header before its first attachment.
            content.setLayoutParams(new AbsListView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            list.addHeaderView(content, null, false);
            parent.addView(list, index, size);
            if (parent instanceof SwipeRefreshLayout) {
                ((SwipeRefreshLayout) parent)
                        .setOnChildScrollUpCallback((layout, child) -> list.canScrollVertically(-1));
            }
        }
        rowsList.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return count; }
            @Override public Object getItem(int position) { return position; }
            @Override public long getItemId(int position) { return position; }
            /**
             * Each row gets a new slot. A slot the list recycles is out of the list but still attached to the
             * window, so a Compose view added to it (a coin's sparkline) would find no lifecycle among its parents
             * and fail; the recycled slot only lets its old row go.
             */
            @Override public View getView(int position, View recycled, ViewGroup parent) {
                if (recycled instanceof ViewGroup) ((ViewGroup) recycled).removeAllViews();
                FrameLayout slot = new FrameLayout(activity);
                slot.setLayoutParams(new AbsListView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                slot.setPadding(kit.dp(12), 0, kit.dp(12), rowGap);
                slot.addView(makeRow.apply(position));
                I18n.translateTree(slot);
                return slot;
            }
        });
    }

    /** Puts [page] where the page's scroll was; the column becomes the page's first item. */
    void showComposePage(View page) {
        ViewGroup parent = takeScrollPlace();
        int index = parent.indexOfChild(scroll);
        ViewGroup.LayoutParams size = scroll.getLayoutParams();
        parent.removeView(scroll);
        if (page.getParent() != null) ((ViewGroup) page.getParent()).removeView(page);
        parent.addView(page, index, size);
        composePage = page;
    }

    /** [list] started or stopped moving; only the current list on the home page is tracked. */
    void scrollStateChanged(AbsListView list, int state) {
        if (list != rowsList || !host.home()) return;
        listState = state;
        if (state != AbsListView.OnScrollListener.SCROLL_STATE_IDLE) host.scrolling();
    }

    /** The home list is at rest, so rows may be rebuilt without a jump. */
    boolean listIdle() {
        return listState == AbsListView.OnScrollListener.SCROLL_STATE_IDLE;
    }

    /** What moves when the page changes: the Compose page, the list or the scroll. */
    View page() {
        if (composePage != null) return composePage;
        return rowsList == null ? scroll : rowsList;
    }

    /** The scroll's parent, with the column taken out of the scroll for a new owner. */
    private ViewGroup takeScrollPlace() {
        scroll.removeView(content);
        return (ViewGroup) scroll.getParent();
    }
}
