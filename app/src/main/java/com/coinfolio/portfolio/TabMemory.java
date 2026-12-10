package com.coinfolio.portfolio;

import android.os.Bundle;
import android.widget.ScrollView;
import androidx.compose.foundation.ScrollState;

/**
 * Where each bottom tab was scrolled to, so switching tabs (and rebuilding the screen) returns to
 * the same place. A position is {first visible row, its top, scrollY}: the first two for a list,
 * the last for a plain scrolling page. A restore waits for the next frame; until it is drawn the
 * position it is about to apply counts as the tab's position.
 */
final class TabMemory {
    /** Positions by tab name; saved with the activity state under «tabPositions». */
    final Bundle positions = new Bundle();
    /** The drawn tab shows real content (not «Загружаем портфель…»), so its position is worth keeping. */
    private boolean ready;
    private RowsList pendingList;
    private ScrollView pendingScroll;
    private int[] pendingPosition;

    /** Another account: nothing is pending; positions are dropped unless [keepPositions]. */
    void reset(boolean keepPositions) {
        if (!keepPositions) positions.clear();
        ready = false;
        forgetPending();
    }

    /** The screen just drawn is a tab with content worth coming back to. */
    void drawn(boolean ready) {
        this.ready = ready;
    }

    /**
     * Before the screen is rebuilt: keeps the position of [tab], the tab on display, unless it
     * was not a tab ([tab] null), its content was not ready or it was a Compose page of its own
     * (it keeps its place itself).
     */
    void remember(String tab, RowsList list, ScrollView scroll) {
        if (!ready || tab == null || scroll == null) return;
        if ((list != null && list == pendingList) || (list == null && scroll == pendingScroll)) {
            if (pendingPosition != null) positions.putIntArray(tab, pendingPosition);
            return;
        }
        if (list != null && list.laidOut()) {
            positions.putIntArray(tab, new int[]{list.firstShown(), list.firstTop(), 0});
        } else if (list == null && scroll.isLaidOut()) {
            positions.putIntArray(tab, new int[]{0, 0, scroll.getScrollY()});
        }
    }

    /**
     * As [remember], for a tab drawn as one Compose view: how far its [column] is scrolled, kept
     * as a plain scrolling page's.
     */
    void remember(String tab, ScrollState column) {
        if (!ready || tab == null || column == null) return;
        positions.putIntArray(tab, new int[]{0, 0, column.getValue()});
    }

    /** The saved position of [tab], or null. */
    int[] saved(String tab) {
        return positions.getIntArray(tab);
    }

    /** Where the same page is now, for a rebuild in place: a pending restore counts as done. */
    int[] current(RowsList list, ScrollView scroll) {
        if (pendingList == list && list != null || pendingScroll == scroll) return pendingPosition;
        return new int[]{list != null ? list.firstShown() : 0, list != null ? list.firstTop() : 0, scroll.getScrollY()};
    }

    /** Scrolls the new [list] (or, without one, [scroll]) to [position] before its first frame. */
    void restore(int[] position, RowsList list, ScrollView scroll) {
        forgetPending();
        if (list != null) {
            pendingList = list;
            pendingPosition = position;
            list.showAt(Math.min(position[0], Math.max(0, list.count() - 1)), position[1]);
            AuroraMotion.beforeDraw(list.view(), () -> {
                if (pendingList == list) forgetPending();
            });
        } else {
            pendingScroll = scroll;
            pendingPosition = position;
            AuroraMotion.beforeDraw(scroll, () -> {
                if (pendingScroll == scroll) {
                    scroll.scrollTo(0, position[2]);
                    forgetPending();
                }
            });
        }
    }

    private void forgetPending() {
        pendingList = null;
        pendingScroll = null;
        pendingPosition = null;
    }
}
