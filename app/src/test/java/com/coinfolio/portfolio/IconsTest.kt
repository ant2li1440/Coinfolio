package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import com.coinfolio.portfolio.ui.kit.KitIcon
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The app's line icons, drawn exactly as recorded in icons/line-icons.png (one 48dp cell per icon,
 * in the order of NAMES) both as Views and by Compose, with the labels a screen reader hears.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IconsTest {
    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()

    @After fun close() {
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    private fun icon(name: String?) = AuroraIconView(activity, name, INK)

    /** Every icon in its 48dp cell, side by side, rows of COLUMNS. */
    private fun sheet(): Bitmap {
        val cell = (CELL_DP * activity.resources.displayMetrics.density).toInt()
        val rows = (NAMES.size + COLUMNS - 1) / COLUMNS
        val sheet = Bitmap.createBitmap(cell * COLUMNS, cell * rows, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        NAMES.forEachIndexed { index, name ->
            val view = icon(name)
            val exactly = View.MeasureSpec.makeMeasureSpec(cell, View.MeasureSpec.EXACTLY)
            view.measure(exactly, exactly)
            view.layout(0, 0, cell, cell)
            canvas.save()
            canvas.translate((index % COLUMNS * cell).toFloat(), (index / COLUMNS * cell).toFloat())
            view.draw(canvas)
            canvas.restore()
        }
        return sheet
    }

    /** The same sheet drawn by Compose's KitIcon, as the settings screen shows icons. */
    private fun composeSheet(): Bitmap {
        val columns = NAMES.chunked(COLUMNS)
        val view = ComposeView(activity).apply {
            setContent {
                Column {
                    for (row in columns) {
                        Row { for (name in row) KitIcon(name, INK, Modifier.size(CELL_DP.dp)) }
                    }
                }
            }
        }
        activity.setContentView(view)
        shadowOf(Looper.getMainLooper()).idle()
        val cell = (CELL_DP * activity.resources.displayMetrics.density).toInt()
        val width = View.MeasureSpec.makeMeasureSpec(cell * COLUMNS, View.MeasureSpec.EXACTLY)
        val height = View.MeasureSpec.makeMeasureSpec(cell * columns.size, View.MeasureSpec.EXACTLY)
        view.measure(width, height)
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        return Bitmap.createBitmap(view.measuredWidth, view.measuredHeight, Bitmap.Config.ARGB_8888)
            .also { view.draw(Canvas(it)) }
    }

    private fun pixels(bitmap: Bitmap) = IntArray(bitmap.width * bitmap.height).also {
        bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    }

    @Test fun everyIconIsDrawnAsRecorded() {
        val drawn = sheet()
        System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let { dir ->
            FileOutputStream(File(dir, "line-icons.png")).use { drawn.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        assertAsRecorded(drawn)
    }

    @Test fun composeDrawsEveryIconAsRecorded() = assertAsRecorded(composeSheet())

    private fun assertAsRecorded(drawn: Bitmap) {
        val stream = javaClass.classLoader!!.getResourceAsStream(RECORDED)
        assertNotNull("$RECORDED is missing: run with SCREENS_OUT=<dir> and copy line-icons.png", stream)
        val recorded = stream.use { BitmapFactory.decodeStream(it) }
        assertEquals(recorded.width, drawn.width)
        assertEquals(recorded.height, drawn.height)
        val expected = pixels(recorded)
        val actual = pixels(drawn)
        val cell = drawn.width / COLUMNS
        val wrong = NAMES.indices.filter { index ->
            val left = index % COLUMNS * cell
            val top = index / COLUMNS * cell
            (top until top + cell).any { y ->
                (left until left + cell).any { x -> expected[y * drawn.width + x] != actual[y * drawn.width + x] }
            }
        }.map { NAMES[it] }
        assertEquals("Icons drawn differently", emptyList<String>(), wrong)
    }

    @Test fun everyIconIsDrawnInItsColourInsideTheCentredSquare() {
        val drawn = sheet()
        val cell = drawn.width / COLUMNS
        val glyph = (GLYPH_DP * activity.resources.displayMetrics.density).toInt()
        val margin = (cell - glyph) / 2
        NAMES.forEachIndexed { index, name ->
            val left = index % COLUMNS * cell
            val top = index / COLUMNS * cell
            var inked = 0
            for (y in top until top + cell) for (x in left until left + cell) {
                val pixel = drawn.getPixel(x, y)
                if (pixel ushr ALPHA_SHIFT == 0) continue
                // Smoothed edges are partly transparent, and where two strokes overlap their blend can be
                // a step off; the solid middle of a stroke is the colour.
                if (pixel ushr ALPHA_SHIFT == OPAQUE) {
                    inked++
                    val off = intArrayOf(16, 8, 0).maxOf { abs((pixel shr it and BYTE) - (INK shr it and BYTE)) }
                    assertTrue("$name is drawn in its colour: ${Integer.toHexString(pixel)}", off <= BLEND_STEP)
                }
                val inside = x - left in margin - SLACK until cell - margin + SLACK &&
                    y - top in margin - SLACK until cell - margin + SLACK
                assertTrue("$name stays in the 20dp square: $x,$y", inside)
            }
            assertTrue("$name is drawn: $inked solid pixels", inked > MIN_INK)
        }
    }

    @Test fun eachIconIsAButtonOfAtLeast48dpWithItsName() {
        val labels = mapOf(
            "sun" to "Светлая тема", "moon" to "Тёмная тема", "search" to "Поиск", "filter" to "Фильтр",
            "add" to "Добавить", "home" to "Портфель", "chart" to "Аналитика", "receipt" to "Операции",
            "settings" to "Настройки", "back" to "Назад", "cloud" to "Облако", "download" to "Экспорт",
            "upload" to "Импорт", "check" to "Готово", "eye" to "Видимость сумм", "fee" to "Комиссия",
            "coins" to "Активы", "history" to "История", "bell" to "Уведомления", "globe" to "Язык",
            "exchange" to "Биржи", "chevron" to "Ещё", "info" to "Ещё", "calendar" to "Ещё", "currency" to "Ещё",
            "more" to "Ещё", "unknown" to "Ещё",
        )
        for ((name, label) in labels) assertEquals(name, label, icon(name).contentDescription)
        assertEquals("Ещё", icon(null).contentDescription)
        val view = icon("sun")
        assertEquals("android.widget.Button", view.accessibilityClassName)
        assertTrue(view.isClickable && view.isFocusable)
        val unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        view.measure(unspecified, unspecified)
        val min = (CELL_DP * activity.resources.displayMetrics.density).toInt()
        assertEquals(min, view.measuredWidth)
        assertEquals(min, view.measuredHeight)
    }

    private companion object {
        const val RECORDED = "icons/line-icons.png"
        const val INK = 0xff7a1e2c.toInt()
        const val ALPHA_SHIFT = 24
        const val OPAQUE = 0xff
        const val BYTE = 0xff
        const val BLEND_STEP = 2
        const val CELL_DP = 48
        const val GLYPH_DP = 20
        const val COLUMNS = 9

        /** Strokes reach up to this many pixels outside the 20dp square (half a stroke and smoothing). */
        const val SLACK = 4
        const val MIN_INK = 40
        val NAMES = listOf(
            "sun", "moon", "search", "filter", "add", "home", "chart", "receipt", "settings",
            "back", "chevron", "info", "calendar", "currency", "cloud", "download", "upload", "check",
            "eye", "fee", "coins", "history", "bell", "globe", "exchange", "more", "unknown",
        )
    }
}
