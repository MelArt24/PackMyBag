package com.am24.packmybag.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

@Composable
fun AssetsScreen(
    onNavigateToMainScreen: () -> Unit,
    onNavigateToAssetsTypeScreen: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("AssetsScreen")
        Button(onClick = onNavigateToAssetsTypeScreen) {
            Text("Go to Assets Type Screen")
        }
        Button(onClick = onNavigateToMainScreen) {
            Text("Go to Main Screen")
        }
    }
}
