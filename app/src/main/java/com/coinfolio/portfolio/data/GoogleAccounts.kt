package com.coinfolio.portfolio.data

import android.app.Activity
import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CredentialOption
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetCredentialResponse
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException

/** What Google answered when asked for an account to sign in with. */
sealed interface GoogleAnswer {
    /** An account was chosen: Firebase signs in with its ID token. */
    data class Account(val idToken: String) : GoogleAnswer

    /** The choice was closed without an account: there is nothing to say. */
    data object Closed : GoogleAnswer

    /** Google gave no account: [reason] as Google says it. */
    data class Failed(val reason: String) : GoogleAnswer
}

/** The Google accounts on the phone, to sign in with; a fake replaces them in tests. */
interface GoogleAccounts {
    /** Asks the user to choose an account, in Google's own choice shown over [activity]. */
    suspend fun choose(activity: Activity): GoogleAnswer

    /** Signed out: Android forgets the account chosen, so the next sign-in asks again. */
    suspend fun forget()
}

/**
 * The real accounts, through Android's Credential Manager: Google's choice of the phone's accounts (a Google ID token
 * for [webClientId], the app's Firebase web client). When it offers none, Google's own sign-in, where an account can
 * also be added.
 */
class CredentialGoogleAccounts(context: Context, private val webClientId: String) : GoogleAccounts {
    private val manager = CredentialManager.create(context.applicationContext)

    override suspend fun choose(activity: Activity): GoogleAnswer = try {
        googleAnswer(ask(activity, GetGoogleIdOption.Builder().setServerClientId(webClientId)
            .setFilterByAuthorizedAccounts(false).build()))
    } catch (expected: NoCredentialException) {
        // The phone offers no Google account: Google's own sign-in, where one can be added.
        try {
            googleAnswer(ask(activity, GetSignInWithGoogleOption.Builder(webClientId).build()))
        } catch (failure: GetCredentialException) {
            failed(failure)
        }
    } catch (failure: GetCredentialException) {
        failed(failure)
    }

    override suspend fun forget() {
        try {
            manager.clearCredentialState(ClearCredentialStateRequest())
        } catch (ignored: ClearCredentialException) {
            // Nothing is chosen for the user anyway: the next sign-in shows Google's choice of accounts again.
        }
    }

    private suspend fun ask(activity: Activity, option: CredentialOption): GetCredentialResponse =
        manager.getCredential(activity, GetCredentialRequest.Builder().addCredentialOption(option).build())

    private companion object {
        /** A closed choice says nothing; anything else is said as Google says it. */
        fun failed(failure: GetCredentialException): GoogleAnswer =
            if (failure is GetCredentialCancellationException) {
                GoogleAnswer.Closed
            } else {
                GoogleAnswer.Failed(failure.errorMessage?.toString() ?: failure.type)
            }
    }
}

/**
 * The credentials a Google account chosen comes as: a Google ID token from Google's choice of the phone's accounts
 * ([GetGoogleIdOption]), and one of its own kind from Google's own sign-in ([GetSignInWithGoogleOption]).
 */
private val ACCOUNT_CREDENTIALS = setOf(
    GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL,
    GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_SIWG_CREDENTIAL,
)

/** What Google's [response] says: the ID token of the account chosen; anything else is no account to sign in with. */
internal fun googleAnswer(response: GetCredentialResponse): GoogleAnswer {
    val credential = response.credential
    if (credential !is CustomCredential || credential.type !in ACCOUNT_CREDENTIALS) {
        return GoogleAnswer.Failed(credential.type)
    }
    return try {
        GoogleAnswer.Account(GoogleIdTokenCredential.createFrom(credential.data).idToken)
    } catch (unreadable: GoogleIdTokenParsingException) {
        GoogleAnswer.Failed(unreadable.message ?: credential.type)
    }
}
