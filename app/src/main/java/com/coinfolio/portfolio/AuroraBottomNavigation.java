package com.coinfolio.portfolio;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.function.Consumer;

/** The fixed bottom navigation shared by the signed-in screens. */
final class AuroraBottomNavigation extends LinearLayout {
    private static final String[] ROUTES={"portfolio","analytics","add","purchases","settings"};
    private static final String[] LABELS={"Портфель","Аналитика","Добавить","Покупки","Настройки"};
    private static final String[] ICONS={"home","chart","add","receipt","settings"};
    private static final int ADD=2;
    private final LinearLayout[] items=new LinearLayout[ROUTES.length];
    private final AuroraIconView[] icons=new AuroraIconView[ROUTES.length];
    private final TextView[] labels=new TextView[ROUTES.length];
    private AuroraTheme.Palette palette;

    AuroraBottomNavigation(Context context,AuroraMotion motion,Consumer<String> goTo,Runnable addPurchase) {
        super(context);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(dp(4),dp(5),dp(4),dp(5));
        for(int i=0;i<ROUTES.length;i++) {
            final String route=ROUTES[i];
            boolean add=i==ADD;
            LinearLayout item=new LinearLayout(context);
            item.setOrientation(VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setContentDescription(LABELS[i]);
            item.setFocusable(true);
            item.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            motion.press(item);
            item.setOnClickListener(view->{ if(add)addPurchase.run();else goTo.accept(route); });
            AuroraIconView icon=new AuroraIconView(context,ICONS[i],0);
            icon.setClickable(false);
            icon.setFocusable(false);
            icon.setContentDescription(null);
            icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            item.addView(icon,new LayoutParams(dp(add?48:30),dp(add?48:27)));
            icons[i]=icon;
            if(!add){
                TextView label=new TextView(context);
                label.setGravity(Gravity.CENTER);
                label.setTextSize(10);
                label.setIncludeFontPadding(false);
                label.setSingleLine(true);
                label.setEllipsize(android.text.TextUtils.TruncateAt.END);
                label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                label.setText(LABELS[i]);
                item.addView(label,new LayoutParams(-1,-2));
                labels[i]=label;
            }
            items[i]=item;
            addView(item,new LayoutParams(0,-1,1f));
        }
    }

    static boolean isTab(String route) {
        return "portfolio".equals(route)||"analytics".equals(route)||"purchases".equals(route)||"settings".equals(route);
    }

    void update(AuroraTheme.Palette theme,String active) {
        if(palette!=theme){
            palette=theme;
            GradientDrawable surface=gradient(theme.dark?theme.card:0xfffdfdff,theme.dark?0xff0b202e:0xfff5f4ff);
            surface.setCornerRadius(dp(23));
            surface.setStroke(dp(1),theme.border);
            setBackground(surface);
            setElevation(dp(theme.dark?0:3));

            GradientDrawable plus=gradient(theme.dark?theme.primaryStart:0xff9c48ef,
                    theme.dark?theme.primaryEnd:0xff6d35df);
            plus.setShape(GradientDrawable.OVAL);
            icons[ADD].setBackground(plus);
            icons[ADD].setElevation(dp(2));
            icons[ADD].setIconColor(theme.primaryText);
        }
        int accent=theme.dark?AuroraTheme.light().accentSoft:0xff6d35df;
        for(int i=0;i<items.length;i++) {
            if(i==ADD)continue;
            boolean selected=ROUTES[i].equals(active);
            int color=selected?accent:theme.text;
            items[i].setSelected(selected);
            icons[i].setIconColor(color);
            labels[i].setTextColor(color);
            labels[i].setTypeface(selected?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);
        }
    }

    private static GradientDrawable gradient(int start,int end) {
        return new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{start,end});
    }

    private int dp(int value) { return Math.round(value*getResources().getDisplayMetrics().density); }
}
