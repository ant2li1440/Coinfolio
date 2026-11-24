package com.coinfolio.portfolio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/** Decorative landscape only; it has no relationship to portfolio values or history. */
public final class AuroraMountainView extends View {
    private AuroraTheme.Palette palette;
    private Bitmap artwork;
    // nodpi resources are shared by every screen. Two immutable 1200×480 bitmaps max.
    private static final java.util.concurrent.ConcurrentMap<Integer,java.util.concurrent.CompletableFuture<Bitmap>> ART =
            new java.util.concurrent.ConcurrentHashMap<>();
    private Shader topFade, bottomFade;

    private boolean footer;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Path mountain = new Path();

    public AuroraMountainView(Context context) {
        super(context);
        setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        setFocusable(false);
        setPalette(AuroraTheme.palette(context));
    }
    public void refreshTheme() { setPalette(AuroraTheme.palette(getContext())); }
    public void setFooter(boolean footer) {
        this.footer = footer;
        updateFades();
        invalidate();
    }
    public void setPalette(AuroraTheme.Palette value) {
        if (value == null) throw new IllegalArgumentException("A mountain palette is required.");
        boolean changed = palette == null || palette.dark != value.dark;
        palette = value;
        if (changed) {
            int resource = value.dark ? R.drawable.aurora_mountains_dark : R.drawable.aurora_mountains_light;
            android.content.res.Resources resources = getContext().getApplicationContext().getResources();
            java.util.concurrent.CompletableFuture<Bitmap> image = ART.computeIfAbsent(resource, id ->
                    java.util.concurrent.CompletableFuture.supplyAsync(() -> BitmapFactory.decodeResource(resources,id)));
            artwork = image.getNow(null);
            if (artwork == null) image.thenAccept(bitmap -> post(() -> {
                if (palette.dark == value.dark) { artwork = bitmap; invalidate(); }
            }));
            updateFades();
        }
        invalidate();
    }
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float width = getWidth(), height = getHeight();
        if (width <= 0 || height <= 0) return;
        paint.setShader(null); paint.setStyle(Paint.Style.FILL);
        if (artwork != null) {
            float targetAspect = width / height, sourceAspect = artwork.getWidth() / (float)artwork.getHeight();
            int cropWidth = artwork.getWidth(), cropHeight = artwork.getHeight();
            if (sourceAspect > targetAspect) cropWidth = Math.max(1, Math.round(cropHeight * targetAspect));
            else cropHeight = Math.max(1, Math.round(cropWidth / targetAspect));
            int left = (artwork.getWidth() - cropWidth) / 2, top = (artwork.getHeight() - cropHeight) / 2;
            canvas.drawBitmap(artwork, new Rect(left, top, left + cropWidth, top + cropHeight),
                    new RectF(0, 0, width, height), paint);
            blendEdges(canvas, width, height);
            return;
        }
        int skyTop = palette.dark ? 0xff071928 : 0xffd8d4ff;
        int skyBottom = palette.dark ? 0xff173c50 : 0xfff2d9ff;
        paint.setShader(new LinearGradient(0, 0, 0, height, skyTop, skyBottom, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, width, height, paint);
        paint.setShader(new RadialGradient(width * .68f, height * .28f, width * .48f,
                palette.dark ? 0x444dc5df : 0xaafff7fa, 0x00000000, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, width, height, paint); paint.setShader(null);
        paint.setColor(palette.dark ? 0xffcce3f0 : 0xfffff7ef);
        canvas.drawCircle(width * .68f, height * .28f, height * .095f, paint);
        ridge(canvas, width, height, new float[]{0,.67f,.13f,.44f,.26f,.62f,.43f,.24f,.61f,.56f,.79f,.34f,1,.68f},
                palette.dark ? 0xff355069 : 0xffb6a3e5, palette.dark ? 0xff1c3c53 : 0xffd0baf5);
        ridge(canvas, width, height, new float[]{0,.78f,.18f,.55f,.34f,.73f,.55f,.46f,.72f,.72f,.9f,.48f,1,.62f},
                palette.dark ? 0xff1f4656 : 0xff9d82d4, palette.dark ? 0xff133446 : 0xffb49ce7);
        ridge(canvas, width, height, new float[]{0,.8f,.12f,.72f,.32f,.9f,.49f,.65f,.7f,.84f,.85f,.67f,1,.78f},
                palette.dark ? 0xff143741 : 0xff8269bc, palette.dark ? 0xff0a2431 : 0xffa58ad4);
        ridge(canvas, width, height, new float[]{0,.91f,.21f,.82f,.4f,.95f,.62f,.83f,.79f,.96f,1,.84f},
                palette.dark ? 0xff0c2634 : 0xff7356a3, palette.dark ? 0xff061521 : 0xff9778c3);
        blendEdges(canvas, width, height);
    }
    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        updateFades();
    }
    private void updateFades() {
        int height = getHeight();
        if (height <= 0 || palette == null) return;
        int clear = palette.background & 0x00ffffff;
        topFade = new LinearGradient(0, 0, 0, height * (footer ? .54f : .37f),
                palette.background, clear, Shader.TileMode.CLAMP);
        bottomFade = new LinearGradient(0, height * (footer ? .81f : .63f), 0, height,
                clear, palette.background, Shader.TileMode.CLAMP);
    }
    private void blendEdges(Canvas canvas, float width, float height) {
        paint.setShader(topFade);
        canvas.drawRect(0, 0, width, height, paint);
        paint.setShader(bottomFade);
        canvas.drawRect(0, 0, width, height, paint);
        paint.setShader(null);
    }
    private void ridge(Canvas canvas, float width, float height, float[] points, int top, int bottom) {
        mountain.reset(); mountain.moveTo(0, height);
        for (int i = 0; i < points.length; i += 2) mountain.lineTo(points[i] * width, points[i + 1] * height);
        mountain.lineTo(width, height); mountain.close();
        paint.setShader(new LinearGradient(0, height * .4f, 0, height, top, bottom, Shader.TileMode.CLAMP));
        canvas.drawPath(mountain, paint);
    }
}
