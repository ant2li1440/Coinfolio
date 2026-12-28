package com.coinfolio.portfolio

import android.Manifest
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.coinfolio.portfolio.ui.kit.PagePart
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * «Разлоки токенов», the schedule of one coin and the row that opens them, on their own: what they say and do, and how
 * they are drawn, pixel for pixel, in the light and dark themes and in English. Each picture is recorded in unlocks/.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class UnlocksLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val kit: ViewKit = ViewKit(
        activity, AuroraMotion(activity, activity.getSharedPreferences("m", 0)), CoinLogoLoader(activity),
    ) { false }.apply { setPalette(AuroraTheme.palette(activity)) }
    private val host = TestUnlocksHost { kit }
    private val memory = UnlockMemory()
    private val screen = UnlocksScreen(activity, kit, host, memory)
    private val fixture = UnlockFixture(activity)
    private val settings get() = AppContainer.of(activity).settings

    @Before fun start() {
        AppLanguage.use(false)
        fixture.install()
    }

    @After fun stop() {
        fixture.forget()
        AppLanguage.use(false)
        AuroraTheme.setMode(RuntimeEnvironment.getApplication(), "light")
        activity.setContentView(View(activity))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
    }

    private fun coin(id: String): PagePart {
        memory.coin = id
        return screen.coin()
    }

    /** [part] on a phone-wide column, as the app's page column holds it. */
    private fun show(part: PagePart): LinearLayout {
        val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val side = kit.dp(SIDE_DP)
        column.setPadding(side, kit.dp(TOP_DP), side, kit.dp(BOTTOM_DP))
        column.setBackgroundColor(kit.palette.background)
        column.addPart(part)
        val scroll = ScrollView(activity)
        scroll.addView(column, ViewGroup.LayoutParams(-1, -2))
        activity.setContentView(scroll)
        settle()
        val width = activity.window.decorView.width
        column.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        column.layout(0, 0, column.measuredWidth, column.measuredHeight)
        settle()
        return column
    }

    /** Runs what is due and lets Compose draw it. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        Snapshot.sendApplyNotifications()
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun texts(part: PagePart) = UiNodes.texts(show(part)).map { it.value }

    private fun compare(name: String, part: PagePart, out: File?): String? {
        val column = show(part)
        val drawn = Bitmap.createBitmap(column.width, column.height, Bitmap.Config.ARGB_8888)
            .also { column.draw(Canvas(it)) }
        out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
        val recorded = javaClass.classLoader!!.getResourceAsStream("unlocks/$name.png")
            ?.use { BitmapFactory.decodeStream(it) } ?: return "$name: not recorded"
        val kept = DrawnPictures.keepIfDifferent("UnlocksLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    @Test fun everyStateIsDrawnAsRecorded() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        screen.part()
        for ((theme, english) in RUNS) {
            AppLanguage.use(english)
            AuroraTheme.setMode(RuntimeEnvironment.getApplication(), theme)
            kit.setPalette(AuroraTheme.palette(activity))
            val look = "$theme-${if (english) "en" else "ru"}"
            host.held = setOf("bitcoin")
            compare("$look-all", screen.part(), out)?.let { wrong += it }
            host.held = setOf("arbitrum", "celestia")
            compare("$look-mine", screen.part(), out)?.let { wrong += it }
            compare("$look-row", screen.entry()!!, out)?.let { wrong += it }
            compare("$look-days", coin("arbitrum"), out)?.let { wrong += it }
            compare("$look-month", coin("berachain-bera"), out)?.let { wrong += it }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to unlocks/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    @Test fun theUsersCoinsComeFirstAndAllAreATapAway() {
        assertNull("None of the portfolio's coins is there", screen.entry())
        host.held = setOf("arbitrum", "bitcoin")
        assertEquals(1, texts(screen.entry()!!).count { it == "16 января 2027 · 92,6M ARB".spaced() })
        assertNull(screen.entryOf("bitcoin"))
        assertEquals(1, texts(screen.entryOf("celestia")!!).count { it == "183K TIA в день".spaced(1) })
        assertEquals("The rows ask nobody", emptyList<Any>(), fixture.asked)

        screen.part()
        assertEquals("Every coin of the calendar is asked for, whatever is held",
            listOf("site", setOf("arbitrum", "ripple", "berachain-bera", "celestia", "pyth-network")), fixture.asked)
        assertTrue("It is drawn again with the figures", host.redraws > 0)
        val mine = texts(screen.part())
        for (text in listOf("ЯНВАРЬ 2027", "МАРТ 2027", "Arbitrum", "через 12 дней", "16", "сб")) {
            assertTrue("«$text» in $mine", text.spaced(if (text.endsWith("2027")) 1 else 0) in mine)
        }
        assertTrue(mine.toString(), mine.any { it.contains("1,60%") && it.contains("$37,1M") })
        assertFalse(mine.toString(), "XRP" in mine)
        assertEquals("Not asked for again at once", 2, fixture.asked.size)

        compose.onNodeWithText("Показать дальше").performClick()
        assertTrue("ИЮНЬ 2027".spaced(1) in texts(screen.part()))
        compose.onNodeWithContentDescription("Все").performClick()
        val all = texts(screen.part())
        val relocked = "обычно большую часть снова закрывают"
        for (text in listOf("завтра", "XRP", relocked, "Berachain", "день не назван", "—", "Celestia")) {
            assertTrue("«$text» in $all", text in all)
        }
        assertTrue("A month is after its days", all.lastIndexOf("Arbitrum") > all.indexOf("Berachain"))
        compose.onAllNodesWithContentDescription("XRP, ", substring = true)[0].performClick()
        assertEquals(listOf("unlock"), host.opened)
        assertEquals("ripple", memory.coin)
    }

    @Test fun aCoinsPageTellsWhatIsKnown() {
        screen.part()
        val days = texts(coin("arbitrum"))
        for (text in listOf(
            "Arbitrum · ARB", "через 12 дней", "1,60%", "команда, инвесторы", "фонд проекта", "docs.example.com",
        )) assertTrue("«$text» in $days", text in days)
        for (text in listOf("92 645 833 ARB", "478 782 ARB")) {
            assertTrue("«$text» in $days", days.any { it.plain() == text })
        }
        assertTrue(days.toString(), days.any { it.plain() == "И ещё 7 дат. Последняя: 16 августа 2028." })
        compose.onNodeWithText("Открыть страницу проекта").performClick()
        assertEquals(listOf("https://docs.example.com/arb"), host.opened)

        val month = texts(coin("berachain-bera"))
        for (text in listOf("февраль 2027", "9 500 000 BERA", "4 200 000,5 BERA", "март 2027")) {
            assertTrue("«$text» in $month", month.any { it.plain() == text })
        }
        assertFalse("Nobody tells its price", month.any { it.startsWith("Доля") || it.startsWith("Стоимость") })
        assertTrue(month.toString(), "Бывают и другие выпуски, даты которых проект не называет." in month)
        val steps = texts(coin("celestia"))
        assertTrue(steps.toString(), steps.any { it.plain() == "За день с 31 октября 2027" })
        assertTrue(steps.toString(), steps.any { it.plain() == "31 октября 2028" })
        assertTrue(texts(coin("gone")).single().startsWith("Этой монеты больше нет"))
    }

    @Test fun withoutAnAnswerTheScheduleIsStillThere() {
        fixture.offline = true
        host.held = setOf("arbitrum")
        screen.part()
        val said = texts(screen.part())
        assertTrue(said.toString(), said.any { it.plain() == "92,6M ARB" })
        assertFalse(said.toString(), said.any { "%" in it || "$" in it })
    }

    @Test fun theReminderIsOffUntilTurnedOn() {
        host.held = setOf("arbitrum")
        show(screen.part())
        assertFalse(settings.unlockReminders())
        compose.onNodeWithText("Напоминать накануне").performClick()
        assertTrue(settings.unlockReminders())
        assertEquals(1, host.permissions)
        assertTrue(texts(screen.part()).any { it.startsWith("Уведомления Coinfolio выключены") })
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertTrue(texts(screen.part()).any { it.startsWith("Уведомление придёт") })
        compose.onNodeWithText("Напоминать накануне").performClick()
        assertFalse(settings.unlockReminders())
    }

    /** With plain spaces in the place of those a line never breaks at. */
    private fun String.plain() = replace('\u00A0', ' ').replace('\u202F', ' ')

    /** The text as the page has it: all its spaces but those round a dot never break, or the first [count] of them. */
    private fun String.spaced(count: Int = Int.MAX_VALUE): String {
        var left = count
        return replace(" · ", "|").map { if (it == ' ' && left-- > 0) '\u00A0' else it }.joinToString("")
            .replace("|", " · ")
    }

    private companion object {
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        /** The page column's sides, top and bottom in the app (ScreenFrame on a phone). */
        const val SIDE_DP = 16
        const val TOP_DP = 10
        const val BOTTOM_DP = 24

        const val SETTLE_STEPS = 6
        const val STEP_MS = 100L
        const val DRAIN_MS = 500L
        val RUNS = listOf("light" to false, "dark" to false, "light" to true)
    }
}
