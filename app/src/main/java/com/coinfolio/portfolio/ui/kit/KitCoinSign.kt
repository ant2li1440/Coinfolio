package com.coinfolio.portfolio.ui.kit

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.coinfolio.portfolio.CoinLogoLoader
import com.coinfolio.portfolio.I18n
import kotlin.math.max

/** The glyph's size: half the sign's, at least 16 sp, as the sign made of Views had it. */
private const val GLYPH_SMALLEST_SP = 16

/** Centred as a View's gravity centres: the offsets cut to whole pixels, not rounded. */
private val Centred = Alignment { size, space, _ ->
    IntOffset((space.width - size.width) / 2, (space.height - size.height) / 2)
}

/**
 * A coin's sign: the coin's [id] (whose logo [logos] loads), its [name] (said with the logo), its [glyph] (shown
 * until the logo comes; «◈» for none), and the colours of its disc ([disc]) and of the glyph ([ink]).
 */
class KitCoinSignLook(
    val id: String,
    val name: String,
    val glyph: String?,
    val disc: Int,
    val ink: Int,
    val logos: CoinLogoLoader,
) {
    /** The same coin's sign with its disc in [disc] and its glyph in [ink]: the colours of a new theme. */
    fun recolored(disc: Int, ink: Int) = KitCoinSignLook(id, name, glyph, disc, ink, logos)
}

/**
 * The sign [size] dp across: a disc in [KitCoinSignLook.disc] (drawn as GradientDrawable drew its oval), with the
 * coin's logo over all of it, cut to the disc, once [KitCoinSignLook.logos] has it; until then the glyph at its
 * centre, which a screen reader passes over, as it did on the sign made of Views.
 */
@Composable
fun KitCoinSign(look: KitCoinSignLook, size: Int) {
    var logo by remember(look.id, look.logos) { mutableStateOf<Bitmap?>(look.logos.cached(look.id)) }
    if (logo == null) LaunchedEffect(look.id, look.logos) { look.logos.load(look.id) { logo = it } }
    val paint = remember(look.disc) { Paint(Paint.ANTI_ALIAS_FLAG).apply { color = look.disc } }
    val disc = Modifier.size(size.dp).drawBehind {
        drawContext.canvas.nativeCanvas.drawOval(0f, 0f, this.size.width, this.size.height, paint)
    }
    Box(disc, contentAlignment = Centred) {
        val shown = logo
        if (shown != null) {
            Image(
                remember(shown) { shown.asImageBitmap() },
                kitSpoken("Логотип " + look.name),
                Modifier.fillMaxSize().clip(CircleShape),
                contentScale = ContentScale.Fit,
            )
        } else {
            val glyph = look.glyph?.takeIf { it.isNotEmpty() } ?: "◈"
            Text(
                I18n.tr(glyph) ?: glyph,
                Modifier.fillMaxWidth().clearAndSetSemantics { },
                Color(look.ink),
                textAlign = TextAlign.Center,
                style = kitType(kitViewSize(max(GLYPH_SMALLEST_SP, size / 2)), bold = true),
            )
        }
    }
}

/** The coin's sign as a View, for pages and dialogs still made of Views. */
object KitCoinSigns {
    /** The sign [size] dp across ([KitCoinSign]) as a View: see [KitCoinSignView]. */
    @JvmStatic
    fun view(context: Context, look: KitCoinSignLook, size: Int): KitCoinSignView = KitCoinSignView(context, look, size)
}

/**
 * The sign [size] dp across ([KitCoinSign]) as a View, which composes once it is on a window: a row of Views can be
 * measured before it is on any window, and Compose cannot compose there. A dialog's window is given the activity's
 * lifecycle and saved state first ([ownWindowByActivity]), as a page's window has them. [recolor] gives it the colours
 * of a theme that changed while it is shown (a dialog restyled). Only made from code (ViewKit.coinIcon), never from a
 * layout file, so it needs no layout constructors.
 */
@SuppressLint("ViewConstructor")
class KitCoinSignView(context: Context, look: KitCoinSignLook, size: Int) : FrameLayout(context) {
    private var look by mutableStateOf(look)

    init {
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) {
                ownWindowByActivity(view)
                if (childCount > 0) return
                val sign = ComposeView(context).apply { setContent { KitCoinSign(this@KitCoinSignView.look, size) } }
                addView(sign, LayoutParams(MATCH_PARENT, MATCH_PARENT))
            }

            override fun onViewDetachedFromWindow(view: View) = Unit
        })
    }

    /** Draws the sign's disc in [disc] and its glyph in [ink] from now on; its logo stays. */
    fun recolor(disc: Int, ink: Int) {
        look = look.let { KitCoinSignLook(it.id, it.name, it.glyph, disc, ink, it.logos) }
    }
}
