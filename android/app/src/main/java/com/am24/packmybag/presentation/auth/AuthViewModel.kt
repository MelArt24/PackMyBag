package com.am24.packmybag.presentation.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.am24.packmybag.domain.AuthException
import com.am24.packmybag.domain.AuthProblem
import com.am24.packmybag.domain.AuthRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class AuthUiState(
    val busy: Boolean = false,
    val problem: AuthProblem? = null,
    val registrationComplete: Boolean = false,
)

internal class AuthViewModel(
    private val repository: AuthRepository
) : ViewModel() {
    val session = repository.session
    private val state = MutableStateFlow(AuthUiState())
    val ui = state.asStateFlow()

    fun resumeSession() {
        if (state.value.busy) return
        viewModelScope.launch {
            try {
                repository.resumeSession()
            } catch (failure: AuthException) {
                if (!state.value.busy) state.value = AuthUiState(problem = failure.problem)
            }
        }
    }

    fun register(nickname: String, email: String, password: String) = submit {
        requireInput(nickname.trim(' ').isNotEmpty(), AuthProblem.InvalidNickname)
        validateCredentials(email, password)
        repository.register(nickname, email, password)
        AuthUiState(registrationComplete = true)
    }

    fun signIn(email: String, password: String) = submit {
        validateCredentials(email, password)
        repository.signIn(email, password)
        AuthUiState()
    }

    fun signOut() = submit {
        repository.signOut()
        AuthUiState()
    }

    fun clearFeedback() {
        if (!state.value.busy) state.value = AuthUiState()
    }

    private fun submit(action: suspend () -> AuthUiState) {
        if (state.value.busy) return
        state.value = AuthUiState(busy = true)
        viewModelScope.launch {
            state.value = try {
                action()
            } catch (failure: AuthException) {
                AuthUiState(problem = failure.problem)
            }
        }
    }

    private fun validateCredentials(email: String, password: String) {
        requireInput(email.isNotBlank(), AuthProblem.InvalidEmail)
        requireInput(password.codePointCount(0, password.length) in 8..128, AuthProblem.InvalidPassword)
    }

    private fun requireInput(valid: Boolean, problem: AuthProblem) {
        if (!valid) throw AuthException(problem)
    }
}
