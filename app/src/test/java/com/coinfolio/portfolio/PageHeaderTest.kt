package com.coinfolio.portfolio

import android.app.AlertDialog
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog

/** The brand row offers what the page allows; the menu acts only for the session that opened it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PageHeaderTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val theme = AuroraTheme.palette(activity)
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }.apply { setPalette(theme) }
    private val content = LinearLayout(activity)
    private val calls = mutableListOf<String>()
    private var signed = true
    private var subpage = false
    private var home = true
    private var session = true

    private val header = PageHeader(activity, kit, object : PageHeader.Host {
        override fun signedIn() = signed
        override fun subpage() = subpage
        override fun home() = home
        override fun toggleTheme() { calls += "theme" }
        override fun toggleSearch() { calls += "search" }
        override fun eye() = View(activity).apply {
            contentDescription = "Глаз"
            isClickable = true
        }
        override fun dialog() = AlertDialog.Builder(activity)
        override fun uid() = "alice"
        override fun generation() = 7L
        override fun sameSession(uid: String, generation: Long): Boolean {
            calls += "check $uid $generation"
            return session
        }
        override fun openHistory() { calls += "history" }
        override fun refreshPrices() { calls += "refresh" }
        override fun exportExcel() { calls += "excel" }
        override fun exportJson() { calls += "export" }
        override fun importJson() { calls += "import" }
        override fun openSettings() { calls += "settings" }
        override fun back() { calls += "back" }
    })

    /** The header is built on screen, as on a page, so every control can be found and tapped; in Russian. */
    @Before fun onScreen() {
        I18n.use(false)
        activity.setContentView(content)
    }

    /** Lets Compose finish what the test started (see InsightsScreenTest). */
    @After fun settle() {
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun row(): LinearLayout {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
        return content.getChildAt(content.childCount - 1) as LinearLayout
    }

    /** The labels of the controls in [parent], in order, as a screen reader finds them. */
    private fun described(parent: View) = UiNodes.all(parent).map { it.description }

    private fun tap(parent: View, description: String) =
        assertTrue(description, UiNodes.find(parent, description)!!.click())

    @Test fun theHomeRowHasTheThemeSwitchSearchAndMenu() {
        header.addBrand(content)
        val brand = row()
        assertEquals("Coinfolio", (brand.getChildAt(0) as TextView).text.toString())
        val expected = if (theme.dark) "Включить светлую тему" else "Включить тёмную тему"
        assertEquals(listOf(expected, "Поиск активов", "Действия портфеля"), described(brand))
        assertTrue("Every one is a button", UiNodes.all(brand).all { it.button })
        assertSame(brand.getChildAt(1), header.themeToggle)
        assertSame(brand.getChildAt(1), UiNodes.find(brand, expected)!!.holder)
        tap(brand, expected)
        tap(brand, "Поиск активов")
        assertEquals(listOf("theme", "search"), calls)
    }

    @Test fun otherPagesAddTheEyeAndInnerPagesDropSearchAndMenu() {
        home = false
        header.addBrand(content)
        assertTrue(described(row()).containsAll(listOf("Поиск активов", "Действия портфеля", "Глаз")))
        subpage = true
        header.addBrand(content)
        assertEquals(listOf("Глаз"), described(row()).drop(1))
    }

    @Test fun signedOutTheRowHasOnlyTheThemeSwitch() {
        signed = false
        header.addBrand(content)
        assertEquals(1, described(row()).size)
    }

    @Test fun theMenuRunsTheChosenActionForTheSameSession() {
        val expected = listOf("history", "refresh", "excel", "export", "import", "settings")
        for (index in expected.indices) {
            header.showMenu()
            shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(index)
        }
        assertEquals(expected, calls.filter { !it.startsWith("check") })
        assertTrue(calls.contains("check alice 7"))
    }

    @Test fun aMenuChoiceAfterTheAccountChangedDoesNothing() {
        header.showMenu()
        session = false
        shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(0)
        assertEquals(listOf("check alice 7"), calls)
    }

    @Test fun anInnerPageHasABackButtonAndItsTitle() {
        header.addBack(content, "Биржи")
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
        val back = content.getChildAt(content.childCount - 1)
        assertEquals(listOf("Назад"), described(back))
        assertEquals("Shown in the app's language", listOf(I18n.tr("Биржи")), UiNodes.texts(back).map { it.value })
        tap(back, "Назад")
        assertEquals(listOf("back"), calls)
    }

    @Test fun thePictureShowsACaptionOnlyWhenItHasATitle() {
        header.addPicture(content, "", "")
        val bare = content.getChildAt(0) as android.widget.FrameLayout
        assertEquals(1, bare.childCount)
        assertEquals(kit.dp(128), bare.layoutParams.height)
        header.addPicture(content, "Coinfolio", "Портфель")
        val captioned = content.getChildAt(1) as android.widget.FrameLayout
        assertEquals(2, captioned.childCount)
        assertFalse(captioned.getChildAt(1).visibility != View.VISIBLE)
    }
}
