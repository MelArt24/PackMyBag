package com.am24.packmybag.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.am24.packmybag.domain.SessionStatus
import com.am24.packmybag.presentation.auth.AuthUiState
import com.am24.packmybag.presentation.auth.AuthViewModel
import com.am24.packmybag.presentation.auth.RegistrationScreen
import com.am24.packmybag.presentation.auth.SignInScreen
import com.am24.packmybag.presentation.elements.DollarLoadingIndicator

@Composable
internal fun PackMyBagApp(auth: AuthViewModel) {
    val session by auth.session.collectAsStateWithLifecycle()
    val ui by auth.ui.collectAsStateWithLifecycle()
    when (session) {
        SessionStatus.Checking -> Box(
            Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            DollarLoadingIndicator()
        }
        SessionStatus.SignedOut -> AuthNavigation(auth, ui)
        SessionStatus.SignedIn -> SignedInNavigation(ui, auth::signOut)
    }
    if (ui.busy) {
        Dialog(
            onDismissRequest = {},
            properties = DialogProperties(
                dismissOnBackPress = false,
                dismissOnClickOutside = false
            )
        ) {
            DollarLoadingIndicator()
        }
    }
}

@Composable
private fun AuthNavigation(
    auth: AuthViewModel,
    authState: AuthUiState
) {
    val navController = rememberNavController()
    val ui by rememberUpdatedState(authState)
    Scaffold { padding ->
        NavHost(
            navController,
            startDestination = SignIn,
            modifier = Modifier.padding(padding)
        ) {
            composable<SignIn> {
                SignInScreen(
                    authState = ui,
                    onSignIn = auth::signIn,
                    onNavigateToRegistrationScreen = {
                        auth.clearFeedback()
                        navController.navigate(Registration)
                    },
                )
            }
            composable<Registration> {
                LaunchedEffect(ui.registrationComplete) {
                    if (ui.registrationComplete) navController.popBackStack()
                }
                BackHandler {
                    if (!ui.busy) {
                        auth.clearFeedback()
                        navController.popBackStack()
                    }
                }
                RegistrationScreen(
                    authState = ui,
                    onSignUp = auth::register,
                    onNavigateToSignInScreen = {
                        auth.clearFeedback()
                        navController.popBackStack()
                    },
                )
            }
        }
    }
}

@Composable
private fun SignedInNavigation(
    authState: AuthUiState,
    onSignOut: () -> Unit
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination

    fun navigateTo(route: Any) {
        navController.navigate(route) {
            popUpTo<Main> { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    Scaffold(
        bottomBar = {
            if (destination != null && !destination.hasRoute<ChooseSumToInvest>()) {
                BottomNavigationBar(destination, onNavigate = ::navigateTo)
            }
        }
    ) { padding ->
        AppNavigation(
            navController,
            ::navigateTo,
            authState,
            onSignOut,
            Modifier.padding(padding)
        )
    }
}
