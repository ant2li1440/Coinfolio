package com.coinfolio.portfolio.ui.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.coinfolio.portfolio.data.AuthGateway
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** [busy] while Firebase signs in; [message] is shown once (as a toast) and then cleared. */
data class LoginUiState(val busy: Boolean = false, val message: String? = null)

/** The sign-in screen: turns Google's answer into a Firebase sign-in or a message. */
class LoginViewModel(private val gateway: AuthGateway) : ViewModel() {
    private val mutable = MutableStateFlow(LoginUiState())
    val state: StateFlow<LoginUiState> = mutable.asStateFlow()

    /** Google returned an account with this ID token (null when it gave none). */
    fun onGoogleAccount(idToken: String?) {
        if (idToken == null) {
            mutable.update { it.copy(message = "Google не вернул токен входа.") }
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
                mutable.update { LoginUiState(busy = false, message = "Ошибка входа: " + failure.localizedMessage) }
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
        @JvmStatic fun failureMessage(statusCode: Int): String =
            if (statusCode == DEVELOPER_ERROR) {
                "Настройка Google-входа не завершена: проверьте SHA-1 в Firebase и обновите google-services.json."
            } else {
                "Не удалось войти через Google (код $statusCode)."
            }

        private const val DEVELOPER_ERROR = 10

        @JvmStatic fun factory(gateway: AuthGateway): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = LoginViewModel(gateway) as T
            }
    }
}
