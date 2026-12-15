package com.coinfolio.portfolio

import com.coinfolio.portfolio.data.AccountDeletion
import com.coinfolio.portfolio.data.AccountGateway
import com.coinfolio.portfolio.data.CloudEraser
import com.coinfolio.portfolio.data.CloudTree
import com.coinfolio.portfolio.data.Deletion
import com.coinfolio.portfolio.data.SignInAgainException
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Deleting the account: the cloud, then the user, then the phone, each only once the one before has succeeded. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AccountDeletionTest {
    /** What was done, in order: «erase u», «delete user», «wipe». */
    private val steps = mutableListOf<String>()

    /** A signed-in [uid] that last signed in at [lastSignIn]; deleting it throws [refusal], when given. */
    private inner class Gateway(
        private val uid: String? = "u",
        private val lastSignIn: Long? = NOW - 60_000,
        private val refusal: Exception? = null,
    ) : AccountGateway {
        override fun uid() = uid
        override fun lastSignIn() = lastSignIn
        override suspend fun deleteUser() {
            refusal?.let { throw it }
            steps += "delete user"
        }
    }

    /** A cloud that erases (says so in [steps]), or fails reading with [failure]. */
    private inner class Tree(private val failure: Exception? = null) : CloudTree {
        override suspend fun ids(path: String): List<String> {
            failure?.let { throw it }
            return emptyList()
        }
        override suspend fun delete(paths: List<String>) {
            steps += "erase"
        }
    }

    private fun deletion(gateway: AccountGateway = Gateway(), tree: CloudTree = Tree()) =
        AccountDeletion(gateway, CloudEraser(tree), { steps += "wipe" }, { NOW })

    @Before fun russian() = AppLanguage.use(false)

    @Test fun aFreshSignInDeletesTheCloudThenTheUserThenThePhone() {
        val result = runBlocking { deletion().delete() }

        assertEquals(Deletion.Done, result)
        assertEquals(listOf("erase", "delete user", "wipe"), steps)
    }

    @Test fun anOldSignInDeletesNothing() {
        val gateway = Gateway(lastSignIn = NOW - FOUR_MINUTES - 1)

        assertTrue(deletion(gateway).signInTooOld())
        assertEquals(Deletion.SignInAgain(cloudErased = false), runBlocking { deletion(gateway).delete() })
        assertEquals(emptyList<String>(), steps)
    }

    @Test fun aSignInFourMinutesAgoIsStillFresh() {
        assertFalse(deletion(Gateway(lastSignIn = NOW - FOUR_MINUTES)).signInTooOld())
    }

    @Test fun anUnknownSignInTimeDeletesNothing() {
        val gateway = Gateway(lastSignIn = null)

        assertTrue(deletion(gateway).signInTooOld())
        assertEquals(Deletion.SignInAgain(cloudErased = false), runBlocking { deletion(gateway).delete() })
        assertEquals(emptyList<String>(), steps)
    }

    @Test fun noOneSignedInDeletesNothing() {
        assertEquals(Deletion.NotSignedIn, runBlocking { deletion(Gateway(uid = null)).delete() })
        assertEquals(emptyList<String>(), steps)
    }

    @Test fun aCloudThatFailsKeepsTheUserAndThePhone() {
        val result = runBlocking { deletion(tree = Tree(IOException("нет сети"))).delete() }

        assertEquals(
            Deletion.Failed("Не удалось удалить данные из облака (нет сети). Проверьте связь и попробуйте ещё раз."),
            result,
        )
        assertEquals(emptyList<String>(), steps)
    }

    @Test fun firebaseAskingForAFreshSignInKeepsThePhone() {
        val result = runBlocking { deletion(Gateway(refusal = SignInAgainException())).delete() }

        assertEquals(Deletion.SignInAgain(cloudErased = true), result)
        assertEquals(listOf("erase"), steps)
    }

    @Test fun aUserThatIsNotDeletedKeepsThePhone() {
        val result = runBlocking { deletion(Gateway(refusal = IOException("сбой"))).delete() }

        assertEquals(
            Deletion.Failed("Данные из облака удалены, но сам аккаунт удалить не удалось (сбой). Попробуйте ещё раз."),
            result,
        )
        assertEquals(listOf("erase"), steps)
    }

    @Test fun failuresAreSaidInEnglish() {
        AppLanguage.use(true)
        val result = runBlocking { deletion(tree = Tree(IOException("offline"))).delete() }

        assertEquals(
            Deletion.Failed("Could not delete the data in the cloud (offline). Check the connection and try again."),
            result,
        )
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
        const val FOUR_MINUTES = 4 * 60 * 1000L
    }
}
