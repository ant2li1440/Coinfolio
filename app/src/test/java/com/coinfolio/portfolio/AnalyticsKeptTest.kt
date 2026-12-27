package com.coinfolio.portfolio

import android.os.Bundle
import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import com.coinfolio.portfolio.ui.analytics.AnalyticsTabs
import com.coinfolio.portfolio.ui.analytics.AnalyticsViewModel
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.RETURNS_DEEP_STUBS
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/**
 * What is chosen on «Аналитика» (the tab open, the order of the coins, the months shown) when the screen is made
 * again, as when the phone is turned: the real MainActivity is saved, destroyed and made from what it saved, and
 * the account comes in through the real account switch. The same account finds its choices; another account, and
 * another portfolio of the account, start over.
 *
 * Firebase is the test's: who is signed in is what the test says, and the cloud store stays off the network.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class AnalyticsKeptTest {
    private val auth = mock(FirebaseAuth::class.java)
    private var signed: FirebaseUser? = null
    private lateinit var auths: MockedStatic<FirebaseAuth>
    private lateinit var stores: MockedStatic<FirebaseFirestore>
    private var controller: ActivityController<MainActivity>? = null

    @Before fun start() {
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        AuroraTheme.setMode(app, "light")
        OfflineQuotes.install(app)
        `when`(auth.currentUser).thenAnswer { signed }
        auths = mockStatic(FirebaseAuth::class.java)
        auths.`when`<FirebaseAuth> { FirebaseAuth.getInstance() }.thenReturn(auth)
        val store = mock(FirebaseFirestore::class.java, RETURNS_DEEP_STUBS)
        stores = mockStatic(FirebaseFirestore::class.java)
        stores.`when`<FirebaseFirestore> { FirebaseFirestore.getInstance() }.thenReturn(store)
    }

    @After fun stop() {
        controller?.pause()?.stop()?.destroy()
        stores.close()
        auths.close()
    }

    private fun user(uid: String): FirebaseUser = mock(FirebaseUser::class.java).also { `when`(it.uid).thenReturn(uid) }

    /** The screen made (from [state], if it was saved), and then told who is signed in, as Firebase tells it. */
    private fun open(state: Bundle?): MainActivity {
        val made = Robolectric.buildActivity(MainActivity::class.java)
        controller = if (state == null) made.setup() else made.setup(state)
        val activity = controller!!.get()
        activity.authListener.onAuthStateChanged(auth)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("The account is in", signed?.uid, activity.account.activeUid)
        return activity
    }

    private fun model(activity: MainActivity) = ViewModelProvider(activity)[AnalyticsViewModel::class.java]

    /** The choices made on [activity]'s «Аналитика». */
    private fun choose(activity: MainActivity) {
        with(model(activity)) {
            tab = AnalyticsTabs.COINS
            sort = 2
            sortAscending = true
            investedMode = true
            monthsShown = MONTHS
            monthsBack = BACK
        }
    }

    /** What [activity] saves as it is destroyed. */
    private fun closed(activity: MainActivity): Bundle {
        assertTrue(activity === controller!!.get())
        val state = Bundle()
        controller!!.saveInstanceState(state)
        controller!!.pause().stop().destroy()
        controller = null
        return state
    }

    @Test fun theSameAccountsScreenMadeAgainKeepsWhatWasChosen() {
        signed = user("a")
        val first = open(null)
        choose(first)
        val state = closed(first)
        val again = model(open(state))
        assertNotSame("Another screen's", model(first), again)
        assertEquals(AnalyticsTabs.COINS, again.tab)
        assertEquals(2, again.sort)
        assertTrue(again.sortAscending)
        assertTrue(again.investedMode)
        assertEquals(MONTHS to BACK, again.monthsShown to again.monthsBack)
        assertNull("Its figures are counted anew", again.data)
    }

    @Test fun anotherAccountOnTheScreenMadeAgainStartsOver() {
        signed = user("a")
        val first = open(null)
        choose(first)
        val state = closed(first)
        signed = user("b")
        val again = model(open(state))
        assertEquals(AnalyticsTabs.OVERVIEW, again.tab)
        assertEquals(0, again.sort)
        assertEquals(false, again.sortAscending)
        assertEquals(false, again.investedMode)
        assertEquals(LAST_YEAR to 0, again.monthsShown to again.monthsBack)
    }

    @Test fun anotherPortfolioOfTheAccountStartsOver() {
        signed = user("a")
        val activity = open(null)
        choose(activity)
        activity.switcher.openBook("second")
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("second", activity.account.activeBook)
        assertEquals(AnalyticsTabs.OVERVIEW, model(activity).tab)
        assertEquals(0, model(activity).sort)
    }

    private companion object {
        const val MONTHS = 18
        const val BACK = 4
        const val LAST_YEAR = 12
    }
}
