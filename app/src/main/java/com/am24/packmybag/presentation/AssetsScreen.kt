package com.am24.packmybag.presentation

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

@Composable
fun AssetsScreen(
    onNavigateToMainScreen: () -> Unit,
) {
    Column {
        Text("AssetsScreen")
        Button(onClick = onNavigateToMainScreen) {
            Text("Go to Main Screen")
        }
    }
}
