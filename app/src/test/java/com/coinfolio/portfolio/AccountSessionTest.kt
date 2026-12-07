package com.coinfolio.portfolio

import androidx.activity.ComponentActivity
import com.coinfolio.portfolio.data.CloudRepository
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Callbacks of an earlier account, an earlier session of the same account or a closed screen are told apart. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AccountSessionTest {
    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private var signed: FirebaseUser? = user("a")
    private val account = AccountSession(controller.get()) { signed }

    private fun user(uid: String): FirebaseUser = mock(FirebaseUser::class.java).also { `when`(it.uid).thenReturn(uid) }

    @Before fun open() {
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        account.activeUid = "a"
        account.repository = CloudRepository("a") // constructor only: no listeners, no writes
    }

    @Test fun theOpenSignedInAccountIsTheSameAccount() {
        assertTrue(account.sameAccount("a"))
        assertFalse("Another UID", account.sameAccount("b"))
        assertFalse(account.sameAccount(null))
        signed = user("b")
        assertFalse("Firebase now has another user", account.sameAccount("a"))
        signed = null
        assertFalse("Signed out", account.sameAccount("a"))
    }

    @Test fun aNewSessionOfTheSameAccountEndsTheEarlierOne() {
        val earlier = account.session()
        val generation = account.accountGeneration
        assertTrue(earlier.asBoolean)
        assertEquals(generation + 1, account.next())
        assertFalse("A → B → A: the first session's callbacks are ignored", earlier.asBoolean)
        assertFalse(account.sameSession("a", generation))
        assertTrue(account.session().asBoolean)
    }

    @Test fun aClosedLedgerOrAClosedScreenIsNotTheSameAccount() {
        account.close()
        assertNull(account.repository)
        assertNull(account.ledger)
        assertFalse("Without an open ledger", account.sameAccount("a"))
        account.repository = CloudRepository("a")
        controller.pause().stop().destroy()
        assertFalse("The screen is gone", account.sameAccount("a"))
    }

    /** Work of the open session that waits for ever, as a slow exchange or disk would. */
    private fun waiting(): Job = account.scope().launch { awaitCancellation() }

    @Test fun aNewSessionCancelsTheWorkOfTheEarlierOne() {
        val earlier = account.scope()
        assertSame("One scope for the whole session", earlier, account.scope())
        val work = waiting()
        account.next()
        assertTrue("The earlier session's work is cancelled", work.isCancelled)
        assertFalse(earlier.isActive)
        assertNotSame(earlier, account.scope())
        assertTrue("The new session's work runs", waiting().isActive)
    }

    @Test fun closingTheAccountCancelsItsWork() {
        val work = waiting()
        account.close()
        assertTrue(work.isCancelled)
    }

    @Test fun theSessionsWorkEndsWithTheScreen() {
        val work = waiting()
        controller.pause().stop().destroy()
        assertTrue(work.isCancelled)
    }

    @Test fun localCachesAreKeptPerPortfolio() {
        assertEquals("a", account.storeKey("a"))
        account.activeBook = "book-2"
        assertEquals("a/book-2", account.storeKey("a"))
        assertNull(account.storeKey(null))
    }
}
