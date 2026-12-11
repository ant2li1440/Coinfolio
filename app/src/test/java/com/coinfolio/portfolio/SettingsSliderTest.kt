package com.coinfolio.portfolio

import android.app.Dialog
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.SettingsRepository
import com.coinfolio.portfolio.ui.settings.SettingsViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * The artworks' slider of «Внешний вид» under a finger, as the platform's seek bar took it in the dialog's scrolling
 * form: a tap sets the intensity where it lands, a drag along the slider sets it as it goes, and the page is drawn
 * again once the finger is lifted; a swipe up or down scrolls the dialog and leaves the slider alone. The slider goes
 * from 0 to 70 for an intensity of 10 to 80, at first 35 (45); its track runs 16 dp in from each end.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SettingsSliderTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val model = SettingsViewModel(SettingsRepository(activity))

    /** Shows a dialog as the app does (PageGraph): styled, and with what Compose needs in a dialog. */
    private val shower = AccountDialogs(activity, kit, motion) { false }
    private val calls = mutableListOf<String>()
    private val dialogs = SettingsDialogs(activity, kit, motion, object : SettingsDialogs.Host {
        override fun settings() = model
        override fun question(): KitDialog.Builder = shower.question()
        override fun show(dialog: Dialog) = shower.show(dialog)
        override fun render() { calls += "render" }
        override fun recreate() { calls += "recreate" }
        override fun requestNotifications() { calls += "permission" }
        override fun setAppearance(mode: String) { calls += "theme $mode" }
        override fun setDisplayCurrency(code: String) { calls += "currency $code" }
        override fun formatChanged() { calls += "format" }
        override fun versionName() = "9.9.9"
    })
    private val start = SystemClock.uptimeMillis()

    @Before fun russian() = AppLanguage.use(false)

    @After fun restore() {
        shower.dismissAll()
        compose.waitForIdleIfShown()
        AppLanguage.use(false)
    }

    /** The dialog shown last, once Compose has drawn what changed. */
    private fun shown(): Dialog {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
        return ShadowDialog.getLatestDialog()
    }

    /** The slider as the dialog shows it now. */
    private fun slider(): UiToggles.Slider = UiToggles.sliders(shown().window!!.decorView).single()

    /**
     * «Внешний вид» open, scrolled so that the whole slider is on screen: the form scrolls itself (drawn by Compose),
     * as its ScrollView scrolled to a child's rectangle.
     */
    private fun open(): UiToggles.Slider {
        dialogs.showAppearance()
        UiScroll.bringIntoSight(shown().window!!.decorView, slider().description)
        return slider()
    }

    private fun dp(value: Float) = value * activity.resources.displayMetrics.density

    /** Where on screen, across, the slider shows [value]: its track runs 16 dp in from each end. */
    private fun across(slider: UiToggles.Slider, value: Float): Float {
        val track = slider.bounds.width() - dp(TRACK_INSET) * 2
        return slider.bounds.left + dp(TRACK_INSET) + track * value / slider.range.endInclusive
    }

    /** A finger [action] at ([x], [y]) on screen, as the screen sends it to the dialog's window. */
    private fun touch(action: Int, x: Float, y: Float) {
        val decor = shown().window!!.decorView
        val window = IntArray(2).also { decor.getLocationOnScreen(it) }
        val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x - window[0], y - window[1], 0)
        decor.dispatchTouchEvent(event)
        event.recycle()
        shown()
    }

    @Test fun aTapOnTheSliderSetsTheIntensityThereAndDrawsThePageOnce() {
        val slider = open()
        val x = across(slider, TAPPED)
        val y = slider.bounds.exactCenterY()

        touch(MotionEvent.ACTION_DOWN, x, y)
        assertEquals("held, nothing is set yet", INTENSITY, LivingArt.intensity(activity))
        touch(MotionEvent.ACTION_UP, x, y)

        assertEquals(TAPPED, slider().value, 0f)
        assertEquals(TAPPED.toInt() + LEAST, LivingArt.intensity(activity))
        assertEquals(listOf("render"), calls)
    }

    @Test fun aTapBeforeTheTrackSetsTheLeastIntensity() {
        val slider = open()
        val x = slider.bounds.left + dp(TRACK_INSET) / 2
        val y = slider.bounds.exactCenterY()

        touch(MotionEvent.ACTION_DOWN, x, y)
        touch(MotionEvent.ACTION_UP, x, y)

        assertEquals(0f, slider().value, 0f)
        assertEquals(LEAST, LivingArt.intensity(activity))
        assertEquals(listOf("render"), calls)
    }

    @Test fun aDragSetsTheIntensityAsItGoesAndDrawsThePageOnceWhenLifted() {
        val slider = open()
        val y = slider.bounds.exactCenterY()
        val from = across(slider, slider.value)
        touch(MotionEvent.ACTION_DOWN, from, y)
        for (step in 1..STEPS) {
            touch(MotionEvent.ACTION_MOVE, from + (across(slider, DRAGGED) - from) * step / STEPS, y)
        }

        assertEquals(DRAGGED, slider().value, 0f)
        assertEquals("set as it goes", DRAGGED.toInt() + LEAST, LivingArt.intensity(activity))
        assertEquals("not drawn while held", emptyList<String>(), calls)

        val past = slider.bounds.right - dp(TRACK_INSET) / 2
        touch(MotionEvent.ACTION_MOVE, past, y)
        touch(MotionEvent.ACTION_UP, past, y)

        assertEquals("past the track's end, the most", slider.range.endInclusive, slider().value, 0f)
        assertEquals(MOST, LivingArt.intensity(activity))
        assertEquals(listOf("render"), calls)
    }

    @Test fun aSwipeDownOverTheSliderScrollsTheDialogAndLeavesTheSliderAlone() {
        val slider = open()
        val x = across(slider, slider.value)
        val y = slider.bounds.exactCenterY()
        touch(MotionEvent.ACTION_DOWN, x, y)
        for (step in 1..STEPS) touch(MotionEvent.ACTION_MOVE, x, y + dp(SWIPE) * step / STEPS)
        touch(MotionEvent.ACTION_UP, x, y + dp(SWIPE))

        assertTrue("the dialog scrolled: the slider went down", slider().bounds.top > slider.bounds.top)
        assertEquals(slider.value, slider().value, 0f)
        assertEquals(INTENSITY, LivingArt.intensity(activity))
        assertEquals(emptyList<String>(), calls)
    }

    private companion object {
        /** How far in from each end of the slider its track starts, in dp. */
        const val TRACK_INSET = 16f

        /** The intensity at first, and the least and the most it can be. */
        const val INTENSITY = 45
        const val LEAST = 10
        const val MOST = 80

        /** Where a tap lands and where a drag goes, on the slider's 0 to 70. */
        const val TAPPED = 60f
        const val DRAGGED = 20f

        /** How many moves a drag or a swipe takes, and how far a swipe goes, in dp. */
        const val STEPS = 5
        const val SWIPE = 90f
    }
}
