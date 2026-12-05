package com.am24.marketdata.persistence

import com.am24.marketdata.ChangeBasis
import com.am24.marketdata.MarketDataSource
import com.am24.marketdata.MarketQuote
import java.lang.reflect.Proxy
import java.math.BigDecimal
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID
import javax.sql.DataSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MarketDataRepositoryTest {
    private val assetId = UUID.randomUUID()
    private val quotedAt = OffsetDateTime.parse("2026-12-03T06:53:53.562765-05:00")
    private val updatedAt = quotedAt.plusSeconds(1)
    private val price = BigDecimal("347.2300000001")

    @Test
    fun readsStockIdentityAndMarket() {
        val assetRow = mapOf("id" to assetId, "ticker" to "AAPL", "market_code" to "NASDAQ", "quote_currency" to "USD")
        val jdbc = JdbcStub(rows = listOf(assetRow))
        assertEquals(StockAsset(assetId, "AAPL", "NASDAQ", "USD"), jdbc.repository().findActiveStock(assetId))
        assertEquals(assetId, jdbc.parameters[1])
        assertTrue(jdbc.sql.contains("is_active AND type_code = 'STOCK'"))
        assertTrue(jdbc.sql.contains("AND id = ?"))

        val otherId = UUID.randomUUID()
        val listings = JdbcStub(rows = listOf(assetRow, assetRow + mapOf("id" to otherId, "market_code" to "NYSE")))
        assertEquals(listOf(assetId, otherId), listings.repository().listActiveStocks().map { it.id })
    }

    @Test
    fun readsLiquidityQuantityStepAsAnExactDecimal() {
        val step = BigDecimal("0.000000000001")
        val jdbc = JdbcStub(rows = listOf(mapOf(
            "id" to assetId, "ticker" to "AAPL", "market_code" to "NASDAQ",
            "quote_currency" to "USD", "quantity_step" to step,
        )))
        assertEquals(listOf(LiquidityStock(StockAsset(assetId, "AAPL", "NASDAQ", "USD"), step)),
            jdbc.repository().listLiquidityStocks())
        assertTrue(jdbc.sql.contains("is_active AND type_code = 'STOCK'"))
    }

    @Test
    fun readsStoredQuoteWithExactPriceAndNullableChange() {
        val jdbc = JdbcStub(rows = listOf(mapOf(
            "asset_id" to assetId, "price_usd" to price, "day_change_pct" to null,
            "change_basis" to null, "quoted_at" to quotedAt, "source" to "TIINGO", "updated_at" to updatedAt,
        )))
        assertEquals(
            StoredQuote(assetId, price, null, null, quotedAt.toInstant(), "TIINGO", updatedAt.toInstant()),
            jdbc.repository().findLatestQuote(assetId),
        )
        assertEquals(assetId, jdbc.parameters[1])
    }

    @Test
    fun bindsExactDecimalsAndReportsUpdateCount() {
        val change = BigDecimal("-1.059980")
        val quote = MarketQuote("AAPL", price, quotedAt.toInstant(), change, ChangeBasis.PREVIOUS_CLOSE, MarketDataSource.TIINGO)
        val stored = JdbcStub(updateCount = 1)
        assertTrue(stored.repository().upsertQuote(assetId, quote))
        assertEquals(
            mapOf<Int, Any?>(
                1 to assetId,
                2 to price,
                3 to change,
                4 to "PREVIOUS_CLOSE",
                5 to quotedAt.withOffsetSameInstant(ZoneOffset.UTC),
                6 to "TIINGO",
            ),
            stored.parameters,
        )
        assertTrue(stored.sql.contains("WHERE EXCLUDED.quoted_at > asset_quotes.quoted_at"))

        val skipped = JdbcStub(updateCount = 0)
        assertFalse(skipped.repository().upsertQuote(assetId, quote.copy(dayChangePct = null, changeBasis = null)))
        assertTrue(skipped.parameters.keys.containsAll(listOf(3, 4)))
        assertEquals(null, skipped.parameters[3])
        assertEquals(null, skipped.parameters[4])
    }

    private class JdbcStub(
        private val rows: List<Map<String, Any?>> = emptyList(),
        private val updateCount: Int = 0,
    ) {
        lateinit var sql: String
        val parameters = mutableMapOf<Int, Any?>()

        fun repository(): MarketDataRepository = MarketDataRepository(stub<DataSource> { method, _ ->
            check(method == "getConnection")
            stub<Connection> { connectionMethod, args ->
                when (connectionMethod) {
                    "prepareStatement" -> {
                        sql = args[0] as String
                        statement()
                    }
                    "close" -> null
                    else -> error("Unexpected Connection call: $connectionMethod")
                }
            }
        })

        private fun statement(): PreparedStatement = stub<PreparedStatement> { method, args ->
            when (method) {
                "setObject", "setBigDecimal", "setString" -> {
                    parameters[args[0] as Int] = args[1]
                    null
                }
                "executeUpdate" -> updateCount
                "executeQuery" -> resultSet()
                "close" -> null
                else -> error("Unexpected PreparedStatement call: $method")
            }
        }

        private fun resultSet(): ResultSet {
            var index = -1
            return stub<ResultSet> { method, args ->
                when (method) {
                    "next" -> ++index < rows.size
                    "getObject", "getString", "getBigDecimal" -> rows[index].getValue(args[0] as String)
                    "close" -> null
                    else -> error("Unexpected ResultSet call: $method")
                }
            }
        }
    }
}

private inline fun <reified T> stub(crossinline invoke: (String, Array<out Any?>) -> Any?): T =
    T::class.java.cast(Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
        invoke(method.name, args ?: emptyArray())
    })
