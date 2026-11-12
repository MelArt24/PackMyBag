package com.am24.packmybag.presentation

import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.am24.packmybag.R
import com.am24.packmybag.ui.theme.CodaFontFamily
import com.am24.packmybag.ui.theme.PackMyBagTheme
import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.min

@Composable
fun PortfolioScreen(
    modifier: Modifier = Modifier,
    onNavigateToAsset: (String, String, String) -> Unit,
) {
    val holdings = demoHoldings.sortedByDescending { it.valueCents }
    val totalCents = holdings.sumOf { it.valueCents }
    val allocation = holdings.groupBy { it.type }.map { (type, assets) ->
        PortfolioAllocation(type, assets.sumOf { it.valueCents })
    }.sortedByDescending { it.valueCents }
    val money = remember { NumberFormat.getCurrencyInstance(Locale.US) }
    val isPreview = LocalInspectionMode.current
    val chartReveal = remember { Animatable(if (isPreview) 1f else 0f) }

    LaunchedEffect(Unit) {
        chartReveal.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 1100, easing = FastOutSlowInEasing)
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                stringResource(R.string.portfolio_title),
                fontFamily = CodaFontFamily,
                fontSize = 30.sp
            )
        }
        item {
            AllocationChart(allocation, totalCents,
                totalLabel = money.format(BigDecimal.valueOf(totalCents, 2)),
                revealProgress = { chartReveal.value })
        }
        item {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                allocation.forEach { group ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier
                                .size(8.dp)
                                .background(group.type.color, CircleShape)
                        )
                        Text(
                            stringResource(group.type.labelRes),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            formatPortfolioShare(group.valueCents, totalCents),
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                }
                Text(
                    stringResource(R.string.portfolio_demo),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.portfolio_holdings),
                    fontFamily = CodaFontFamily,
                    fontSize = 22.sp
                )
                Text(
                    stringResource(R.string.portfolio_assets_count, holdings.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(holdings, key = { it.symbol }) { holding ->
            HoldingRow(
                holding,
                totalCents,
                money.format(BigDecimal.valueOf(holding.valueCents, 2)),
                onNavigateToAsset = onNavigateToAsset
            )
        }
    }
}

@Composable
private fun AllocationChart(
    allocation: List<PortfolioAllocation>,
    totalCents: Long,
    totalLabel: String,
    revealProgress: () -> Float,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(248.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier.size(232.dp)
        ) {
            val strokeWidth = 22.dp.toPx()
            val diameter = min(size.width, size.height) - strokeWidth
            val origin = Offset((size.width - diameter) / 2, (size.height - diameter) / 2)
            var startAngle = -90f
            val revealedAngle = 360f * revealProgress()
            allocation.forEach { group ->
                val sweep = (group.valueCents.toDouble() / totalCents * 360).toFloat()
                val visibleSweep = (revealedAngle - (startAngle + 90f) - 1.5f)
                    .coerceIn(0f, (sweep - 3f).coerceAtLeast(0f))
                if (visibleSweep > 0f)
                    drawArc(
                        color = group.type.color,
                        startAngle = startAngle + 1.5f,
                        sweepAngle = visibleSweep,
                        useCenter = false,
                        topLeft = origin,
                        size = Size(diameter, diameter),
                        style = Stroke(strokeWidth)
                    )
                startAngle += sweep
            }
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                stringResource(R.string.portfolio_total),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                totalLabel,
                fontSize = 24.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "USD",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun HoldingRow(
    holding: PortfolioHolding,
    totalCents: Long,
    valueLabel: String,
    onNavigateToAsset: (String, String, String) -> Unit,
) {
    val category = holding.type.detailsCategory
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF1B1F26), RoundedCornerShape(16.dp))
            .then(
                if (category != null) Modifier.clickable {
                    onNavigateToAsset(holding.name, holding.symbol, category)
                } else Modifier
            )
            .padding(horizontal = 16.dp, vertical = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                holding.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    holding.symbol,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    String.format(Locale.US, "%+.1f%%", holding.dayChangePercent),
                    style = MaterialTheme.typography.labelSmall,
                    color = when {
                        holding.dayChangePercent > 0 -> Color(0xFF87CFA5)
                        holding.dayChangePercent < 0 -> Color(0xFFE59A9F)
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }
        Text(
            valueLabel,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
        )
        Text(
            formatPortfolioShare(holding.valueCents, totalCents),
            modifier = Modifier.widthIn(min = 38.dp),
            textAlign = TextAlign.End,
            color = holding.type.color,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
        )
    }
}

private fun formatPortfolioShare(valueCents: Long, totalCents: Long): String =
    NumberFormat
        .getPercentInstance(Locale.US)
        .apply { maximumFractionDigits = 1 }
        .format(valueCents.toDouble() / totalCents)

internal enum class PortfolioAssetType(
    @StringRes val labelRes: Int,
    val color: Color,
    val detailsCategory: String?,
) {
    STOCKS(R.string.assets_stocks, Color(0xFF64CBE0), "stocks"),
    CASH(R.string.portfolio_us_dollars, Color(0xFF87CFA5), null),
    CRYPTO(R.string.assets_crypto, Color(0xFFB39DFF), "crypto")
}

internal data class PortfolioHolding(
    val name: String,
    val symbol: String,
    val type: PortfolioAssetType,
    val valueCents: Long,
    val dayChangePercent: Double,
)

private data class PortfolioAllocation(val type: PortfolioAssetType, val valueCents: Long)

// Position values, not unit prices. Total matches the profile's demo balance ($12,480.50).
internal val demoHoldings = listOf(
    PortfolioHolding("NVIDIA", "NVDA", PortfolioAssetType.STOCKS, 499220, 3.2),
    PortfolioHolding("US Dollar", "USD", PortfolioAssetType.CASH, 374415, 0.0),
    PortfolioHolding("Bitcoin", "BTC", PortfolioAssetType.CRYPTO, 187208, -1.4),
    PortfolioHolding("Apple", "AAPL", PortfolioAssetType.STOCKS, 124805, 0.8),
    PortfolioHolding("Dogecoin", "DOGE", PortfolioAssetType.CRYPTO, 62402, 2.1)
)

@Preview(showBackground = true, backgroundColor = 0xFF121212)
@Composable
private fun PortfolioScreenPreview() {
    PackMyBagTheme { PortfolioScreen(onNavigateToAsset = { _, _, _ -> }) }
}
