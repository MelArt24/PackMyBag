package com.am24.portfolio

import java.sql.ResultSet
import java.util.UUID
import javax.sql.DataSource

internal class PortfolioRepository(private val dataSource: DataSource) {
    fun findActive(userId: UUID): PortfolioState? = dataSource.connection.use { connection ->
        // A single PostgreSQL statement sees cash and holdings from the same snapshot.
        val sql = """
            SELECT s.id AS simulation_id, s.initial_cash_usd, s.cash_balance_usd,
                   h.asset_id, h.quantity, h.average_cost_usd, a.ticker, a.name
            FROM simulation_runs s
            LEFT JOIN holdings h ON h.simulation_id = s.id
            LEFT JOIN assets a ON a.id = h.asset_id
            WHERE s.user_id = ? AND s.ended_at IS NULL
            ORDER BY a.ticker, h.asset_id
        """.trimIndent()
        connection.prepareStatement(sql).use { statement ->
            statement.setObject(1, userId)
            statement.executeQuery().use { rows ->
                if (!rows.next()) return null
                val simulationId = rows.getObject("simulation_id", UUID::class.java)
                val initialCash = rows.getBigDecimal("initial_cash_usd")
                val cashBalance = rows.getBigDecimal("cash_balance_usd")
                val positions = buildList {
                    do {
                        rows.readPortfolioPosition()?.let { add(it) }
                    } while (rows.next())
                }
                PortfolioState(simulationId, initialCash, cashBalance, positions)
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
