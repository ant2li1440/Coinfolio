package com.coinfolio.portfolio

import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.coinfolio.portfolio.data.SaidUsageStats
import com.coinfolio.portfolio.ui.login.Onboarding
import com.google.firebase.FirebaseApp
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/**
 * The three cards before the first sign-in, on the signed-out page of the real MainActivity: what the app does, how
 * records get in, what stays private; «Пропустить» or the last «Начать» leads to the sign-in card for good.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class OnboardingTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app = RuntimeEnvironment.getApplication()
    private var controller: ActivityController<MainActivity>? = null

    @Before fun firstLaunch() {
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        AuroraTheme.setMode(app, "light")
        AppContainer.of(app).replaceAuth(FakeAuthGateway())
        AppContainer.of(app).replaceGoogleAccounts(FakeGoogleAccounts())
        OfflineQuotes.install(app)
        // The test app has seen the cards (TestCoinfolioApplication); a phone that has never opened the app has not.
        app.getSharedPreferences(Onboarding.PREFS, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After fun stop() {
        controller?.pause()?.stop()?.destroy()
    }

    private fun open() {
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        idle()
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
    }

    private fun press(tag: String) {
        compose.onNodeWithTag(tag).performScrollTo().performClick()
        idle()
    }

    private fun seen() = Onboarding.of(app).seen

    @Test fun theThreeCardsComeBeforeTheSignInCard() {
        open()
        compose.onNodeWithText("1 из 3").assertExists()
        compose.onNodeWithText("Честный учёт вложений").assertExists()
        compose.onNodeWithText("Сколько вы на самом деле вложили в каждую монету — вместе с комиссиями.")
            .assertExists()
        compose.onNodeWithText("Войти через Google").assertDoesNotExist()
        compose.onNodeWithTag("onboarding.next").assertTextEquals("Далее")
        compose.onNodeWithTag("onboarding.skip").assertTextEquals("Пропустить")

        press("onboarding.next")
        compose.onNodeWithText("2 из 3").assertExists()
        compose.onNodeWithText("Как добавить сделки").assertExists()
        compose.onNodeWithText("Вручную: кнопка «Добавить» внизу экрана — монета, количество, цена и комиссия.")
            .assertExists()
        compose.onNodeWithText("Из файла: меню «Портфель» → «Импорт сделок (CSV)». " +
            "Перед импортом видно, что добавится.").assertExists()
        compose.onNodeWithText("По адресу кошелька: «Настройки» → «Биржи» → «Адреса». Только чтение, без ключей; " +
            "для сверки, в итог не входит.").assertExists()
        assertFalse("Seen only once the last card is passed", seen())

        press("onboarding.next")
        compose.onNodeWithText("3 из 3").assertExists()
        compose.onNodeWithText("Приватно").assertExists()
        compose.onNodeWithText("Подключать кошельки и биржи не обязательно. Без рекламы и продажи данных; отчёты о " +
            "сбоях и статистика — только с вашего согласия.").assertExists()
        compose.onNodeWithText("Удалить аккаунт и все данные можно в «Настройки» → «Аккаунт и синхронизация».")
            .assertExists()
        compose.onNodeWithTag("onboarding.skip").assertDoesNotExist()
        compose.onNodeWithTag("onboarding.privacy").assertTextEquals("Политика конфиденциальности")
        compose.onNodeWithTag("onboarding.next").assertTextEquals("Начать")

        press("onboarding.next")
        compose.onNodeWithText("Войти через Google").assertExists()
        compose.onNodeWithText("3 из 3").assertDoesNotExist()
        assertTrue(seen())
    }

    @Test fun skippingLeadsToTheSignInCardForGood() {
        open()
        press("onboarding.skip")
        compose.onNodeWithText("Войти через Google").assertExists()
        assertTrue(seen())

        controller?.pause()?.stop()?.destroy()
        open()
        compose.onNodeWithText("Войти через Google").assertExists()
        compose.onNodeWithText("1 из 3").assertDoesNotExist()
    }

    @Test fun theLastCardOpensThePrivacyPolicy() {
        open()
        press("onboarding.next")
        press("onboarding.next")
        press("onboarding.privacy")
        val started = shadowOf(controller!!.get()).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals("https://ant2li1440.github.io/Coinfolio/privacy.html", started.dataString)
        assertFalse("The policy is read; the cards are still there", seen())
        compose.onNodeWithText("3 из 3").assertExists()
    }

    @Test fun inEnglish() {
        AppLanguage.use(true)
        open()
        compose.onNodeWithText("1 of 3").assertExists()
        compose.onNodeWithText("Honest cost basis").assertExists()
        compose.onNodeWithTag("onboarding.next").assertTextEquals("Next")
        compose.onNodeWithTag("onboarding.skip").assertTextEquals("Skip")
        press("onboarding.next")
        compose.onNodeWithText("How to add trades").assertExists()
        press("onboarding.next")
        compose.onNodeWithText("Private").assertExists()
        compose.onNodeWithText("Send usage statistics").assertIsOff()
        compose.onNodeWithText("Only which screens are opened and at which field adding a purchase was left, with no " +
            "amounts or coins. To change: “Settings” → “Usage statistics”.").assertExists()
        compose.onNodeWithTag("onboarding.privacy").assertTextEquals("Privacy policy")
        compose.onNodeWithTag("onboarding.next").assertTextEquals("Start")
    }

    /**
     * The last card asks for usage statistics with a check box left unchecked: nothing is sent until the user checks
     * it; checked, the settings keep it at once, and unchecked again, it is turned off.
     */
    @Test fun theLastCardAsksForUsageStatisticsUnchecked() {
        val settings = AppContainer.of(app).settings
        open()
        press("onboarding.next")
        press("onboarding.next")
        val check = compose.onNodeWithText("Отправлять статистику использования")
        check.performScrollTo().assertIsOff()
        compose.onNodeWithText("Только какие экраны открываются и на каком поле брошено добавление покупки — без " +
            "сумм и монет. Изменить: «Настройки» → «Статистика использования».").assertExists()
        assertFalse(settings.usageStatsOn())

        check.performClick()
        idle()
        check.assertIsOn()
        assertTrue("Kept at once", settings.usageStatsOn())
        check.performClick()
        idle()
        check.assertIsOff()
        assertFalse(settings.usageStatsOn())
        assertEquals(listOf("keep off", "choose on", "choose off"), said())

        check.performClick()
        idle()
        press("onboarding.next")
        assertTrue(seen())
        assertTrue("Kept as chosen once the cards are passed", settings.usageStatsOn())
    }

    /** «Пропустить» passes the check box by: usage statistics stay off. */
    @Test fun skippingLeavesUsageStatisticsOff() {
        open()
        press("onboarding.skip")
        assertFalse(AppContainer.of(app).settings.usageStatsOn())
        assertEquals(listOf("keep off"), said())
    }

    /** What the statistics of the running app were told, in turn. */
    private fun said() = (AppContainer.of(app).usageStats as SaidUsageStats).said

    @Test fun theCardsAreKeptSeenOnThePhone() {
        val prefs = app.getSharedPreferences(Onboarding.PREFS, Context.MODE_PRIVATE)
        val cards = Onboarding(prefs)
        assertEquals(0, cards.card)
        cards.next()
        cards.next()
        assertEquals(2, cards.card)
        assertFalse(Onboarding(prefs).seen)
        cards.next()
        assertTrue(cards.seen)
        assertTrue("Kept on the phone", Onboarding(prefs).seen)
    }
}
