package com.coinfolio.portfolio;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.View;

import java.util.function.BooleanSupplier;

/**
 * The button that shows or hides every amount: a real outlined eye, with a slash only while the
 * amounts are hidden. No image resource needed.
 */
final class EyeButton extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int color;
    private final boolean compact;
    private final BooleanSupplier hidden;

    /** [toggle] runs on a tap; [compact] draws a smaller eye for the home header. */
    EyeButton(Context context, ViewKit kit, AuroraMotion motion, BooleanSupplier hidden, Runnable toggle,
            boolean compact) {
        super(context);
        this.color = kit.accent;
        this.compact = compact;
        this.hidden = hidden;
        setMinimumHeight(kit.dp(48));
        setMinimumWidth(kit.dp(48));
        setFocusable(true);
        setClickable(true);
        setBackground(new RippleDrawable(ColorStateList.valueOf((color & 0x00ffffff) | 0x30000000), null,
                new ColorDrawable(0xff000000)));
        setContentDescription(hidden.getAsBoolean() ? "Показать все суммы" : "Скрыть все суммы");
        motion.press(this);
        setOnClickListener(v -> toggle.run());
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        float w = dp(compact ? 9 : 13), h = dp(compact ? 5.5f : 8);
        paint.setColor(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2));
        Path outline = new Path();
        outline.moveTo(cx - w, cy);
        outline.cubicTo(cx - w / 2, cy - h, cx + w / 2, cy - h, cx + w, cy);
        outline.cubicTo(cx + w / 2, cy + h, cx - w / 2, cy + h, cx - w, cy);
        canvas.drawPath(outline, paint);
        canvas.drawCircle(cx, cy, dp(compact ? 2.3f : 3.6f), paint);
        if (hidden.getAsBoolean()) canvas.drawLine(cx - w - 1, cy - h - 1, cx + w + 1, cy + h + 1, paint);
    }

    private float dp(float n) {
        return n * getResources().getDisplayMetrics().density;
    }
}
