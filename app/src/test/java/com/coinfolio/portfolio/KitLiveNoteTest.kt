package com.coinfolio.portfolio

import android.graphics.Color
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.ui.kit.KitLiveNote
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * A line whose text changes on screen (how the history download goes): it shows each new text where it is, and
 * a line whose page is gone takes the news without leaving Compose with a change nobody applies.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class KitLiveNoteTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()

    @Before fun russian() = I18n.use(false)

    /** Takes the line off screen and lets Compose finish, so the next test draws. */
    @After fun off() {
        activity.setContentView(View(activity))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
    }

    private fun settle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
    }

    /** A line on screen that says [first]. */
    private fun onScreen(first: String): KitLiveNote {
        val note = KitLiveNote(activity, SIZE, Color.GRAY)
        note.show(first)
        activity.setContentView(
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                addView(note.view)
            },
        )
        settle()
        return note
    }

    private fun shown(note: KitLiveNote) = UiNodes.texts(note.view).map { it.value }

    @Test fun aLineOnScreenShowsEachNewText() {
        val note = onScreen(CHECKING)
        assertEquals(listOf(CHECKING), shown(note))
        note.show(BATCHES)
        settle()
        assertEquals(listOf(BATCHES), shown(note))
    }

    @Test fun aLineWhosePageIsGoneLeavesNoChangePending() {
        val note = onScreen(CHECKING)
        activity.setContentView(View(activity))
        settle()
        note.show(BATCHES)
        // A change pending here is never applied, and the next Compose test would wait for it for a minute.
        assertFalse("A change of the global snapshot is left pending", Snapshot.current.hasPendingChanges())
    }

    private companion object {
        const val SIZE = 11
        const val DRAIN_MS = 500L
        const val CHECKING = "Проверяем кэш и котировки…"
        const val BATCHES = "Загружаем историю · проверено пакетов: 3"
    }
}
