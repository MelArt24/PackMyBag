package com.am24.assets

import kotlinx.coroutines.runBlocking
import java.lang.reflect.Proxy
import java.math.BigDecimal
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.util.UUID
import javax.sql.DataSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AssetCatalogRepositoryTest {
    private val row = mapOf(
        "id" to UUID.randomUUID(),
        "type_code" to "STOCK",
        "ticker" to "AAPL",
        "name" to "Apple Inc.",
        "market_code" to "NASDAQ",
        "quote_currency" to "USD",
        "unit" to "share",
        "quantity_step" to BigDecimal("1234567890123456.123456789012"),
    )

    @Test
    fun `maps active assets with deterministic ordering and exact JDBC decimals`() = runBlocking {
        val second = row + mapOf("id" to UUID.randomUUID(), "market_code" to "NYSE")
        val jdbc = CatalogJdbc(listOf(listOf(row, second)))
        val assets = requireNotNull(jdbc.repository.listActive(null, null))
        assertEquals(
            CatalogAsset(row.getValue("id") as UUID, "STOCK", "AAPL", "Apple Inc.", "NASDAQ", "USD", "share",
                BigDecimal("1234567890123456.123456789012")),
            assets.first(),
        )
        assertEquals(listOf("NASDAQ", "NYSE"), assets.map { it.marketCode })
        val query = jdbc.queries.single()
        assertTrue(query.sql.contains("WHERE is_active ORDER BY ticker, market_code, id"))
        assertFalse(query.sql.contains("asset_quotes"))
        assertTrue(query.parameters.isEmpty())
    }

    @Test
    fun `active detail binds UUID and maps no rows for missing or inactive assets`() = runBlocking {
        val activeId = row.getValue("id") as UUID
        val inactiveId = UUID.randomUUID()
        val jdbc = CatalogJdbc(listOf(listOf(row), emptyList()))
        assertEquals(activeId, jdbc.repository.findActive(activeId)?.id)
        assertNull(jdbc.repository.findActive(inactiveId))
        assertEquals(listOf(activeId, inactiveId), jdbc.queries.map { it.parameters.getValue(1) })
        assertTrue(jdbc.queries.all { it.sql.contains("WHERE is_active AND id = ?") })
    }

    @Test
    fun `validates types against PostgreSQL and distinguishes unknown from no active matches`() = runBlocking {
        val jdbc = CatalogJdbc(listOf(emptyList(), listOf(emptyMap()), emptyList()))
        assertNull(jdbc.repository.listActive("UNKNOWN", null))
        assertEquals(emptyList(), jdbc.repository.listActive("ETF", null))
        assertEquals(3, jdbc.queries.size)
        assertEquals("SELECT 1 FROM asset_types WHERE code = ?", jdbc.queries.first().sql)
        assertEquals(mapOf<Int, Any>(1 to "UNKNOWN"), jdbc.queries.first().parameters)
        assertTrue(jdbc.queries.last().sql.contains("WHERE is_active AND type_code = ?"))
        assertEquals(mapOf<Int, Any>(1 to "ETF"), jdbc.queries.last().parameters)
    }

    @Test
    fun `binds literal case-insensitive search for ticker and name with or without type`() = runBlocking {
        val jdbc = CatalogJdbc(listOf(emptyList(), listOf(emptyMap()), emptyList()))
        val search = "aPp%_'"
        jdbc.repository.listActive(null, search)
        jdbc.repository.listActive("STOCK", search)

        val searchOnly = jdbc.queries.first()
        val combined = jdbc.queries.last()
        val condition = "(strpos(lower(ticker), lower(?)) > 0 OR strpos(lower(name), lower(?)) > 0)"
        assertTrue(searchOnly.sql.contains("WHERE is_active AND $condition"))
        assertTrue(combined.sql.contains("WHERE is_active AND type_code = ? AND $condition"))
        assertEquals(mapOf<Int, Any>(1 to search, 2 to search), searchOnly.parameters)
        assertEquals(mapOf<Int, Any>(1 to "STOCK", 2 to search, 3 to search), combined.parameters)
        assertTrue(jdbc.queries.none { search in it.sql })
    }

    private class CatalogJdbc(results: List<List<Map<String, Any>>>) {
        data class Query(val sql: String, val parameters: MutableMap<Int, Any> = mutableMapOf())

        val queries = mutableListOf<Query>()
        private val resultSets = results.iterator()

        val repository = AssetCatalogRepository(stub<DataSource> { method, _ ->
            check(method == "getConnection")
            stub<Connection> { operation, args ->
                when (operation) {
                    "prepareStatement" -> statement(Query((args[0] as String).trim().replace(Regex("\\s+"), " ")))
                    "close" -> null
                    else -> error("Unexpected connection call: $operation")
                }
            }
        })

        private fun statement(query: Query): PreparedStatement {
            queries += query
            return stub<PreparedStatement> { method, args ->
                when (method) {
                    "setString", "setObject" -> {
                        query.parameters[args[0] as Int] = args[1]!!
                        null
                    }
                    "executeQuery" -> resultSet(resultSets.next())
                    "close" -> null
                    else -> error("Unexpected statement call: $method")
                }
            }
        }

        private fun resultSet(rows: List<Map<String, Any>>): ResultSet {
            var index = -1
            return stub<ResultSet> { method, args ->
                when (method) {
                    "next" -> ++index < rows.size
                    "getObject", "getString", "getBigDecimal" -> rows[index].getValue(args[0] as String)
                    "close" -> null
                    else -> error("Unexpected result set call: $method")
                }
            }
        }
    }
}

private inline fun <reified T> stub(crossinline invoke: (String, Array<out Any?>) -> Any?): T =
    T::class.java.cast(Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
        invoke(method.name, args ?: emptyArray())
    })
