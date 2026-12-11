package com.coinfolio.portfolio.ui.login

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.data.AuthGateway
import com.coinfolio.portfolio.data.GoogleAccounts
import com.coinfolio.portfolio.data.GoogleAnswer
import com.coinfolio.portfolio.data.SignInLinkEmail
import com.coinfolio.portfolio.ui.UiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * [busy] while Google's choice of account is open and while Firebase signs in; [message] is shown once (as a toast,
 * in the app's language) and then cleared.
 */
data class LoginUiState(val busy: Boolean = false, val message: UiText? = null)

/**
 * The sign-in screen: asks Google for an account and turns its answer into a Firebase sign-in or a message; or sends a
 * sign-in link by email and signs in with it when it is opened.
 */
class LoginViewModel(
    private val gateway: AuthGateway,
    private val accounts: GoogleAccounts,
    private val linkEmail: SignInLinkEmail,
) : ViewModel() {
    private val mutable = MutableStateFlow(LoginUiState())
    val state: StateFlow<LoginUiState> = mutable.asStateFlow()

    /**
     * The Google button was pressed: Google's choice of account opens over [activity], and the account chosen signs
     * in. The answer comes here, kept while the screen is made again; a second press while busy is ignored.
     */
    fun signIn(activity: Activity) {
        if (mutable.value.busy) return
        mutable.update { it.copy(busy = true) }
        viewModelScope.launch {
            val answer = try {
                accounts.choose(activity)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                GoogleAnswer.Failed(failure.localizedMessage.toString())
            }
            when (answer) {
                is GoogleAnswer.Account -> signInWith(answer.idToken)
                GoogleAnswer.Closed -> mutable.update { it.copy(busy = false) }
                is GoogleAnswer.Failed -> {
                    val message = UiText.Resource(R.string.google_sign_in_failed, listOf(UiText.Made(answer.reason)))
                    mutable.update { LoginUiState(busy = false, message = message) }
                }
            }
        }
    }

    /** Google returned an account with this ID token: Firebase signs in with it. */
    fun onGoogleAccount(idToken: String) {
        if (mutable.value.busy) return
        mutable.update { it.copy(busy = true) }
        viewModelScope.launch { signInWith(idToken) }
    }

    /** Signed out: Android forgets the Google account chosen, so the next sign-in asks for one again. */
    fun signedOut() {
        viewModelScope.launch { accounts.forget() }
    }

    /** The address the last sign-in link was sent to, for the form to start from; null when no link is waiting. */
    val emailWaiting: String? get() = linkEmail.email

    /**
     * Sends a sign-in link to the address [typed] (spaces around it dropped), kept for the link to sign in with:
     * [answer] gets null once it is sent, or what is wrong. An address that cannot be one is said wrong at once.
     */
    fun sendLink(typed: String, answer: (UiText?) -> Unit) {
        val email = typed.trim()
        if (!looksLikeEmail(email)) {
            answer(UiText.Resource(R.string.email_invalid))
            return
        }
        // Kept before it is sent: the link signs in even if the app is closed before Firebase answers.
        linkEmail.email = email
        viewModelScope.launch {
            val wrong = try {
                gateway.sendSignInLink(email)
                null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                UiText.Resource(R.string.email_link_not_sent, listOf(UiText.Made(failure.localizedMessage.toString())))
            }
            answer(wrong)
        }
    }

    /** Whether [link], opened in the app, is a sign-in link Firebase sent. */
    fun isSignInLink(link: String): Boolean = gateway.isSignInLink(link)

    /**
     * A sign-in [link] was opened: it signs in with the address kept when it was sent. False when none is kept (the
     * link was asked for on another phone): the address is then asked for, and [signInWithLink] signs in with it.
     */
    fun openLink(link: String): Boolean {
        val email = linkEmail.email ?: return false
        signInWithLink(email, link)
        return true
    }

    /**
     * Signs in with the sign-in [link] sent to the address [typed]: null once it has started (its outcome is the
     * screen's [state]), or what is wrong with the address. The address kept for links is forgotten once it signs in.
     */
    fun signInWithLink(typed: String, link: String): UiText? {
        val email = typed.trim()
        if (!looksLikeEmail(email)) return UiText.Resource(R.string.email_invalid)
        if (!mutable.value.busy) {
            mutable.update { it.copy(busy = true) }
            viewModelScope.launch {
                if (signInBy { gateway.signInWithLink(email, link) }) linkEmail.email = null
            }
        }
        return null
    }

    private suspend fun signInWith(idToken: String) {
        signInBy { gateway.signInWithGoogle(idToken) }
    }

    /** Signs in by [signIn]: true once signed in, else what Firebase said is the message; busy until it answers. */
    private suspend fun signInBy(signIn: suspend () -> Unit): Boolean = try {
        signIn()
        mutable.update { it.copy(busy = false) }
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        // What Firebase says, as it says it.
        val said = UiText.Made(failure.localizedMessage.toString())
        val message = UiText.Resource(R.string.sign_in_error, listOf(said))
        mutable.update { LoginUiState(busy = false, message = message) }
        false
    }

    fun messageShown() {
        mutable.update { it.copy(message = null) }
    }

    companion object {
        @JvmStatic fun factory(
            gateway: AuthGateway,
            accounts: GoogleAccounts,
            linkEmail: SignInLinkEmail,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                LoginViewModel(gateway, accounts, linkEmail) as T
        }

        /** Something, «@», something with a dot in it, no spaces: whether it can be an address (Firebase checks it). */
        private val EMAIL = Regex("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")

        @JvmStatic fun looksLikeEmail(text: String): Boolean = EMAIL.matches(text)
    }
}
