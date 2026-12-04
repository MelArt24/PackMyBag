package com.am24.packmybag.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.PaddingValues
import com.am24.packmybag.R
import com.am24.packmybag.ui.theme.CodaFontFamily
import com.am24.packmybag.ui.theme.lightBlue
import com.am24.packmybag.presentation.elements.DollarLoadingIndicator
import java.util.UUID

@Composable
internal fun AssetsTypeScreen(
    category: AssetCategory,
    state: AssetListState,
    search: String,
    onSearch: (String) -> Unit,
    onRetry: () -> Unit,
    onNavigateToAssetsScreen: () -> Unit,
    onNavigateToSpecificAssetScreen: (UUID) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(
                    onClick = onNavigateToAssetsScreen,
                    contentPadding = PaddingValues(end = 12.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = lightBlue)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_chevron_right),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp).rotate(180f)
                    )
                    Text(stringResource(R.string.all_assets))
                }
                Text(stringResource(category.titleRes), fontFamily = CodaFontFamily, fontSize = 30.sp)
                OutlinedTextField(
                    value = search,
                    onValueChange = onSearch,
                    label = { Text(stringResource(R.string.asset_search)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        when (val assets = state.assets) {
            AssetLoad.Loading -> item {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    DollarLoadingIndicator()
                }
            }
            is AssetLoad.Failed -> item { AssetLoadError(assets.problem, onRetry) }
            is AssetLoad.Ready -> {
                if (assets.value.isEmpty()) {
                    item { Text(stringResource(R.string.asset_catalog_empty)) }
                } else {
                    if (!state.synchronized) {
                        item {
                            Text(
                                stringResource(R.string.asset_quotes_not_live),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    items(assets.value, key = { it.asset.id.toString() }) { asset ->
                        AssetPreviewRow(asset, category.accent, onNavigateToSpecificAssetScreen)
                    }
                }
            }
        }
    }
}

@Composable
private fun AssetPreviewRow(
    row: QuotedAsset,
    accent: Color,
    onMoreClick: (UUID) -> Unit,
) {
    val asset = row.asset
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1B1F26)),
        border = BorderStroke(1.dp, Color(0xFF303640))
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(40.dp).background(accent.copy(alpha = 0.12f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(asset.ticker.take(2), style = MaterialTheme.typography.labelMedium, color = accent)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(asset.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    stringResource(R.string.asset_listing, asset.ticker, asset.marketCode),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                row.quote?.priceUsd?.let {
                    Text(formatUsd(it), style = MaterialTheme.typography.titleSmall)
                }
                row.quote?.dayChangePct?.let {
                    Text(formatChange(it), color = changeColor(it), style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    stringResource(row.quoteLabel),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(
                onClick = { onMoreClick(asset.id) },
                contentPadding = PaddingValues(horizontal = 8.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = accent)
            ) {
                Text(stringResource(R.string.asset_more))
                Icon(painterResource(R.drawable.ic_chevron_right), null, modifier = Modifier.size(16.dp))
            }
        }
    }
}

internal enum class AssetCategory(val code: String, val titleRes: Int, val accent: Color) {
    Stocks("STOCK", R.string.assets_stocks, lightBlue),
    Currencies("CURRENCY", R.string.assets_currencies, Color(0xFF6ED7BD)),
    Etf("ETF", R.string.assets_etf, Color(0xFFB39DFF)),
    Crypto("CRYPTO", R.string.assets_crypto, Color(0xFFFFAA66)),
    Metals("METAL", R.string.assets_metals, Color(0xFFE8C76A)),
}
