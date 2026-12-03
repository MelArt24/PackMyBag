package com.am24.packmybag

import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.am24.packmybag.data.auth.AuthApi
import com.am24.packmybag.data.auth.KeystoreRefreshTokenStore
import com.am24.packmybag.data.auth.AuthRepositoryImpl
import com.am24.packmybag.data.simulation.SimulationRepositoryImpl
import com.am24.packmybag.presentation.auth.AuthViewModel
import com.am24.packmybag.presentation.simulation.SimulationViewModel
import com.am24.packmybag.navigation.PackMyBagApp
import com.am24.packmybag.ui.theme.PackMyBagTheme

class MainActivity : ComponentActivity() {
    private val api by lazy {
        AuthApi(BuildConfig.AUTH_BASE_URL, BuildConfig.DEBUG)
    }
    private val authRepository by lazy {
        AuthRepositoryImpl(
            api,
            KeystoreRefreshTokenStore(applicationContext, BuildConfig.AUTH_BASE_URL),
            SystemClock::elapsedRealtime,
        )
    }

    private val authViewModel: AuthViewModel by viewModels {
        viewModelFactory {
            initializer { AuthViewModel(authRepository) }
        }
    }
    private val simulationViewModel: SimulationViewModel by viewModels {
        viewModelFactory {
            initializer {
                SimulationViewModel(
                    authRepository.authenticatedSessionId,
                    SimulationRepositoryImpl(api.http, authRepository),
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        setContent {
            PackMyBagTheme {
                PackMyBagApp(authViewModel, simulationViewModel)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        authViewModel.resumeSession()
    }
}
