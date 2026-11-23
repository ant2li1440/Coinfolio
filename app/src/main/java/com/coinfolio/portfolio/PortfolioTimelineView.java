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
import java.text.NumberFormat;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/** Native USD timeline. Both series break independently at missing measurements. */
class PortfolioTimelineView extends View {
    static final class Point {
        final long start, at;
        final Double value, invested;
        Point(long start, Long at, Double value, Double invested) {
            this.start=start; this.at=at==null?start:at; this.value=value; this.invested=invested;
        }
    }

    private final List<Point> points;
    private final String valueLabel;
    private final boolean dailyClose;
    private final AuroraTheme.Palette palette;
    private final DateTimeFormatter date=formatter("dd.MM.yy"), timestamp=formatter("dd.MM.yy HH:mm");
    private final NumberFormat dollars=NumberFormat.getCurrencyInstance(Locale.US);
    private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path=new Path(), area=new Path();
    private final DashPathEffect dashes;
    private final int trend;
    private final double max;
    private LinearGradient gradient;
    private float left,right,top,bottom;
    private int selected=-1;
    private static DateTimeFormatter formatter(String pattern) {
        return DateTimeFormatter.ofPattern(pattern,Locale.ROOT).withZone(ZoneOffset.UTC);
    }

    PortfolioTimelineView(Context context,List<Point> points,String period,String label,boolean dailyClose) {
        super(context);
        BalanceHistory.validatePeriod(period);
        if(label==null||label.trim().isEmpty()||label.length()>80) throw new IllegalArgumentException("Название графика");
        this.points=points; this.dailyClose=dailyClose; this.valueLabel=label;
        palette=AuroraTheme.palette(context);
        double maximum=0; Double first=null,last=null;long previous=Long.MIN_VALUE;
        for(Point point:points) {
            if(point.start<=previous) throw new IllegalArgumentException("Порядок дат графика");
            previous=point.start;
            if(point.value!=null) {
                if(first==null)first=point.value;
                last=point.value;maximum=Math.max(maximum,point.value);
            }
            if(point.invested!=null)maximum=Math.max(maximum,point.invested);
        }
        max=maximum;
        trend=first==null||first.equals(last)?palette.muted:last>first?palette.positiveText:palette.negativeText;
        dashes=new DashPathEffect(new float[]{dp(5),dp(3)},0);
        setContentDescription(label + ". График в USD, значения по оси времени UTC. " +
                (points.isEmpty()?"Нет данных за период.":"Коснитесь графика или используйте стрелки для выбора даты."));
        setFocusable(true);setClickable(true);setMinimumHeight((int)dp(200));
    }

    private float dp(float value){return getResources().getDisplayMetrics().density*value;}

    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH) {
        left=Math.min(dp(52),w*.22f);right=w-dp(9);top=dp(64);bottom=h-dp(29);
        if(bottom>top)gradient=new LinearGradient(0,top,0,bottom,(trend&0xffffff)|0x59000000,trend&0xffffff,Shader.TileMode.CLAMP);
    }

    private float x(int i){return points.size()==1?(left+right)/2:left+(right-left)*i/(points.size()-1);}
    private float y(double v){return bottom-(max==0?0:(float)(v/max))*(bottom-top);}
    private void label(Canvas c,String s,float x,float y,float size,int color,Paint.Align align,float width) {
        pen.setStyle(Paint.Style.FILL);pen.setTextAlign(align);pen.setTextSize(dp(size));pen.setColor(color);
        float measured=pen.measureText(s);
        if(measured>width && width>0)pen.setTextSize(dp(size)*width/measured);
        c.drawText(s,x,y,pen);
    }
    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        if(points.isEmpty()){
            label(c,"Нет данных за выбранный период",getWidth()/2f,getHeight()/2f,14,palette.muted,Paint.Align.CENTER,getWidth()-dp(12));
            return;
        }
        if(bottom<=top||right<=left)return;
        float width=getWidth(), half=width/2;
        label(c,valueLabel,dp(5),dp(15),12,trend,Paint.Align.LEFT,half-dp(8));
        label(c,"┄ Инвестировано",width-dp(5),dp(15),12,palette.chartInvested,Paint.Align.RIGHT,half-dp(8));
        if(selected>=0) {
            Point point=points.get(selected);
            label(c,formattedDate(point)+" · "+amount(point.value),dp(5),dp(35),13,palette.text,Paint.Align.LEFT,width-dp(10));
            label(c,change(point),dp(5),dp(52),12,palette.muted,Paint.Align.LEFT,width-dp(10));
        }
        for(int i=0;i<=2;i++) {
            float gy=bottom-(bottom-top)*i/2;
            pen.setStrokeWidth(dp(.75f));pen.setColor(palette.chartGrid);c.drawLine(left,gy,right,gy,pen);
            if(max>0||i==0)label(c,axisMoney(max*(i/2.0)),left-dp(4),gy+dp(4),10,palette.muted,Paint.Align.RIGHT,left-dp(5));
        }
        series(c,true);series(c,false);
        if(selected>=0){
            Point point=points.get(selected);pen.setColor(palette.muted);pen.setStrokeWidth(dp(1));
            c.drawLine(x(selected),top,x(selected),bottom,pen);
            if(point.value!=null){pen.setColor(trend);c.drawCircle(x(selected),y(point.value),dp(3),pen);}
        }
        label(c,date.format(Instant.ofEpochMilli(points.get(0).start)),left,bottom+dp(18),11,palette.muted,Paint.Align.LEFT,(right-left)/2);
        if(points.size()>1)label(c,date.format(Instant.ofEpochMilli(points.get(points.size()-1).start)),right,bottom+dp(18),11,palette.muted,Paint.Align.RIGHT,(right-left)/2);
    }

    private void series(Canvas c,boolean total) {
        int i=0;
        while(i<points.size()) {
            int first=i;
            path.reset();
            while(i<points.size()){
                Point point=points.get(i);
                Double v=total?point.value:point.invested;
                if(v==null)break;
                if(i==first)path.moveTo(x(i),y(v));else path.lineTo(x(i),y(v));
                i++;
            }
            if(i>first) {
                if(total && i-first>1){
                    area.set(path);area.lineTo(x(i-1),bottom);area.lineTo(x(first),bottom);area.close();
                    pen.setStyle(Paint.Style.FILL);pen.setShader(gradient);c.drawPath(area,pen);pen.setShader(null);
                }
                pen.setColor(total?trend:palette.chartInvested);pen.setStrokeWidth(dp(total?2:1.3f));
                if(i==first+1){
                    Point p=points.get(first);
                    pen.setStyle(Paint.Style.FILL);c.drawCircle(x(first),y(total?p.value:p.invested),dp(1.6f),pen);
                }else{
                    pen.setStyle(Paint.Style.STROKE);pen.setStrokeJoin(Paint.Join.ROUND);
                    pen.setPathEffect(total?null:dashes);c.drawPath(path,pen);pen.setPathEffect(null);
                }
            }
            i++;
        }
        pen.setStyle(Paint.Style.FILL);
    }

    private static String axisMoney(double value) {
        if(value==0)return "$0";
        if(value<.01||value>=1e12)return String.format(Locale.US,"$%.1e",value);
        if(value>=1e9)return String.format(Locale.US,"$%.1fB",value/1e9);
        if(value>=1e6)return String.format(Locale.US,"$%.1fM",value/1e6);
        if(value>=1000)return String.format(Locale.US,"$%.1fK",value/1000);
        return String.format(Locale.US,value<1?"$%.2f":"$%.0f",value);
    }
    private String amount(Double value){return value==null?"Нет оценки":dollars.format(value);}
    private String formattedDate(Point p){return (dailyClose?date:timestamp).format(Instant.ofEpochMilli(p.at))+" UTC";}
    private String change(Point p){
        Double base=points.get(0).value;
        if(p.value==null||base==null)return "Изменение с начала периода неизвестно";
        double delta=p.value-base;
        double percent=base>0?(delta/base)*100:Double.NaN;
        return "С начала периода "+dollars.format(delta)+(Double.isFinite(percent)?String.format(Locale.US," (%+.2f%%)",percent):"");
    }
    private void select(int index){
        if(index==selected||points.isEmpty())return;
        selected=Math.max(0,Math.min(points.size()-1,index));
        Point p=points.get(selected);
        setContentDescription(formattedDate(p)+". "+valueLabel+" "+amount(p.value)+". "+change(p)+". Инвестировано "+amount(p.invested));
        invalidate();
    }
    @Override public boolean onTouchEvent(MotionEvent e){
        if(points.isEmpty()||right<=left)return super.onTouchEvent(e);
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_MOVE:
            case MotionEvent.ACTION_UP:
                select(Math.round((e.getX()-left)/(right-left)*(points.size()-1)));
                if(e.getActionMasked()==MotionEvent.ACTION_UP)performClick();
                return true;
            default:return super.onTouchEvent(e);
        }
    }
    @Override public boolean performClick(){super.performClick();return true;}
    @Override public boolean onKeyDown(int key, KeyEvent e){
        if(key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT){
            select(selected+(key==KeyEvent.KEYCODE_DPAD_RIGHT?1:-1));return true;
        }
        return super.onKeyDown(key,e);
    }
}
