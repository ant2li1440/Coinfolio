package com.coinfolio.portfolio

import android.content.Context
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat

/**
 * Coinfolio 3.0 "Vogue" design tokens. Every colour in the app comes from here
 * (through [AuroraTheme.Palette]); no screen defines its own palette.
 */
object VogueTheme {
    class Tokens(
        val background: Int, val surface: Int, val surfaceSecondary: Int,
        val textPrimary: Int, val textSecondary: Int, val divider: Int,
        val primary: Int, val primaryPressed: Int, val onPrimary: Int,
        val gold: Int, val goldSoft: Int, val burgundy: Int, val emerald: Int,
        val success: Int, val danger: Int, val successBackground: Int, val dangerBackground: Int,
        val chartPrimary: Int, val chartSecondary: Int, val chartGrid: Int,
        val warning: Int, val disabled: Int,
    )

    @JvmField val LIGHT = Tokens(
        background = 0xFFF5EFE5.toInt(), surface = 0xFFFAF6EE.toInt(), surfaceSecondary = 0xFFEDE5D9.toInt(),
        textPrimary = 0xFF191713.toInt(), textSecondary = 0xFF756D63.toInt(), divider = 0xFFDCD2C4.toInt(),
        primary = 0xFF781E2D.toInt(), primaryPressed = 0xFF58131F.toInt(), onPrimary = 0xFFFAF6EE.toInt(),
        gold = 0xFFB39A5B.toInt(), goldSoft = 0xFFDDD0AC.toInt(),
        burgundy = 0xFF781E2D.toInt(), emerald = 0xFF32634C.toInt(),
        success = 0xFF32634C.toInt(), danger = 0xFFA33445.toInt(),
        successBackground = 0xFFE3EBE1.toInt(), dangerBackground = 0xFFF0DFDF.toInt(),
        chartPrimary = 0xFF781E2D.toInt(), chartSecondary = 0xFFB39A5B.toInt(), chartGrid = 0xFFE1D8CB.toInt(),
        warning = 0xFF96691F.toInt(), disabled = 0xFFA79E91.toInt(),
    )

    @JvmField val DARK = Tokens(
        background = 0xFF191815.toInt(), surface = 0xFF201F1B.toInt(), surfaceSecondary = 0xFF292620.toInt(),
        textPrimary = 0xFFF1E6D0.toInt(), textSecondary = 0xFFA59C8D.toInt(), divider = 0xFF37332C.toInt(),
        primary = 0xFFD2B47C.toInt(), primaryPressed = 0xFFB99A62.toInt(), onPrimary = 0xFF191815.toInt(),
        gold = 0xFFD2B47C.toInt(), goldSoft = 0xFF4A4232.toInt(),
        burgundy = 0xFF49252A.toInt(), emerald = 0xFF1D3027.toInt(),
        success = 0xFF8CB69B.toInt(), danger = 0xFFD18A90.toInt(),
        successBackground = 0xFF24392C.toInt(), dangerBackground = 0xFF422529.toInt(),
        chartPrimary = 0xFFD2B47C.toInt(), chartSecondary = 0xFF8CB69B.toInt(), chartGrid = 0xFF37332C.toInt(),
        warning = 0xFFD4A95F.toInt(), disabled = 0xFF706A60.toInt(),
    )

    /** Allocation colours: one per coin, from the brand palette (burgundy, gold, rose, slate …). */
    @JvmField val LIGHT_SERIES = intArrayOf(0xFF781E2D.toInt(), 0xFFB39A5B.toInt(), 0xFFB87A7A.toInt(),
        0xFF4A4F59.toInt(), 0xFF1F4D3A.toInt(), 0xFFDDD0AC.toInt())

    @JvmField val DARK_SERIES = intArrayOf(0xFFD2B47C.toInt(), 0xFF9E4A55.toInt(), 0xFF8CB69B.toInt(),
        0xFFB87A7A.toInt(), 0xFF8A8F99.toInt(), 0xFF6B5A3A.toInt())

    // ------------------------------------------------------------------ typography

    private var cache: Array<Typeface?> = arrayOfNulls(4)

    /** Manrope: interface text. */
    @JvmStatic fun body(context: Context): Typeface = font(context, 0, R.font.manrope)

    /** Cormorant Garamond: headings and large financial figures. */
    @JvmStatic fun display(context: Context): Typeface = font(context, 1, R.font.cormorant)

    /** Cormorant Garamond italic: editorial accents. */
    @JvmStatic fun displayItalic(context: Context): Typeface =
        Typeface.create(display(context), Typeface.ITALIC)

    /** Bodoni Moda: the Coinfolio logotype only (Latin). */
    @JvmStatic fun logo(context: Context): Typeface = font(context, 3, R.font.bodoni_moda_medium)

    private fun font(context: Context, slot: Int, id: Int): Typeface {
        cache[slot]?.let { return it }
        val loaded = ResourcesCompat.getFont(context.applicationContext, id) ?: Typeface.DEFAULT
        cache[slot] = loaded
        return loaded
    }

    /** Weighted variant (API 28+ honours the weight; older devices fall back to bold/regular). */
    @JvmStatic fun weighted(base: Typeface, weight: Int): Typeface =
        if (android.os.Build.VERSION.SDK_INT >= 28) Typeface.create(base, weight, false)
        else Typeface.create(base, if (weight >= 600) Typeface.BOLD else Typeface.NORMAL)

    /** Tabular figures keep numbers aligned in columns. */
    const val TABULAR = "tnum"
}
