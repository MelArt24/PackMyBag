package com.am24.packmybag.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.toRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.am24.packmybag.presentation.AssetsScreen
import com.am24.packmybag.presentation.AssetsTypeScreen
import com.am24.packmybag.presentation.SpecificAssetScreen
import com.am24.packmybag.presentation.ChooseSumToInvestScreen
import com.am24.packmybag.presentation.MainScreen
import com.am24.packmybag.presentation.MilestonesScreen
import com.am24.packmybag.presentation.PortfolioScreen
import com.am24.packmybag.presentation.ProfileScreen
import com.am24.packmybag.presentation.RegistrationScreen
import com.am24.packmybag.presentation.SettingsScreen
import com.am24.packmybag.presentation.SignInScreen
import kotlinx.serialization.Serializable

@Serializable
object Main

@Serializable
object Assets

@Serializable
data class AssetsType(val category: String)

@Serializable
data class SpecificAsset(val name: String, val symbol: String, val category: String)

@Serializable
object Portfolio

@Serializable
object Registration

@Serializable
object SignIn

@Serializable
object ChooseSumToInvest

@Serializable
object Milestones

@Serializable
object Profile

@Serializable
object Settings

@Composable
fun AppNavigation(
    navController: NavHostController,
    onNavigate: (Any) -> Unit,
    modifier: Modifier = Modifier
) {
    NavHost(
        navController = navController,
        // startDestination = SignIn,
        startDestination = Main,
        modifier = modifier,
    ) {
        composable<Registration> {
            RegistrationScreen(
                onNavigateToSignInScreen = { navController.navigate(SignIn) },
                modifier = modifier,
                onSignUp = {
                    navController.navigate(Main) {
                        popUpTo<Registration> { inclusive = true }
                        launchSingleTop = true
                    }
                }
            )
        }
        composable<SignIn> {
            SignInScreen(
                onSignIn = {
                    navController.navigate(Main) {
                        popUpTo<SignIn> { inclusive = true }
                        launchSingleTop = true
                    }
                },
                onNavigateToRegistrationScreen = { navController.navigate(Registration) }
            )
        }
        composable<ChooseSumToInvest> {
            ChooseSumToInvestScreen()
        }
        composable<Main> {
            MainScreen(
                onNavigateToPortfolio = { onNavigate(Portfolio) },
                onNavigateToAsset = { name, symbol, category ->
                    navController.navigate(SpecificAsset(name, symbol, category))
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
            AssetsTypeScreen(
                category = route.category,
                onNavigateToAssetsScreen = { navController.popBackStack() },
                onNavigateToSpecificAssetScreen = { name, symbol ->
                    navController.navigate(SpecificAsset(name, symbol, route.category))
                }
            )
        }
        composable<SpecificAsset> { backStackEntry ->
            val route = backStackEntry.toRoute<SpecificAsset>()
            SpecificAssetScreen(
                name = route.name,
                symbol = route.symbol,
                category = route.category,
                onNavigateBack = { navController.popBackStack() }
            )
        }
        composable<Portfolio> {
            PortfolioScreen(
                onNavigateToAsset = { name, symbol, category ->
                    navController.navigate(SpecificAsset(name, symbol, category))
                }
            )
        }
        composable<Milestones> {
            MilestonesScreen()
        }
        composable<Profile> {
            ProfileScreen(
                onNavigateToSettings = { navController.navigate(Settings) },
                onExit = {
                    navController.navigate(SignIn) {
                        popUpTo(navController.graph.id) { inclusive = true }
                        launchSingleTop = true
                    }
                }
            )
        }
        composable<Settings> {
            SettingsScreen(onNavigateBack = { navController.popBackStack() })
        }
    }
}
