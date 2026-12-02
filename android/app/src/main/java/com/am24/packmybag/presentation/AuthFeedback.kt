package com.am24.packmybag.presentation

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.am24.packmybag.R
import com.am24.packmybag.domain.AuthProblem
import com.am24.packmybag.presentation.auth.AuthUiState

@Composable
internal fun AuthFeedback(
    state: AuthUiState,
    showRegistrationSuccess: Boolean = false
) {
    state.problem?.let { problem ->
        val message = when (problem) {
            AuthProblem.InvalidEmail -> R.string.auth_invalid_email
            AuthProblem.InvalidPassword -> R.string.auth_invalid_password
            AuthProblem.InvalidNickname -> R.string.auth_invalid_nickname
            AuthProblem.InvalidRequest -> R.string.auth_invalid_request
            AuthProblem.InvalidCredentials -> R.string.auth_invalid_credentials
            AuthProblem.EmailTaken -> R.string.auth_email_taken
            AuthProblem.RateLimited -> R.string.auth_rate_limited
            AuthProblem.Connection -> R.string.auth_connection_error
            AuthProblem.Service -> R.string.auth_service_error
            AuthProblem.SessionExpired -> R.string.auth_session_expired
            AuthProblem.Storage -> R.string.auth_storage_error
            AuthProblem.Configuration -> R.string.auth_configuration_error
        }
        Text(
            stringResource(message),
            color = MaterialTheme.colorScheme.error
        )
    }
    if (showRegistrationSuccess && state.registrationComplete) {
        Text(stringResource(R.string.auth_registered))
    }
}
