package com.am24.packmybag

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.am24.packmybag.navigation.PackMyBagApp
import com.am24.packmybag.ui.theme.PackMyBagTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        setContent {
            PackMyBagTheme {
                PackMyBagApp()
            }
        }
    }
}


@Preview(showBackground = true)
@Composable
fun Preview() {
    PackMyBagTheme {
        PackMyBagApp()
    }
}