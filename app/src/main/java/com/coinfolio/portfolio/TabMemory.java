package com.coinfolio.portfolio;

import android.os.Bundle;
import androidx.compose.foundation.ScrollState;

/**
 * Where each bottom tab was scrolled to, so switching tabs (and rebuilding the screen) returns to
 * the same place. A position is {first visible row, its top, scrolled}: the first two for a list,
 * the last for a page drawn as one Compose view. A list's restore waits for the next frame; until
 * it is drawn the position it is about to apply counts as the tab's position.
 */
final class TabMemory {
    /** Positions by tab name; saved with the activity state under «tabPositions». */
    final Bundle positions = new Bundle();
    /** The drawn tab shows real content (not «Загружаем портфель…»), so its position is worth keeping. */
    private boolean ready;
    private RowsList pendingList;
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
     * Before the screen is rebuilt: keeps the position of [tab], the tab on display, shown as a
     * [list], unless it was not a tab ([tab] null) or its content was not ready.
     */
    void remember(String tab, RowsList list) {
        if (!ready || tab == null || list == null) return;
        if (list == pendingList) {
            if (pendingPosition != null) positions.putIntArray(tab, pendingPosition);
            return;
        }
        if (list.laidOut()) positions.putIntArray(tab, new int[]{list.firstShown(), list.firstTop(), 0});
    }

    /** As [remember], for a tab drawn as one Compose view: how far its [column] is scrolled. */
    void remember(String tab, ScrollState column) {
        if (!ready || tab == null || column == null) return;
        positions.putIntArray(tab, new int[]{0, 0, column.getValue()});
    }

    /** The saved position of [tab], or null. */
    int[] saved(String tab) {
        return positions.getIntArray(tab);
    }

    /** Where the same [list] is now, for a rebuild in place: a pending restore counts as done. */
    int[] current(RowsList list) {
        if (pendingList == list) return pendingPosition;
        return new int[]{list.firstShown(), list.firstTop(), 0};
    }

    /**
     * How far down a page drawn as one Compose view starts for [position]: as far as it was scrolled, or, left as a
     * list with the page's parts (its first item) still on screen, as far as the list was down them. So a page that
     * was a list and is one view now (the home page of a long portfolio, shown «Биржи») stays where it was.
     */
    static int columnTop(int[] position) {
        if (position[2] != 0) return position[2];
        return position[0] == 0 ? -position[1] : 0;
    }

    /**
     * [position] for a list: a page left as one Compose view is as far down the list's first item (the page's parts)
     * as the view was scrolled.
     */
    static int[] listPlace(int[] position) {
        boolean view = position[0] == 0 && position[1] == 0 && position[2] > 0;
        return view ? new int[]{0, -position[2], 0} : position;
    }

    /** Scrolls the new [list] to [position] before its first frame. */
    void restore(int[] position, RowsList list) {
        forgetPending();
        int[] place = listPlace(position);
        pendingList = list;
        pendingPosition = place;
        list.showAt(Math.min(place[0], Math.max(0, list.count() - 1)), place[1]);
        AuroraMotion.beforeDraw(list.view(), () -> {
            if (pendingList == list) forgetPending();
        });
    }

    private void forgetPending() {
        pendingList = null;
        pendingPosition = null;
    }
}
