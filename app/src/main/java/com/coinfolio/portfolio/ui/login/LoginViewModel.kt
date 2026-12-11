package com.coinfolio.portfolio.ui.login

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.data.AuthGateway
import com.coinfolio.portfolio.data.GoogleAccounts
import com.coinfolio.portfolio.data.GoogleAnswer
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

/** The sign-in screen: asks Google for an account and turns its answer into a Firebase sign-in or a message. */
class LoginViewModel(private val gateway: AuthGateway, private val accounts: GoogleAccounts) : ViewModel() {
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

    private suspend fun signInWith(idToken: String) {
        try {
            gateway.signInWithGoogle(idToken)
            mutable.update { it.copy(busy = false) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            // What Firebase says, as it says it.
            val said = UiText.Made(failure.localizedMessage.toString())
            val message = UiText.Resource(R.string.sign_in_error, listOf(said))
            mutable.update { LoginUiState(busy = false, message = message) }
        }
    }

    fun messageShown() {
        mutable.update { it.copy(message = null) }
    }

    companion object {
        @JvmStatic fun factory(gateway: AuthGateway, accounts: GoogleAccounts): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    LoginViewModel(gateway, accounts) as T
            }
    }
}
