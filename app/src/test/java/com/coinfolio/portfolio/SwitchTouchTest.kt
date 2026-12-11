package com.coinfolio.portfolio

import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import com.coinfolio.portfolio.ui.kit.DialogForm
import com.coinfolio.portfolio.ui.kit.DialogFormColumn
import com.coinfolio.portfolio.ui.kit.FormEdges
import com.coinfolio.portfolio.ui.kit.FormLook
import com.coinfolio.portfolio.ui.kit.FormPart
import com.coinfolio.portfolio.ui.kit.FormSwitch
import com.coinfolio.portfolio.ui.kit.KitFormControls
import java.time.Duration
import java.util.function.BooleanSupplier
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * A switch of a form under a finger, as the platform's Switch takes it in a scrolling form (a dialog's):
 * - a tap on its words or on its thumb turns it over;
 * - its thumb, held and dragged sideways, follows the finger; let go past the middle of its way, it turns the switch
 *   over, short of it (or dragged back) it goes back and nothing changes, and nothing changes while it is held;
 * - a quick flick of the thumb turns the switch the way the flick went, however short it was;
 * - a swipe up that starts on the thumb scrolls the form and leaves the switch alone.
 *
 * The switch is on at first, so its thumb is at its end. Each test runs on the platform's Switch made as the app made
 * it (its words, at least 48dp high) in a ScrollView, and on the app's switch drawn by Compose in a form that scrolls
 * itself ([DialogFormColumn], as «Уведомления» holds it), which is to take a finger as that one did.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [33])
class SwitchTouchTest(private val kind: Kind) {
    /** The switch under the finger. */
    enum class Kind { PLATFORM, COMPOSE }

    @get:Rule val compose = createEmptyComposeRule()

    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val changes = mutableListOf<Boolean>()

    /** How far a finger goes before it drags rather than taps, in pixels. */
    private val slop = ViewConfiguration.get(activity).scaledTouchSlop
    private var downAt = 0L

    @Before fun setUp() {
        AppLanguage.use(false)
        if (kind == Kind.COMPOSE) {
            val switch = KitFormControls.toggle(FormSwitch(LABEL, true) { changes += it })
            val parts = listOf(switch, room())
            val edges = FormEdges(SIDE.toInt(), 0)
            val form = DialogForm(activity, parts, kit().formLook(), edges)
            activity.setContentView(ComposeView(activity).apply { setContent { DialogFormColumn(form, { false }) } })
            return
        }
        val switch = Switch(activity).apply {
            text = LABEL
            minHeight = dp(LEAST_HEIGHT).toInt()
            isChecked = true
            setOnCheckedChangeListener { _, on -> changes += on }
        }
        val form = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(SIDE).toInt(), 0, dp(SIDE).toInt(), 0)
            addView(switch)
            // Room under the switch, so that the form scrolls.
            addView(View(activity), LinearLayout.LayoutParams(MATCH_PARENT, dp(BELOW).toInt()))
        }
        activity.setContentView(ScrollView(activity).apply { addView(form) })
    }

    @After fun clear() {
        activity.setContentView(View(activity))
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
    }

    private fun dp(value: Float) = value * activity.resources.displayMetrics.density

    /** The app's look, for the form drawn by Compose. */
    private fun kit() = ViewKit(activity, AuroraMotion(activity, activity.getSharedPreferences("m", 0)),
        CoinLogoLoader(activity)) { false }.apply { setPalette(AuroraTheme.palette(activity)) }

    /** Room under the switch in the form drawn by Compose, so that the form scrolls. */
    private fun room(): FormPart = object : FormPart(0, 0) {
        @Composable
        override fun Content(look: FormLook, motion: BooleanSupplier) = Spacer(Modifier.height(BELOW.dp))
    }

    /** The switch as the window shows it now. */
    private fun switch(): UiToggles.Toggle {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
        return UiToggles.find(activity.window.decorView, LABEL)
    }

    /** Where on screen, across, a finger finds the thumb of a switch that is on: near the switch's end. */
    private fun thumb(at: Rect) = at.right - dp(THUMB_IN)

    /** A finger [action] at ([x], [y]) on screen, [after] ms after the one before, as the screen sends it. */
    private fun touch(action: Int, x: Float, y: Float, after: Long = STEP_MS) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(after))
        val now = SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN) downAt = now
        val decor = activity.window.decorView
        val window = IntArray(2).also { decor.getLocationOnScreen(it) }
        val event = MotionEvent.obtain(downAt, now, action, x - window[0], y - window[1], 0)
        decor.dispatchTouchEvent(event)
        event.recycle()
    }

    /** A finger put down at [x], moved slowly to each of [to] in turn, held still there, and lifted. */
    private fun drag(x: Float, y: Float, vararg to: Float) {
        touch(MotionEvent.ACTION_DOWN, x, y)
        var from = x
        for (place in to) {
            for (step in 1..STEPS) touch(MotionEvent.ACTION_MOVE, from + (place - from) * step / STEPS, y, SLOW_MS)
            from = place
        }
        touch(MotionEvent.ACTION_MOVE, from, y, HOLD_MS)
        touch(MotionEvent.ACTION_UP, from, y)
    }

    @Test fun aTapOnItsWordsTurnsTheSwitchOver() {
        val at = switch().bounds
        touch(MotionEvent.ACTION_DOWN, at.left + dp(INTO_WORDS), at.exactCenterY())
        touch(MotionEvent.ACTION_UP, at.left + dp(INTO_WORDS), at.exactCenterY())

        assertEquals(false, switch().on)
        assertEquals(listOf(false), changes)
    }

    @Test fun aTapOnItsThumbTurnsTheSwitchOver() {
        val at = switch().bounds
        touch(MotionEvent.ACTION_DOWN, thumb(at), at.exactCenterY())
        touch(MotionEvent.ACTION_UP, thumb(at), at.exactCenterY())

        assertEquals(false, switch().on)
        assertEquals(listOf(false), changes)
    }

    @Test fun theThumbDraggedPastTheMiddleTurnsTheSwitchOverOnceLetGo() {
        val at = switch().bounds
        val x = thumb(at)
        val y = at.exactCenterY()
        touch(MotionEvent.ACTION_DOWN, x, y)
        for (step in 1..STEPS) touch(MotionEvent.ACTION_MOVE, x - dp(FAR) * step / STEPS, y, SLOW_MS)

        assertEquals("held, the switch is as it was", true, switch().on)
        assertEquals(emptyList<Boolean>(), changes)

        touch(MotionEvent.ACTION_MOVE, x - dp(FAR), y, HOLD_MS)
        touch(MotionEvent.ACTION_UP, x - dp(FAR), y)

        assertEquals(false, switch().on)
        assertEquals(listOf(false), changes)
    }

    @Test fun theThumbDraggedLessThanHalfWayGoesBackAndNothingChanges() {
        val at = switch().bounds
        val x = thumb(at)
        // Past the slop the drag starts there; from there the thumb goes a little of its way.
        val started = x - slop - 1
        drag(x, at.exactCenterY(), started, started - dp(LITTLE))

        assertEquals(true, switch().on)
        assertEquals("neither a change nor a tap", emptyList<Boolean>(), changes)
    }

    @Test fun theThumbDraggedOverAndBackLeavesTheSwitchAsItWas() {
        val at = switch().bounds
        val x = thumb(at)
        // Back where it started, on the switch: were it not a drag, lifted there it would be a tap.
        drag(x, at.exactCenterY(), x - dp(FAR), x)

        assertEquals(true, switch().on)
        assertEquals(emptyList<Boolean>(), changes)
    }

    @Test fun aQuickShortFlickOfTheThumbTurnsTheSwitchTheWayItWent() {
        val at = switch().bounds
        val x = thumb(at)
        val y = at.exactCenterY()
        // Steadily, so that its speed is the same however it is worked out: each move a third of the slop and a
        // little more, so the drag starts at the third, and the thumb goes only a little of its way at the fourth.
        val step = (slop + 1) / 3f
        touch(MotionEvent.ACTION_DOWN, x, y)
        for (move in 1..FLICK_MOVES) touch(MotionEvent.ACTION_MOVE, x - step * move, y)
        touch(MotionEvent.ACTION_UP, x - step * FLICK_MOVES, y)

        assertEquals(false, switch().on)
        assertEquals(listOf(false), changes)
    }

    @Test fun aSwipeUpFromTheThumbScrollsTheFormAndLeavesTheSwitchAlone() {
        val at = switch().bounds
        val x = thumb(at)
        val y = at.exactCenterY()
        touch(MotionEvent.ACTION_DOWN, x, y)
        for (step in 1..STEPS) touch(MotionEvent.ACTION_MOVE, x, y - dp(SWIPE) * step / STEPS)
        touch(MotionEvent.ACTION_UP, x, y - dp(SWIPE))

        val now = switch()
        assertTrue("the form scrolled: the switch went up", now.bounds.top < at.top)
        assertEquals(true, now.on)
        assertEquals(emptyList<Boolean>(), changes)
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun kinds(): List<Array<Any>> = Kind.entries.map { arrayOf(it) }

        private const val LABEL = "Автоматическое обновление"

        /** The switch is at least this high, and the form has this much room at its sides and under it, in dp. */
        private const val LEAST_HEIGHT = 48f
        private const val SIDE = 18f
        private const val BELOW = 2000f

        /** How far in a finger finds the words from the switch's start, and the thumb from its end, in dp. */
        private const val INTO_WORDS = 24f
        private const val THUMB_IN = 6f

        /** How far a drag goes: far enough for the whole of the thumb's way, or a little of it; a swipe; in dp. */
        private const val FAR = 60f
        private const val LITTLE = 2f
        private const val SWIPE = 90f

        /** How many moves a drag or a swipe takes, and a flick. */
        private const val STEPS = 5
        private const val FLICK_MOVES = 4

        /** The time between one move and the next: quick, slow, and held still before a finger is lifted; in ms. */
        private const val STEP_MS = 10L
        private const val SLOW_MS = 50L
        private const val HOLD_MS = 300L
    }
}
