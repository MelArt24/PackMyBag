package com.am24.progression

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class LevelProgressTest {
    @Test
    fun levelChangesAtExactThresholds() {
        val thresholds = listOf(0, 100, 300, 600, 1000, 1500, 2100, 2800)
        for ((index, minimum) in thresholds.withIndex()) {
            val level = index + 1
            val exact = calculateLevelProgress(minimum)
            assertEquals(level, exact.level)
            assertEquals(minimum.toLong(), exact.currentLevelMinXp)
            assertEquals(0L, exact.xpIntoLevel)
            assertEquals(0.0, exact.levelProgress)
            assertEquals(level, calculateLevelProgress(minimum + 1).level)
            if (level > 1) {
                val below = calculateLevelProgress(minimum - 1)
                assertEquals(level - 1, below.level)
                assertEquals(1L, below.xpToNextLevel)
            }
        }
    }

    @Test
    fun calculatesProgressAndHandlesFullDatabaseIntegerRange() {
        assertEquals(LevelProgress(0, 1, 0, 100, 0, 100, 100, 0.0), calculateLevelProgress(0))
        assertEquals(LevelProgress(200, 2, 100, 300, 100, 100, 200, 0.5), calculateLevelProgress(200))
        assertEquals(LevelProgress(2040, 6, 1500, 2100, 540, 60, 600, 0.9), calculateLevelProgress(2040))
        val max = calculateLevelProgress(Int.MAX_VALUE)
        assertTrue(max.currentLevelMinXp <= Int.MAX_VALUE)
        assertTrue(max.nextLevelMinXp > Int.MAX_VALUE)
        assertTrue(max.levelProgress in 0.0..<1.0)
        assertFailsWith<IllegalArgumentException> { calculateLevelProgress(-1) }
    }
}
