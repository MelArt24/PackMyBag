package com.am24.packmybag.navigation

import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController

@Composable
fun PackMyBagApp() {

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    val showBottomBar = currentDestination != null &&
        !currentDestination.hasRoute<SignIn>() &&
        !currentDestination.hasRoute<Registration>() &&
        !currentDestination.hasRoute<ChooseSumToInvest>()

    fun navigateTo(route: Any) {
        navController.navigate(route) {
            popUpTo<Main> {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                BottomNavigationBar(
                    currentDestination = currentDestination,
                    onNavigate = { route -> navigateTo(route) }
                )
            }
        }
    ) { innerPadding ->
        AppNavigation(
            navController = navController,
            onNavigate = { route -> navigateTo(route) }, //== ::navigateTo
            modifier = Modifier.padding(innerPadding)
        )
    }
}
