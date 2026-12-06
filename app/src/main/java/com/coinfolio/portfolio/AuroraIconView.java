package com.coinfolio.portfolio;

import android.content.Context;
import android.graphics.Canvas;
import android.view.View;

import com.coinfolio.portfolio.ui.kit.KitIcons;

/**
 * A line icon as a tappable View, at least 48dp, for screens still built of Views; the caller owns
 * actions and labels. The icon itself is drawn by KitIcons, the same drawing as Compose's KitIcon.
 */
public final class AuroraIconView extends View {
    private final String icon;
    private int color;

    public AuroraIconView(Context context, String icon, int color) {
        super(context);
        this.icon = icon == null ? "more" : icon;
        this.color = color;
        setMinimumWidth(dp(48));
        setMinimumHeight(dp(48));
        setFocusable(true);
        setClickable(true);
        setContentDescription(KitIcons.kitIconLabel(this.icon));
    }

    public void setIconColor(int color) {
        this.color = color;
        invalidate();
    }

    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(resolveSize(dp(48), widthMeasureSpec), resolveSize(dp(48), heightMeasureSpec));
    }

    @Override public CharSequence getAccessibilityClassName() { return "android.widget.Button"; }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        KitIcons.drawOnCanvas(canvas, this, icon, color);
    }
}
