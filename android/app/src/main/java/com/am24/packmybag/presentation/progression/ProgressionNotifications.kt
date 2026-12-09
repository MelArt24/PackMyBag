package com.am24.packmybag.presentation.progression

import com.am24.packmybag.domain.Achievement
import com.am24.packmybag.domain.Progression

internal sealed interface ProgressionBanner {
    data class Unlock(val achievement: Achievement) : ProgressionBanner
    data class LevelUp(val level: Long) : ProgressionBanner
}

internal class ProgressionNotifications {
    private val observedCodes = mutableSetOf<String>()
    private var catalogSeen = false
    private var observedLevel: Long? = null

    fun achievements(items: List<Achievement>, explicit: Boolean = false): List<ProgressionBanner> {
        val announce = explicit || catalogSeen
        if (!explicit) catalogSeen = true
        return items.filter { it.isUnlocked && observedCodes.add(it.code) }
            .filter { announce }
            .map(ProgressionBanner::Unlock)
    }

    fun level(progression: Progression, catalog: List<Achievement>?): ProgressionBanner? {
        val previous = observedLevel
        if (previous == null) {
            observedLevel = progression.level
            return null
        }
        if (progression.level <= previous) return null
        // Wait for the catalog to catch up so unlocks can be shown first.
        if (catalog == null || catalog.count { it.isUnlocked } != progression.unlockedAchievements) return null
        observedLevel = progression.level
        return ProgressionBanner.LevelUp(progression.level)
    }
}
