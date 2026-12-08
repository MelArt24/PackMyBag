package com.am24.portfolio

import com.am24.simulation.lockSimulation
import java.time.LocalDate
import java.util.UUID
import javax.sql.DataSource

internal interface PortfolioSnapshotStore {
    fun readActivePortfolios(): List<PortfolioState>
    fun insertIfActive(date: LocalDate, portfolio: Portfolio): Boolean
}

internal class PortfolioSnapshotRepository(private val dataSource: DataSource) : PortfolioSnapshotStore {
    override fun readActivePortfolios(): List<PortfolioState> = dataSource.connection.use { connection ->
        val sql = """
            SELECT s.id AS simulation_id, s.initial_cash_usd, s.cash_balance_usd,
                   h.asset_id, h.quantity, h.average_cost_usd, a.ticker, a.name
            FROM simulation_runs s
            LEFT JOIN holdings h ON h.simulation_id = s.id
            LEFT JOIN assets a ON a.id = h.asset_id
            WHERE s.ended_at IS NULL
            ORDER BY s.id, h.asset_id
        """.trimIndent()
        connection.prepareStatement(sql).use { statement ->
            statement.executeQuery().use { rows ->
                buildList {
                    var hasRow = rows.next()
                    while (hasRow) {
                        val id = rows.getObject("simulation_id", UUID::class.java)
                        val initialCash = rows.getBigDecimal("initial_cash_usd")
                        val cash = rows.getBigDecimal("cash_balance_usd")
                        val positions = buildList {
                            do {
                                rows.readPortfolioPosition()?.let { add(it) }
                                hasRow = rows.next()
                            } while (hasRow && rows.getObject("simulation_id", UUID::class.java) == id)
                        }
                        add(PortfolioState(id, initialCash, cash, positions))
                    }
                }
            }
        }
    }

    override fun insertIfActive(date: LocalDate, portfolio: Portfolio): Boolean =
        dataSource.connection.use { connection ->
            connection.autoCommit = false
            try {
                val inserted = connection.lockSimulation(portfolio.simulationId)?.active == true &&
                    connection.prepareStatement(
                        """
                        INSERT INTO portfolio_snapshots (
                            simulation_id, snapshot_date, cash_balance_usd, holdings_value_usd,
                            total_value_usd, valuation_status, recorded_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, clock_timestamp())
                        ON CONFLICT (simulation_id, snapshot_date) DO NOTHING
                        """.trimIndent(),
                    ).use { statement ->
                        statement.setObject(1, portfolio.simulationId)
                        statement.setObject(2, date)
                        statement.setBigDecimal(3, portfolio.cashBalanceUsd)
                        statement.setBigDecimal(4, portfolio.holdingsValueUsd)
                        statement.setBigDecimal(5, portfolio.totalValueUsd)
                        statement.setString(6, portfolio.valuationStatus.name)
                        statement.executeUpdate() == 1
                    }
                connection.commit()
                inserted
            } catch (failure: Exception) {
                try {
                    connection.rollback()
                } catch (rollbackFailure: Exception) {
                    failure.addSuppressed(rollbackFailure)
                }
                throw failure
            }
        }
}
