package com.coinfolio.portfolio;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Native allocation ring. Callers supply a complete portfolio allocation only. */
public final class AllocationDonutView extends View {
    private final double[] shares;
    private final int[] colors;
    private final String[] tickers;
    private final String centerValue,centerLabel;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sectorPaint=new Paint(Paint.ANTI_ALIAS_FLAG);

    public AllocationDonutView(Context context,double[] sharesPercent,int[] segmentColors){this(context,sharesPercent,segmentColors,"100%","портфеля");}
    public AllocationDonutView(Context context,double[] sharesPercent,int[] segmentColors,String centerValue,String centerLabel){
        this(context,sharesPercent,segmentColors,centerValue,centerLabel,null);
    }
    /** Tickers follow the same order as shares/colors. Small sectors retain their table labels. */
    public AllocationDonutView(Context context,double[] sharesPercent,int[] segmentColors,String centerValue,String centerLabel,String[] tickers){
        super(context);
        if(centerValue==null||centerLabel==null)throw new IllegalArgumentException("Chart label is missing");
        this.centerValue=centerValue;this.centerLabel=centerLabel;
        if(sharesPercent==null||segmentColors==null||sharesPercent.length!=segmentColors.length)
            throw new IllegalArgumentException("Chart data does not match");
        if(tickers!=null&&tickers.length!=sharesPercent.length)throw new IllegalArgumentException("Chart ticker data does not match");
        shares=sharesPercent.clone();colors=segmentColors.clone();
        this.tickers=new String[shares.length];
        for(int i=0;i<shares.length;i++)this.tickers[i]=tickers==null||tickers[i]==null?"":tickers[i].trim().replaceAll("\\s+"," ");
        double sum=0;
        for(double share:shares){if(!Double.isFinite(share)||share<0)throw new IllegalArgumentException("Invalid allocation");sum+=share;}
        if(!Double.isFinite(sum)||Math.abs(sum-100)>0.000001)throw new IllegalArgumentException("Allocation must describe the full portfolio");
        StringBuilder description=new StringBuilder("Круговая диаграмма: ").append(centerLabel).append(", ").append(centerValue).append('.');
        for(int i=0;i<shares.length;i++)if(!this.tickers[i].isEmpty())description.append(' ').append(this.tickers[i]).append(": ").append(percent(shares[i])).append('.');
        description.append(" Названия монет, суммы и все доли приведены в таблице под диаграммами.");
        setContentDescription(description.toString());
        setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        sectorPaint.setTextAlign(Paint.Align.CENTER);
        sectorPaint.setTypeface(Typeface.create("sans-serif-medium",Typeface.BOLD));
    }
    private float dp(float value){return value*getResources().getDisplayMetrics().density;}
    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);
        AuroraTheme.Palette palette=AuroraTheme.palette(getContext());
        float cx=getWidth()/2f,cy=getHeight()/2f;
        float radius=Math.max(0,Math.min(getWidth(),getHeight())/2f-dp(22));
        if(radius<=0)return;
        float stroke=Math.min(dp(42),radius*.32f);
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(stroke);paint.setColor(palette.chartGrid);
        canvas.drawCircle(cx,cy,radius,paint);
        RectF bounds=new RectF(cx-radius,cy-radius,cx+radius,cy+radius);
        float start=-90f;
        for(int i=0;i<shares.length;i++)if(shares[i]>0){float sweep=(float)(shares[i]*3.6);paint.setColor(colors[i]);canvas.drawArc(bounds,start,sweep,false,paint);start+=sweep;}
        paint.setStyle(Paint.Style.FILL);paint.setTextAlign(Paint.Align.CENTER);
        float innerRadius=radius-stroke/2f,maxWidth=Math.max(0,innerRadius*1.65f);
        paint.setColor(palette.text);drawFittedText(canvas,centerValue,cx,cy,Math.min(dp(28),innerRadius*.45f),maxWidth);
        paint.setColor(palette.muted);drawFittedText(canvas,centerLabel,cx,cy+Math.min(dp(22),innerRadius*.42f),Math.min(dp(13),innerRadius*.3f),maxWidth);
        drawSectorLabels(canvas,cx,cy,radius,stroke);
    }
    private static String percent(double share){return String.format(Locale.forLanguageTag("ru"),Math.abs(share-Math.rint(share))<.0000001?"%.0f%%":"%.1f%%",share);}

    private static final class SectorLabel {
        int index;double share,angle,sweep;String ticker,percent;float x,y,size,percentSize,baseline,percentBaseline,left,top,right,bottom;
    }
    private void drawSectorLabels(Canvas canvas,float cx,float cy,float radius,float stroke){
        List<SectorLabel> candidates=new ArrayList<>();double start=-90;
        for(int i=0;i<shares.length;i++){
            double sweep=shares[i]*3.6;String ticker=tickers[i];int length=ticker.codePointCount(0,ticker.length());
            if(length>0&&shares[i]>=Math.max(6,Math.min(length,9)*1.2)){
                SectorLabel label=new SectorLabel();label.index=i;label.share=shares[i];label.angle=start+sweep/2;label.sweep=sweep;
                label.ticker=length>9?ticker.substring(0,ticker.offsetByCodePoints(0,8))+"…":ticker;
                label.x=cx+radius*(float)Math.cos(Math.toRadians(label.angle));label.y=cy+radius*(float)Math.sin(Math.toRadians(label.angle));
                float budget=Math.min(dp(50),2*radius*(float)Math.sin(Math.PI*Math.min(shares[i],25)/100)*.75f);
                boolean withPercent=budget>=dp(28)&&stroke>=dp(25);
                if(fitSectorLabel(label,cx,cy,radius,stroke,budget,withPercent)||(withPercent&&fitSectorLabel(label,cx,cy,radius,stroke,budget,false)))candidates.add(label);
            }
            start+=sweep;
        }
        // Large slices win collisions; input order makes equal-size slices deterministic.
        candidates.sort((a,b)->{int share=Double.compare(b.share,a.share);return share!=0?share:Integer.compare(a.index,b.index);});
        List<SectorLabel> placed=new ArrayList<>();
        for(SectorLabel label:candidates){
            boolean collision=false;
            for(SectorLabel other:placed)if(label.left<other.right+dp(4)&&label.right>other.left-dp(4)&&label.top<other.bottom+dp(4)&&label.bottom>other.top-dp(4)){collision=true;break;}
            if(collision)continue;
            placed.add(label);int textColor=readableSliceTextColor(colors[label.index]);
            drawSectorText(canvas,label.ticker,label.x,label.baseline,label.size,textColor);
            if(label.percent!=null)drawSectorText(canvas,label.percent,label.x,label.percentBaseline,label.percentSize,textColor);
        }
    }
    private boolean fitSectorLabel(SectorLabel label,float cx,float cy,float radius,float stroke,float budget,boolean withPercent){
        float minimum=dp(8),preferred=Math.min(dp(11),stroke*.36f);
        if(preferred<minimum)return false;
        label.percent=withPercent?percent(label.share):null;
        for(float size=preferred;size>=minimum-.001f;size=Math.max(minimum,size-.5f*getResources().getDisplayMetrics().density)){
            label.size=size;label.percentSize=Math.min(dp(8.5f),size*.78f);
            sectorPaint.setTextSize(size);Paint.FontMetrics tickerMetrics=sectorPaint.getFontMetrics();
            float width=sectorPaint.measureText(label.ticker),height=tickerMetrics.bottom-tickerMetrics.top;
            float percentHeight=0,gap=label.percent==null?0:dp(1);
            Paint.FontMetrics percentMetrics=null;
            if(label.percent!=null){sectorPaint.setTextSize(label.percentSize);percentMetrics=sectorPaint.getFontMetrics();percentHeight=percentMetrics.bottom-percentMetrics.top;width=Math.max(width,sectorPaint.measureText(label.percent));}
            float halo=dp(1.25f),contentHeight=height+gap+percentHeight;
            label.left=label.x-width/2-halo;label.right=label.x+width/2+halo;
            label.top=label.y-contentHeight/2-halo;label.bottom=label.y+contentHeight/2+halo;
            label.baseline=label.y-contentHeight/2-tickerMetrics.top;
            if(percentMetrics!=null)label.percentBaseline=label.y-contentHeight/2+height+gap-percentMetrics.top;
            if(width+2*halo<=budget&&insideSector(label,cx,cy,radius,stroke))return true;
            if(size==minimum)break;
        }
        return false;
    }
    private boolean insideSector(SectorLabel label,float cx,float cy,float radius,float stroke){
        if(label.left<0||label.top<0||label.right>getWidth()||label.bottom>getHeight())return false;
        double inner=radius-stroke/2+dp(.5f),outer=radius+stroke/2-dp(.5f);
        // The nearest point can be along a rectangle edge, rather than at a corner.
        double nearestX=Math.max(label.left,Math.min(cx,label.right))-cx,nearestY=Math.max(label.top,Math.min(cy,label.bottom))-cy;
        if(nearestX*nearestX+nearestY*nearestY<inner*inner)return false;
        double halfSweep=label.sweep/2;
        for(float x:new float[]{label.left,label.right})for(float y:new float[]{label.top,label.bottom}){
            double dx=x-cx,dy=y-cy;if(dx*dx+dy*dy>outer*outer)return false;
            double delta=Math.toDegrees(Math.atan2(dy,dx))-label.angle;
            delta=((delta%360)+540)%360-180;
            if(Math.abs(delta)>halfSweep)return false;
        }
        return true;
    }
    private static int readableSliceTextColor(int color){
        // Choose the larger WCAG contrast against the caller's actual slice color.
        double luminance=.2126*linearChannel((color>>16)&255)+.7152*linearChannel((color>>8)&255)+.0722*linearChannel(color&255);
        return (luminance+.05)/.05>=1.05/(luminance+.05)?0xff000000:0xffffffff;
    }
    private static double linearChannel(int channel){
        double value=channel/255.0;return value<=.04045?value/12.92:Math.pow((value+.055)/1.055,2.4);
    }
    private void drawSectorText(Canvas canvas,String text,float x,float baseline,float size,int textColor){
        sectorPaint.setTextSize(size);sectorPaint.setColor(textColor);sectorPaint.setStyle(Paint.Style.FILL);canvas.drawText(text,x,baseline,sectorPaint);
    }
    private void drawFittedText(Canvas canvas,String value,float x,float y,float preferredSize,float maxWidth){
        paint.setTextSize(preferredSize);float width=paint.measureText(value);if(width>maxWidth&&width>0)paint.setTextSize(preferredSize*(maxWidth/width));canvas.drawText(value,x,y,paint);
    }
}
