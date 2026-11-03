package com.am24.packmybag.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.am24.packmybag.presentation.AssetsScreen
import com.am24.packmybag.presentation.MainScreen
import com.am24.packmybag.presentation.PortfolioScreen
import kotlinx.serialization.Serializable

@Serializable
object Main

@Serializable
object Assets

@Serializable
object Portfolio

@Composable
fun AppNavigation(
    navController: NavHostController,
    onNavigate: (Any) -> Unit,
    modifier: Modifier = Modifier
) {
    NavHost(
        navController = navController,
        startDestination = Main,
        modifier = modifier
    ) {
        composable<Main> {
            MainScreen(onNavigateToAssetsScreen = { onNavigate(Assets) })
        }
        composable<Assets> {
            AssetsScreen(onNavigateToMainScreen = { onNavigate(Main) })
        }
        composable<Portfolio> {
            PortfolioScreen(onNavigateToAssetsScreen = { onNavigate(Assets) })
        }
    }
}
