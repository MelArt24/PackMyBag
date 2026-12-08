package com.am24.packmybag

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.am24.packmybag.data.simulation.SimulationRepositoryImpl
import com.am24.packmybag.data.history.HistoricalDataApi
import com.am24.packmybag.data.portfolio.PortfolioApi
import com.am24.packmybag.data.trading.TradingApi
import com.am24.packmybag.presentation.TradingViewModel
import com.am24.packmybag.presentation.PortfolioViewModel
import com.am24.packmybag.presentation.auth.AuthViewModel
import com.am24.packmybag.presentation.simulation.SimulationViewModel
import com.am24.packmybag.presentation.simulation.SimulationStatus
import com.am24.packmybag.navigation.PackMyBagApp
import com.am24.packmybag.ui.theme.PackMyBagTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val dependencies get() = application as PackMyBagApplication
    private val authRepository get() = dependencies.authRepository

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
                    SimulationRepositoryImpl(dependencies.api.http, authRepository),
                )
            }
        }
    }
    private val portfolioViewModel: PortfolioViewModel by viewModels {
        viewModelFactory {
            initializer {
                PortfolioViewModel(
                    simulationViewModel,
                    PortfolioApi(dependencies.api.http, authRepository),
                    HistoricalDataApi(dependencies.api.http, authRepository),
                )
            }
        }
    }
    private val tradingViewModel: TradingViewModel by viewModels {
        viewModelFactory {
            initializer {
                TradingViewModel(
                    simulationViewModel,
                    dependencies.marketQuotes.state,
                    TradingApi(dependencies.api.http, authRepository),
                    portfolioViewModel.investments,
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            simulationViewModel.state.collect { state ->
                dependencies.setMarketSession(state?.takeIf { it.status is SimulationStatus.Active }?.sessionId)
            }
        }
        setContent {
            PackMyBagTheme {
                PackMyBagApp(
                    authViewModel, simulationViewModel, tradingViewModel, portfolioViewModel.investments,
                    dependencies.assetCatalog, dependencies.marketQuotes.state,
                )
            }
        }
    }

    override fun onDestroy() {
        if (isFinishing) dependencies.setMarketSession(null)
        super.onDestroy()
    }

    override fun onStart() {
        super.onStart()
        authViewModel.resumeSession()
    }
}
