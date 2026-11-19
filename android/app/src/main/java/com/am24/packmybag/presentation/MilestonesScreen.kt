package com.am24.packmybag.presentation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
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
import com.am24.packmybag.ui.theme.unlockedGrey

@Composable
fun MilestonesScreen(modifier: Modifier = Modifier) {
    val totalAchievements = 12
    val unlockedCount = demoAchievements.count { it.unlocked }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.achievements_title),
                    modifier = Modifier.weight(1f),
                    fontFamily = CodaFontFamily,
                    fontSize = 28.sp,
                    color = Color(0xFFF0F1F2)
                )
                Text(
                    text = stringResource(R.string.achievements_count, unlockedCount, totalAchievements),
                    fontSize = 18.sp,
                    color = Color(0xFF9CA3AD)
                )
            }
        }
        items(demoAchievements, key = { it.titleRes }) { achievement ->
            AchievementCard(achievement)
        }
    }
}

@Composable
private fun AchievementCard(achievement: Achievement) {
    val accent = if (achievement.unlocked) achievement.color else unlockedGrey
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (achievement.unlocked) Color(0xFF17231E) else Color(0xFF1B1E23)
        ),
        border = BorderStroke(1.dp, if (achievement.unlocked) Color(0xFF304C3D) else Color(0xFF30343B))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = 12.dp,
                    vertical = 20.dp
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(98.dp)
                    .border(
                        1.dp,
                        accent.copy(alpha = 0.35f),
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(86.dp)
                        .background(
                            accent.copy(alpha = 0.12f),
                            CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(achievement.iconRes),
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
            if (achievement.unlocked) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(achievement.titleRes),
                            fontFamily = CodaFontFamily,
                            fontSize = 20.sp,
                            lineHeight = 24.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            color = Color(0xFFE8F1EB)
                        )
                    }
                    Text(
                        text = stringResource(achievement.descriptionRes),
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        minLines = 2,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        color = Color(0xFFB4C3B9)
                    )
                    Text(
                        text = stringResource(R.string.achievement_xp, achievement.xp),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = accent
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(138.dp), // ANOMALY: if height = 136, the size decreases
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_achievement_lock),
                        contentDescription = stringResource(R.string.achievement_locked),
                        tint = accent,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
        }
    }
}

private data class Achievement(
    @StringRes val titleRes: Int,
    @StringRes val descriptionRes: Int,
    @DrawableRes val iconRes: Int,
    val xp: Int,
    val unlocked: Boolean,
    val color: Color,
)

private val demoAchievements = listOf(
    Achievement(R.string.achievement_first_profit, R.string.achievement_first_profit_description,
        R.drawable.ic_stocks, 50, true, Color(0xFF87CFA5)),
    Achievement(R.string.achievement_diversified, R.string.achievement_diversified_description,
        R.drawable.ic_etf, 100, false, Color(0xFFB39DFF)),
    Achievement(R.string.achievement_currency, R.string.achievement_currency_description,
        R.drawable.ic_currencies, 75, false, Color(0xFF7BBBE2)),
    Achievement(R.string.achievement_gold, R.string.achievement_gold_description,
        R.drawable.ic_metals, 100, false, Color(0xFFE8C76A)),
)

@Preview(showBackground = true, backgroundColor = 0xFF121212)
@Composable
private fun MilestonesScreenPreview() {
    PackMyBagTheme { MilestonesScreen() }
}

