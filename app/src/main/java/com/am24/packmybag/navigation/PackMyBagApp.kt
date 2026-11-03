package com.am24.packmybag.navigation

import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController

@Composable
fun PackMyBagApp() {

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()

    fun navigateTo(route: Any) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    Scaffold(
        bottomBar = {
            BottomNavigationBar(
                currentDestination = backStackEntry?.destination,
                onNavigate = { route -> navigateTo(route) }
            )
        }
    ) { innerPadding ->
        AppNavigation(
            navController = navController,
            onNavigate = { route -> navigateTo(route) }, //== ::navigateTo
            modifier = Modifier.padding(innerPadding)
        )
    }
}
