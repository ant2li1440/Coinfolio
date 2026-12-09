package com.coinfolio.portfolio;

import android.view.View;

import com.coinfolio.portfolio.ui.kit.DrawnRow;

import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;

/**
 * A long page's rows in one scrolling list: the page's column first, then the rows, then the footer when there is one.
 * Items are counted with the column and the footer, so the column is item 0 and the footer is the last.
 */
interface RowsList {
    /** Told when a list starts or stops moving. */
    interface Motion {
        void changed(RowsList list, boolean moving);
    }

    /** What takes the page scroll's place on screen. */
    View view();

    /** Shows [count] rows made by [makeRow] after the column, [rowGap] apart, in place of the rows shown before. */
    void setRows(int count, IntFunction<View> makeRow, int rowGap);

    /** As [setRows], with rows the list draws itself, in Compose, in place of Views. */
    void setDrawnRows(int count, IntFunction<DrawnRow> makeRow, int rowGap);

    /** Puts [footer] after the rows. */
    void addFooter(View footer);

    /** The items: the column, the rows and the footer. */
    int count();

    /** Items are laid out on screen. */
    boolean laidOut();

    /** The first item on screen; 0 before the first layout. */
    int firstShown();

    /** The last item on screen. */
    int lastShown();

    /** Where the first item on screen starts, in px from the list's top (0 or less); 0 before the first layout. */
    int firstTop();

    /** Shows [item] with its top [top] px below the list's top. */
    void showAt(int item, int top);

    /** Scrolls by [px]: a positive value brings later items in. */
    void scrollBy(int px);

    /** Scrolls to [item] over several frames, as a fling would. */
    void glideTo(int item);

    /** The list can scroll on towards its end ([direction] above 0) or its start (below 0). */
    boolean canScroll(int direction);

    /** The rows on screen now, top first: the views [makeRow] made, without the column and the footer. */
    List<View> rowsShown();

    /** Where each drawn row on screen now begins, in px from the screen's top, by its key. */
    Map<Object, Integer> drawnRowsOnScreen();
}
