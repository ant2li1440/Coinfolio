package com.coinfolio.portfolio;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import java.util.List;
import java.util.function.Consumer;

final class AuroraHistoryView extends View {
    private final HistorySeries.Frame frame;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path line = new Path(), area = new Path(), partial = new Path();
    private final DashPathEffect partialDash;
    private final int color, partialColor, grid, muted;
    private final float density, textSize;
    private final Consumer<HistorySeries.Point> listener;
    private Shader fill;
    private String firstLabel,lastLabel;
    private final String[] valueLabels=new String[3];
    private final java.text.DateFormat date;
    private final long start, end;
    private float top,bottom,left,right;
    private int selected;
    private float downX,downY;
    private boolean horizontal;

    AuroraHistoryView(Context context, HistorySeries.Frame frame, boolean hourly, long selectedAt,
                      AuroraTheme.Palette palette, Consumer<HistorySeries.Point> listener) {
        super(context);
        this.frame=frame;this.listener=listener;
        color=frame.falling?palette.negative:palette.positive;
        partialColor=palette.chartLine;
        grid=palette.chartGrid;muted=palette.muted;
        density=getResources().getDisplayMetrics().density;
        textSize=10*getResources().getDisplayMetrics().scaledDensity;
        partialDash=new DashPathEffect(new float[]{5*density,4*density},0);
        start=frame.start;end=frame.end;
        date=new java.text.SimpleDateFormat(hourly?"dd.MM HH:mm":"dd.MM.yy",java.util.Locale.getDefault());
        date.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        setContentDescription("График стоимости. Выберите дату касанием или стрелками.");
        setFocusable(true);setClickable(true);
        int latest=frame.latestComplete>=0?frame.latestComplete:frame.lastKnown>=0?frame.lastKnown:frame.points.size()-1;
        select(selectedAt==0?latest:frame.nearest(selectedAt));
    }

    @Override protected void onSizeChanged(int width,int height,int ow,int oh) {
        left=8*density;right=width-8*density;top=10*density;bottom=height-textSize-13*density;
        java.util.Arrays.fill(valueLabels,null);
        if(frame.known>0){
            java.text.NumberFormat dollars=java.text.NumberFormat.getCurrencyInstance(java.util.Locale.US);
            dollars.setMinimumFractionDigits(0);
            paint.setTextSize(textSize);
            float labelWidth=0;
            for(int i=0;i<valueLabels.length;i++){
                if(frame.minimum==frame.maximum && i!=1)continue;
                String label=dollars.format(frame.maximum-(frame.maximum-frame.minimum)*i/2);
                if(i>0&&label.equals(valueLabels[i-1]))continue;
                valueLabels[i]=label;
                labelWidth=Math.max(labelWidth,paint.measureText(label));
            }
            if(labelWidth<width/3f)left+=labelWidth+6*density;
        }
        fill=new LinearGradient(0,top,0,Math.max(top+1,bottom),
                (color&0xffffff)|0x55000000,color&0xffffff,Shader.TileMode.CLAMP);
        firstLabel=date.format(new java.util.Date(start));lastLabel=date.format(new java.util.Date(end));
        line.reset();area.reset();partial.reset();
        HistorySeries.Point previous=null;
        float previousX=0,previousY=0;
        for(HistorySeries.Point point:frame.drawing) {
            boolean connected=previous!=null&&previous.joins(point);
            if(!connected&&previous!=null&&previous.value!=null){area.lineTo(previousX,bottom);area.close();}
            if(point.knownValue==null){previous=null;continue;}
            float x=x(point.at),y=y(point.knownValue);
            Path stroke=point.value==null?partial:line;
            if(!connected){
                stroke.moveTo(x,y);
                if(point.value!=null){area.moveTo(x,bottom);area.lineTo(x,y);}
            }else{
                float middle=(previousX+x)/2;
                stroke.cubicTo(middle,previousY,middle,y,x,y);
                if(point.value!=null)area.cubicTo(middle,previousY,middle,y,x,y);
            }
            previous=point;previousX=x;previousY=y;
        }
        if(previous!=null&&previous.value!=null){area.lineTo(previousX,bottom);area.close();}
    }

    private float x(long at) {return start==end?(left+right)/2:left+(right-left)*(at-start)/(end-start);}
    private float y(double value) {
        if(frame.maximum==frame.minimum)return (top+bottom)/2;
        return bottom-(bottom-top)*(float)((value-frame.minimum)/(frame.maximum-frame.minimum));
    }

    private boolean drawn;

    boolean hasDrawn() { return drawn; }

    @Override protected void onDraw(Canvas canvas) {
        drawn=true;
        super.onDraw(canvas);
        paint.setColor(grid);
        for(int i=0;i<3;i++){
            float y=top+(bottom-top)*i/2;
            paint.setColor(grid);
            canvas.drawLine(left,y,right,y,paint);
            if(left>8*density&&valueLabels[i]!=null){
                paint.setColor(muted);
                paint.setTextSize(textSize);
                canvas.drawText(valueLabels[i],left-5*density-paint.measureText(valueLabels[i]),y+textSize/3,paint);
            }
        }
        paint.setColor(color);
        paint.setShader(fill);
        canvas.drawPath(area,paint);paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(2*density);
        paint.setStrokeCap(Paint.Cap.ROUND);canvas.drawPath(line,paint);
        paint.setColor(partialColor);paint.setPathEffect(partialDash);
        canvas.drawPath(partial,paint);
        paint.setPathEffect(null);paint.setStyle(Paint.Style.FILL);
        // A lone real point remains visible even when surrounded by gaps.
        List<HistorySeries.Point> drawing=frame.drawing;
        for(int i=0;i<drawing.size();i++){
            HistorySeries.Point p=drawing.get(i);
            if(p.knownValue!=null && (i==0||!drawing.get(i-1).joins(p))
                    && (i==drawing.size()-1||!p.joins(drawing.get(i+1)))){
                drawPoint(canvas,p,2*density);
            }
        }
        HistorySeries.Point current=frame.points.get(selected);
        float mark=x(current.at);
        paint.setColor(muted);paint.setStrokeWidth(density);
        canvas.drawLine(mark,top,mark,bottom,paint);
        if(current.knownValue!=null)drawPoint(canvas,current,3*density);
        paint.setTextSize(textSize);paint.setColor(muted);
        canvas.drawText(firstLabel,left,getHeight()-3*density,paint);
        if(start!=end)canvas.drawText(lastLabel,right-paint.measureText(lastLabel),getHeight()-3*density,paint);
    }

    private void drawPoint(Canvas canvas,HistorySeries.Point point,float radius){
        boolean legacy=point.source==HistorySeries.Source.LEGACY_OBSERVATION;
        paint.setColor(legacy?muted:point.value==null?partialColor:color);
        if(legacy){paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(density);}
        canvas.drawCircle(x(point.at),y(point.knownValue),radius,paint);
        paint.setStyle(Paint.Style.FILL);
    }

    void selectDay(long at) {select(frame.onDay(at));}

    private void select(int index) {
        selected=index;listener.accept(frame.points.get(index));invalidate();
    }

    private void scrub(float position) {
        double fraction=Math.max(0,Math.min(1,(position-left)/Math.max(1,right-left)));
        select(frame.nearest(start+Math.round((end-start)*fraction)));
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        switch(event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX=event.getX();downY=event.getY();horizontal=false;
                return true;
            case MotionEvent.ACTION_MOVE:
                if(!horizontal && Math.abs(event.getX()-downX)>8*density
                        && Math.abs(event.getX()-downX)>Math.abs(event.getY()-downY)){
                    horizontal=true;getParent().requestDisallowInterceptTouchEvent(true);
                }
                if(horizontal)scrub(event.getX());
                return true;
            case MotionEvent.ACTION_UP:
                scrub(event.getX());performClick();return true;
            default:return true;
        }
    }
    @Override public boolean performClick(){super.performClick();return true;}
    @Override public boolean onKeyDown(int code,KeyEvent event){
        if(code==KeyEvent.KEYCODE_DPAD_LEFT||code==KeyEvent.KEYCODE_DPAD_RIGHT){
            select(Math.max(0,Math.min(frame.points.size()-1,selected+(code==KeyEvent.KEYCODE_DPAD_LEFT?-1:1))));
            return true;
        }
        return super.onKeyDown(code,event);
    }
}
