package com.coinfolio.portfolio

import android.os.Looper
import android.view.View
import com.google.firebase.FirebaseApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/**
 * The search on the home page, on the real MainActivity with five coins (seeded as in ScreensVisualTest): the button
 * by «Активы» opens the field with the cursor in it; what is typed filters the coins at once; a redraw of the page
 * keeps the text, the cursor and its place; delete at the very start deletes the letter after it; the button again
 * closes the field and brings every coin back. The field is found as a screen reader finds it (UiFields), so it can
 * be drawn another way and these stay as they are.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class HomeSearchTest {
    private lateinit var controller: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()
    private lateinit var a: MainActivity

    @Before fun start() {
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        AuroraTheme.setMode(app, "light")
        OfflineQuotes.install(app)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller.get()
        a = fixture.activity
        fixture.seed()
        a.nav.selectedSection = "portfolio"
        a.nav.selectedCoinId = null
        a.render()
        idle()
    }

    @After fun stop() {
        AppLanguage.use(false)
        controller.pause().stop().destroy()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun root(): View = a.window.decorView

    /** The search field, or null while it is closed. */
    private fun field(): UiFields.Field? = UiFields.all(root()).singleOrNull()

    /** The coins listed, as a screen reader says each row. */
    private fun coins(): List<String> = UiNodes.all(root()).map { it.description }.filter { it.startsWith("Позиция ") }

    /** Taps the search button by «Активы». */
    private fun tapSearch(description: String = "Поиск в портфеле") {
        val button = UiNodes.find(root(), description)
        assertNotNull("The search button «$description»", button)
        assertTrue("The search button handled the tap", button!!.click())
        idle()
    }

    /** Types [value] in the field; then, when [at] is given, puts the cursor there, once the text is drawn. */
    private fun type(value: String, at: Int? = null) {
        field()!!.type(value)
        idle()
        if (at != null) {
            field()!!.place(at)
            idle()
        }
    }

    @Test fun theSearchButtonOpensTheFieldWithTheCursorInIt() {
        assertEquals("No field before the button is tapped", null, field())
        tapSearch()
        val field = field()!!
        assertTrue("The field has the cursor", field.focused)
        assertEquals("", field.text)
        assertEquals("Название или тикер", field.hint)
        assertEquals("Поиск по названию или тикеру актива", field.description)
        val label = UiNodes.texts(root()).single { it.value == "Найти в портфеле" }
        assertTrue(
            "The label is over the field: ${label.bounds}, ${field.bounds}",
            label.bounds.bottom <= field.bounds.top,
        )
    }

    @Test fun whatIsTypedFiltersTheCoinsAtOnce() {
        tapSearch()
        assertEquals(COINS, coins().size)
        type("eth")
        assertEquals(1, coins().size)
        assertTrue(coins().toString(), coins().single().contains("Ethereum"))
        type("BTC")
        assertTrue("A ticker finds its coin too: ${coins()}", coins().single().contains("Bitcoin"))
        type("zzz")
        assertEquals(emptyList<String>(), coins())
        assertTrue("It says nothing was found", UiNodes.texts(root()).any { it.value == "Активы не найдены" })
        type("")
        assertEquals(COINS, coins().size)
    }

    @Test fun aRedrawKeepsTheTextTheCursorAndItsPlace() {
        tapSearch()
        // The cursor put back into the middle of what is typed: at the end is where a field puts it by itself.
        type("bit", at = 1)
        a.render()
        idle()
        val field = field()!!
        assertEquals("bit", field.text)
        assertTrue("The field still has the cursor", field.focused)
        assertEquals("The cursor stays where it was", 1, field.cursor)
        assertTrue(coins().toString(), coins().single().contains("Bitcoin"))
    }

    /**
     * Delete with the cursor at the very start deletes the letter after it, however the keyboard deletes (as a
     * NumberField's did, for a thumb that put the cursor there); with the cursor after a letter it deletes that
     * letter. The coins follow what is left. (The system keyboard's key after a letter is not tried: the field passes
     * it on to the window, and Robolectric does not bring it back.)
     */
    @Test fun deleteAtTheStartDeletesTheLetterAfterIt() {
        tapSearch()
        type("xxxbitcoin", at = 0)
        assertEquals("Nothing is found by «xxxbitcoin»", emptyList<String>(), coins())
        val ways = listOf(UiFields.Deleting.TEXT, UiFields.Deleting.KEY, UiFields.Deleting.HARD_KEY)
        for ((how, left) in ways.zip(listOf("xxbitcoin", "xbitcoin", "bitcoin"))) {
            assertTrue("$how at the start: the field has the cursor", UiFields.delete(root(), how))
            idle()
            assertEquals("$how at the start", left, field()!!.text)
            assertEquals("$how at the start keeps the cursor there", 0, field()!!.cursor)
        }
        assertTrue(coins().toString(), coins().single().contains("Bitcoin"))
        field()!!.place("bitcoin".length)
        idle()
        for ((how, left) in (ways - UiFields.Deleting.KEY).zip(listOf("bitcoi", "bitco"))) {
            assertTrue("$how after the text: the field has the cursor", UiFields.delete(root(), how))
            idle()
            assertEquals("$how after the text", left, field()!!.text)
            assertEquals("$how after the text", left.length, field()!!.cursor)
        }
        assertTrue(coins().toString(), coins().single().contains("Bitcoin"))
    }

    @Test fun theButtonAgainClosesTheFieldAndBringsEveryCoinBack() {
        tapSearch()
        type("eth")
        tapSearch()
        assertEquals("The field is closed", null, field())
        assertEquals(COINS, coins().size)
        tapSearch()
        assertEquals("Opened again, the field is empty", "", field()!!.text)
    }

    @Test fun inEnglishTheFieldSaysSoToo() {
        AppLanguage.use(true)
        a.render()
        idle()
        tapSearch("Search portfolio")
        val field = field()!!
        assertEquals("Name or ticker", field.hint)
        assertEquals("Search by asset name or ticker", field.description)
        assertTrue(UiNodes.texts(root()).any { it.value == "Find in portfolio" })
    }

    private companion object {
        /** The coins of the fixture's portfolio. */
        const val COINS = 5
    }
}
