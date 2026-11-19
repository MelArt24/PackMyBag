package com.am24.packmybag.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.am24.packmybag.R
import com.am24.packmybag.ui.theme.CodaFontFamily
import com.am24.packmybag.ui.theme.PackMyBagTheme
import com.am24.packmybag.ui.theme.buttonGreen
import com.am24.packmybag.ui.theme.buttonRed
import com.am24.packmybag.ui.theme.buttonTextGreen
import com.am24.packmybag.ui.theme.buttonTextRed
import com.am24.packmybag.ui.theme.lightBlue
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs

@Composable
fun SpecificAssetScreen(
    name: String,
    symbol: String,
    category: String,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // temporary was added to remove exception
    val priceCents = findDemoAsset(symbol)?.priceUsdCents
    if (priceCents == null || priceCents <= 0) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            TextButton(onClick = onNavigateBack) {
                Text(stringResource(R.string.asset_back))
            }
            Text(
                name,
                style = MaterialTheme.typography.titleLarge
            )
            Text(stringResource(R.string.asset_data_unavailable))
        }
        return
    }
    var periodIndex by remember(symbol) { mutableIntStateOf(0) }
    val period = AssetPeriod.entries[periodIndex]
    val history = remember(priceCents, period) { demoPriceHistory(priceCents, period) }
    val moneyFormat = remember { NumberFormat.getCurrencyInstance(Locale.US) }
    val statistics = remember(priceCents, category) {
        demoAssetStatistics(category, priceCents) { moneyFormat.format(it) }
    }
    val changePercent = historyChangePercent(history)
    val positive = changePercent >= 0
    val changeColor = if (positive) Color(0xFF6ED7BD) else Color(0xFFFF8A9A)
    val changeText = String.format(Locale.US, "%+.2f%%", changePercent)
    val changeAmount = (if (positive) "+" else "−") +
        moneyFormat.format(abs(history.last() - history.first()))

    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onNavigateBack) {
                    Icon(
                        painter = painterResource(R.drawable.ic_chevron_right),
                        contentDescription = stringResource(R.string.asset_back),
                        tint = lightBlue,
                        modifier = Modifier.rotate(180f)
                    )
                }
                Text(
                    text = stringResource(R.string.asset_details),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(symbol, fontFamily = CodaFontFamily, fontSize = 32.sp)
                        Text(
                            text = name,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Box(
                        modifier = Modifier.size(56.dp)
                            .background(lightBlue.copy(alpha = 0.12f), RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(symbol.take(2), color = lightBlue, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = moneyFormat.format(history.last()),
                    fontSize = 36.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "$changeAmount ($changeText)",
                        color = changeColor,
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier
                            .background(changeColor.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                    Text(
                        text = stringResource(period.labelRes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                // Delete later
                Text(
                    text = stringResource(R.string.demo_asset_details),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(when (category) {
                        "currencies" -> R.string.group_major_currencies_description
                        "crypto" -> R.string.group_digital_assets_description
                        "metals" -> R.string.group_precious_metals_description
                        else -> R.string.price_per_share
                    }),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            PriceHistoryCard(history, period, changeColor, changeText)
            PeriodSelector(periodIndex, onSelect = { periodIndex = it })
            MetricCard(stringResource(R.string.trading_overview), statistics.trading)
            MetricCard(stringResource(R.string.asset_statistics), statistics.additional)
            Spacer(modifier = Modifier.height(8.dp))
        }
        AssetTradeBar()
    }
}

@Composable
private fun AssetTradeBar() {
    Column(
        modifier = Modifier
            .background(MaterialTheme.colorScheme.surface)
    ) {
        HorizontalDivider(color = Color(0xFF303640))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = { },
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = buttonGreen,
                    contentColor = buttonTextGreen
                )
            ) {
                Text(
                    stringResource(R.string.asset_buy),
                    fontWeight = FontWeight.SemiBold
                )
            }
            Button(
                onClick = { },
                modifier = Modifier.weight(1f).height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = buttonRed,
                    contentColor = buttonTextRed
                )
            ) {
                Text(
                    stringResource(R.string.asset_sell),
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun PriceHistoryCard(
    history: List<Double>,
    period: AssetPeriod,
    lineColor: Color,
    changeText: String,
) {
    val minPrice = history.min()
    val maxPrice = history.max()
    val padding = ((maxPrice - minPrice) * 0.15).coerceAtLeast(0.0001)
    val chartMin = minPrice - padding
    val chartMax = maxPrice + padding
    val money = remember { NumberFormat.getCurrencyInstance(Locale.US) }
    val chartDescription = stringResource(
        R.string.price_chart_description,
        stringResource(period.labelRes), money.format(history.first()),
        money.format(history.last()), changeText
    )
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1B1F26)),
        border = BorderStroke(1.dp, Color(0xFF303640))
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    stringResource(R.string.price_history),
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = "USD",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(
                    modifier = Modifier.height(200.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    listOf(chartMax, (chartMax + chartMin) / 2, chartMin).forEach {
                        Text(
                            money.format(it),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Canvas(
                    modifier = Modifier
                        .weight(1f)
                        .height(200.dp)
                        .semantics { contentDescription = chartDescription }
                ) {
                    val inset = 5.dp.toPx()
                    val graphWidth = size.width - inset * 2
                    val graphHeight = size.height - inset * 2
                    repeat(3) { index ->
                        val y = inset + graphHeight * index / 2
                        drawLine(
                            Color(0xFF303640),
                            Offset(inset, y),
                            Offset(size.width - inset, y),
                            1.dp.toPx()
                        )
                    }
                    val points = history.mapIndexed { index, value ->
                        Offset(
                            inset + graphWidth * index / history.lastIndex,
                            inset + graphHeight * (1 - (value - chartMin) / (chartMax - chartMin)).toFloat()
                        )
                    }
                    val line = Path().apply {
                        moveTo(points.first().x, points.first().y)
                        points.drop(1).forEach { lineTo(it.x, it.y) }
                    }
                    val area = Path().apply {
                        addPath(line)
                        lineTo(points.last().x, size.height)
                        lineTo(points.first().x, size.height)
                        close()
                    }
                    drawPath(area, Brush.verticalGradient(listOf(lineColor.copy(alpha = 0.22f), Color.Transparent)))
                    drawPath(line, lineColor, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
                    drawCircle(lineColor, radius = 4.dp.toPx(), center = points.last())
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                listOf(period.startLabelRes, period.middleLabelRes, R.string.chart_now).forEach {
                    Text(
                        stringResource(it),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun PeriodSelector(selectedIndex: Int, onSelect: (Int) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF1B1F26), RoundedCornerShape(16.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        AssetPeriod.entries.forEachIndexed { index, period ->
            val isSelected = selectedIndex == index
            TextButton(
                onClick = { onSelect(index) },
                modifier = Modifier.weight(1f).semantics {
                    role = Role.Tab
                    selected = isSelected
                },
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(vertical = 12.dp),
                colors = ButtonDefaults.textButtonColors(
                    containerColor = if (isSelected) lightBlue.copy(alpha = 0.16f) else Color.Transparent,
                    contentColor = if (isSelected) lightBlue else MaterialTheme.colorScheme.onSurfaceVariant
                )
            ) {
                Text(stringResource(period.labelRes))
            }
        }
    }
}

@Composable
private fun MetricCard(title: String, metrics: List<DemoAssetMetric>) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, fontFamily = CodaFontFamily, fontSize = 20.sp)
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1B1F26)),
            border = BorderStroke(1.dp, Color(0xFF303640))
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp)
            ) {
                metrics.chunked(2).forEachIndexed { index, pair ->
                    if (index > 0) HorizontalDivider(color = Color(0xFF303640))
                    Row(modifier = Modifier.padding(vertical = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        pair.forEach { metric ->
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    stringResource(metric.labelRes),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    metric.value,
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                        }
                        if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF121212)
@Composable
private fun SpecificAssetScreenPreview() {
    PackMyBagTheme {
        SpecificAssetScreen("NVIDIA", "NVDA", "stocks", onNavigateBack = { })
    }
}
