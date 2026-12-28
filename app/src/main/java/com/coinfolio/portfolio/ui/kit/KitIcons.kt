// The icons are artwork: their coordinates on the 24-unit grid are the drawing itself, not magic numbers.
@file:Suppress("MagicNumber")
@file:JvmName("KitIcons")

package com.coinfolio.portfolio.ui.kit

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/*
 * The app's line icons: outlines on a 24-unit grid, drawn 20dp across in the middle of their place,
 * 1.8 units thick with round ends. Compose draws them (KitIcon); pages built from Views show them
 * as icon buttons and decorative icons (KitIconButtons.kt).
 */

/** How wide an icon is drawn (whole pixels, as a View rounds it). */
private val GLYPH = 20.dp
private const val GRID = 24f
private const val STROKE = 1.8f

/** Icon [name] drawn in [color], centred in the space [modifier] gives it; null or unknown is «more». */
@Composable
fun KitIcon(name: String?, color: Int, modifier: Modifier = Modifier) = Canvas(modifier) { drawKitIcon(name, color) }

/** Draws icon [name] in [color] in the middle of the drawing. */
fun DrawScope.drawKitIcon(name: String?, color: Int) {
    // An arrow points the way the language is read: back is to the right in Hebrew.
    val turned = layoutDirection == LayoutDirection.Rtl && name in ARROWS
    if (turned) scale(-1f, 1f) { drawIcon(name, color) } else drawIcon(name, color)
}

private fun DrawScope.drawIcon(name: String?, color: Int) {
    val glyph = GLYPH.roundToPx().toFloat()
    val unit = glyph / GRID
    translate((size.width - glyph) / 2f, (size.height - glyph) / 2f) {
        scale(unit, unit, pivot = Offset.Zero) {
            val icon = name?.let { ICONS[it] } ?: MORE
            IconPen(this, Color(color)).icon()
        }
    }
}

/** The icons that point back or forward. */
private val ARROWS = setOf("back", "chevron", "chevronLeft")

/** Outlines in the icon's colour; points are on the 24-unit grid. */
private class IconPen(private val scope: DrawScope, private val color: Color) {
    private val outline = Stroke(STROKE, cap = StrokeCap.Round, join = StrokeJoin.Round)

    fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
        scope.drawLine(color, Offset(x1, y1), Offset(x2, y2), STROKE, StrokeCap.Round)

    fun circle(x: Float, y: Float, radius: Float) = scope.drawCircle(color, radius, Offset(x, y), style = outline)

    fun dot(x: Float, y: Float, radius: Float) = scope.drawCircle(color, radius, Offset(x, y))

    fun path(path: Path) = scope.drawPath(path, color, style = outline)

    fun path(build: Path.() -> Unit) = path(Path().apply(build))

    fun oval(left: Float, top: Float, right: Float, bottom: Float) =
        scope.drawOval(color, Offset(left, top), Size(right - left, bottom - top), style = outline)

    /** A rectangle and two angles, as Canvas.drawArc takes them. */
    @Suppress("LongParameterList")
    fun arc(left: Float, top: Float, right: Float, bottom: Float, start: Float, sweep: Float) = scope.drawArc(
        color, start, sweep, false, Offset(left, top), Size(right - left, bottom - top), style = outline,
    )

    fun roundRect(left: Float, top: Float, right: Float, bottom: Float, radius: Float) = scope.drawRoundRect(
        color, Offset(left, top), Size(right - left, bottom - top), CornerRadius(radius), style = outline,
    )

    /** Two strokes meeting at the middle point. */
    @Suppress("LongParameterList")
    fun arrow(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) = path {
        moveTo(x1, y1)
        lineTo(x2, y2)
        lineTo(x3, y3)
    }

    /** A tray open at the top, under download and upload arrows. */
    fun tray() = path {
        moveTo(4f, 16f)
        lineTo(4f, 21f)
        lineTo(20f, 21f)
        lineTo(20f, 16f)
    }
}

private val MORE: IconPen.() -> Unit = {
    dot(5f, 12f, 1.6f)
    dot(12f, 12f, 1.6f)
    dot(19f, 12f, 1.6f)
}

private val ICONS: Map<String, IconPen.() -> Unit> = mapOf(
    "sun" to {
        circle(12f, 12f, 4f)
        for (i in 0 until 8) {
            val a = i * PI / 4
            line(
                12 + cos(a).toFloat() * 7, 12 + sin(a).toFloat() * 7,
                12 + cos(a).toFloat() * 9.5f, 12 + sin(a).toFloat() * 9.5f,
            )
        }
    },
    "moon" to {
        path {
            moveTo(19.5f, 15.6f)
            cubicTo(9f, 18.5f, 5.5f, 8f, 10f, 3f)
            cubicTo(1f, 5.5f, 1.2f, 17.2f, 10f, 20.5f)
            cubicTo(14f, 22f, 18.2f, 19.8f, 19.5f, 15.6f)
        }
    },
    "search" to {
        circle(10f, 10f, 6.5f)
        line(15f, 15f, 21f, 21f)
    },
    "filter" to {
        line(3f, 6f, 21f, 6f)
        line(6f, 12f, 18f, 12f)
        line(9f, 18f, 15f, 18f)
    },
    "add" to {
        line(12f, 4f, 12f, 20f)
        line(4f, 12f, 20f, 12f)
    },
    "home" to {
        path {
            moveTo(3f, 11f)
            lineTo(12f, 3f)
            lineTo(21f, 11f)
            moveTo(5f, 10f)
            lineTo(5f, 21f)
            lineTo(10f, 21f)
            lineTo(10f, 15f)
            lineTo(14f, 15f)
            lineTo(14f, 21f)
            lineTo(19f, 21f)
            lineTo(19f, 10f)
        }
    },
    "chart" to {
        line(4f, 3f, 4f, 20f)
        line(4f, 20f, 22f, 20f)
        path {
            moveTo(7f, 15f)
            lineTo(11f, 10f)
            lineTo(15f, 12f)
            lineTo(21f, 5f)
        }
    },
    "receipt" to {
        path {
            moveTo(5f, 3f)
            lineTo(19f, 3f)
            lineTo(19f, 21f)
            lineTo(15.5f, 18.5f)
            lineTo(12f, 21f)
            lineTo(8.5f, 18.5f)
            lineTo(5f, 21f)
            close()
        }
        line(8f, 8f, 16f, 8f)
        line(8f, 12f, 16f, 12f)
    },
    "settings" to {
        path {
            for (i in 0 until 32) {
                val a = PI * 2 * i / 32 - PI / 2
                val r = if (i % 4 == 0 || i % 4 == 3) 10f else 8f
                val x = 12 + cos(a).toFloat() * r
                val y = 12 + sin(a).toFloat() * r
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }
        circle(12f, 12f, 3.2f)
    },
    "back" to {
        arrow(14f, 4f, 6f, 12f, 14f, 20f)
        line(6f, 12f, 21f, 12f)
    },
    "chevron" to { arrow(9f, 5f, 16f, 12f, 9f, 19f) },
    "chevronLeft" to { arrow(15f, 5f, 8f, 12f, 15f, 19f) },
    "info" to {
        circle(12f, 12f, 9f)
        line(12f, 11f, 12f, 17f)
        dot(12f, 7.5f, 1f)
    },
    "calendar" to {
        roundRect(3f, 5f, 21f, 21f, 2f)
        line(3f, 10f, 21f, 10f)
        line(8f, 3f, 8f, 7f)
        line(16f, 3f, 16f, 7f)
        line(8f, 14f, 10f, 14f)
        line(14f, 14f, 16f, 14f)
    },
    "currency" to {
        path {
            moveTo(17f, 6f)
            cubicTo(14f, 2f, 6f, 4f, 6f, 8f)
            cubicTo(6f, 12f, 18f, 11f, 18f, 16f)
            cubicTo(18f, 20f, 9f, 22f, 6f, 18f)
        }
        line(12f, 2f, 12f, 22f)
    },
    "cloud" to {
        path {
            moveTo(7f, 19f)
            cubicTo(0f, 19f, 0f, 10f, 6f, 9f)
            cubicTo(7f, 1f, 18f, 1f, 19f, 10f)
            cubicTo(25f, 11f, 24f, 19f, 18f, 19f)
            close()
        }
    },
    "download" to {
        line(12f, 3f, 12f, 15f)
        arrow(7f, 10f, 12f, 15f, 17f, 10f)
        tray()
    },
    "upload" to {
        line(12f, 15f, 12f, 3f)
        arrow(7f, 8f, 12f, 3f, 17f, 8f)
        tray()
    },
    "check" to { arrow(4f, 12f, 9f, 17f, 21f, 5f) },
    "eye" to {
        path {
            moveTo(2f, 12f)
            cubicTo(7f, 3f, 17f, 3f, 22f, 12f)
            cubicTo(17f, 21f, 7f, 21f, 2f, 12f)
        }
        circle(12f, 12f, 3f)
    },
    "fee" to {
        circle(6.5f, 6.5f, 3f)
        circle(17.5f, 17.5f, 3f)
        line(5f, 20f, 20f, 4f)
    },
    "coins" to {
        oval(3f, 3f, 16f, 9f)
        // The lower coin is added to the same outline as the upper one, so the upper side is drawn
        // twice (as it has always been drawn): its smoothed edges are a little stronger.
        val stack = Path().apply {
            moveTo(3f, 6f)
            lineTo(3f, 14f)
            cubicTo(3f, 18f, 16f, 18f, 16f, 14f)
            lineTo(16f, 6f)
        }
        path(stack)
        arc(3f, 7f, 16f, 13f, 0f, 180f)
        arc(8f, 11f, 22f, 18f, -90f, 270f)
        stack.moveTo(9f, 17f)
        stack.lineTo(9f, 19f)
        stack.cubicTo(9f, 23f, 22f, 23f, 22f, 19f)
        stack.lineTo(22f, 14.5f)
        path(stack)
    },
    "history" to {
        arc(3f, 3f, 21f, 21f, -135f, 300f)
        arrow(2f, 3f, 2f, 9f, 8f, 9f)
        line(12f, 7f, 12f, 12f)
        line(12f, 12f, 16f, 14f)
    },
    "bell" to {
        path {
            moveTo(6f, 16f)
            lineTo(6f, 11f)
            cubicTo(6f, 7.5f, 8.5f, 5f, 12f, 5f)
            cubicTo(15.5f, 5f, 18f, 7.5f, 18f, 11f)
            lineTo(18f, 16f)
            lineTo(19.5f, 17.5f)
            lineTo(4.5f, 17.5f)
            close()
        }
        line(12f, 3f, 12f, 5f)
        arc(10f, 17.5f, 14f, 21.5f, 0f, 180f)
    },
    "globe" to {
        circle(12f, 12f, 9f)
        oval(8f, 3f, 16f, 21f)
        line(3f, 12f, 21f, 12f)
    },
    "shield" to {
        path {
            moveTo(12f, 2.5f)
            lineTo(20f, 5.5f)
            lineTo(20f, 11.5f)
            cubicTo(20f, 16.5f, 16.5f, 19.8f, 12f, 21.5f)
            cubicTo(7.5f, 19.8f, 4f, 16.5f, 4f, 11.5f)
            lineTo(4f, 5.5f)
            close()
        }
        arrow(8.3f, 11.8f, 11f, 14.5f, 15.8f, 9.2f)
    },
    "sections" to {
        roundRect(4f, 4f, 10.5f, 10.5f, 1.5f)
        roundRect(13.5f, 4f, 20f, 10.5f, 1.5f)
        roundRect(4f, 13.5f, 10.5f, 20f, 1.5f)
        roundRect(13.5f, 13.5f, 20f, 20f, 1.5f)
    },
    "lock" to {
        roundRect(4.5f, 10.5f, 19.5f, 21f, 2f)
        path {
            moveTo(8f, 10.5f)
            lineTo(8f, 7.5f)
            cubicTo(8f, 1.8f, 16f, 1.8f, 16f, 7.5f)
            lineTo(16f, 10.5f)
        }
        line(12f, 14.5f, 12f, 17f)
    },
    "exchange" to {
        line(4f, 8f, 19f, 8f)
        arrow(15f, 4f, 19f, 8f, 15f, 12f)
        line(20f, 16f, 5f, 16f)
        arrow(9f, 12f, 5f, 16f, 9f, 20f)
    },
)
