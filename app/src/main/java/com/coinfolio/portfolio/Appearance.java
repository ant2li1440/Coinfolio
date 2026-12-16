package com.coinfolio.portfolio;

import android.view.ViewGroup;

import com.coinfolio.portfolio.ui.kit.KitTheme;
import com.coinfolio.portfolio.ui.kit.PageView;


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
        KitTheme.setPalette(palette);
        // Darker derived Light secondary text also clears 4.5:1 on raised input and table surfaces.
        MUTED = palette.dark ? palette.muted : VogueTheme.LIGHT_MUTED;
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
        int screens = frame.screens;
        PageView shell = frame.shell();
        AuroraMotion.Reveal reveal = animate && shell != null ? themeReveal(shell) : null;
        boolean oldDark = palette != null && palette.dark;
        AuroraTheme.applyThemeResource(a);
        updatePalette();
        AuroraTheme.applyWindow(a);
        if (a.auth != null && a.screen.drawn) a.render();
        a.dialogs().restyle();
        // The new theme spreads over a snapshot of the old screen, once the screen is drawn anew in it.
        if (reveal != null && oldDark != palette.dark && screens != frame.screens) motion.revealTheme(shell, reveal);
        if (reveal != null) reveal.release();
    }

    /** A snapshot of [shell] before a theme change: the new theme spreads over it from the sun/moon button. */
    AuroraMotion.Reveal themeReveal(ViewGroup shell) {
        PageHeader header = a.pages.header();
        return a.motion.captureTheme(shell, header.themeSwitchView(), header.themeSwitchPlace());
    }

    void setAppearance(String mode) {
        a.models.settings().setTheme(mode);
        applyAppearance(true);
    }
}
