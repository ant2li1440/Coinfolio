package com.coinfolio.portfolio

import com.coinfolio.portfolio.data.AuthGateway
import com.coinfolio.portfolio.data.SignInLinkEmail
import kotlinx.coroutines.CompletableDeferred

/**
 * Firebase's sign-in, answered by the test: the unit tests never reach Firebase. Each sign-in waits for [answer], which
 * no one gives until a test does; a link is sent at once unless the test gives [sending] of its own.
 */
class FakeAuthGateway : AuthGateway {
    /** The Google ID tokens signed in with, in order. */
    val tokens = mutableListOf<String>()

    /** Firebase's answer to a sign-in, by Google or by a link. */
    var answer = CompletableDeferred<Unit>()

    /** The addresses sign-in links were sent to, in order. */
    val sent = mutableListOf<String>()

    /** Firebase's answer to sending a link. */
    var sending: CompletableDeferred<Unit> = CompletableDeferred(Unit)

    /** The address and link of each sign-in by a link, in order. */
    val linkSignIns = mutableListOf<Pair<String, String>>()

    override suspend fun signInWithGoogle(idToken: String) {
        tokens += idToken
        answer.await()
    }

    override suspend fun sendSignInLink(email: String) {
        sent += email
        sending.await()
    }

    /** A link Firebase sent starts as [LINK] does. */
    override fun isSignInLink(link: String): Boolean = link.startsWith(LINK)

    override suspend fun signInWithLink(email: String, link: String) {
        linkSignIns += email to link
        answer.await()
    }

    companion object {
        /** How a sign-in link the tests open starts. */
        const val LINK = "https://coinfolio-tests.firebaseapp.com/__/auth/links?link="
    }
}

/** The address a link was sent to, kept by the test. */
class KeptLinkEmail(override var email: String? = null) : SignInLinkEmail
