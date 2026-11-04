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
fun AssetsTypeScreen(
    onNavigateToAssetsScreen: () -> Unit,
    onNavigateToSpecificAssetScreen: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("AssetsTypeScreen")
        Button(onClick = onNavigateToSpecificAssetScreen) {
            Text("Go to Specific Asset Screen")
        }
        Button(onClick = onNavigateToAssetsScreen) {
            Text("Go to Assets Screen")
        }
    }
}
