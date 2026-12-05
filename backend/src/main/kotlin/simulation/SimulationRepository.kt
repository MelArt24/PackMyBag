package com.am24.simulation

import java.math.BigDecimal
import java.sql.Connection
import java.sql.ResultSet
import java.time.Instant
import java.time.OffsetDateTime
import java.util.UUID
import javax.sql.DataSource

internal data class Simulation(
    val id: UUID,
    val initialCashUsd: BigDecimal,
    val cashBalanceUsd: BigDecimal,
    val startedAt: Instant,
)

internal class SimulationRepository(private val dataSource: DataSource) {
    fun findActive(userId: UUID): Simulation? = dataSource.connection.use { connection ->
        val sql = """
            SELECT id, initial_cash_usd, cash_balance_usd, started_at
            FROM simulation_runs
            WHERE user_id = ? AND ended_at IS NULL
        """.trimIndent()
        connection.prepareStatement(sql).use { statement ->
            statement.setObject(1, userId)
            statement.executeQuery().use { rows -> rows.readSimulation() }
        }
    }

    fun create(userId: UUID, initialCashUsd: BigDecimal): Simulation? =
        dataSource.connection.use { connection ->
            val sql = """
                INSERT INTO simulation_runs (user_id, initial_cash_usd, cash_balance_usd)
                VALUES (?, ?, ?)
                ON CONFLICT (user_id) WHERE ended_at IS NULL DO NOTHING
                RETURNING id, initial_cash_usd, cash_balance_usd, started_at
            """.trimIndent()
            connection.prepareStatement(sql).use { statement ->
                statement.setObject(1, userId)
                statement.setBigDecimal(2, initialCashUsd)
                statement.setBigDecimal(3, initialCashUsd)
                statement.executeQuery().use { rows -> rows.readSimulation() }
            }
        }

    private fun ResultSet.readSimulation(): Simulation? {
        if (!next()) return null
        return Simulation(
            id = getObject("id", UUID::class.java),
            initialCashUsd = getBigDecimal("initial_cash_usd"),
            cashBalanceUsd = getBigDecimal("cash_balance_usd"),
            startedAt = getObject("started_at", OffsetDateTime::class.java).toInstant(),
        )
    }
}

internal data class LockedSimulation(
    val userId: UUID,
    val active: Boolean,
    val cashBalanceUsd: BigDecimal
)

internal fun Connection.lockSimulation(id: UUID): LockedSimulation? = prepareStatement(
    "SELECT user_id, ended_at, cash_balance_usd " +
         "FROM simulation_runs " +
         "WHERE id = ? FOR UPDATE",
).use { statement ->
    statement.setObject(1, id)
    statement.executeQuery().use { rows ->
        if (rows.next()) LockedSimulation(
            rows.getObject("user_id", UUID::class.java),
            rows.getObject("ended_at", OffsetDateTime::class.java) == null,
            rows.getBigDecimal("cash_balance_usd"),
        ) else null
    }
}
