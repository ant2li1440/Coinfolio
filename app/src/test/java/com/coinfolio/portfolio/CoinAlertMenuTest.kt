package com.coinfolio.portfolio

import android.os.Looper
import com.google.firebase.FirebaseApp
import org.junit.After
import org.junit.Assert.assertEquals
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
import org.robolectric.shadows.ShadowDialog

/**
 * In the app a coin's «Операция» menu ends with «Уведомить о цене», which opens the coin's alert form, and «Отметить
 * стейкинг», which opens the form of a mark on the coin.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CoinAlertMenuTest {
    private lateinit var controller: ActivityController<MainActivity>

    @Before fun start() {
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        OfflineQuotes.install(app)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    }

    @After fun stop() {
        controller.get().dialogs().dismissAll()
        controller.pause().stop().destroy()
    }

    @Test fun theCoinsMenuOpensItsAlertForm() {
        val activity = controller.get()
        activity.pages.coinPage().showOperationMenu("bitcoin")
        shadowOf(Looper.getMainLooper()).idle()
        val menu = ShadowDialog.getLatestDialog()
        val items = UiDialogs.items(menu)
        assertEquals(listOf(R.string.alert_on_price, R.string.own_stake_add).map { Texts.get(activity, it) },
            items.drop(5))

        assertTrue(UiDialogs.choose(menu, items.size - 2))
        shadowOf(Looper.getMainLooper()).idle()

        val symbol = activity.records.asset("bitcoin").symbol
        val form = ShadowDialog.getLatestDialog()
        assertEquals(Texts.get(activity, R.string.alert_on_coin, symbol), UiDialogs.title(form))
    }
}
