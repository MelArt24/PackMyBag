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
import com.am24.packmybag.presentation.auth.AuthViewModel
import com.am24.packmybag.navigation.PackMyBagApp
import com.am24.packmybag.ui.theme.PackMyBagTheme

class MainActivity : ComponentActivity() {
    private val auth: AuthViewModel by viewModels {
        viewModelFactory {
            initializer {
                AuthViewModel(
                    AuthRepositoryImpl(
                        AuthApi(BuildConfig.AUTH_BASE_URL, BuildConfig.DEBUG),
                        KeystoreRefreshTokenStore(applicationContext, BuildConfig.AUTH_BASE_URL),
                        SystemClock::elapsedRealtime,
                    )
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        setContent {
            PackMyBagTheme {
                PackMyBagApp(auth)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        auth.resumeSession()
    }
}