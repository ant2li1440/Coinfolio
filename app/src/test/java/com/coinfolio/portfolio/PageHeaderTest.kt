package com.coinfolio.portfolio

import android.app.AlertDialog
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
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
        override fun eye() = View(activity).apply { contentDescription = "Глаз" }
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

    private fun row() = content.getChildAt(content.childCount - 1) as LinearLayout

    private fun described(parent: LinearLayout) =
        (0 until parent.childCount).mapNotNull { parent.getChildAt(it).contentDescription?.toString() }

    @Test fun theHomeRowHasTheThemeSwitchSearchAndMenu() {
        header.addBrand(content)
        val brand = row()
        assertEquals("Coinfolio", (brand.getChildAt(0) as TextView).text.toString())
        val expected = if (theme.dark) "Включить светлую тему" else "Включить тёмную тему"
        assertEquals(listOf(expected, "Поиск активов", "Действия портфеля"), described(brand))
        assertSame(brand.getChildAt(1), header.themeToggle)
        brand.getChildAt(1).performClick()
        brand.getChildAt(2).performClick()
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
        val back = row()
        assertEquals("Назад", back.getChildAt(0).contentDescription)
        assertEquals("Shown in the app's language", I18n.tr("Биржи"), (back.getChildAt(1) as TextView).text.toString())
        back.getChildAt(0).performClick()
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
