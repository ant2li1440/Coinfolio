package com.coinfolio.portfolio

import android.app.Activity
import com.coinfolio.portfolio.data.GoogleAccounts
import com.coinfolio.portfolio.data.GoogleAnswer
import kotlinx.coroutines.CompletableDeferred

/**
 * Google's accounts as a test has them: it records where the choice was shown and answers [answer] at once, or
 * whatever [later] completes with when a test holds the choice open.
 */
class FakeGoogleAccounts(var answer: GoogleAnswer = GoogleAnswer.Account("token")) : GoogleAccounts {
    /** Set to hold the choice open until the test answers through it. */
    var later: CompletableDeferred<GoogleAnswer>? = null

    /** Set to have the choice fail as nothing Google answers would. */
    var thrown: Exception? = null

    /** The activities the choice of account was shown over, the first first. */
    val shownOver = mutableListOf<Activity>()

    /** How many times Android was told to forget the account chosen. */
    var forgotten = 0
        private set

    override suspend fun choose(activity: Activity): GoogleAnswer {
        shownOver += activity
        thrown?.let { throw it }
        return later?.await() ?: answer
    }

    override suspend fun forget() {
        forgotten++
    }
}
