package com.coinfolio.portfolio.data

import com.google.firebase.auth.ActionCodeSettings
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.tasks.await

/** Signs the app in to Firebase; a fake replaces it in tests. */
interface AuthGateway {
    /** Signs in with the ID token Google returned; throws with a readable message on failure. */
    suspend fun signInWithGoogle(idToken: String)

    /** Sends [email] a link that signs in when opened on this phone; throws with a readable message on failure. */
    suspend fun sendSignInLink(email: String)

    /** Whether [link], opened in the app, is a sign-in link Firebase sent. */
    fun isSignInLink(link: String): Boolean

    /** Signs in with the sign-in [link] sent to [email]; throws with a readable message on failure. */
    suspend fun signInWithLink(email: String, link: String)
}

/**
 * Where a sign-in link sent by email leads: the Firebase project's own Hosting [host], from which Android opens the app
 * named [packageName] (the manifest says the app opens that host's links).
 */
data class SignInLinkAddress(val host: String, val packageName: String)

/**
 * The link's settings: it is opened by the app itself, from the project's Hosting domain (Firebase Dynamic Links are
 * shut down). Not installed from Google Play when the app is missing: the link is meant for the phone that asked
 * for it.
 */
fun signInLinkSettings(address: SignInLinkAddress): ActionCodeSettings = ActionCodeSettings.newBuilder()
    .setUrl("https://${address.host}")
    .setHandleCodeInApp(true)
    .setAndroidPackageName(address.packageName, false, null)
    .setLinkDomain(address.host)
    .build()

/** The real sign-in: Firebase Auth with a Google credential or an email link. The auth listener sees the result. */
class FirebaseAuthGateway(private val auth: () -> FirebaseAuth, private val links: SignInLinkAddress) : AuthGateway {
    override suspend fun signInWithGoogle(idToken: String) {
        auth().signInWithCredential(GoogleAuthProvider.getCredential(idToken, null)).await()
    }

    override suspend fun sendSignInLink(email: String) {
        auth().sendSignInLinkToEmail(email, signInLinkSettings(links)).await()
    }

    override fun isSignInLink(link: String): Boolean = auth().isSignInWithEmailLink(link)

    override suspend fun signInWithLink(email: String, link: String) {
        auth().signInWithEmailLink(email, link).await()
    }
}
