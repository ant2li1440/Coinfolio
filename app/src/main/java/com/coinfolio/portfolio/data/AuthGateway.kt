package com.coinfolio.portfolio.data

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.tasks.await

/** Signs the app in to Firebase; a fake replaces it in tests. */
interface AuthGateway {
    /** Signs in with the ID token Google returned; throws with a readable message on failure. */
    suspend fun signInWithGoogle(idToken: String)
}

/** The real sign-in: Firebase Auth with a Google credential. The auth listener sees the result. */
class FirebaseAuthGateway(private val auth: () -> FirebaseAuth) : AuthGateway {
    override suspend fun signInWithGoogle(idToken: String) {
        auth().signInWithCredential(GoogleAuthProvider.getCredential(idToken, null)).await()
    }
}
