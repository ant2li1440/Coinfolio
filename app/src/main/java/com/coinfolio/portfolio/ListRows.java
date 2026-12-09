package com.coinfolio.portfolio;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntFunction;

/** [RowsList] as a ListView: the column is its header, each row sits in a slot of its own. */
final class ListRows implements RowsList {
    private final Context context;
    private final ListView list;
    private final int side;

    /** A list with [column] as its first item; rows get [side] px at the left and right. */
    ListRows(Context context, LinearLayout column, int side, Motion motion) {
        this.context = context;
        this.side = side;
        list = new ListView(context);
        list.setDivider(null);
        list.setItemsCanFocus(true);
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView view, int state) {
                motion.changed(ListRows.this, state != AbsListView.OnScrollListener.SCROLL_STATE_IDLE);
            }

            @Override public void onScroll(AbsListView view, int first, int visible, int total) {}
        });
        // ListView can inspect an offscreen fixed header before its first attachment.
        column.setLayoutParams(new AbsListView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        list.addHeaderView(column, null, false);
    }

    @Override public View view() {
        return list;
    }

    @Override public void setRows(int count, IntFunction<View> makeRow, int rowGap) {
        list.setAdapter(new BaseAdapter() {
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
                FrameLayout slot = new FrameLayout(context);
                slot.setLayoutParams(new AbsListView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                slot.setPadding(side, 0, side, rowGap);
                slot.addView(makeRow.apply(position));
                I18n.translateTree(slot);
                return slot;
            }
        });
    }

    @Override public void addFooter(View footer) {
        list.addFooterView(footer, null, false);
    }

    @Override public int count() {
        return list.getCount();
    }

    @Override public boolean laidOut() {
        return list.getChildAt(0) != null;
    }

    @Override public int firstShown() {
        return list.getFirstVisiblePosition();
    }

    @Override public int lastShown() {
        return list.getLastVisiblePosition();
    }

    @Override public int firstTop() {
        View first = list.getChildAt(0);
        return first == null ? 0 : first.getTop();
    }

    @Override public void showAt(int item, int top) {
        list.setSelectionFromTop(item, top);
    }

    @Override public void scrollBy(int px) {
        list.scrollListBy(px);
    }

    @Override public void glideTo(int item) {
        list.smoothScrollToPosition(item);
    }

    @Override public boolean canScroll(int direction) {
        return list.canScrollVertically(direction);
    }

    @Override public List<View> rowsShown() {
        List<View> rows = new ArrayList<>();
        int first = list.getFirstVisiblePosition();
        int header = list.getHeaderViewsCount();
        int end = list.getCount() - list.getFooterViewsCount();
        for (int i = 0; i < list.getChildCount(); i++) {
            int item = first + i;
            View slot = list.getChildAt(i);
            boolean row = item >= header && item < end;
            if (row && slot instanceof FrameLayout && ((FrameLayout) slot).getChildCount() == 1)
                rows.add(((FrameLayout) slot).getChildAt(0));
        }
        return rows;
    }
}
