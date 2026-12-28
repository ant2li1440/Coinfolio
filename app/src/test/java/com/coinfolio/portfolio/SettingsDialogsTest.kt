package com.coinfolio.portfolio

import android.app.Dialog
import android.app.TimePickerDialog
import android.content.DialogInterface
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.ui.settings.SettingsViewModel
import java.time.LocalTime
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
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
import org.robolectric.shadows.ShadowDialog

/** «Внешний вид», «Уведомления» and «О приложении» show their choices and pass changes on. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SettingsDialogsTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val model = SettingsViewModel(AppContainer.of(activity).settings)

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
        override fun setDisplayCurrency(code: String) {
            calls += "currency $code"
            model.setCurrency(code) // as DisplayCurrency does
        }
        override fun formatChanged() { calls += "format" }
        override fun versionName() = "9.9.9"
    })
    private val rounded = Formats.rounded
    private val currency = Formats.currency

    @Before fun russian() = AppLanguage.use(false)

    @After fun restore() {
        shower.dismissAll()
        compose.waitForIdleIfShown()
        Formats.rounded = rounded
        Formats.currency = currency
        AppLanguage.use(false)
    }

    /** The controls under [root] once Compose has shown its last change: it shows one on its next frame. */
    private fun drawn(root: View): List<UiNodes.Node> {
        shadowOf(Looper.getMainLooper()).idle()
        Snapshot.sendApplyNotifications()
        compose.waitForIdleIfShown()
        return UiNodes.all(root)
    }

    /** The button described as [description] in [root], as [drawn] finds it. */
    private fun button(root: View, description: String) = drawn(root).firstOrNull { it.description == description }

    private fun latest(): Dialog {
        shadowOf(Looper.getMainLooper()).idle()
        return ShadowDialog.getLatestDialog()
    }

    /** What the switches, check boxes and choices of [dialog] say, each with its kind and whether it is on. */
    private fun toggles(dialog: Dialog): List<String> =
        UiToggles.all(dialog.window!!.decorView).map { "${it.kind} ${it.label}${if (it.on) " ✓" else ""}" }

    /**
     * The switch, check box or choice of the dialog on screen that says [label], once Compose has drawn the dialog: a
     * control drawn by Compose tells its new state from the frame after a tap.
     */
    private fun toggle(label: String): UiToggles.Toggle = UiToggles.find(shown().window!!.decorView, label)

    /** The dialog shown last (a message or a form, drawn by Compose or not), once Compose has drawn it. */
    private fun shown(): Dialog {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
        return ShadowDialog.getLatestDialog()
    }

    /** What [dialog] says: its title, its message and its one button; a message offers nothing to go back with. */
    private fun said(dialog: Dialog): List<String?> {
        assertFalse("No «Отмена»", UiDialogs.negative(dialog).shown)
        return listOf(UiDialogs.title(dialog), UiDialogs.message(dialog), UiDialogs.positive(dialog).text)
    }

    @Test fun aboutSaysWhatTheAppIsWithItsVersionAndCloses() {
        dialogs.showAbout()
        val about = shown()

        assertEquals(listOf("Coinfolio", ABOUT, "Закрыть"), said(about))
        UiDialogs.positive(about).press()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(about.isShowing)
    }

    @Test fun aboutIsDrawnByCompose() {
        dialogs.showAbout()

        assertEquals("KitDialog", shown().javaClass.simpleName)
    }

    @Test fun aboutIsSaidInEnglish() {
        AppLanguage.use(true)
        dialogs.showAbout()

        val about = "Coinfolio 3.2 — Vogue Edition\nVersion 9.9.9\n\nA personal portfolio of crypto and other " +
            "assets. Data stays in your account; exchange keys stay on this phone.\n\nFinance meets Art."
        assertEquals(listOf("Coinfolio", about, "Close"), said(shown()))
    }

    /** «Конфиденциальность» in «О приложении» opens the privacy policy in the browser and keeps the dialog. */
    @Test fun aboutOpensThePrivacyPolicy() {
        dialogs.showAbout()
        val about = shown()
        assertEquals(listOf(null, "Закрыть", "Конфиденциальность"), buttons(about))

        UiDialogs.neutral(about).press()
        shadowOf(Looper.getMainLooper()).idle()

        val opened = shadowOf(activity).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, opened.action)
        assertEquals(PRIVACY_PAGE, opened.dataString)
    }

    /** In English the button opens the English half of the same page. */
    @Test fun privacyPolicyOpensInEnglish() {
        AppLanguage.use(true)
        dialogs.showAbout()
        val about = shown()
        assertEquals("Privacy", UiDialogs.neutral(about).text)

        UiDialogs.neutral(about).press()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("$PRIVACY_PAGE#en", shadowOf(activity).nextStartedActivity.dataString)
    }

    /** With no browser on the phone, the page's address is shown instead of nothing happening. */
    @Test fun privacyPolicyAddressIsShownWithoutABrowser() {
        shadowOf(activity.application).checkActivities(true)
        dialogs.openPrivacyPolicy()

        val message = "Не удалось открыть ссылку: на телефоне нет браузера. Адрес: $PRIVACY_PAGE"
        assertEquals(listOf("Конфиденциальность", message, "Закрыть"), said(shown()))
        assertNull(shadowOf(activity).nextStartedActivity)
    }

    /**
     * «Отзыв и предложения» opens a letter to the developer in a mail app: the address, the subject, and under the
     * place to write the app's version and build, Android and the phone.
     */
    @Test fun feedbackIsALetterWithTheVersionAndThePhone() {
        dialogs.sendFeedback()
        shadowOf(Looper.getMainLooper()).idle()

        val letter = shadowOf(activity).nextStartedActivity
        assertEquals(Intent.ACTION_SENDTO, letter.action)
        val body = "Напишите здесь, что случилось или что стоит улучшить.\n\n—\n" +
            "Coinfolio ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n" +
            "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n" +
            "Телефон: ${Build.MANUFACTURER} ${Build.MODEL}"
        val mailto = letter.dataString.orEmpty()
        assertEquals("mailto", Uri.parse(mailto).scheme)
        assertEquals(FEEDBACK_ADDRESS, mailto.removePrefix("mailto:").substringBefore('?'))
        assertFalse("Spaces and line breaks are encoded", mailto.any { it == ' ' || it == '\n' })
        // A mailto address is not hierarchical: its query is read by hand.
        val query = mailto.substringAfter('?').split('&')
            .associate { it.substringBefore('=') to Uri.decode(it.substringAfter('=')) }
        assertEquals("Coinfolio: отзыв", query["subject"])
        assertEquals(body, query["body"])
        assertEquals(listOf(FEEDBACK_ADDRESS), letter.getStringArrayExtra(Intent.EXTRA_EMAIL)?.toList())
        assertEquals("Coinfolio: отзыв", letter.getStringExtra(Intent.EXTRA_SUBJECT))
        assertEquals(body, letter.getStringExtra(Intent.EXTRA_TEXT))
    }

    /** In English the subject and the lines are English; the version lines are the same. */
    @Test fun feedbackInEnglish() {
        AppLanguage.use(true)
        dialogs.sendFeedback()
        shadowOf(Looper.getMainLooper()).idle()

        val letter = shadowOf(activity).nextStartedActivity
        assertEquals("Coinfolio: feedback", letter.getStringExtra(Intent.EXTRA_SUBJECT))
        val body = letter.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        assertTrue(body, body.startsWith("Write here what happened or what could be better.\n\n—\nCoinfolio "))
        assertTrue(body, body.endsWith("\nPhone: ${Build.MANUFACTURER} ${Build.MODEL}"))
    }

    /** With no mail app on the phone, the address is shown instead of nothing happening. */
    @Test fun feedbackAddressIsShownWithoutAMailApp() {
        shadowOf(activity.application).checkActivities(true)
        dialogs.sendFeedback()

        val message = "На телефоне нет почтового приложения. Напишите на адрес: $FEEDBACK_ADDRESS"
        assertEquals(listOf("Отзыв и предложения", message, "Закрыть"), said(shown()))
        assertNull(shadowOf(activity).nextStartedActivity)
    }

    /** The labels of [dialog]'s buttons in their places: negative, positive, neutral; null where none is. */
    private fun buttons(dialog: Dialog): List<String?> = listOf(UiDialogs.negative(dialog), UiDialogs.positive(dialog),
        UiDialogs.neutral(dialog)).map { button -> button.text.takeIf { button.shown } }

    /** «Внешний вид» offers «Закрыть» and nothing more; it closes the dialog and changes nothing. */
    @Test fun appearanceClosesWithCloseAndChangesNothing() {
        dialogs.showAppearance()
        val appearance = shown()
        assertEquals("Внешний вид", UiDialogs.title(appearance))
        assertEquals(listOf("Закрыть", null, null), buttons(appearance))
        assertTrue(UiDialogs.negative(appearance).press())
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse("«Закрыть» closes the dialog", appearance.isShowing)
        assertEquals("Nothing is changed", emptyList<String>(), calls)
    }

    @Test fun appearanceIsDrawnByCompose() {
        dialogs.showAppearance()

        assertEquals("KitDialog", shown().javaClass.simpleName)
    }

    @Test fun appearanceIsSaidInEnglish() {
        Formats.rounded = false
        AppLanguage.use(true)
        dialogs.showAppearance()
        val appearance = shown()
        assertEquals("Appearance", UiDialogs.title(appearance))
        assertEquals("Close", UiDialogs.negative(appearance).text)
        assertEquals(APPEARANCE_EN, toggles(appearance))
        val strength = UiToggles.sliders(appearance.window!!.decorView).single()
        assertEquals("Artwork intensity", strength.description)
    }

    /**
     * «Внешний вид» offers the theme («Авто» chosen at first), what the eye hides (all at first), the
     * interface animation (on) and rounding (off), whether to show the artworks (on), when they change («Смена при
     * запуске» chosen), the categories that have artworks (all checked), and how strongly they show: a slider from 0
     * to 70 (intensity 10 to 80) at 35 (intensity 45).
     */
    @Test fun appearanceOffersItsChoicesSwitchesCheckBoxesAndSlider() {
        Formats.rounded = false
        dialogs.showAppearance()
        val appearance = shown()
        assertEquals(APPEARANCE_RU, toggles(appearance))
        val strength = UiToggles.sliders(appearance.window!!.decorView).single()
        assertEquals("Интенсивность изображений", strength.description)
        assertEquals(INTENSITY_SHOWN, strength.value, 0f)
        assertEquals(0f..INTENSITY_RANGE, strength.range)
    }

    /** «Анимация интерфейса» turns the interface animation off and on again; the dialog stays open. */
    @Test fun theAnimationSwitchTurnsTheInterfaceAnimationOffAndOn() {
        dialogs.showAppearance()
        assertTrue(toggle("Анимация интерфейса").click())
        assertFalse(motion.preferenceEnabled())
        assertFalse(toggle("Анимация интерфейса").on)
        assertTrue(toggle("Анимация интерфейса").click())
        assertTrue(motion.preferenceEnabled())
        assertTrue(toggle("Анимация интерфейса").on)
        assertTrue(latest().isShowing)
        assertEquals(emptyList<String>(), calls)
    }

    /** What a screen reader hears of the example of a page with the eye closed in the dialog under [root]. */
    private fun example(root: View): String {
        drawn(root)
        return UiNodes.descriptions(root).single { it.startsWith("Пример:") }
    }

    /**
     * What the eye hides is one choice of two under an example of a page: the one chosen is saved, the example shows
     * it and is said anew, the page is drawn again, and the dialog stays open.
     */
    @Test fun whatTheEyeHidesIsChosenUnderAnExampleOfIt() {
        val settings = AppContainer.of(activity).settings
        dialogs.showAppearance()
        val hidesAll = "Пример: скрыты и суммы, и проценты"
        val leavesPercents = "Пример: суммы скрыты, проценты видны"
        val root = shown().window!!.decorView
        assertEquals("Everything is hidden at first", hidesAll, example(root))
        assertTrue(toggle("Скрывать только суммы").click())
        assertTrue(settings.eyeKeepsPercents())
        assertTrue(toggle("Скрывать только суммы").on)
        assertFalse(toggle("Скрывать суммы и проценты").on)
        assertEquals(leavesPercents, example(root))
        assertEquals(listOf("render"), calls)
        assertTrue(latest().isShowing)
        assertTrue(toggle("Скрывать суммы и проценты").click())
        assertFalse(settings.eyeKeepsPercents())
        assertEquals(hidesAll, example(root))
        assertEquals(listOf("render", "render"), calls)
    }

    /** «Внешний вид» opened again checks what was chosen for the eye. */
    @Test fun whatTheEyeHidesIsCheckedWhenTheDialogOpensAgain() {
        AppContainer.of(activity).settings.setEyeKeepsPercents(true)
        dialogs.showAppearance()
        assertTrue(toggle("Скрывать только суммы").on)
        assertEquals("Пример: суммы скрыты, проценты видны", example(shown().window!!.decorView))
    }

    /** «Показывать изображения» is saved, and the page is drawn again with or without its artwork. */
    @Test fun theArtworksSwitchIsSavedAndThePageDrawnAgain() {
        dialogs.showAppearance()
        assertTrue(toggle("Показывать изображения").click())
        assertFalse(LivingArt.enabled(activity))
        assertFalse(toggle("Показывать изображения").on)
        assertEquals(listOf("render"), calls)
    }

    /** When the artworks change is one choice of four: the one chosen is saved and shown, the page drawn again. */
    @Test fun aChosenArtworkChangeIsSavedAndThePageDrawnAgain() {
        dialogs.showAppearance()
        assertTrue(toggle("Смена раз в день").click())
        assertEquals(LivingArt.MODE_DAILY, LivingArt.mode(activity))
        assertTrue(toggle("Смена раз в день").on)
        assertFalse(toggle("Смена при запуске").on)
        assertTrue(latest().isShowing)
        assertEquals(listOf("render"), calls)
    }

    /** A category unchecked is left out of the artworks, and checked again is back; the page is drawn each time. */
    @Test fun aCategoryUncheckedIsLeftOutAndCheckedAgainIsBack() {
        dialogs.showAppearance()
        assertTrue(toggle("Чёрный гранит").click())
        assertFalse("granite_black" in LivingArt.categories(activity))
        assertFalse(toggle("Чёрный гранит").on)
        assertTrue(toggle("Чёрный гранит").click())
        assertTrue("granite_black" in LivingArt.categories(activity))
        assertTrue(toggle("Чёрный гранит").on)
        assertEquals(listOf("render", "render"), calls)
    }

    /**
     * The artworks' strength set on its slider is saved: the slider's 0 to 70 is an intensity of 10 to 80. A slider
     * drawn by Compose tells its new value from the frame after it was set.
     */
    @Test fun theArtworksStrengthSetIsSaved() {
        dialogs.showAppearance()
        assertTrue(UiToggles.sliders(shown().window!!.decorView).single().set(INTENSITY_SET))
        assertEquals(INTENSITY_SAVED, LivingArt.intensity(activity))
        assertEquals(INTENSITY_SET, UiToggles.sliders(shown().window!!.decorView).single().value, 0f)
    }

    @Test fun roundingIsSavedAndAmountsAreFormattedAnew() {
        Formats.rounded = false
        dialogs.showAppearance()
        assertTrue(toggle("Округлять суммы").click())
        assertTrue(Formats.rounded)
        assertTrue(toggle("Округлять суммы").on)
        assertEquals(listOf("format"), calls)
    }

    @Test fun choosingAThemeClosesTheDialogAndAppliesIt() {
        dialogs.showAppearance()
        val dialog = latest()
        assertTrue(toggle("Тёмная").click())
        assertEquals(listOf("theme dark"), calls)
        assertTrue(!dialog.isShowing)
    }

    /** The theme in use («Авто» at first), chosen again, changes nothing: the dialog stays open. */
    @Test fun theThemeInUseChosenAgainChangesNothing() {
        dialogs.showAppearance()
        assertTrue(toggle("Авто").on)
        assertTrue(toggle("Авто").click())
        assertTrue(toggle("Авто").on)
        assertTrue(latest().isShowing)
        assertEquals(emptyList<String>(), calls)
    }

    /** The artworks' change in use («Смена при запуске» at first), chosen again, is saved and the page drawn again. */
    @Test fun theArtworkChangeInUseChosenAgainDrawsThePageAgain() {
        dialogs.showAppearance()
        assertTrue(toggle("Смена при запуске").click())
        assertEquals(LivingArt.MODE_LAUNCH, LivingArt.mode(activity))
        assertTrue(toggle("Смена при запуске").on)
        assertTrue(latest().isShowing)
        assertEquals(listOf("render"), calls)
    }

    /**
     * «Внешний вид» has a button with the display currency; a tap opens the list of the currencies, the one now shown
     * checked. «Внешний вид» stays open after a currency is chosen, its button saying the new one, and the currency
     * chosen before can be chosen again; «Отмена» chooses nothing.
     */
    @Test fun aChosenCurrencyIsShownAndTheEarlierOneCanBeChosenAgain() {
        Formats.currency = "USD"
        dialogs.showAppearance()
        val appearance = latest()
        val root = appearance.window!!.decorView
        fun list(button: String): Dialog {
            assertTrue(button, UiNodes.find(root, button)!!.click())
            val list = latest()
            assertNotSame("The list opens over «Внешний вид»", appearance, list)
            return list
        }
        fun choose(button: String, code: String) {
            val list = list(button)
            assertEquals("Валюта отображения", UiDialogs.title(list))
            val rows = UiDialogs.items(list)
            assertEquals(rows[UiDialogs.chosen(list)], button)
            assertTrue(UiDialogs.choose(list, rows.indexOfFirst { it.startsWith("$code — ") }))
            // Compose hears of the changed title on its next frame, which an earlier test of the run can leave
            // unanswered under Robolectric (see PerformanceChartTest.settle): the change is sent here.
            Snapshot.sendApplyNotifications()
            compose.waitForIdleIfShown()
            assertFalse("The list closes", list.isShowing)
        }
        choose("USD — доллар США", "EUR")
        assertEquals(listOf("currency EUR"), calls)
        assertTrue("«Внешний вид» stays open", appearance.isShowing)
        choose("EUR — евро", "USD")
        assertEquals(listOf("currency EUR", "currency USD"), calls)
        val list = list("USD — доллар США")
        assertTrue("«Отмена» closes the list", UiDialogs.negative(list).press())
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(list.isShowing)
        assertEquals("Nothing more is chosen", listOf("currency EUR", "currency USD"), calls)
        assertTrue(appearance.isShowing)
    }

    /**
     * «Внешний вид» is taller than a phone's screen (Robolectric's is 320×470 dp): its end, the strength of
     * the artworks, can be brought into the dialog, and «Закрыть» stays on screen.
     */
    @Test fun theEndOfAppearanceCanBeScrolledIntoViewOnAPhone() {
        dialogs.showAppearance()
        val dialog = latest()
        compose.waitForIdleIfShown() // laid out
        val root = dialog.window!!.decorView
        assertTrue("The strength of the artworks is laid out", UiToggles.sliders(root).single().range.endInclusive > 0)
        // The form scrolls itself (drawn by Compose), as its ScrollView scrolled to a child's rectangle.
        UiScroll.bringIntoSight(root, STRENGTH)
        compose.waitForIdleIfShown()
        assertTrue("The strength of the artworks is on screen", UiScroll.wholeInSight(root, STRENGTH))
        assertTrue("«Закрыть» is on screen", UiDialogs.negative(dialog).wholeOnScreen)
    }

    /**
     * «Время: 09:00» opens a clock at the summary's time; the time chosen there is saved, the button then says it,
     * and the page is drawn again.
     */
    @Test fun theSummaryTimeChosenIsSavedAndSaidByItsButton() {
        dialogs.showNotifications()
        val root = shown().window!!.decorView
        assertTrue("«Время: 09:00» handled the tap", button(root, "Время: 09:00")!!.click())
        val clock = ShadowDialog.getLatestDialog() as TimePickerDialog
        clock.updateTime(SUMMARY_HOUR, SUMMARY_MINUTE)
        clock.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(LocalTime.of(SUMMARY_HOUR, SUMMARY_MINUTE), DailySummary.time(activity))
        assertEquals(listOf("render"), calls)
        assertNull(button(root, "Время: 09:00"))
        assertTrue("The button says the time chosen", button(root, "Время: 07:45")!!.enabled)
    }

    /** In English the button says the time chosen in English, as it said the time before it. */
    @Test fun theSummaryTimeChosenIsSaidInEnglish() {
        AppLanguage.use(true)
        dialogs.showNotifications()
        val root = shown().window!!.decorView
        assertTrue("«Time: 09:00» handled the tap", button(root, "Time: 09:00")!!.click())
        val clock = ShadowDialog.getLatestDialog() as TimePickerDialog
        clock.updateTime(SUMMARY_HOUR, SUMMARY_MINUTE)
        clock.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("Time: 07:45"), drawn(root).map { it.description }.filter { it.endsWith("07:45") })
    }

    /** «Ежедневная сводка» is off while notifications are not allowed; turned on, it asks for them. */
    @Test fun turningTheDailySummaryOnAsksForPermission() {
        dialogs.showNotifications()
        assertFalse(toggle("Ежедневная сводка").on)
        assertTrue(toggle("Ежедневная сводка").click())
        assertEquals(listOf("permission", "render"), calls)
        assertTrue(toggle("Ежедневная сводка").on)
    }

    /** «Уведомления» shows its switch and «Готово», and nothing else to press; «Готово» closes it. */
    @Test fun notificationsCloseWithDoneAndChangeNothing() {
        dialogs.showNotifications()
        val notifications = shown()

        assertEquals("Уведомления", UiDialogs.title(notifications))
        assertEquals("Готово", UiDialogs.positive(notifications).text)
        assertFalse("No «Отмена»", UiDialogs.negative(notifications).shown)
        assertFalse("No third button", UiDialogs.neutral(notifications).shown)
        assertEquals(listOf("SWITCH Ежедневная сводка"), toggles(notifications))
        assertTrue(UiDialogs.positive(notifications).press())
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(notifications.isShowing)
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun notificationsAreDrawnByCompose() {
        dialogs.showNotifications()

        assertEquals("KitDialog", shown().javaClass.simpleName)
    }

    /** In English: its title, its switch and «Done». */
    @Test fun notificationsAreSaidInEnglish() {
        AppLanguage.use(true)
        dialogs.showNotifications()
        val notifications = shown()

        assertEquals("Notifications", UiDialogs.title(notifications))
        assertEquals("Done", UiDialogs.positive(notifications).text)
        assertEquals(listOf("SWITCH Daily summary"), toggles(notifications))
    }

    private companion object {
        /** What «О приложении» says, with the version the host gives. */
        const val ABOUT = "Coinfolio 3.2 — Vogue Edition\nВерсия 9.9.9\n\nЛичный портфель: криптовалюта и другие " +
            "активы. Данные хранятся в вашем аккаунте, ключи бирж — только на телефоне.\n\nFinance meets Art."

        /** The privacy policy on GitHub Pages (site/privacy.html in the repository). */
        const val PRIVACY_PAGE = "https://ant2li1440.github.io/Coinfolio/privacy.html"
        const val FEEDBACK_ADDRESS = "ant2li1440@gmail.com"

        /** What «Внешний вид» offers at first, each with its kind, «✓» where it is on (see appearanceOffers…). */
        val APPEARANCE_RU = listOf(
            "CHOICE Светлая", "CHOICE Тёмная", "CHOICE Авто ✓",
            "CHOICE Скрывать только суммы", "CHOICE Скрывать суммы и проценты ✓",
            "SWITCH Анимация интерфейса ✓", "SWITCH Округлять суммы", "SWITCH Показывать изображения ✓",
            "CHOICE Смена при запуске ✓", "CHOICE Смена при открытии карточек", "CHOICE Смена раз в день",
            "CHOICE Постоянное изображение",
            "CHECK_BOX Белый мрамор ✓", "CHECK_BOX Чёрный гранит ✓", "CHECK_BOX Изумрудный мрамор ✓",
            "CHECK_BOX Бордовый мрамор ✓",
        )
        val APPEARANCE_EN = listOf(
            "CHOICE Light", "CHOICE Dark", "CHOICE Auto ✓",
            "CHOICE Hide amounts only", "CHOICE Hide amounts and percents ✓",
            "SWITCH Interface animation ✓", "SWITCH Round amounts", "SWITCH Show artworks ✓",
            "CHOICE Change at launch ✓", "CHOICE Change when cards open", "CHOICE Change once a day",
            "CHOICE Fixed artwork",
            "CHECK_BOX White marble ✓", "CHECK_BOX Black granite ✓", "CHECK_BOX Emerald marble ✓",
            "CHECK_BOX Burgundy marble ✓",
        )

        /** What a screen reader calls the slider of the artworks' strength. */
        const val STRENGTH = "Интенсивность изображений"

        /** The artworks' slider: 0 to 70 for an intensity of 10 to 80, at first 35 (45); set to 60, it saves 70. */
        const val INTENSITY_RANGE = 70f
        const val INTENSITY_SHOWN = 35f
        const val INTENSITY_SET = 60f
        const val INTENSITY_SAVED = 70

        /** The summary time chosen on the clock: 07:45. */
        const val SUMMARY_HOUR = 7
        const val SUMMARY_MINUTE = 45
    }
}
