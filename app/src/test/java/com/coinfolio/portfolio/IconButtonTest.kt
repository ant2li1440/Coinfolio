package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.ui.kit.KitIcon
import java.time.Duration
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The icon buttons of the pages built from Views (ViewKit.icon) and their decorative icons
 * (ViewKit.glyph), as a screen reader, a finger and the screen meet them: a button says its label
 * in the app's language, is a button, runs its action, is at least 48dp, shows its icon in the
 * accent and sits on a raised rounded square while held; a decorative icon is drawn but is no
 * control, and an open form's icons and icon buttons take the new theme's colours when the theme
 * changes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class IconButtonTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private var taps = 0

    /** Labels are checked in Russian unless a test switches, whatever language an earlier test left. */
    @Before fun russian() = I18n.use(false)

    /**
     * Lets Compose finish what the test started, closes the activity and runs what closing it left
     * scheduled (see InsightsScreenTest): left pending, it stopped Compose from drawing anything new in
     * later tests in this JVM (PageHeadingTest found it).
     */
    @After fun close() {
        I18n.use(false)
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
    }

    /** [views] side by side on screen, [width] by [height] dp each, translated as a page is. */
    private fun shown(vararg views: View, width: Int = BUTTON_DP, height: Int = BUTTON_DP): LinearLayout {
        val row = LinearLayout(activity)
        for (view in views) row.addView(view, LinearLayout.LayoutParams(kit.dp(width), kit.dp(height)))
        I18n.translateTree(row)
        activity.setContentView(FrameLayout(activity).apply { addView(row, FrameLayout.LayoutParams(-2, -2)) })
        idle()
        return row
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
    }

    /** What [view] shows, as the screen draws it. */
    private fun drawn(view: View): Bitmap =
        Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }

    private fun pixels(bitmap: Bitmap) = IntArray(bitmap.width * bitmap.height).also {
        bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    }

    /** Icon [name] in [color] as Compose's KitIcon draws it, filling the space a page gives it. */
    private fun kitIcon(name: String, color: Int): View =
        ComposeView(activity).apply { setContent { KitIcon(name, color, Modifier.fillMaxSize()) } }

    /** A finger put down on the middle of [view] and held. */
    private fun press(view: View) {
        val at = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(at, at, MotionEvent.ACTION_DOWN, view.width / 2f, view.height / 2f, 0)
        view.dispatchTouchEvent(down)
        down.recycle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(HELD_MS))
        compose.waitForIdleIfShown()
    }

    @Test fun anIconButtonIsAButtonThatSaysItsLabelAndRunsItsAction() {
        val node = UiNodes.all(shown(kit.icon("search", "Поиск в портфеле") { taps++ })).single()
        assertEquals("Поиск в портфеле", node.description)
        assertTrue("A screen reader calls it a button", node.button)
        assertTrue(node.click())
        assertEquals(1, taps)
        assertEquals(kit.dp(BUTTON_DP), node.bounds.width())
        assertEquals(kit.dp(BUTTON_DP), node.bounds.height())
    }

    @Test fun inEnglishTheLabelIsEnglish() {
        I18n.use(true)
        assertEquals(listOf("Back"), UiNodes.all(shown(kit.icon("back", "Назад") {})).map { it.description })
    }

    @Test fun leftToItsOwnSizeAnIconButtonIs48dp() {
        val icon = kit.icon("search", "Поиск в портфеле") {}
        shown(icon)
        val unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        icon.measure(unspecified, unspecified)
        assertEquals(kit.dp(BUTTON_DP), icon.measuredWidth)
        assertEquals(kit.dp(BUTTON_DP), icon.measuredHeight)
    }

    @Test fun theButtonShowsItsIconInTheAccentAsKitIconDrawsIt() {
        val names = listOf("sun", "moon", "search", "filter", "back", "calendar", "download", "more")
        val buttons = names.map { kit.icon(it, it) {} }
        val drawings = names.map { kitIcon(it, kit.accent) }
        shown(*(buttons + drawings).toTypedArray())
        val wrong = names.indices.filter { !pixels(drawn(buttons[it])).contentEquals(pixels(drawn(drawings[it]))) }
        assertEquals("Drawn differently", emptyList<String>(), wrong.map { names[it] })
    }

    @Test fun heldTheButtonSitsOnARaisedRoundedSquare() {
        val icon = kit.icon("search", "Поиск в портфеле") {}
        shown(icon)
        // Left of the icon, halfway down: inside the square, clear of the 20dp icon.
        val side = kit.dp(SIDE_DP)
        val middle = icon.height / 2
        assertEquals("Not held, nothing is under the icon", 0, drawn(icon).getPixel(side, middle))
        press(icon)
        val held = drawn(icon)
        assertEquals(Integer.toHexString(kit.palette.raised), Integer.toHexString(held.getPixel(side, middle)))
        assertEquals("The square's corners are rounded", 0, held.getPixel(1, 1))
    }

    @Test fun aDecorativeIconIsDrawnButIsNoControl() {
        val glyph = kit.glyph("settings", kit.accent)
        val drawing = kitIcon("settings", kit.accent)
        val row = shown(glyph, drawing, width = GLYPH_WIDTH_DP, height = GLYPH_HEIGHT_DP)
        assertEquals(emptyList<String>(), UiNodes.all(row).map { it.description })
        assertArrayEquals(pixels(drawn(drawing)), pixels(drawn(glyph)))
    }

    @Test fun anOpenFormsIconsTakeTheNewAccentWhenTheThemeChanges() {
        val dialogs = AccountDialogs(activity, kit, motion) { false }
        val glyph = kit.glyph("fee", kit.accent).apply { tag = "aurora.purchaseGlyph" }
        val form = LinearLayout(activity)
        form.addView(glyph, LinearLayout.LayoutParams(kit.dp(GLYPH_WIDTH_DP), kit.dp(GLYPH_WIDTH_DP)))
        dialogs.show(dialogs.builder(activity).setView(form).create())
        idle()
        val light = kit.accent
        assertInk(light, drawn(glyph))
        kit.setPalette(AuroraTheme.dark())
        assertNotEquals("The accents differ", light, kit.accent)
        dialogs.restyle()
        idle()
        assertInk(kit.accent, drawn(glyph))
    }

    /**
     * An icon button in an open form (the purchase form's back arrow and calendar) is drawn in the
     * new accent once the theme changes under it, and sits on the new raised colour while held.
     */
    @Test fun anOpenFormsIconButtonsTakeTheNewColoursWhenTheThemeChanges() {
        val dialogs = AccountDialogs(activity, kit, motion) { false }
        val icon = kit.icon("back", "Закрыть форму") {}
        val form = LinearLayout(activity)
        form.addView(icon, LinearLayout.LayoutParams(kit.dp(BUTTON_DP), kit.dp(BUTTON_DP)))
        dialogs.show(dialogs.builder(activity).setView(form).create())
        idle()
        val light = kit.palette
        assertInk(kit.accent, drawn(icon))
        kit.setPalette(AuroraTheme.dark())
        assertNotEquals("The accents differ", light.accent, kit.accent)
        assertNotEquals("The raised colours differ", light.raised, kit.palette.raised)
        dialogs.restyle()
        idle()
        assertInk(kit.accent, drawn(icon))
        press(icon)
        val held = drawn(icon).getPixel(kit.dp(SIDE_DP), icon.height / 2)
        assertEquals(Integer.toHexString(kit.palette.raised), Integer.toHexString(held))
        dialogs.dismissAll()
    }

    /** The solid middle of every stroke in [drawing] is [color]; smoothed edges are partly transparent. */
    private fun assertInk(color: Int, drawing: Bitmap) {
        var solid = 0
        for (pixel in pixels(drawing)) {
            if (pixel ushr ALPHA_SHIFT != OPAQUE) continue
            solid++
            val off = intArrayOf(16, 8, 0).maxOf { abs((pixel shr it and BYTE) - (color shr it and BYTE)) }
            assertTrue("Drawn in ${Integer.toHexString(color)}: ${Integer.toHexString(pixel)}", off <= BLEND_STEP)
        }
        assertTrue("The icon is drawn: $solid solid pixels", solid > MIN_INK)
    }

    private companion object {
        const val BUTTON_DP = 48
        const val SIDE_DP = 3
        const val GLYPH_WIDTH_DP = 30
        const val GLYPH_HEIGHT_DP = 32
        const val HELD_MS = 200L
        const val DRAIN_MS = 500L
        const val ALPHA_SHIFT = 24
        const val OPAQUE = 0xff
        const val BYTE = 0xff
        const val BLEND_STEP = 2
        const val MIN_INK = 40
    }
}
