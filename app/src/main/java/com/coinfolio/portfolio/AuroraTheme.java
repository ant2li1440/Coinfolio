package com.coinfolio.portfolio;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.drawable.ColorDrawable;
import androidx.activity.ComponentActivity;
import androidx.activity.EdgeToEdge;
import androidx.activity.SystemBarStyle;

/** Appearance only. No portfolio, account, price or history storage is accessed here. */
public final class AuroraTheme {
    private AuroraTheme() {}
    private static final String PREFERENCES = "coinfolio_aurora_appearance_v1";
    private static final String MODE = "mode";

    /** Immutable colors shared by native controls, illustrations and financial charts. */
    public static final class Palette {
        public final boolean dark;
        public final int background, background2, card, raised, text, muted, accent, accentSoft,
                soft, blue, border, positive, negative, positiveText, negativeText,
                primaryStart, primaryEnd, primaryText, shadow, chartLine, chartInvested, chartGrid;
        /** Vogue additions: brand gold, soft gold, state backgrounds, warning and disabled. */
        public final int gold, goldSoft, successBackground, dangerBackground, warning, disabled, primaryPressed;

        private Palette(boolean dark, VogueTheme.Tokens t) {
            this.dark = dark;
            background = t.getBackground(); background2 = t.getSurface();
            card = t.getSurface(); raised = t.getSurfaceSecondary();
            text = t.getTextPrimary(); muted = t.getTextSecondary();
            accent = t.getPrimary(); accentSoft = t.getGoldSoft(); soft = t.getSurfaceSecondary();
            blue = t.getChartSecondary(); border = t.getDivider();
            positive = t.getSuccess(); negative = t.getDanger();
            positiveText = t.getSuccess(); negativeText = t.getDanger();
            primaryStart = t.getPrimary(); primaryEnd = t.getPrimary(); primaryText = t.getOnPrimary();
            shadow = dark ? 0x40000000 : 0x10191713;
            chartLine = t.getChartPrimary(); chartInvested = t.getTextSecondary(); chartGrid = t.getChartGrid();
            gold = t.getGold(); goldSoft = t.getGoldSoft();
            successBackground = t.getSuccessBackground(); dangerBackground = t.getDangerBackground();
            warning = t.getWarning(); disabled = t.getDisabled(); primaryPressed = t.getPrimaryPressed();
        }
    }

    private static final Palette LIGHT = new Palette(false, VogueTheme.LIGHT);
    private static final Palette DARK = new Palette(true, VogueTheme.DARK);

    public static Palette light() { return LIGHT; }
    public static Palette dark() { return DARK; }
    public static Palette palette(Context context) { return isDark(context) ? DARK : LIGHT; }

    public static String getMode(Context context) {
        String mode = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .getString(MODE, "system");
        return "dark".equals(mode) || "light".equals(mode) ? mode : "system";
    }

    public static void setMode(Context context, String mode) {
        if (!"light".equals(mode) && !"dark".equals(mode) && !"system".equals(mode))
            throw new IllegalArgumentException("Appearance must be light, dark or system.");
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
                .putString(MODE, mode).apply();
    }

    public static boolean isDark(Context context) {
        String mode = getMode(context);
        return "dark".equals(mode) || ("system".equals(mode)
                && (context.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES);
    }

    /** Quick toggle chooses an explicit mode opposite the currently resolved appearance. */
    public static void toggle(Context context) { setMode(context, isDark(context) ? "light" : "dark"); }

    /** Call before super.onCreate, and again when updating the native theme at runtime. */
    public static void applyThemeResource(Activity activity) {
        activity.setTheme(isDark(activity) ? R.style.AuroraDark : R.style.AuroraLight);
    }

    /**
     * Call after super.onCreate and on an appearance change. The window is laid out edge to edge, under the system
     * bars, on every Android as Android 15 lays it out: the page keeps clear of the bars itself (ScreenFrame). Until
     * Android 15 the bars are painted in the page's colours, the status bar as the page, the navigation bar as the
     * tabs, with icons dark on light and light on dark; from 15 on Android paints them no more.
     */
    public static void applyWindow(ComponentActivity activity) {
        Palette palette = palette(activity);
        activity.getWindow().setBackgroundDrawable(new ColorDrawable(palette.background));
        EdgeToEdge.enable(activity, bar(palette, palette.background), bar(palette, palette.card));
    }

    /** A system bar painted [color], its icons as the [palette] is: dark icons on light, light on dark. */
    private static SystemBarStyle bar(Palette palette, int color) {
        return palette.dark ? SystemBarStyle.dark(color) : SystemBarStyle.light(color, color);
    }
}
