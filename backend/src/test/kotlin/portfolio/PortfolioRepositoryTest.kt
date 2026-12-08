package com.am24.portfolio

import java.lang.reflect.Proxy
import java.math.BigDecimal
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.time.OffsetDateTime
import java.util.UUID
import javax.sql.DataSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PortfolioRepositoryTest {
    private val owner = UUID.randomUUID()
    private val simulationId = UUID.randomUUID()
    private val assetId = UUID.randomUUID()
    private val cashRow = mapOf(
        "simulation_id" to simulationId,
        "initial_cash_usd" to BigDecimal("500.00"),
        "cash_balance_usd" to BigDecimal("470.00"),
        "started_at" to OffsetDateTime.parse("2026-12-01T09:00:00Z"),
    )

    @Test
    fun `binds owner and reads cash and all holdings through one statement`() {
        val holdingRow = mapOf(
            "asset_id" to assetId, "ticker" to "TEST", "name" to "Test Asset",
            "quantity" to BigDecimal("0.250000000000"), "average_cost_usd" to BigDecimal("120.0000000000"),
        )
        val secondId = UUID.randomUUID()
        val repository = repositoryFor(owner, listOf(cashRow + holdingRow, cashRow + holdingRow + ("asset_id" to secondId)))

        val result = requireNotNull(repository.findActive(owner))

        assertEquals(simulationId, result.simulationId)
        assertEquals(BigDecimal("500.00"), result.initialCashUsd)
        assertEquals(BigDecimal("470.00"), result.cashBalanceUsd)
        assertEquals(listOf(assetId, secondId), result.positions.map { it.assetId })
        assertEquals(PortfolioPosition(assetId, "TEST", "Test Asset",
            BigDecimal("0.250000000000"), BigDecimal("120.0000000000")), result.positions.first())
    }

    @Test
    fun `distinguishes an empty owned simulation from no owned active simulation`() {
        val other = UUID.randomUUID()
        val empty = repositoryFor(owner, listOf(cashRow + ("asset_id" to null)))
        assertTrue(requireNotNull(empty.findActive(owner)).positions.isEmpty())
        assertNull(repositoryFor(other, emptyList()).findActive(other))
    }

    private fun repositoryFor(expectedUser: UUID, response: List<Map<String, Any?>>): PortfolioRepository {
        var prepared = false
        return PortfolioRepository(stub<DataSource> { method, _ ->
            check(method == "getConnection")
            stub<Connection> { operation, args ->
                when (operation) {
                    "prepareStatement" -> {
                        check(!prepared)
                        prepared = true
                        val sql = args[0] as String
                        assertTrue(sql.contains("WHERE s.user_id = ? AND s.ended_at IS NULL"))
                        assertTrue(sql.contains("LEFT JOIN holdings h ON h.simulation_id = s.id"))
                        assertTrue(sql.contains("LEFT JOIN assets a ON a.id = h.asset_id"))
                        assertTrue("is_active" !in sql && "FOR UPDATE" !in sql)
                        statement(expectedUser, response)
                    }
                    "close" -> null
                    else -> error("Unexpected connection call: $operation")
                }
            }
        })
    }

    private fun statement(expectedUser: UUID, response: List<Map<String, Any?>>): PreparedStatement {
        var userId: UUID? = null
        return stub<PreparedStatement> { method, args ->
            when (method) {
                "setObject" -> {
                    assertEquals(1, args[0])
                    userId = args[1] as UUID
                    null
                }
                "executeQuery" -> {
                    assertEquals(expectedUser, userId)
                    var index = -1
                    stub<ResultSet> { read, keys ->
                        when (read) {
                            "next" -> ++index < response.size
                            "getObject", "getBigDecimal", "getString" -> response[index].getValue(keys[0] as String)
                            "close" -> null
                            else -> error("Unexpected result set call: $read")
                        }
                    }
                }
                "close" -> null
                else -> error("Unexpected statement call: $method")
            }
        }
    }

    private inline fun <reified T> stub(crossinline invoke: (String, Array<out Any?>) -> Any?): T =
        T::class.java.cast(Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
            invoke(method.name, args ?: emptyArray())
        })
}
