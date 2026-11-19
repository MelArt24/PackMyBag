package com.am24.packmybag.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Locale

@Composable
fun AssetsTypeScreen(
    category: String,
    onNavigateToAssetsScreen: () -> Unit,
    onNavigateToSpecificAssetScreen: (String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val catalog = assetCatalogs.getValue(category)

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(
            start = 24.dp,
            end = 24.dp,
            top = 8.dp,
            bottom = 24.dp
        ),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        item {
            Column {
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
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = stringResource(catalog.titleRes),
                    fontFamily = CodaFontFamily,
                    fontSize = 30.sp,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.browse_asset_groups),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.demo_prices),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
            }
        }
        items(catalog.groups, key = { it.titleRes }) { group ->
            AssetGroupCard(group, onNavigateToSpecificAssetScreen)
        }
    }
}

@Composable
private fun AssetGroupCard(
    group: AssetGroup,
    onMoreClick: (String, String) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1B1F26)),
        border = BorderStroke(1.dp, Color(0xFF303640))
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
            Row(
                modifier = Modifier.padding(vertical = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 4.dp, height = 28.dp)
                        .background(group.accentColor, RoundedCornerShape(2.dp))
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(group.titleRes),
                        fontFamily = CodaFontFamily,
                        fontSize = 20.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(group.descriptionRes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            group.assets.forEach { asset ->
                HorizontalDivider(color = Color(0xFF303640))
                AssetPreviewRow(asset, group.accentColor, onMoreClick)
            }
        }
    }
}

@Composable
private fun AssetPreviewRow(
    asset: AssetPreview,
    accentColor: Color,
    onMoreClick: (String, String) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .background(accentColor.copy(alpha = 0.12f), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = asset.symbol.take(2),
                style = MaterialTheme.typography.labelMedium,
                color = accentColor
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = asset.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = asset.symbol,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        asset.priceUsdCents?.let { cents ->
            Text(
                text = NumberFormat.getCurrencyInstance(Locale.US)
                    .format(BigDecimal.valueOf(cents, 2)),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false
            )
        }
        TextButton(
            onClick = { onMoreClick(asset.name, asset.symbol) },
            contentPadding = PaddingValues(horizontal = 8.dp),
            colors = ButtonDefaults.textButtonColors(contentColor = accentColor)
        ) {
            Text(stringResource(R.string.asset_more))
            Icon(
                painter = painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

// Static catalog examples until asset data is supplied by the backend.
internal data class AssetPreview(
    val name: String,
    val symbol: String,
    // Invented USD prices for the UI preview, stored as whole cents.
    val priceUsdCents: Long? = null,
)

private data class AssetGroup(
    val titleRes: Int,
    val descriptionRes: Int,
    val accentColor: Color,
    val assets: List<AssetPreview>,
)

private data class AssetCatalog(val titleRes: Int, val groups: List<AssetGroup>)

internal fun findDemoAsset(symbol: String): AssetPreview? = assetCatalogs.values
    .asSequence()
    .flatMap { it.groups.asSequence() }
    .flatMap { it.assets.asSequence() }
    .firstOrNull { it.symbol == symbol }

private val assetCatalogs = mapOf(
    "stocks" to AssetCatalog(R.string.assets_stocks,
        listOf(
            AssetGroup(
                R.string.group_energy,
                R.string.group_energy_description,
                Color(0xFFFFAA66),
                listOf(
                    AssetPreview("ExxonMobil", "XOM", 12050),
                    AssetPreview("Chevron", "CVX", 15520),
                    AssetPreview("ConocoPhillips", "COP", 11075)
                )
            ),
            AssetGroup(
                R.string.group_materials,
                R.string.group_materials_description,
                Color(0xFFD6BC8A),
                listOf(
                    AssetPreview("Linde", "LIN", 45030),
                    AssetPreview("Sherwin-Williams", "SHW", 34080),
                    AssetPreview("Freeport-McMoRan", "FCX", 4250)
                )
            ),
            AssetGroup(
                R.string.group_industrials,
                R.string.group_industrials_description,
                Color(0xFF9FB4CC),
                listOf(
                    AssetPreview("Caterpillar", "CAT", 36540),
                    AssetPreview("GE Aerospace", "GE", 19060),
                    AssetPreview("RTX", "RTX", 12590)
                )
            ),
            AssetGroup(
                R.string.group_consumer_discretionary,
                R.string.group_consumer_discretionary_description,
                Color(0xFFFF99BB),
                listOf(
                    AssetPreview("Amazon", "AMZN", 20525),
                    AssetPreview("Tesla", "TSLA", 28050),
                    AssetPreview("Home Depot", "HD", 39015)
                )
            ),
            AssetGroup(
                R.string.group_consumer_staples,
                R.string.group_consumer_staples_description,
                Color(0xFFB9D986),
                listOf(
                    AssetPreview("Procter & Gamble", "PG", 17040),
                    AssetPreview("Coca-Cola", "KO", 6480),
                    AssetPreview("PepsiCo", "PEP", 16530)
                )
            ),
            AssetGroup(
                R.string.group_healthcare,
                R.string.group_healthcare_description,
                Color(0xFF6ED7BD),
                listOf(
                    AssetPreview("Johnson & Johnson", "JNJ", 15570),
                    AssetPreview("Pfizer", "PFE", 2845),
                    AssetPreview("Eli Lilly", "LLY", 82060)
                )
            ),
            AssetGroup(
                R.string.group_financials,
                R.string.group_financials_description,
                Color(0xFF82B1FF),
                listOf(
                    AssetPreview("JPMorgan Chase", "JPM", 24580),
                    AssetPreview("Bank of America", "BAC", 4635),
                    AssetPreview("Visa", "V", 31025)
                )
            ),
            AssetGroup(
                R.string.group_technology,
                R.string.group_technology_description,
                lightBlue,
                listOf(
                    AssetPreview("NVIDIA", "NVDA", 14580),
                    AssetPreview("Apple", "AAPL", 23050),
                    AssetPreview("Microsoft", "MSFT", 42570)
                )
            ),
            AssetGroup(
                R.string.group_communication_services,
                R.string.group_communication_services_description,
                Color(0xFFB39DFF),
                listOf(
                    AssetPreview("Alphabet", "GOOGL", 18540),
                    AssetPreview("Meta Platforms", "META", 61030),
                    AssetPreview("Netflix", "NFLX", 9520)
                )
            ),
            AssetGroup(
                R.string.group_utilities,
                R.string.group_utilities_description,
                Color(0xFFE8D76A),
                listOf(
                    AssetPreview("NextEra Energy", "NEE", 7540),
                    AssetPreview("Duke Energy", "DUK", 11260),
                    AssetPreview("Southern Company", "SO", 8950)
                )
            ),
            AssetGroup(
                R.string.group_real_estate,
                R.string.group_real_estate_description,
                Color(0xFFE2A88D),
                listOf(
                    AssetPreview("Prologis", "PLD", 12080),
                    AssetPreview("American Tower", "AMT", 20540),
                    AssetPreview("Realty Income", "O", 5630)
                )
            )
        )
    ),
    "currencies" to AssetCatalog(R.string.assets_currencies,
        listOf(
            AssetGroup(R.string.group_major_currencies, R.string.group_major_currencies_description, Color(0xFF6ED7BD),
                listOf(
                    AssetPreview("Euro", "EUR", 108),
                    AssetPreview("British Pound", "GBP", 127),
                    AssetPreview("Canadian Dollar", "CAD", 74)
                ))
        )
    ),
    "etf" to AssetCatalog(R.string.assets_etf,
        listOf(
            AssetGroup(R.string.group_index_funds, R.string.group_index_funds_description, Color(0xFFB39DFF),
                listOf(
                    AssetPreview("Vanguard S&P 500", "VOO", 52050),
                    AssetPreview("Invesco QQQ", "QQQ", 48525)
                ))
        )
    ),
    "crypto" to AssetCatalog(R.string.assets_crypto,
        listOf(
            AssetGroup(R.string.group_digital_assets, R.string.group_digital_assets_description, Color(0xFFFFAA66),
                listOf(
                    AssetPreview("Bitcoin", "BTC", 9250050),
                    AssetPreview("Ethereum", "ETH", 325075),
                    AssetPreview("Solana", "SOL", 18540),
                    AssetPreview("Dogecoin", "DOGE", 18)
                ))
        )
    ),
    "metals" to AssetCatalog(R.string.assets_metals,
        listOf(
            AssetGroup(R.string.group_precious_metals, R.string.group_precious_metals_description, Color(0xFFE8C76A),
                listOf(
                    AssetPreview("Gold", "XAU", 265050),
                    AssetPreview("Silver", "XAG", 3125),
                    AssetPreview("Platinum", "XPT", 97580)
                ))
        )
    )
)
