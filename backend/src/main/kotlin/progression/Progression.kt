package com.am24.progression

import java.time.Instant
import java.util.UUID

internal data class LevelProgress(
    val totalXp: Int,
    val level: Int,
    val currentLevelMinXp: Long,
    val nextLevelMinXp: Long,
    val xpIntoLevel: Long,
    val xpToNextLevel: Long,
    val xpRequiredForLevel: Long,
    val levelProgress: Double,
)

internal fun calculateLevelProgress(totalXp: Int): LevelProgress {
    require(totalXp >= 0)
    fun minimumXp(level: Long): Long = 50L * level * (level - 1)
    var lower = 1L
    var upper = totalXp / 50L + 2
    while (upper - lower > 1) {
        val middle = (lower + upper) / 2
        if (minimumXp(middle) <= totalXp) lower = middle else upper = middle
    }
    val current = minimumXp(lower)
    val next = minimumXp(upper)
    val into = totalXp - current
    val required = next - current
    return LevelProgress(totalXp, lower.toInt(), current, next, into, next - totalXp, required,
        into.toDouble() / required)
}

internal data class Achievement(
    val code: String,
    val name: String,
    val description: String,
    val xpReward: Int,
    val iconKey: String,
    val unlockedColor: String?,
    val unlockedAt: Instant?,
) {
    val isUnlocked: Boolean get() = unlockedAt != null
}

internal data class AccountProgression(
    val userId: UUID,
    val nickname: String,
    val email: String,
    val createdAt: Instant,
    val progress: LevelProgress,
    val achievements: List<Achievement>,
) {
    val unlockedAchievements: Int get() = achievements.count { it.isUnlocked }
    val totalAchievements: Int get() = achievements.size
}

internal data class ProgressionEventResult(
    val newlyUnlockedAchievements: List<Achievement>,
    val account: AccountProgression,
)
