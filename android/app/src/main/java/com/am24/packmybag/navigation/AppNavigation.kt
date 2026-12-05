package com.am24.packmybag.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavHostController
import androidx.navigation.toRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.am24.packmybag.domain.AssetCatalogRepository
import com.am24.packmybag.domain.MarketQuotesState
import com.am24.packmybag.presentation.AssetCatalogViewModel
import com.am24.packmybag.presentation.AssetCategory
import com.am24.packmybag.presentation.AssetDetailsViewModel
import com.am24.packmybag.presentation.AssetsScreen
import com.am24.packmybag.presentation.AssetsTypeScreen
import com.am24.packmybag.presentation.SpecificAssetScreen
import com.am24.packmybag.presentation.MainScreen
import com.am24.packmybag.presentation.MilestonesScreen
import com.am24.packmybag.presentation.PortfolioScreen
import com.am24.packmybag.presentation.ProfileScreen
import com.am24.packmybag.presentation.SettingsScreen
import com.am24.packmybag.presentation.TradingViewModel
import com.am24.packmybag.presentation.auth.AuthUiState
import java.util.UUID
import java.math.BigDecimal
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable

@Serializable
object Main

@Serializable
object Assets

@Serializable
data class AssetsType(val category: String, val search: String = "")

@Serializable
data class SpecificAsset(val id: String)

@Serializable
object Portfolio

@Serializable
object Registration

@Serializable
object SignIn

@Serializable
object Milestones

@Serializable
object Profile

@Serializable
object Settings

@Composable
internal fun AppNavigation(
    navController: NavHostController,
    sessionId: String,
    session: StateFlow<String?>,
    catalog: AssetCatalogRepository,
    quotes: StateFlow<MarketQuotesState>,
    trading: TradingViewModel,
    cashBalance: BigDecimal,
    onNavigate: (Any) -> Unit,
    authState: AuthUiState,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val profileAuthState by rememberUpdatedState(authState)
    val currentCashBalance by rememberUpdatedState(cashBalance)

    NavHost(
        navController = navController,
        startDestination = Main,
        modifier = modifier,
    ) {
        composable<Main> {
            MainScreen(
                onNavigateToPortfolio = { onNavigate(Portfolio) },
                onNavigateToAsset = { _, symbol, category ->
                    navController.navigate(AssetsType(category, search = symbol))
                }
            )
        }
        composable<Assets> {
            AssetsScreen(
                onNavigateToAssetsTypeScreen = { category ->
                    navController.navigate(AssetsType(category))
                }
            )
        }
        composable<AssetsType> { backStackEntry ->
            val route = backStackEntry.toRoute<AssetsType>()
            val category = AssetCategory.entries.first { it.name.equals(route.category, ignoreCase = true) }
            val model = viewModel<AssetCatalogViewModel>(factory = viewModelFactory {
                initializer { AssetCatalogViewModel(sessionId, session, category.code, route.search, catalog, quotes) }
            })
            val state by model.state.collectAsStateWithLifecycle()
            val search by model.search.collectAsStateWithLifecycle()
            AssetsTypeScreen(
                category = category,
                state = state,
                search = search,
                onSearch = model::updateSearch,
                onRetry = model::retry,
                onNavigateToAssetsScreen = { navController.popBackStack() },
                onNavigateToSpecificAssetScreen = { id -> navController.navigate(SpecificAsset(id.toString())) }
            )
        }
        composable<SpecificAsset> { backStackEntry ->
            val route = backStackEntry.toRoute<SpecificAsset>()
            val model = viewModel<AssetDetailsViewModel>(factory = viewModelFactory {
                initializer { AssetDetailsViewModel(sessionId, session, UUID.fromString(route.id), catalog, quotes) }
            })
            val state by model.state.collectAsStateWithLifecycle()
            val trade by trading.state.collectAsStateWithLifecycle()
            SpecificAssetScreen(
                state = state,
                assetId = route.id,
                cashBalance = currentCashBalance,
                trade = trade?.takeIf { it.sessionId == sessionId },
                onSubmitTrade = { asset, side, quantity -> trading.submit(sessionId, asset, side, quantity) },
                onRetryTrade = { trading.retry(sessionId) },
                onDismissTrade = { trading.dismiss(sessionId, it) },
                onRetry = model::retry,
                onNavigateBack = { navController.popBackStack() }
            )
        }
        composable<Portfolio> {
            PortfolioScreen(
                onNavigateToAsset = { _, symbol, category ->
                    navController.navigate(AssetsType(category, search = symbol))
                }
            )
        }
        composable<Milestones> {
            MilestonesScreen()
        }
        composable<Profile> {
            ProfileScreen(
                onNavigateToSettings = { navController.navigate(Settings) },
                onExit = onSignOut,
                authState = profileAuthState,
            )
        }
        composable<Settings> {
            SettingsScreen(onNavigateBack = { navController.popBackStack() })
        }
    }
}
