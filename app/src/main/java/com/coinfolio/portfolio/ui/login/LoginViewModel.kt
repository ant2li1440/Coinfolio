package com.coinfolio.portfolio.ui.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.data.AuthGateway
import com.coinfolio.portfolio.ui.UiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** [busy] while Firebase signs in; [message] is shown once (as a toast, in the app's language) and then cleared. */
data class LoginUiState(val busy: Boolean = false, val message: UiText? = null)

/** The sign-in screen: turns Google's answer into a Firebase sign-in or a message. */
class LoginViewModel(private val gateway: AuthGateway) : ViewModel() {
    private val mutable = MutableStateFlow(LoginUiState())
    val state: StateFlow<LoginUiState> = mutable.asStateFlow()

    /** Google returned an account with this ID token (null when it gave none). */
    fun onGoogleAccount(idToken: String?) {
        if (idToken == null) {
            mutable.update { it.copy(message = UiText.Resource(R.string.google_returned_no_token)) }
            return
        }
        if (mutable.value.busy) return
        mutable.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                gateway.signInWithGoogle(idToken)
                mutable.update { it.copy(busy = false) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                // What Firebase says, as it says it: in English, its Russian fragments the dictionary knows.
                val said = UiText.Made(failure.localizedMessage.toString())
                val message = UiText.Resource(R.string.sign_in_error, listOf(said))
                mutable.update { LoginUiState(busy = false, message = message) }
            }
        }
    }

    /** Google sign-in failed with this status code (ApiException). */
    fun onGoogleFailure(statusCode: Int) {
        mutable.update { it.copy(message = failureMessage(statusCode)) }
    }

    fun messageShown() {
        mutable.update { it.copy(message = null) }
    }

    companion object {
        /** Status 10 (DEVELOPER_ERROR) means the app's SHA-1 or google-services.json is not set up. */
        @JvmStatic fun failureMessage(statusCode: Int): UiText =
            if (statusCode == DEVELOPER_ERROR) {
                UiText.Resource(R.string.google_setup_incomplete)
            } else {
                UiText.Resource(R.string.google_sign_in_failed, listOf(statusCode))
            }

        private const val DEVELOPER_ERROR = 10

        @JvmStatic fun factory(gateway: AuthGateway): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = LoginViewModel(gateway) as T
            }
    }
}
