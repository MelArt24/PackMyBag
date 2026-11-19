package com.am24.packmybag.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.am24.packmybag.R
import com.am24.packmybag.ui.theme.CodaFontFamily
import com.am24.packmybag.ui.theme.PackMyBagTheme
import com.am24.packmybag.ui.theme.lightBlue
import java.text.NumberFormat
import java.util.Locale

@Composable
fun MainScreen(
    onNavigateToPortfolio: () -> Unit,
    onNavigateToAsset: (String, String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val money = remember { NumberFormat.getCurrencyInstance(Locale.US) }
    val total = demoHoldings.sumOf { it.valueCents } / 100.0
    val previous = demoHoldings.sumOf { it.valueCents / 100.0 / (1 + it.dayChangePercent / 100) }
    val change = total - previous
    val dailyAssets = demoHoldings
        .filter { it.type != PortfolioAssetType.CASH }
        .sortedByDescending { it.valueCents }
        .take(3)
    var selectedNews by rememberSaveable { mutableStateOf<Int?>(null) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    stringResource(R.string.home_greeting),
                    fontFamily = CodaFontFamily,
                    fontSize = 28.sp
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(R.string.portfolio_total),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    money.format(total),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 36.sp
                )
                Text(
                    String.format(Locale.US, "+%s today · +%.2f%%", money.format(change), change / previous * 100),
                    color = Color(0xFF87CFA5),
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    stringResource(R.string.home_demo_balance),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.home_assets_today),
                    modifier = Modifier.weight(1f),
                    fontFamily = CodaFontFamily,
                    fontSize = 20.sp
                )
                TextButton(onClick = onNavigateToPortfolio) {
                    Text(
                        stringResource(R.string.home_see_all),
                        color = lightBlue
                    )
                }
            }
            Column {
                dailyAssets.forEach { asset ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onNavigateToAsset(asset.name, asset.symbol,
                                    if (asset.type == PortfolioAssetType.STOCKS) "stocks" else "crypto")
                            }.padding(vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            Modifier
                                .size(40.dp)
                                .background(asset.type.color.copy(alpha = 0.12f), RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center) {
                                Text(
                                    asset.symbol.take(2),
                                    color = asset.type.color,
                                    style = MaterialTheme.typography.labelMedium
                                )
                        }
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                asset.name,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                asset.symbol,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            String.format(Locale.US, "%+.1f%%", asset.dayChangePercent),
                            color = if (asset.dayChangePercent >= 0) Color(0xFF87CFA5) else Color(0xFFE59A9F),
                            style = MaterialTheme.typography.titleSmall
                        )
                        Icon(
                            painterResource(R.drawable.ic_chevron_right),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    HorizontalDivider(color = Color(0xFF282D35))
                }
            }
        }
        item {
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(top = 8.dp)) {
                    Text(
                        stringResource(R.string.home_news_title),
                        fontFamily = CodaFontFamily,
                        fontSize = 22.sp
                    )
            }
        }
        items(sampleNews.indices.toList(), key = { it }) { index ->
            val article = sampleNews[index]
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { selectedNews = index }
                    .padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Box for now, photo then
                Box(
                    Modifier
                        .size(76.dp)
                        .background(article.color.copy(alpha = 0.12f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center) {
                        Icon(
                            painterResource(article.iconRes),
                            contentDescription = null,
                            tint = article.color,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                Column(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        stringResource(article.titleRes),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "${article.symbol} · Sample article",
                        style = MaterialTheme.typography.labelSmall,
                        color = article.color
                    )
                }
            }
            HorizontalDivider(color = Color(0xFF282D35))
        }
    }
    selectedNews?.let { index ->
        val article = sampleNews[index]
        AlertDialog(
            onDismissRequest = { selectedNews = null },
            title = { Text(stringResource(article.titleRes)) },
            text = { Text(stringResource(article.bodyRes)) },
            confirmButton = {
                TextButton(onClick = { selectedNews = null }) {
                    Text(
                        stringResource(R.string.home_close),
                        color = lightBlue
                    )
                }
            },
            containerColor = Color(0xFF1B1F26),
            shape = RoundedCornerShape(16.dp)
        )
    }
}

private data class SampleNews(
    val symbol: String,
    val titleRes: Int,
    val bodyRes: Int,
    val iconRes: Int,
    val color: Color,
)

// Fictional editorial examples; not real articles or claims about current events.
private val sampleNews = listOf(
    SampleNews("NVDA", R.string.home_news_nvidia, R.string.home_news_nvidia_body,
        R.drawable.ic_stocks, Color(0xFF87CFA5)),
    SampleNews("BTC", R.string.home_news_bitcoin, R.string.home_news_bitcoin_body,
        R.drawable.ic_crypto, Color(0xFFB39DFF)),
    SampleNews("AAPL", R.string.home_news_apple, R.string.home_news_apple_body,
        R.drawable.ic_stocks, Color(0xFF64CBE0))
)

@Preview(showBackground = true, backgroundColor = 0xFF121212)
@Composable
private fun MainScreenPreview() {
    PackMyBagTheme { MainScreen(onNavigateToPortfolio = { }, onNavigateToAsset = { _, _, _ -> }) }
}
