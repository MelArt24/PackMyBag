package com.am24.packmybag.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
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
object AssetsType

@Serializable
object SpecificAsset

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
        startDestination = ChooseSumToInvest,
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
            MainScreen(onNavigateToAssetsScreen = { onNavigate(Assets) })
        }
        composable<Assets> {
            AssetsScreen(
                onNavigateToMainScreen = { onNavigate(Main) },
                onNavigateToAssetsTypeScreen = { onNavigate(AssetsType) }
            )
        }
        composable<AssetsType> {
            AssetsTypeScreen(
                onNavigateToAssetsScreen = { onNavigate(Assets) },
                onNavigateToSpecificAssetScreen = { onNavigate(SpecificAsset) }
            )
        }
        composable<SpecificAsset> {
            SpecificAssetScreen(onNavigateToAssetsScreen = { onNavigate(Assets) })
        }
        composable<Portfolio> {
            PortfolioScreen(onNavigateToAssetsScreen = { onNavigate(Assets) })
        }
        composable<Milestones> {
            MilestonesScreen(onNavigateToAssetsScreen = { onNavigate(Assets) })
        }
        composable<Profile> {
            ProfileScreen(onNavigateToAssetsScreen = { onNavigate(Assets) })
        }
        composable<Settings> {
            SettingsScreen(onNavigateToAssetsScreen = { onNavigate(Assets) })
        }
    }
}
