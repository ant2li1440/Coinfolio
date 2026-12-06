package com.coinfolio.portfolio;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Crisp native line icons in a minimum 48dp control; the caller owns actions and labels. */
public final class AuroraIconView extends View {
    private final String icon;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    public AuroraIconView(Context context, String icon, int color) {
        super(context);
        this.icon = icon == null ? "more" : icon;
        paint.setColor(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.8f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        setMinimumWidth(dp(48));
        setMinimumHeight(dp(48));
        setFocusable(true);
        setClickable(true);
        setContentDescription(label(this.icon));
    }

    public void setIconColor(int color) { paint.setColor(color); invalidate(); }
    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(resolveSize(dp(48), widthMeasureSpec), resolveSize(dp(48), heightMeasureSpec));
    }
    @Override public CharSequence getAccessibilityClassName() { return "android.widget.Button"; }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float size = dp(20), scale = size / 24f;
        int saved = canvas.save();
        canvas.translate((getWidth() - size) / 2f, (getHeight() - size) / 2f);
        canvas.scale(scale, scale);
        paint.setStyle(Paint.Style.STROKE);
        path.reset();
        switch (icon) {
            case "sun":
                canvas.drawCircle(12, 12, 4, paint);
                for (int i = 0; i < 8; i++) {
                    double a = i * Math.PI / 4;
                    canvas.drawLine(12 + (float)Math.cos(a) * 7, 12 + (float)Math.sin(a) * 7,
                            12 + (float)Math.cos(a) * 9.5f, 12 + (float)Math.sin(a) * 9.5f, paint);
                }
                break;
            case "moon":
                path.moveTo(19.5f, 15.6f); path.cubicTo(9, 18.5f, 5.5f, 8, 10, 3);
                path.cubicTo(1, 5.5f, 1.2f, 17.2f, 10, 20.5f);
                path.cubicTo(14, 22, 18.2f, 19.8f, 19.5f, 15.6f); canvas.drawPath(path, paint);
                break;
            case "search":
                canvas.drawCircle(10, 10, 6.5f, paint); line(canvas, 15, 15, 21, 21); break;
            case "filter":
                line(canvas, 3, 6, 21, 6); line(canvas, 6, 12, 18, 12); line(canvas, 9, 18, 15, 18); break;
            case "add": line(canvas, 12, 4, 12, 20); line(canvas, 4, 12, 20, 12); break;
            case "home":
                path.moveTo(3, 11); path.lineTo(12, 3); path.lineTo(21, 11);
                path.moveTo(5, 10); path.lineTo(5, 21); path.lineTo(10, 21); path.lineTo(10, 15);
                path.lineTo(14, 15); path.lineTo(14, 21); path.lineTo(19, 21); path.lineTo(19, 10);
                canvas.drawPath(path, paint); break;
            case "chart":
                line(canvas, 4, 3, 4, 20); line(canvas, 4, 20, 22, 20);
                path.moveTo(7, 15); path.lineTo(11, 10); path.lineTo(15, 12); path.lineTo(21, 5);
                canvas.drawPath(path, paint); break;
            case "receipt":
                path.moveTo(5, 3); path.lineTo(19, 3); path.lineTo(19, 21); path.lineTo(15.5f, 18.5f);
                path.lineTo(12, 21); path.lineTo(8.5f, 18.5f); path.lineTo(5, 21); path.close();
                canvas.drawPath(path, paint); line(canvas, 8, 8, 16, 8); line(canvas, 8, 12, 16, 12); break;
            case "settings":
                for (int i = 0; i < 32; i++) {
                    double a = Math.PI * 2 * i / 32 - Math.PI / 2;
                    float r = i % 4 == 0 || i % 4 == 3 ? 10 : 8;
                    float x = 12 + (float)Math.cos(a) * r, y = 12 + (float)Math.sin(a) * r;
                    if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
                }
                path.close(); canvas.drawPath(path, paint); canvas.drawCircle(12, 12, 3.2f, paint); break;
            case "back":
                path.moveTo(14, 4); path.lineTo(6, 12); path.lineTo(14, 20);
                canvas.drawPath(path, paint); line(canvas, 6, 12, 21, 12); break;
            case "chevron":
                arrow(canvas, 9, 5, 16, 12, 9, 19); break;
            case "info":
                canvas.drawCircle(12, 12, 9, paint);
                line(canvas, 12, 11, 12, 17);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(12, 7.5f, 1, paint); break;
            case "calendar":
                canvas.drawRoundRect(new RectF(3, 5, 21, 21), 2, 2, paint);
                line(canvas, 3, 10, 21, 10);
                line(canvas, 8, 3, 8, 7); line(canvas, 16, 3, 16, 7);
                line(canvas, 8, 14, 10, 14); line(canvas, 14, 14, 16, 14);
                break;
            case "currency":
                path.moveTo(17, 6); path.cubicTo(14, 2, 6, 4, 6, 8);
                path.cubicTo(6, 12, 18, 11, 18, 16);
                path.cubicTo(18, 20, 9, 22, 6, 18);
                canvas.drawPath(path, paint); line(canvas, 12, 2, 12, 22); break;
            case "cloud":
                path.moveTo(7, 19); path.cubicTo(0, 19, 0, 10, 6, 9);
                path.cubicTo(7, 1, 18, 1, 19, 10); path.cubicTo(25, 11, 24, 19, 18, 19);
                path.close(); canvas.drawPath(path, paint); break;
            case "download":
                line(canvas, 12, 3, 12, 15); arrow(canvas, 7, 10, 12, 15, 17, 10);
                path.moveTo(4, 16); path.lineTo(4, 21); path.lineTo(20, 21); path.lineTo(20, 16);
                canvas.drawPath(path, paint); break;
            case "upload":
                line(canvas, 12, 15, 12, 3); arrow(canvas, 7, 8, 12, 3, 17, 8);
                path.moveTo(4, 16); path.lineTo(4, 21); path.lineTo(20, 21); path.lineTo(20, 16);
                canvas.drawPath(path, paint); break;
            case "check": arrow(canvas, 4, 12, 9, 17, 21, 5); break;
            case "eye":
                path.moveTo(2, 12); path.cubicTo(7, 3, 17, 3, 22, 12);
                path.cubicTo(17, 21, 7, 21, 2, 12); canvas.drawPath(path, paint);
                canvas.drawCircle(12, 12, 3, paint); break;
            case "fee":
                canvas.drawCircle(6.5f, 6.5f, 3, paint); canvas.drawCircle(17.5f, 17.5f, 3, paint);
                line(canvas, 5, 20, 20, 4); break;
            case "coins":
                canvas.drawOval(new RectF(3, 3, 16, 9), paint);
                path.moveTo(3, 6); path.lineTo(3, 14); path.cubicTo(3, 18, 16, 18, 16, 14); path.lineTo(16, 6);
                canvas.drawPath(path, paint); canvas.drawArc(new RectF(3, 7, 16, 13), 0, 180, false, paint);
                canvas.drawArc(new RectF(8, 11, 22, 18), -90, 270, false, paint);
                path.moveTo(9, 17); path.lineTo(9, 19); path.cubicTo(9, 23, 22, 23, 22, 19); path.lineTo(22, 14.5f);
                canvas.drawPath(path, paint); break;
            case "history":
                canvas.drawArc(new RectF(3, 3, 21, 21), -135, 300, false, paint);
                arrow(canvas, 2, 3, 2, 9, 8, 9); line(canvas, 12, 7, 12, 12); line(canvas, 12, 12, 16, 14); break;
            case "bell": {
                Path bell = new Path();
                bell.moveTo(6, 16);
                bell.lineTo(6, 11);
                bell.cubicTo(6, 7.5f, 8.5f, 5, 12, 5);
                bell.cubicTo(15.5f, 5, 18, 7.5f, 18, 11);
                bell.lineTo(18, 16);
                bell.lineTo(19.5f, 17.5f);
                bell.lineTo(4.5f, 17.5f);
                bell.close();
                canvas.drawPath(bell, paint);
                line(canvas, 12, 3, 12, 5);
                canvas.drawArc(new RectF(10, 17.5f, 14, 21.5f), 0, 180, false, paint);
                break;
            }
            case "globe":
                canvas.drawCircle(12, 12, 9, paint);
                canvas.drawOval(new RectF(8, 3, 16, 21), paint);
                line(canvas, 3, 12, 21, 12);
                break;
            case "exchange":
                line(canvas, 4, 8, 19, 8); arrow(canvas, 15, 4, 19, 8, 15, 12);
                line(canvas, 20, 16, 5, 16); arrow(canvas, 9, 12, 5, 16, 9, 20); break;
            default:
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(5, 12, 1.6f, paint); canvas.drawCircle(12, 12, 1.6f, paint);
                canvas.drawCircle(19, 12, 1.6f, paint); break;
        }
        canvas.restoreToCount(saved);
    }

    private void line(Canvas canvas, float x1, float y1, float x2, float y2) { canvas.drawLine(x1, y1, x2, y2, paint); }
    private void arrow(Canvas canvas, float x1, float y1, float x2, float y2, float x3, float y3) {
        Path arrow = new Path(); arrow.moveTo(x1, y1); arrow.lineTo(x2, y2); arrow.lineTo(x3, y3);
        canvas.drawPath(arrow, paint);
    }
    private static String label(String icon) {
        switch (icon) {
            case "sun": return "Светлая тема";
            case "moon": return "Тёмная тема";
            case "search": return "Поиск";
            case "filter": return "Фильтр";
            case "add": return "Добавить";
            case "home": return "Портфель";
            case "chart": return "Аналитика";
            case "receipt": return "Операции";
            case "settings": return "Настройки";
            case "back": return "Назад";
            case "cloud": return "Облако";
            case "download": return "Экспорт";
            case "upload": return "Импорт";
            case "check": return "Готово";
            case "eye": return "Видимость сумм";
            case "fee": return "Комиссия";
            case "coins": return "Активы";
            case "history": return "История";
            case "bell": return "Уведомления";
            case "globe": return "Язык";
            case "exchange": return "Биржи";
            default: return "Ещё";
        }
    }
}
