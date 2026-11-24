package com.coinfolio.portfolio;

import android.content.Context;
import android.graphics.Canvas;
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
    private final Path line = new Path(), area = new Path();
    private final int color, grid, muted;
    private final float density, textSize;
    private final Consumer<HistorySeries.Point> listener;
    private Shader fill;
    private String firstLabel,lastLabel;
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
        grid=palette.chartGrid;muted=palette.muted;
        density=getResources().getDisplayMetrics().density;
        textSize=10*getResources().getDisplayMetrics().scaledDensity;
        start=frame.points.get(0).at;end=frame.points.get(frame.points.size()-1).at;
        date=new java.text.SimpleDateFormat(hourly?"HH:mm":"dd.MM.yy",java.util.Locale.getDefault());
        date.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        setContentDescription("График стоимости. Выберите дату касанием или стрелками.");
        setFocusable(true);setClickable(true);
        int latest=frame.lastKnown>=0?frame.lastKnown:frame.points.size()-1;
        select(selectedAt==0?latest:nearest(selectedAt));
    }

    @Override protected void onSizeChanged(int width,int height,int ow,int oh) {
        left=8*density;right=width-8*density;top=10*density;bottom=height-textSize-13*density;
        fill=new LinearGradient(0,top,0,Math.max(top+1,bottom),
                (color&0xffffff)|0x55000000,color&0xffffff,Shader.TileMode.CLAMP);
        firstLabel=date.format(new java.util.Date(start));lastLabel=date.format(new java.util.Date(end));
        line.reset();area.reset();
        boolean open=false;
        float previousX=0,previousY=0;
        for(HistorySeries.Point point:frame.drawing) {
            if(point.value==null){
                if(open){area.lineTo(previousX,bottom);area.close();}
                open=false;continue;
            }
            float x=x(point.at),y=y(point.value);
            if(!open){
                line.moveTo(x,y);area.moveTo(x,bottom);area.lineTo(x,y);
            }else{
                float middle=(previousX+x)/2;
                line.cubicTo(middle,previousY,middle,y,x,y);
                area.cubicTo(middle,previousY,middle,y,x,y);
            }
            open=true;previousX=x;previousY=y;
        }
        if(open){area.lineTo(previousX,bottom);area.close();}
    }

    private float x(long at) {return start==end?(left+right)/2:left+(right-left)*(at-start)/(end-start);}
    private float y(double value) {
        if(frame.maximum==frame.minimum)return (top+bottom)/2;
        return bottom-(bottom-top)*(float)((value-frame.minimum)/(frame.maximum-frame.minimum));
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        paint.setColor(grid);
        for(int i=0;i<3;i++){
            float y=top+(bottom-top)*i/2;
            canvas.drawLine(left,y,right,y,paint);
        }
        paint.setColor(color);
        paint.setShader(fill);
        canvas.drawPath(area,paint);paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(2*density);
        paint.setStrokeCap(Paint.Cap.ROUND);canvas.drawPath(line,paint);paint.setStyle(Paint.Style.FILL);
        // A lone real point remains visible even when surrounded by gaps.
        List<HistorySeries.Point> drawing=frame.drawing;
        for(int i=0;i<drawing.size();i++){
            HistorySeries.Point p=drawing.get(i);
            if(p.value!=null && (i==0||drawing.get(i-1).value==null)
                    && (i==drawing.size()-1||drawing.get(i+1).value==null))
                canvas.drawCircle(x(p.at),y(p.value),2*density,paint);
        }
        HistorySeries.Point current=frame.points.get(selected);
        float mark=x(current.at);
        paint.setColor(muted);paint.setStrokeWidth(density);
        canvas.drawLine(mark,top,mark,bottom,paint);
        if(current.value!=null){paint.setColor(color);canvas.drawCircle(mark,y(current.value),3*density,paint);}
        paint.setTextSize(textSize);paint.setColor(muted);
        canvas.drawText(firstLabel,left,getHeight()-3*density,paint);
        if(start!=end)canvas.drawText(lastLabel,right-paint.measureText(lastLabel),getHeight()-3*density,paint);
    }

    private int nearest(long time) {
        List<HistorySeries.Point> points=frame.points;
        int low=0,high=points.size()-1;
        while(low<high){
            int middle=(low+high)>>>1;
            if(points.get(middle).at<time)low=middle+1;else high=middle;
        }
        return low>0 && time-points.get(low-1).at<points.get(low).at-time?low-1:low;
    }

    void selectDate(long at) {select(nearest(at));}

    private void select(int index) {
        selected=index;listener.accept(frame.points.get(index));invalidate();
    }

    private void scrub(float position) {
        double fraction=Math.max(0,Math.min(1,(position-left)/Math.max(1,right-left)));
        select(nearest(start+Math.round((end-start)*fraction)));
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
