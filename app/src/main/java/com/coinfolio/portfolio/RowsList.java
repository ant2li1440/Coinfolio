package com.coinfolio.portfolio;

import android.graphics.Rect;
import android.view.View;

import com.coinfolio.portfolio.ui.kit.DrawnRow;
import com.coinfolio.portfolio.ui.kit.PagePart;

import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;

/**
 * A long page's rows in one scrolling list: the page's parts first (what its column held), then the rows, then the
 * footer when there is one. Items are counted with the parts and the footer, so the parts are item 0 and the footer
 * is the last.
 */
interface RowsList {
    /** Told when a list starts or stops moving. */
    interface Motion {
        void changed(RowsList list, boolean moving);
    }

    /** What takes the page scroll's place on screen. */
    View view();

    /** Shows the page's [parts] before the rows, with the column's [padding] (in pixels) round them. */
    void setTop(List<PagePart> parts, Rect padding);

    /**
     * Shows [count] rows made by [makeRow] after the page's parts, [rowGap] apart, in place of the rows shown before.
     * The list draws them itself, in Compose.
     */
    void setRows(int count, IntFunction<DrawnRow> makeRow, int rowGap);

    /** Puts [footer] after the rows. */
    void addFooter(PagePart footer);

    /** The items: the page's parts, the rows and the footer. */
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

    /**
     * Where each row on screen now begins, in px from the screen's top, by its key: without the page's parts and the
     * footer.
     */
    Map<Object, Integer> rowsOnScreen();
}
