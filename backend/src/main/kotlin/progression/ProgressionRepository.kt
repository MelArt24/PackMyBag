package com.am24.progression

import kotlinx.coroutines.ensureActive
import java.sql.ResultSet
import java.time.OffsetDateTime
import java.util.UUID
import javax.sql.DataSource
import kotlin.coroutines.coroutineContext

internal interface ProgressionStore {
    fun readActivity(userId: UUID): AccountActivity
    fun readProgression(userId: UUID): AccountProgression
    suspend fun unlock(userId: UUID, candidates: Set<AchievementCode>): List<Achievement>
}

internal class ProgressionRepository(private val dataSource: DataSource) : ProgressionStore {
    override fun readActivity(userId: UUID): AccountActivity = dataSource.connection.use { connection ->
        // The largest milestone is 50. Bound each side independently so the first
        // BUY or SELL remains detectable even if the other side fills the limit.
        connection.prepareStatement(
            """
            WITH runs AS (SELECT id FROM simulation_runs WHERE user_id = ?)
            SELECT EXISTS (SELECT 1 FROM runs) AS has_simulation,
                   (SELECT count(*) FROM (
                       SELECT 1 FROM runs JOIN transactions t ON t.simulation_id = runs.id
                       WHERE t.side = ? LIMIT 50
                   ) buys) AS buys,
                   (SELECT count(*) FROM (
                       SELECT 1 FROM runs JOIN transactions t ON t.simulation_id = runs.id
                       WHERE t.side = ? LIMIT 50
                   ) sells) AS sells
            """.trimIndent(),
        ).use { statement ->
            statement.setObject(1, userId)
            statement.setString(2, "BUY")
            statement.setString(3, "SELL")
            statement.executeQuery().use { rows ->
                check(rows.next())
                AccountActivity(rows.getBoolean("has_simulation"), rows.getInt("buys"), rows.getInt("sells"))
            }
        }
    }

    override fun readProgression(userId: UUID): AccountProgression = dataSource.connection.use { connection ->
        connection.prepareStatement(
            """
            SELECT u.id, u.nickname, u.email, u.created_at, p.total_xp, catalog.*
            FROM users u JOIN user_progress p ON p.user_id = u.id
            LEFT JOIN LATERAL (
                SELECT a.code, a.name, a.description, a.xp_reward, a.icon_key, a.unlocked_color, ua.unlocked_at
                FROM achievements a
                LEFT JOIN user_achievements ua ON ua.achievement_id = a.id AND ua.user_id = u.id
                WHERE a.is_active OR ua.achievement_id IS NOT NULL
            ) catalog ON TRUE
            WHERE u.id = ?
            ORDER BY catalog.code
            """.trimIndent(),
        ).use { statement ->
            statement.setObject(1, userId)
            statement.executeQuery().use { rows ->
                check(rows.next()) { "Missing account progression" }
                val nickname = rows.getString("nickname")
                val email = rows.getString("email")
                val createdAt = rows.getObject("created_at", OffsetDateTime::class.java).toInstant()
                val progress = calculateLevelProgress(rows.getInt("total_xp"))
                val achievements = buildList {
                    do {
                        if (rows.getString("code") != null) add(rows.readAchievement())
                    } while (rows.next())
                }
                AccountProgression(userId, nickname, email, createdAt, progress, achievements)
            }
        }
    }

    override suspend fun unlock(userId: UUID, candidates: Set<AchievementCode>): List<Achievement> {
        if (candidates.isEmpty()) return emptyList()
        val context = coroutineContext
        context.ensureActive()
        return dataSource.connection.use { connection ->
            connection.autoCommit = false
            try {
                // Serialize awards for the account before touching its unlock rows.
                connection.prepareStatement(
                    "SELECT 1 FROM user_progress WHERE user_id = ? FOR NO KEY UPDATE",
                ).use { statement ->
                    statement.setObject(1, userId)
                    statement.executeQuery().use { check(it.next()) { "Missing account progression" } }
                }
                val unlocked = connection.prepareStatement(
                    """
                    WITH eligible AS (
                        SELECT id, code, name, description, xp_reward, icon_key, unlocked_color
                        FROM achievements WHERE is_active AND code = ANY (?)
                    ), inserted AS (
                        INSERT INTO user_achievements (user_id, achievement_id, unlocked_at)
                        SELECT ?, id, clock_timestamp() FROM eligible ORDER BY id
                        ON CONFLICT (user_id, achievement_id) DO NOTHING
                        RETURNING achievement_id, unlocked_at
                    )
                    SELECT eligible.*, inserted.unlocked_at
                    FROM inserted JOIN eligible ON eligible.id = inserted.achievement_id
                    ORDER BY eligible.code
                    """.trimIndent(),
                ).use { statement ->
                    val codes = connection.createArrayOf("varchar", candidates.map { it.name }.toTypedArray())
                    try {
                        statement.setArray(1, codes)
                        statement.setObject(2, userId)
                        statement.executeQuery().use { rows ->
                            buildList {
                                while (rows.next()) add(rows.readAchievement())
                            }
                        }
                    } finally {
                        codes.free()
                    }
                }
                if (unlocked.isNotEmpty()) {
                    connection.prepareStatement(
                        "UPDATE user_progress SET total_xp = total_xp + ?, updated_at = clock_timestamp() WHERE user_id = ?",
                    ).use { statement ->
                        statement.setLong(1, unlocked.sumOf { it.xpReward.toLong() })
                        statement.setObject(2, userId)
                        check(statement.executeUpdate() == 1)
                    }
                }
                context.ensureActive()
                connection.commit()
                unlocked
            } catch (failure: Throwable) {
                try {
                    connection.rollback()
                } catch (rollbackFailure: Throwable) {
                    if (rollbackFailure !== failure) failure.addSuppressed(rollbackFailure)
                }
                throw failure
            }
        }
    }

    private fun ResultSet.readAchievement() = Achievement(
        getString("code"), getString("name"), getString("description"), getInt("xp_reward"),
        getString("icon_key"), getString("unlocked_color"),
        getObject("unlocked_at", OffsetDateTime::class.java)?.toInstant(),
    )
}
