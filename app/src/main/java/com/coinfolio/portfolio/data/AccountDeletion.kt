package com.coinfolio.portfolio.data

import android.app.ActivityManager
import android.content.Context
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.domain.UserTexts
import com.google.firebase.FirebaseException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.firestore.FirebaseFirestore
import java.io.IOException
import java.util.function.Consumer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/** What deleting the account needs from Firebase Authentication. */
interface AccountGateway {
    /** The signed-in user's id, or null when no one is signed in. */
    fun uid(): String?

    /** When the signed-in user last signed in, in milliseconds since 1970; null when unknown. */
    fun lastSignIn(): Long?

    /**
     * Deletes the signed-in user; throws [SignInAgainException] when Firebase wants a recent sign-in first, and
     * [IOException] when it refuses for another reason.
     */
    suspend fun deleteUser()
}

/** Firebase deletes a user only shortly after a sign-in: the user signs in again, then deletes. */
class SignInAgainException(cause: Throwable? = null) : Exception(cause)

/** [AccountGateway] over Firebase Authentication. */
class FirebaseAccountGateway(private val auth: () -> FirebaseAuth) : AccountGateway {
    override fun uid(): String? = auth().currentUser?.uid

    override fun lastSignIn(): Long? = auth().currentUser?.metadata?.lastSignInTimestamp

    override suspend fun deleteUser() {
        val user = auth().currentUser ?: return
        try {
            user.delete().await()
        } catch (e: FirebaseAuthRecentLoginRequiredException) {
            throw SignInAgainException(e)
        } catch (e: FirebaseException) {
            throw IOException(e.localizedMessage, e)
        }
    }
}

/** What deleting the account came to. */
sealed interface Deletion {
    /** All gone; the phone is being wiped and the app closes. */
    data object Done : Deletion

    /** Firebase wants a recent sign-in: nothing was deleted, or the cloud only (see [cloudErased]). */
    data class SignInAgain(val cloudErased: Boolean) : Deletion

    /** No one is signed in: nothing to delete. */
    data object NotSignedIn : Deletion

    /** A step failed with [message]; the steps after it were not taken. */
    data class Failed(val message: String) : Deletion
}

/** Firebase asks for a sign-in within five minutes before a delete; the cloud is erased in what is left of it. */
private const val FRESH_SIGN_IN_MS = 4 * 60 * 1000L

/**
 * Deletes the signed-in account and all its data: first everything it keeps in the cloud ([CloudEraser]), then the
 * user in Firebase Authentication, then everything the app keeps on this phone ([wipePhone]: Android clears the
 * app's data and closes it). Each step is taken only once the one before has succeeded.
 */
class AccountDeletion(
    private val gateway: AccountGateway,
    private val eraser: CloudEraser,
    private val wipePhone: () -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** True when Firebase would refuse to delete the user now: the last sign-in is too old or unknown. */
    fun signInTooOld(): Boolean {
        val last = gateway.lastSignIn() ?: return true
        return now() - last > FRESH_SIGN_IN_MS
    }

    suspend fun delete(): Deletion {
        val uid = gateway.uid()
        return when {
            uid == null -> Deletion.NotSignedIn
            signInTooOld() -> Deletion.SignInAgain(cloudErased = false)
            else -> step(R.string.delete_cloud_failed) { eraser.erase(uid) } ?: removeUser()
        }
    }

    /** Once the cloud is erased: deletes the user, then wipes the phone. */
    private suspend fun removeUser(): Deletion {
        val failed = try {
            step(R.string.delete_user_failed) { gateway.deleteUser() }
        } catch (ignored: SignInAgainException) {
            Deletion.SignInAgain(cloudErased = true)
        }
        return failed ?: Deletion.Done.also { wipePhone() }
    }

    /** [delete] in [scope], with what it came to passed to [done] on the scope's thread. */
    fun deleteIn(scope: CoroutineScope, done: Consumer<Deletion>): Job = scope.launch { done.accept(delete()) }

    /** Runs [action]: null once it succeeds, or [Deletion.Failed] with the text [failed] and the reason. */
    private suspend fun step(failed: Int, action: suspend () -> Unit): Deletion? = try {
        action()
        null
    } catch (e: IOException) {
        Deletion.Failed(UserTexts.get(failed, e.localizedMessage ?: e.javaClass.simpleName))
    }

    companion object {
        /** The app's deletion: Firebase, and Android clearing the app's data on this phone. */
        fun live(context: Context): AccountDeletion {
            val app = context.applicationContext
            return AccountDeletion(
                FirebaseAccountGateway { FirebaseAuth.getInstance() },
                CloudEraser(FirestoreTree { FirebaseFirestore.getInstance() }),
                { app.getSystemService(ActivityManager::class.java).clearApplicationUserData() },
            )
        }
    }
}
