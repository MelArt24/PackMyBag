package com.am24.portfolio

import java.sql.Connection
import java.sql.ResultSet
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.UUID
import javax.sql.DataSource

internal class PortfolioRepository(private val dataSource: DataSource) {
    fun findActive(userId: UUID): PortfolioState? = findActiveWithStart(userId)?.first

    fun findActiveWithStart(userId: UUID): Pair<PortfolioState, Instant>? = dataSource.connection.use { connection ->
        readActive(connection, userId)
    }

    fun readActiveHistory(
        userId: UUID,
        period: PortfolioHistoryPeriod,
        value: (PortfolioState) -> Portfolio,
    ): PortfolioHistoryRead? = dataSource.connection.use { connection ->
        connection.isReadOnly = true
        connection.transactionIsolation = Connection.TRANSACTION_REPEATABLE_READ
        connection.autoCommit = false
        try {
            val active = readActive(connection, userId)
            val history = active?.let { (state, startedAt) ->
                val live = value(state)
                val dates = period.dates(startedAt, live.valuedAt)
                val snapshots = readSnapshots(connection, state.simulationId, dates)
                PortfolioHistoryRead(state, startedAt, live, snapshots)
            }
            connection.commit()
            history
        } catch (failure: Exception) {
            try {
                connection.rollback()
            } catch (rollbackFailure: Exception) {
                failure.addSuppressed(rollbackFailure)
            }
            throw failure
        }
    }

    private fun readActive(connection: Connection, userId: UUID): Pair<PortfolioState, Instant>? {
        // A single PostgreSQL statement sees cash and holdings from the same snapshot.
        val sql = """
            SELECT s.id AS simulation_id, s.initial_cash_usd, s.cash_balance_usd, s.started_at,
                   h.asset_id, h.quantity, h.average_cost_usd, a.ticker, a.name
            FROM simulation_runs s
            LEFT JOIN holdings h ON h.simulation_id = s.id
            LEFT JOIN assets a ON a.id = h.asset_id
            WHERE s.user_id = ? AND s.ended_at IS NULL
            ORDER BY a.ticker, h.asset_id
        """.trimIndent()
        return connection.prepareStatement(sql).use { statement ->
            statement.setObject(1, userId)
            statement.executeQuery().use { rows ->
                if (!rows.next()) return null
                val simulationId = rows.getObject("simulation_id", UUID::class.java)
                val initialCash = rows.getBigDecimal("initial_cash_usd")
                val cashBalance = rows.getBigDecimal("cash_balance_usd")
                val startedAt = rows.getObject("started_at", OffsetDateTime::class.java).toInstant()
                val positions = buildList {
                    do {
                        rows.readPortfolioPosition()?.let { add(it) }
                    } while (rows.next())
                }
                PortfolioState(simulationId, initialCash, cashBalance, positions) to startedAt
            }
        }
    }

    private fun readSnapshots(
        connection: Connection,
        simulationId: UUID,
        dates: ClosedRange<LocalDate>,
    ): List<PortfolioHistorySnapshot> = connection.prepareStatement(
        """
        SELECT snapshot_date, total_value_usd, valuation_status
        FROM portfolio_snapshots
        WHERE simulation_id = ? AND snapshot_date BETWEEN ? AND ?
        ORDER BY snapshot_date
        """.trimIndent(),
    ).use { statement ->
        statement.setObject(1, simulationId)
        statement.setObject(2, dates.start)
        statement.setObject(3, dates.endInclusive)
        statement.executeQuery().use { rows ->
            buildList {
                while (rows.next()) {
                    add(PortfolioHistorySnapshot(
                        rows.getObject("snapshot_date", LocalDate::class.java),
                        rows.getBigDecimal("total_value_usd"),
                        ValuationStatus.valueOf(rows.getString("valuation_status")),
                    ))
                }
            }
        }
    }
}

internal fun ResultSet.readPortfolioPosition(): PortfolioPosition? {
    val assetId = getObject("asset_id", UUID::class.java) ?: return null
    return PortfolioPosition(
        assetId,
        getString("ticker"),
        getString("name"),
        getBigDecimal("quantity"),
        getBigDecimal("average_cost_usd"),
    )
}
