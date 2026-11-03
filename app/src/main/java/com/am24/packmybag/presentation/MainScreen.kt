package com.am24.packmybag.presentation

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

@Composable
fun MainScreen(
    onNavigateToAssetsScreen: () -> Unit,
) {
    Column {
        Text("MainScreen")
        Button(onClick = onNavigateToAssetsScreen) {
            Text("Go to Assets Screen")
        }
    }
}
