package com.coinfolio.portfolio

import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Bundle
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.OwnStake
import com.coinfolio.portfolio.data.OwnTerms
import com.coinfolio.portfolio.domain.Portfolio
import java.io.File
import java.io.FileOutputStream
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
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * The form that marks coins of the portfolio as staked: it keeps what is typed, takes no more than there is to mark
 * and nothing that is not a number or a day, changes and removes a mark, and opens again after a recreation. And what
 * it shows, pixel for pixel, new and with a mistake in it, in the light theme in Russian and the dark one in English.
 * Recorded in own-stake-form/.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class OwnStakeFormTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val dialogs = AccountDialogs(activity, kit, motion) { false }

    private val marks get() = AppContainer.of(activity).ownStakes
    private var drawnAgain = 0
    private var memory = FormMemory()

    private val forms = OwnStakeForm(activity, object : OwnStakeHost {
        override fun book(): String? = null
        override fun held() = listOf(ETHER)
        override fun asset(coin: String) = ETHER
        override fun free(coin: String, but: String?) = if (but == null) 2.5 else 3.0
        override fun requireRevealed() = true
        override fun question(): KitDialog.Builder = dialogs.question()
        override fun showForm(dialog: Dialog) = dialogs.showForm(dialog)
        override fun formLook() = kit.formLook()
        override fun forms() = memory
        override fun render() {
            drawnAgain++
        }
    })

    @Before fun russian() = AppLanguage.use(false)

    /** Closes what the test opened and lets Compose finish (see InsightsScreenTest). */
    @After fun close() {
        dialogs.dismissAll()
        marks.forgetAll()
        AppLanguage.use(false)
        compose.waitForIdleIfShown()
        AuroraTheme.setMode(activity, "light")
        controller.pause().stop().destroy()
    }

    /** Runs what is due, with the clock moved on so the form's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The form [show] opens, on a phone in a hand, its window drawn after each layout. */
    private fun open(show: () -> Unit): Dialog {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        show()
        val dialog = ShadowDialog.getLatestDialog()
        WindowFrames.drawAfterLayout(dialog.window!!)
        settle()
        return dialog
    }

    private fun fields(dialog: Dialog) = UiDates.fields(dialog.window!!.decorView)

    /** Types [values] in the fields in order: how many, where, the rate, the day and the rewards. */
    private fun type(dialog: Dialog, vararg values: String) {
        values.forEachIndexed { at, value ->
            fields(dialog)[at].type(value)
            settle()
        }
    }

    private fun save(dialog: Dialog) {
        assertTrue(UiDialogs.positive(dialog).press())
        settle()
    }

    private fun texts(dialog: Dialog) =
        UiNodes.texts(dialog.window!!.decorView).map { it.value.replace(SPACES, " ") }

    /** What the form shows in its scrolling panel, no field with the cursor. */
    private fun capture(dialog: Dialog): Bitmap {
        val root = dialog.window!!.decorView
        root.findFocus()?.clearFocus()
        settle()
        assertTrue("No field has the cursor", UiDates.fields(root).all { it.cursor == null })
        return DialogForms.cut(drawn(root), dialog)
    }

    /** The form's window, drawn as it is on screen. */
    private fun drawn(root: View): Bitmap {
        root.measure(
            View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY),
        )
        root.layout(root.left, root.top, root.right, root.bottom)
        shadowOf(Looper.getMainLooper()).idle()
        return Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
    }

    /** Holds [drawn] against its recorded picture [name]: what is wrong, or null. */
    private fun compare(name: String, drawn: Bitmap, out: File?): String? {
        out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
        val recorded = javaClass.classLoader!!.getResourceAsStream("$FOLDER/$name.png")
            ?.use { BitmapFactory.decodeStream(it) } ?: return "$name: not recorded"
        val kept = DrawnPictures.keepIfDifferent("OwnStakeFormTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    @Test fun whatIsTypedIsKeptAsAMark() {
        val dialog = open { forms.show("ethereum", null) }
        assertEquals("Стейкинг ETH", UiDialogs.title(dialog))
        type(dialog, "2.5", " Lido ", "3.1", "01-03-2030", "0.05")
        save(dialog)
        assertFalse(dialog.isShowing)
        val terms = OwnTerms("Lido", 0.031, "2030-03-01", 0.05)
        assertEquals(listOf(OwnStake("1", null, "ethereum", "ETH", 2.5, terms)), marks.of(null))
        assertEquals("The page is drawn again", 1, drawnAgain)
    }

    @Test fun onlyHowManyIsNeeded() {
        val dialog = open { forms.show("ethereum", null) }
        type(dialog, "1")
        save(dialog)
        assertEquals(listOf(OwnStake("1", null, "ethereum", "ETH", 1.0, OwnTerms())), marks.of(null))
    }

    @Test fun aMistakeIsSaidAndNothingIsKept() {
        val dialog = open { forms.show("ethereum", null) }
        val number = "Укажите число больше нуля."
        for ((typed, said) in listOf(
            listOf("") to number,
            listOf("0") to number,
            listOf("2.6") to "Можно отметить не больше 2,5 ETH: остального нет в портфеле или оно уже в стейкинге.",
            listOf("1", "п".repeat(61)) to "Название места — не длиннее 60 знаков.",
            listOf("1", "Lido", "1001") to "Ставка не может быть выше 1 000,00%.",
            listOf("1", "Lido", "4", "31-02-2030") to "Укажите существующую календарную дату.",
        )) {
            type(dialog, *typed.toTypedArray())
            save(dialog)
            assertTrue("$typed: «$said» in ${texts(dialog)}", said in texts(dialog))
            assertTrue(dialog.isShowing)
        }
        assertEquals(emptyList<OwnStake>(), marks.of(null))
    }

    @Test fun aMarkOpensAsItIsAndIsChangedOrRemoved() {
        marks.save(OwnStake("", null, "ethereum", "ETH", 2.0, FULL_TERMS))
        val dialog = open { forms.show("ethereum", marks.of(null).single()) }
        assertEquals(listOf("2", "Lido", "3.1", "01-03-2030", "0.05"), fields(dialog).map { it.text })
        // Its own coins are free for it: 3 of them, where a new mark could take 2.5.
        type(dialog, "3")
        save(dialog)
        assertEquals(listOf(OwnStake("1", null, "ethereum", "ETH", 3.0, FULL_TERMS)), marks.of(null))

        val again = open { forms.show("ethereum", marks.of(null).single()) }
        assertTrue(UiDialogs.neutral(again).press())
        settle()
        assertEquals(emptyList<OwnStake>(), marks.of(null))
    }

    @Test fun theFormOpensAgainAsTypedAfterARecreation() {
        type(open { forms.show("ethereum", null) }, "1.5", "Lido")
        val state = parcelled(Bundle().also { memory.save(it) })
        dialogs.dismissAll()
        memory = FormMemory().also { it.restore(state) }
        val again = open { memory.reopen { _, args -> forms.reopen(args) } }
        assertEquals(listOf("1.5", "Lido", "", "", ""), fields(again).map { it.text })
    }

    @Test fun theCoinIsChosenOfThoseHeld() {
        val choice = open { forms.choose() }
        assertEquals(listOf("ETH · Ethereum"), UiDialogs.items(choice))
        assertTrue(UiDialogs.choose(choice, 0))
        settle()
        assertEquals("Стейкинг ETH", UiDialogs.title(ShadowDialog.getLatestDialog()))
    }

    @Test fun everyStateIsDrawnAsRecorded() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        marks.save(OwnStake("", null, "ethereum", "ETH", 2.0, FULL_TERMS))
        for ((theme, english) in RUNS) {
            AppLanguage.use(english)
            AuroraTheme.setMode(activity, theme)
            kit.setPalette(AuroraTheme.palette(activity))
            val look = "$theme-${if (english) "en" else "ru"}"
            compare("$look-new", capture(open { forms.show("ethereum", null) }), out)?.let { wrong += it }
            dialogs.dismissAll()
            val mistaken = open { forms.show("ethereum", marks.of(null).single()) }
            type(mistaken, "30")
            save(mistaken)
            compare("$look-mistake", capture(mistaken), out)?.let { wrong += it }
            dialogs.dismissAll()
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to own-stake-form/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    private companion object {
        val ETHER = Portfolio.Asset("ethereum", "ETH", "Ethereum", "")
        val FULL_TERMS = OwnTerms("Lido", 0.031, "2030-03-01", 0.05)

        /** Where the pictures are recorded, as `light-ru-new.png`. */
        const val FOLDER = "own-stake-form"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        /** The spaces between the digits of a number. */
        val SPACES = Regex("[\\u00A0\\u202F]")

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L

        val RUNS = listOf("light" to false, "dark" to true)
    }
}
