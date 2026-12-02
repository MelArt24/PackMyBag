package com.am24.packmybag.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.am24.packmybag.R
import com.am24.packmybag.presentation.auth.AuthUiState
import com.am24.packmybag.ui.theme.CodaFontFamily
import com.am24.packmybag.ui.theme.PackMyBagTheme
import com.am24.packmybag.ui.theme.lightBlue
import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Locale

@Composable
internal fun ProfileScreen(
    onNavigateToSettings: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
    authState: AuthUiState = AuthUiState(),
) {
    val money = remember { NumberFormat.getCurrencyInstance(Locale.US) }
    val account = demoProfile

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .background(
                        Color(0xFF202B33),
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_profile_avatar),
                    contentDescription = null,
                    tint = lightBlue,
                    modifier = Modifier.size(36.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    account.nickname,
                    fontFamily = CodaFontFamily,
                    fontSize = 26.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    account.email,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Column(
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(16.dp)
                        .semantics {
                        progressBarRangeInfo = ProgressBarRangeInfo(
                            account.levelProgressPercent / 100f, 0f..1f
                        )
                    }
                ) {
                    val radius = 24.dp.toPx()
                    val start = Offset(radius, size.height / 2)
                    val end = Offset(size.width - radius, size.height / 2)
                    drawLine(Color(0xFF343C46), start, end,
                        strokeWidth = size.height, cap = StrokeCap.Round)
                    drawLine(lightBlue, start,
                        Offset(start.x + (end.x - start.x) * account.levelProgressPercent / 100f, start.y),
                        strokeWidth = size.height, cap = StrokeCap.Round)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    LevelCircle(account.level, true)
                    LevelCircle(account.level + 1, false)
                }
            }
            Text(
                text = stringResource(R.string.profile_progress, account.levelProgressPercent, account.level + 1),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .background(Color(0xFF232B33), RoundedCornerShape(50))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                stringResource(R.string.profile_total_assets),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                money.format(BigDecimal.valueOf(account.history.last().valueCents, 2)),
                fontSize = 36.sp, fontWeight = FontWeight.SemiBold
            )
        }
        AccountHistoryChart(account.history)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(
                onClick = onNavigateToSettings,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, Color(0xFF3A4653)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)
            ) {
                Icon(painterResource(R.drawable.ic_profile_settings), contentDescription = null)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.profile_settings))
            }
            TextButton(
                onClick = onExit,
                enabled = !authState.busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFE59A9F))
            ) {
                Text(stringResource(R.string.profile_exit))
            }
            AuthFeedback(authState)
        }
    }
}

@Composable
private fun LevelCircle(level: Int, current: Boolean) {
    Box(
        modifier = Modifier.size(48.dp)
            .background(if (current) Color(0xFF17343C) else Color(0xFF20252C), CircleShape)
            .border(1.5.dp, if (current) lightBlue else Color(0xFF66717D), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            level.toString(),
            fontWeight = FontWeight.SemiBold,
            color = if (current) lightBlue else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ProfileCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, Color(0xFF303640)),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1B1F26))
    ) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
    }
}

@Composable
private fun AccountHistoryChart(history: List<AccountSnapshot>) {
    val money = remember { NumberFormat.getCurrencyInstance(Locale.US) }
    val low = history.minOf { it.valueCents }.toDouble()
    val high = history.maxOf { it.valueCents }.toDouble()
    val margin = ((high - low) * 0.15).coerceAtLeast(1.0)
    val minValue = low - margin
    val maxValue = high + margin
    val chartDescription = stringResource(
        R.string.profile_chart_description,
        history.first().date, history.last().date,
        money.format(BigDecimal.valueOf(history.last().valueCents, 2))
    )
    ProfileCard {
        Text(stringResource(
            R.string.profile_history),
            fontFamily = CodaFontFamily,
            fontSize = 20.sp
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(modifier = Modifier.height(180.dp), verticalArrangement = Arrangement.SpaceBetween) {
                listOf(maxValue, (minValue + maxValue) / 2, minValue).forEach {
                    Text(money.format(it / 100), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Canvas(modifier = Modifier.weight(1f).height(180.dp).semantics { contentDescription = chartDescription }) {
                val inset = 5.dp.toPx()
                val graphHeight = size.height - inset * 2
                val graphWidth = size.width - inset * 2
                repeat(3) { index ->
                    val y = inset + graphHeight * index / 2
                    drawLine(Color(0xFF303640), Offset(inset, y), Offset(size.width - inset, y), 1.dp.toPx())
                }
                val duration = history.last().dayOffset - history.first().dayOffset
                val points = history.map {
                    Offset(
                        inset + graphWidth * (it.dayOffset - history.first().dayOffset) / duration,
                        inset + graphHeight * (1 - (it.valueCents - minValue) / (maxValue - minValue)).toFloat()
                    )
                }
                val line = Path().apply {
                    moveTo(points.first().x, points.first().y)
                    points.drop(1).forEach { lineTo(it.x, it.y) }
                }
                val fill = Path().apply {
                    addPath(line)
                    lineTo(points.last().x, size.height)
                    lineTo(points.first().x, size.height)
                    close()
                }
                drawPath(fill, Brush.verticalGradient(listOf(lightBlue.copy(alpha = 0.18f), Color.Transparent)))
                drawPath(line, lightBlue, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
                drawCircle(lightBlue, 4.dp.toPx(), points.last())
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(history.first().date, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(history.last().date, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}



private data class AccountSnapshot(
    val date: String,
    val dayOffset: Int,
    val valueCents: Long
)

private data class DemoProfile(
    val nickname: String,
    val email: String,
    val level: Int,
    val levelProgressPercent: Int,
    val history: List<AccountSnapshot>,
)

// Demo account only
private val demoProfile = DemoProfile(
    nickname = "Warren",
    email = "warren@example.com",
    level = 4,
    levelProgressPercent = 30,
    history = listOf(
        AccountSnapshot("01 Oct 2026", 0, 1000000),
        AccountSnapshot("06 Oct 2026", 5, 1012500),
        AccountSnapshot("11 Oct 2026", 10, 998000),
        AccountSnapshot("16 Oct 2026", 15, 1045000),
        AccountSnapshot("21 Oct 2026", 20, 1038000),
        AccountSnapshot("26 Oct 2026", 25, 1160000),
        AccountSnapshot("31 Oct 2026", 30, 1192000),
        AccountSnapshot("05 Nov 2026", 35, 1184000),
        AccountSnapshot("10 Nov 2026", 40, 1248050)
    )
)

@Preview(showBackground = true, backgroundColor = 0xFF121212)
@Composable
private fun ProfileScreenPreview() {
    PackMyBagTheme { ProfileScreen(onNavigateToSettings = { }, onExit = { }) }
}
