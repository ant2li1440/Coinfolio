package com.coinfolio.portfolio;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.drawable.ColorDrawable;
import android.view.View;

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

        private Palette(boolean dark, int background, int background2, int card, int raised,
                int text, int muted, int accent, int accentSoft, int soft, int blue, int border,
                int positive, int negative, int positiveText, int negativeText,
                int primaryStart, int primaryEnd, int primaryText, int shadow,
                int chartLine, int chartInvested, int chartGrid) {
            this.dark = dark; this.background = background; this.background2 = background2;
            this.card = card; this.raised = raised; this.text = text; this.muted = muted;
            this.accent = accent; this.accentSoft = accentSoft; this.soft = soft; this.blue = blue;
            this.border = border; this.positive = positive; this.negative = negative;
            this.positiveText = positiveText; this.negativeText = negativeText;
            this.primaryStart = primaryStart; this.primaryEnd = primaryEnd;
            this.primaryText = primaryText; this.shadow = shadow; this.chartLine = chartLine;
            this.chartInvested = chartInvested; this.chartGrid = chartGrid;
        }
    }

    private static final Palette LIGHT = new Palette(false,
            0xfff7f8ff, 0xffffffff, 0xffffffff, 0xfff0f2fc,
            0xff18213b, 0xff69738e, 0xff854bfa, 0xffb99aff,
            0xffede6ff, 0xff91c7ff, 0xffe5e7f5, 0xff079b70, 0xffe54860,
            0xff057857, 0xffbb3b4e, 0xffa64dff, 0xff7339ed, 0xffffffff,
            0x14242b65, 0xff854bfa, 0xff057857, 0xffe5e7f5);
    private static final Palette DARK = new Palette(true,
            0xff061521, 0xff091e2b, 0xff102637, 0xff173044,
            0xfff5f8ff, 0xffa5b6c9, 0xfff2bc58, 0xffad77ff,
            0xffffda85, 0xff26c9bd, 0xff294052, 0xff29d9a0, 0xffff617c,
            0xff29d9a0, 0xffff617c, 0xffffe18b, 0xffe7a83f, 0xff061521,
            0x66010a12, 0xffad77ff, 0xff26c9bd, 0xff294052);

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

    /** Call after super.onCreate and on an appearance change. Insets remain activity-owned. */
    public static void applyWindow(Activity activity) {
        Palette palette = palette(activity);
        activity.getWindow().setBackgroundDrawable(new ColorDrawable(palette.background));
        activity.getWindow().setStatusBarColor(palette.background);
        activity.getWindow().setNavigationBarColor(palette.card);
        View decor = activity.getWindow().getDecorView();
        int flags = decor.getSystemUiVisibility();
        int lightFlags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        decor.setSystemUiVisibility(palette.dark ? flags & ~lightFlags : flags | lightFlags);
    }
}
