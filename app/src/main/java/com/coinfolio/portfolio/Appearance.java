package com.coinfolio.portfolio;

import android.view.View;
import android.widget.LinearLayout;

import com.coinfolio.portfolio.ui.portfolio.InnerBrandView;

/**
 * The light or dark look of the app: the palette, the four text colors drawn from it, and
 * the switch between themes with its spreading reveal from the sun/moon button.
 */
final class Appearance {
    private final MainActivity a;

    AuroraTheme.Palette palette;
    int MUTED, PURPLE, POSITIVE, NEGATIVE;

    Appearance(MainActivity a) {
        this.a = a;
    }

    /** Reads the palette of the current theme and hands it to the view kit. */
    void updatePalette() {
        palette = AuroraTheme.palette(a);
        if (a.kit != null) a.kit.setPalette(palette);
        // Darker derived Light secondary text also clears 4.5:1 on raised input and table surfaces.
        MUTED = palette.dark ? palette.muted : 0xff5f6880;
        PURPLE = palette.accent;
        POSITIVE = palette.positiveText;
        NEGATIVE = palette.negativeText;
    }

    /** The system switched between light and dark while the app follows it. */
    void followSystem() {
        if (palette != null && palette.dark != AuroraTheme.isDark(a)) applyAppearance(false);
    }

    void applyAppearance(boolean animate) {
        AuroraMotion motion = a.motion;
        motion.settle();
        ScreenFrame frame = a.services.frame();
        View previous = frame.screenRoot;
        LinearLayout appShell = frame.appShell;
        AuroraMotion.Reveal reveal = animate && appShell != null ? themeReveal(appShell) : null;
        boolean oldDark = palette != null && palette.dark;
        AuroraTheme.applyThemeResource(a);
        updatePalette();
        AuroraTheme.applyWindow(a);
        if (a.auth != null && a.screen.content != null) a.render();
        a.dialogs().restyle();
        if (animate && oldDark != palette.dark && previous != a.services.frame().screenRoot) {
            if (reveal != null) motion.revealTheme(appShell, reveal);
            else if (appShell != null) motion.switchTheme(appShell, previous);
        }
        if (reveal != null) reveal.release();
    }

    /** A snapshot of [appShell] before a theme change: the new theme spreads over it from the sun/moon button. */
    AuroraMotion.Reveal themeReveal(LinearLayout appShell) {
        InnerBrandView brand = a.pages.header().brand;
        return a.motion.captureTheme(appShell, brand, brand != null ? brand.getThemeSwitch() : null);
    }

    void setAppearance(String mode) {
        a.models.settings().setTheme(mode);
        applyAppearance(true);
    }
}
