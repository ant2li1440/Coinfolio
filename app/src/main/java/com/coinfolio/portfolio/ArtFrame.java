package com.coinfolio.portfolio;

import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;

/**
 * A frame whose height is its text content alone: an artwork laid under it with MATCH_PARENT
 * height must never stretch it (a short page would otherwise push everything below off screen).
 */
final class ArtFrame extends FrameLayout {
    private final View sizing;

    ArtFrame(Context context, View sizing) {
        super(context);
        this.sizing = sizing;
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        sizing.measure(MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthSpec), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        int h = sizing.getMeasuredHeight() + getPaddingTop() + getPaddingBottom();
        super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
    }
}
