@file:JvmName("InnerBrands")

package com.coinfolio.portfolio.ui.portfolio

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.em
import com.coinfolio.portfolio.ui.kit.HeadingColors
import com.coinfolio.portfolio.ui.kit.HeadingEye
import com.coinfolio.portfolio.ui.kit.IconLook
import com.coinfolio.portfolio.ui.kit.KitCenterVertically
import com.coinfolio.portfolio.ui.kit.KitEye
import com.coinfolio.portfolio.ui.kit.KitIconButton
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.kitViewSize
import java.util.function.BooleanSupplier
import kotlin.math.roundToInt

/*
 * The «Coinfolio» row at the top of an inner page and of the signed-out page (the home page has its own:
 * HomeBrandRow).
 */

/**
 * The logo as the row's TextView gave it: 27sp, in pixels as TextView works them out (kitViewSize), its letters as the
 * font spaces them.
 */
private const val LOGO_SP = 27
private const val BRAND = "Coinfolio"

/**
 * What the row shows: the theme switch for a [dark] page, which runs [theme]; the search, which runs [search], and the
 * portfolio menu, which [menu] opens, where the page has them (null where not); the page's [eye], or null.
 */
class InnerBrand(
    val dark: Boolean,
    val theme: Runnable,
    val search: Runnable?,
    val menu: Runnable?,
    val eye: HeadingEye?,
)

/**
 * As the row of Views was: «Coinfolio» in the room the buttons leave, then the theme switch, the search, the menu and
 * the eye, every part centred in the row's height (a 48dp button's, or the logo's when larger). [placed] hears where
 * the theme switch is in the row.
 */
@Composable
internal fun InnerBrandRow(
    brand: InnerBrand,
    colors: HeadingColors,
    motion: BooleanSupplier,
    placed: (Rect) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = KitCenterVertically) {
        Text(BRAND, Modifier.weight(1f), Color(colors.ink), style = logoType(kitViewSize(LOGO_SP), 0.em))
        val icon = IconLook(if (brand.dark) "sun" else "moon", colors.accent, colors.raised)
        val label = if (brand.dark) "Включить светлую тему" else "Включить тёмную тему"
        val switch = Modifier.onGloballyPositioned { at ->
            val box = at.boundsInRoot()
            placed(Rect(box.left.roundToInt(), box.top.roundToInt(), box.right.roundToInt(), box.bottom.roundToInt()))
        }
        Box(switch) { KitIconButton(icon, label, motion) { brand.theme.run() } }
        brand.search?.let { search -> BrandButton("search", "Поиск активов", colors, motion, search) }
        brand.menu?.let { menu -> BrandButton("more", "Действия портфеля", colors, motion, menu) }
        brand.eye?.let { eye -> KitEye(eye.look, motion) { eye.toggle.run() } }
    }
}

@Composable
private fun BrandButton(name: String, label: String, colors: HeadingColors, motion: BooleanSupplier, action: Runnable) =
    KitIconButton(IconLook(name, colors.accent, colors.raised), label, motion) { action.run() }

/**
 * The «Coinfolio» row for pages built from Views. [themeSwitch] is where its theme switch is, in this view's pixels,
 * once the row is laid out: the new theme grows from its middle (AuroraMotion.captureTheme).
 */
@SuppressLint("ViewConstructor")
class InnerBrandView(
    context: Context,
    private val brand: InnerBrand,
    private val colors: HeadingColors,
    private val motion: BooleanSupplier,
) : AbstractComposeView(context) {
    var themeSwitch: Rect? = null
        private set

    @Composable override fun Content() = InnerBrandRow(brand, colors, motion) { themeSwitch = it }
}

/** Hears where the theme switch of a row drawn in a page's Compose view is: [at], in the pixels of [view]. */
fun interface SwitchPlaced {
    fun placed(view: View, at: Rect)
}

/** The «Coinfolio» row as a part of a page drawn as one Compose view; [placed] hears where its theme switch is. */
fun brandPart(brand: InnerBrand, colors: HeadingColors, motion: BooleanSupplier, placed: SwitchPlaced): PagePart =
    object : PagePart {
        @Composable
        override fun Content() {
            val view = LocalView.current
            InnerBrandRow(brand, colors, motion) { placed.placed(view, it) }
        }
    }
