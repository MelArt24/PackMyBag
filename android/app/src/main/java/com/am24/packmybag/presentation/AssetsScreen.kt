package com.am24.packmybag.presentation

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.am24.packmybag.R
import com.am24.packmybag.ui.theme.CodaFontFamily
import com.am24.packmybag.ui.theme.lightBlue
import com.am24.packmybag.ui.theme.lightGreen

@Composable
fun AssetsScreen(
    modifier: Modifier = Modifier,
    onNavigateToAssetsTypeScreen: (String) -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 24.dp)
    ) {
        Text(
            text = stringResource(R.string.explore_assets),
            fontFamily = CodaFontFamily,
            fontSize = 30.sp,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.explore_assets_subtitle),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(24.dp))
        AssetsButton(
            onClick = { onNavigateToAssetsTypeScreen("stocks") },
            assetsName = stringResource(R.string.assets_stocks),
            description = stringResource(R.string.assets_stocks_description),
            iconRes = R.drawable.ic_stocks,
            accentColor = lightBlue
        )
        Spacer(modifier = Modifier.height(16.dp))
        AssetsButton(
            onClick = { onNavigateToAssetsTypeScreen("currencies") },
            assetsName = stringResource(R.string.assets_currencies),
            description = stringResource(R.string.assets_currencies_description),
            iconRes = R.drawable.ic_currencies,
            accentColor = lightGreen
        )
        Spacer(modifier = Modifier.height(16.dp))
        AssetsButton(
            onClick = { onNavigateToAssetsTypeScreen("etf") },
            assetsName = stringResource(R.string.assets_etf),
            description = stringResource(R.string.assets_etf_description),
            iconRes = R.drawable.ic_etf,
            accentColor = Color(0xFFB39DFF)
        )
        Spacer(modifier = Modifier.height(16.dp))
        AssetsButton(
            onClick = { onNavigateToAssetsTypeScreen("crypto") },
            assetsName = stringResource(R.string.assets_crypto),
            description = stringResource(R.string.assets_crypto_description),
            iconRes = R.drawable.ic_crypto,
            accentColor = Color(0xFFFFAA66)
        )
        Spacer(modifier = Modifier.height(16.dp))
        AssetsButton(
            onClick = { onNavigateToAssetsTypeScreen("metals") },
            assetsName = stringResource(R.string.assets_metals),
            description = stringResource(R.string.assets_metals_description),
            iconRes = R.drawable.ic_metals,
            accentColor = Color(0xFFE8C76A)
        )
    }
}

@Composable
fun AssetsButton(
    onClick: () -> Unit,
    assetsName: String,
    description: String,
    @DrawableRes iconRes: Int,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1B1F26)),
        border = BorderStroke(1.dp, Color(0xFF303640))
    ) {
        Row(
            modifier = Modifier.padding(20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(accentColor.copy(alpha = 0.12f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(24.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = assetsName,
                    fontFamily = CodaFontFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = 20.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                painter = painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}
