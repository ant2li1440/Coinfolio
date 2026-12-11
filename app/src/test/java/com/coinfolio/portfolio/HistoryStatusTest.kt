package com.coinfolio.portfolio

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.ui.kit.ButtonLabel
import com.coinfolio.portfolio.ui.kit.ButtonLook
import com.coinfolio.portfolio.ui.kit.PageAction
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The lines of the history panel (HistoryStatus): its notes in order, then the download's progress, which shows
 * each new text where it is and, once its page is gone, takes the news without leaving Compose with a change nobody
 * applies; or the button under the notes, said as a button, which does what it says when tapped and can be made
 * unusable and usable again while it is on screen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HistoryStatusTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()

    @Before fun russian() = AppLanguage.use(false)

    /** Takes the lines off screen and lets Compose finish, so the next test draws. */
    @After fun off() {
        activity.setContentView(View(activity))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
    }

    private fun settle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
    }

    /** The view that draws the lines on screen. */
    private lateinit var view: View

    /** [status], filled, on screen, drawn alone in a view as the history panel (HistoryPanel) draws it. */
    private fun onScreen(status: HistoryStatus): HistoryStatus {
        view = ComposeView(activity).apply { setContent { status.Content() } }
        activity.setContentView(
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                addView(view, LinearLayout.LayoutParams(-1, -2))
            },
        )
        settle()
        return status
    }

    /** The lines with the sources and the download's progress saying [first]. */
    private fun downloading(first: String) = HistoryStatus { false }.apply {
        note(SOURCES, SIZE, Color.GRAY)
        progress(first, SIZE, Color.GRAY)
    }

    private fun shown() = UiNodes.texts(view).map { it.value }

    @Test fun theProgressUnderTheNotesShowsEachNewText() {
        val status = onScreen(downloading(CHECKING))
        assertEquals(listOf(SOURCES, CHECKING), shown())
        status.showProgress(BATCHES)
        settle()
        assertEquals(listOf(SOURCES, BATCHES), shown())
    }

    @Test fun theProgressOfAPageThatIsGoneLeavesNoChangePending() {
        val status = onScreen(downloading(CHECKING))
        activity.setContentView(View(activity))
        settle()
        status.showProgress(BATCHES)
        // A change pending here is never applied, and the next Compose test would wait for it for a minute.
        assertFalse("A change of the global snapshot is left pending", Snapshot.current.hasPendingChanges())
        status.usable(false)
        assertFalse("Nor by the button made unusable", Snapshot.current.hasPendingChanges())
    }

    @Test fun theButtonUnderTheNotesIsSaidAsAButtonAndDoesWhatItSays() {
        var tapped = 0
        val look = ButtonLook(ColorDrawable(Color.WHITE), Color.BLACK, Color.GRAY)
        val status = onScreen(
            HistoryStatus { false }.apply {
                note(SOURCES, SIZE, Color.GRAY)
                note(UNAVAILABLE, SIZE, Color.GRAY)
                button(PageAction(ButtonLabel(RETRY, null), look, true) { tapped++ })
            },
        )
        assertEquals(listOf(SOURCES, UNAVAILABLE, RETRY), shown())
        val button = UiNodes.all(view).single()
        assertEquals(RETRY, button.description)
        assertTrue("«$RETRY» is said as a button", button.button)
        button.click()
        settle()
        assertEquals("«$RETRY» did what it says once", 1, tapped)
    }

    @Test fun theButtonMadeUnusableOnScreenTakesNoTapUntilItIsUsableAgain() {
        var tapped = 0
        val look = ButtonLook(ColorDrawable(Color.WHITE), Color.BLACK, Color.GRAY)
        val status = onScreen(
            HistoryStatus { false }.apply {
                progress(CHECKING, SIZE, Color.GRAY)
                button(PageAction(ButtonLabel(REFRESH, null), look, true) { tapped++ })
            },
        )
        status.usable(false)
        settle()
        val unusable = UiNodes.all(view).single()
        assertFalse("«$REFRESH» is said as unusable", unusable.enabled)
        touchTap(unusable)
        assertEquals("A tap on the unusable «$REFRESH» does nothing", 0, tapped)
        status.usable(true)
        settle()
        val usable = UiNodes.all(view).single()
        assertTrue("«$REFRESH» is usable again", usable.enabled)
        touchTap(usable)
        assertEquals("A tap on the usable one does what it says once", 1, tapped)
    }

    /** A finger down and up on [button], as the screen gets it. */
    private fun touchTap(button: UiNodes.Node) {
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val at = SystemClock.uptimeMillis()
            val bounds = button.bounds
            val event = MotionEvent.obtain(at, at, action, bounds.exactCenterX(), bounds.exactCenterY(), 0)
            activity.window.decorView.dispatchTouchEvent(event)
            event.recycle()
        }
        settle()
    }

    private companion object {
        const val SIZE = 11
        const val DRAIN_MS = 500L
        const val SOURCES = "Источники: Binance, Coinbase, CoinGecko · дни по UTC"
        const val CHECKING = "Проверяем кэш и котировки…"
        const val BATCHES = "Загружаем историю · проверено пакетов: 3"
        const val UNAVAILABLE = "Источник временно недоступен. Загруженные даты сохранены."
        const val RETRY = "Повторить загрузку"
        const val REFRESH = "↻ Обновить цены и историю"
    }
}
