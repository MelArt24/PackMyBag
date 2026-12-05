package com.am24.marketdata.persistence

import com.am24.marketdata.MarketQuote
import com.am24.marketdata.isSupported
import com.am24.marketdata.stream.QuoteStreamAsset
import java.math.BigDecimal
import java.sql.ResultSet
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID
import javax.sql.DataSource

internal data class StockAsset(
    val id: UUID,
    val ticker: String,
    val marketCode: String,
    val quoteCurrency: String,
)

internal data class LiquidityStock(
    val asset: StockAsset,
    val quantityStep: BigDecimal
)

internal data class StoredQuote(
    val assetId: UUID,
    val priceUsd: BigDecimal,
    val dayChangePct: BigDecimal?,
    val changeBasis: String?,
    val quotedAt: Instant,
    val source: String,
    val updatedAt: Instant,
)

private const val ACTIVE_STOCKS = """
    SELECT id, ticker, market_code, quote_currency
    FROM assets
    WHERE is_active AND type_code = 'STOCK'
"""

internal class MarketDataRepository(private val dataSource: DataSource) {
    fun listActiveQuoteAssets(): List<QuoteStreamAsset> = dataSource.connection.use { connection ->
        val sql = """
            SELECT id, ticker, market_code, quote_currency, type_code
            FROM assets WHERE is_active ORDER BY market_code, ticker, id
        """.trimIndent()
        connection.prepareStatement(sql).use { statement ->
            statement.executeQuery().use { rows ->
                buildList {
                    while (rows.next()) {
                        val asset = rows.readStockAsset()
                        add(QuoteStreamAsset(asset.id, asset.ticker, rows.getString("type_code") == "STOCK" &&
                            asset.isSupported()))
                    }
                }
            }
        }
    }

    fun listActiveStocks(): List<StockAsset> = dataSource.connection.use { connection ->
        connection.prepareStatement("$ACTIVE_STOCKS ORDER BY market_code, ticker").use { statement ->
            statement.executeQuery().use { rows ->
                buildList {
                    while (rows.next()) add(rows.readStockAsset())
                }
            }
        }
    }

    fun listLiquidityStocks(): List<LiquidityStock> = dataSource.connection.use { connection ->
        val sql = """
            SELECT id, ticker, market_code, quote_currency, quantity_step
            FROM assets
            WHERE is_active AND type_code = 'STOCK'
            ORDER BY market_code, ticker, id
        """.trimIndent()
        connection.prepareStatement(sql).use { statement ->
            statement.executeQuery().use { rows ->
                buildList {
                    while (rows.next()) add(LiquidityStock(rows.readStockAsset(), rows.getBigDecimal("quantity_step")))
                }
            }
        }
    }

    fun findActiveStock(assetId: UUID): StockAsset? = dataSource.connection.use { connection ->
        connection.prepareStatement("$ACTIVE_STOCKS AND id = ?").use { statement ->
            statement.setObject(1, assetId)
            statement.executeQuery().use { rows ->
                if (rows.next()) rows.readStockAsset() else null
            }
        }
    }

    fun findLatestQuote(assetId: UUID): StoredQuote? = dataSource.connection.use { connection ->
        val sql = """
            SELECT asset_id, price_usd, day_change_pct, change_basis, quoted_at, source, updated_at
            FROM asset_quotes
            WHERE asset_id = ?
        """.trimIndent()
        connection.prepareStatement(sql).use { statement ->
            statement.setObject(1, assetId)
            statement.executeQuery().use { rows ->
                if (rows.next()) rows.readStoredQuote() else null
            }
        }
    }

    fun upsertQuote(assetId: UUID, quote: MarketQuote): Boolean = dataSource.connection.use { connection ->
        val sql = """
            INSERT INTO asset_quotes (asset_id, price_usd, day_change_pct, change_basis, quoted_at, source, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, now())
            ON CONFLICT (asset_id) DO UPDATE SET
                price_usd = EXCLUDED.price_usd,
                day_change_pct = EXCLUDED.day_change_pct,
                change_basis = EXCLUDED.change_basis,
                quoted_at = EXCLUDED.quoted_at,
                source = EXCLUDED.source,
                updated_at = EXCLUDED.updated_at
            WHERE EXCLUDED.quoted_at > asset_quotes.quoted_at
        """.trimIndent()
        connection.prepareStatement(sql).use { statement ->
            statement.setObject(1, assetId)
            statement.setBigDecimal(2, quote.priceUsd)
            statement.setBigDecimal(3, quote.dayChangePct)
            statement.setString(4, quote.changeBasis?.name)
            statement.setObject(5, quote.quotedAt.atOffset(ZoneOffset.UTC))
            statement.setString(6, quote.source.name)
            statement.executeUpdate() == 1
        }
    }

    private fun ResultSet.readStockAsset() = StockAsset(
        id = getObject("id", UUID::class.java),
        ticker = getString("ticker"),
        marketCode = getString("market_code"),
        quoteCurrency = getString("quote_currency"),
    )

    private fun ResultSet.readStoredQuote() = StoredQuote(
        assetId = getObject("asset_id", UUID::class.java),
        priceUsd = getBigDecimal("price_usd"),
        dayChangePct = getBigDecimal("day_change_pct"),
        changeBasis = getString("change_basis"),
        quotedAt = getObject("quoted_at", OffsetDateTime::class.java).toInstant(),
        source = getString("source"),
        updatedAt = getObject("updated_at", OffsetDateTime::class.java).toInstant(),
    )
}
