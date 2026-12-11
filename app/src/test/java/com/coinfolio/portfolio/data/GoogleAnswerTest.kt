package com.coinfolio.portfolio.data

import android.os.Bundle
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialResponse
import androidx.credentials.PasswordCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What Credential Manager's answer says to the sign-in: the ID token of the Google account chosen, whether Google's
 * choice of accounts or its own sign-in gave it; anything else is no account, said as it is.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class GoogleAnswerTest {
    /** A Google account's credential as Google gives it, of [type]. */
    private fun google(type: String) = GetCredentialResponse(
        CustomCredential(
            type,
            GoogleIdTokenCredential.Builder().setId("anna@example.com").setIdToken("the-id-token").build().data,
        ),
    )

    @Test fun anAccountFromGooglesChoiceSignsInWithItsIdToken() {
        assertEquals(
            GoogleAnswer.Account("the-id-token"),
            googleAnswer(google(GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL)),
        )
    }

    @Test fun anAccountFromGooglesOwnSignInSignsInWithItsIdTokenToo() {
        assertEquals(
            GoogleAnswer.Account("the-id-token"),
            googleAnswer(google(GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_SIWG_CREDENTIAL)),
        )
    }

    @Test fun anythingElseIsNoAccount() {
        val password = PasswordCredential("anna", "secret")
        assertEquals(GoogleAnswer.Failed(password.type), googleAnswer(GetCredentialResponse(password)))
        val other = CustomCredential("com.example.OTHER", Bundle())
        assertEquals(GoogleAnswer.Failed("com.example.OTHER"), googleAnswer(GetCredentialResponse(other)))
    }

    @Test fun aGoogleCredentialWithoutATokenIsNoAccount() {
        val empty = CustomCredential(GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL, Bundle())
        val answer = googleAnswer(GetCredentialResponse(empty))
        assertTrue("$answer", answer is GoogleAnswer.Failed)
    }
}
