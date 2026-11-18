package com.coinfolio.portfolio;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** One row of a shared-scale horizontal chart, with zero at the centre. */
public final class DivergingBarView extends View {
    private final Double value;
    private final double maximum;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);

    public DivergingBarView(Context context,Double value,double maximumMagnitude){
        super(context);
        this.value=value!=null&&Double.isFinite(value)?value:null;
        maximum=Double.isFinite(maximumMagnitude)&&maximumMagnitude>0?maximumMagnitude:0;
        setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    private float dp(float number){return number*getResources().getDisplayMetrics().density;}
    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);
        AuroraTheme.Palette palette=AuroraTheme.palette(getContext());
        float centre=getWidth()/2f,y=getHeight()/2f,half=Math.max(0,centre-dp(4));
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(1));paint.setColor(palette.chartGrid);
        canvas.drawLine(centre-half,y,centre+half,y,paint);
        paint.setColor(palette.muted);canvas.drawLine(centre,y-dp(10),centre,y+dp(10),paint);
        if(value==null||value==0||maximum==0)return;
        double fraction=Math.min(1,Math.abs(value)/maximum);
        float end=centre+(value>0?1:-1)*half*(float)fraction;
        paint.setStyle(Paint.Style.FILL);paint.setColor(value<0?palette.negativeText:palette.positiveText);
        canvas.drawRoundRect(Math.min(centre,end),y-dp(6),Math.max(centre,end),y+dp(6),dp(3),dp(3),paint);
    }
}
