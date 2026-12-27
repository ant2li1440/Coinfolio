package com.coinfolio.portfolio

import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.ui.kit.CalendarSide
import com.coinfolio.portfolio.ui.kit.DialogForm
import com.coinfolio.portfolio.ui.kit.KitCalendar
import com.coinfolio.portfolio.ui.kit.KitCalendars
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.time.LocalDate
import java.time.YearMonth
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
import org.robolectric.shadows.ShadowDialog

/**
 * The calendar a form's date is chosen in, in its dialog: pixel for pixel as the app shows it (the days of a month with
 * the day chosen, today and the days to come; the twelve months; the years), and what its places say and do.
 * Recorded in calendar/.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class CalendarLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
    private val dialogs = AccountDialogs(activity, kit, motion) { false }
    private val picked = mutableListOf<String>()
    private lateinit var calendar: KitCalendar

    @Before fun russian() = AppLanguage.use(false)

    /** Closes what the test opened and lets Compose finish (see InsightsScreenTest). */
    @After fun close() {
        dialogs.dismissAll()
        AppLanguage.use(false)
        compose.waitForIdleIfShown()
        AuroraTheme.setMode(activity, "light")
        controller.pause().stop().destroy()
    }

    /** Runs what is due, with the clock moved on so the dialog's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Opens the calendar on [CHOSEN] in [theme], today being [TODAY], as a form does (DateFields.pick). */
    private fun open(theme: String = "light"): Dialog {
        dialogs.dismissAll()
        ShadowDialog.reset()
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        AuroraTheme.setMode(activity, theme)
        kit.setPalette(AuroraTheme.palette(activity))
        val today = LocalDate.parse(TODAY)
        calendar = KitCalendar(LocalDate.parse(CHOSEN), today, today, DateFields.words(activity)) {
            picked += it.toString()
        }
        dialogs.question().setTitle(Texts.get(activity, R.string.choose_date))
            .setForm(DialogForm(activity, listOf(KitCalendars.part(calendar)), kit.formLook()))
            .setNegativeButton(Texts.get(activity, R.string.cancel), null).show()
        WindowFrames.drawAfterLayout(ShadowDialog.getLatestDialog().window!!)
        settle()
        return ShadowDialog.getLatestDialog()
    }

    /** What the dialog shows in its form's place. */
    private fun capture(dialog: Dialog): Bitmap {
        val root = dialog.window!!.decorView
        root.measure(
            View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY),
        )
        root.layout(root.left, root.top, root.right, root.bottom)
        shadowOf(Looper.getMainLooper()).idle()
        val drawn = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(drawn))
        return DialogForms.cut(drawn, dialog)
    }

    /** Holds [drawn] against its recorded picture [name]: what is wrong, or null. */
    private fun compare(name: String, drawn: Bitmap, out: File?): String? {
        out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
        val recorded = javaClass.classLoader!!.getResourceAsStream("$FOLDER/$name.png")
            ?.use { BitmapFactory.decodeStream(it) } ?: return "$name: not recorded"
        val kept = DrawnPictures.keepIfDifferent("CalendarLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    private fun assertDrawnAsRecorded(runs: List<Pair<String, Boolean>>, type: String = "") {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in runs) {
            AppLanguage.use(english)
            for (side in CalendarSide.entries) {
                val dialog = open(theme)
                if (side != CalendarSide.DAYS) calendar.turn(side)
                settle()
                val name = "$type$theme-${if (english) "en" else "ru"}-${side.name.lowercase()}"
                compare(name, capture(dialog), out)?.let { wrong += it }
            }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to calendar/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    @Test fun everySideIsDrawnAsRecorded() = assertDrawnAsRecorded(listOf("light" to false, "dark" to true))

    @Config(fontScale = LARGEST_TYPE)
    @Test
    fun largestTypeIsDrawnAsRecorded() = assertDrawnAsRecorded(listOf("light" to false), "type-200-")

    private fun node(dialog: Dialog, description: String) = UiNodes.find(dialog.window!!.decorView, description)

    private fun tap(dialog: Dialog, description: String) {
        assertTrue(description, node(dialog, description)!!.click())
        settle()
    }

    /** A screen reader hears each day whole, the chosen one so, and what cannot be chosen cannot be tapped. */
    @Test fun theDaysSayWhatTheyAre() {
        val dialog = open()
        val chosen = node(dialog, "12 мая 2026")!!
        assertTrue(chosen.selected && chosen.button && chosen.enabled)
        val today = node(dialog, "20 мая 2026")!!
        assertTrue(!today.selected && today.enabled)
        assertFalse("A day to come", node(dialog, "21 мая 2026")!!.enabled)
        assertNull("No month to come", node(dialog, "Следующий месяц"))
        val (wide, high) = chosen.bounds.let { it.width() to it.height() }
        assertTrue("As easy to tap as a button: $wide × $high", wide >= LEAST_PX && high >= LEAST_PX)
        tap(dialog, "1 мая 2026")
        assertEquals(listOf("2026-05-01"), picked)
    }

    @Test fun theMonthTheYearAndTheArrowsAreTapped() {
        val dialog = open()
        tap(dialog, "Предыдущий месяц")
        assertTrue(node(dialog, "30 апреля 2026")!!.enabled)
        tap(dialog, "Следующий месяц")
        assertEquals(YearMonth.of(2026, 5), calendar.month)
        tap(dialog, "Месяц: Май")
        assertEquals("All twelve", 12, MONTHS.count { node(dialog, it) != null })
        assertFalse("A month to come", node(dialog, "Июнь")!!.enabled)
        assertTrue(node(dialog, "Май")!!.selected)
        assertNull("The arrows go with the days", node(dialog, "Предыдущий месяц"))
        tap(dialog, "Январь")
        assertTrue(node(dialog, "31 января 2026")!!.enabled)
        tap(dialog, "Год: 2026")
        assertEquals((2009..2026).toList(), (2000..2030).filter { node(dialog, it.toString()) != null })
        tap(dialog, "2021")
        tap(dialog, "31 января 2021")
        assertEquals(listOf("2021-01-31"), picked)
    }

    private companion object {
        /** Where the pictures are recorded: one for each side, look and language, as `light-ru-days.png`. */
        const val FOLDER = "calendar"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val CHOSEN = "2026-05-12"
        const val TODAY = "2026-05-20"

        /** 40dp at three pixels a dp. */
        const val LEAST_PX = 120

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val LARGEST_TYPE = 2f

        val MONTHS = listOf(
            "Январь", "Февраль", "Март", "Апрель", "Май", "Июнь",
            "Июль", "Август", "Сентябрь", "Октябрь", "Ноябрь", "Декабрь",
        )
    }
}
