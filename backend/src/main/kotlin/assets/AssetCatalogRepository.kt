package com.am24.assets

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.sql.Connection
import java.sql.ResultSet
import java.util.UUID
import javax.sql.DataSource

internal data class CatalogAsset(
    val id: UUID,
    val typeCode: String,
    val ticker: String,
    val name: String,
    val marketCode: String,
    val quoteCurrency: String,
    val unit: String,
    val quantityStep: BigDecimal,
)

private const val ACTIVE_ASSETS = """
    SELECT id, type_code, ticker, name, market_code, quote_currency, unit, quantity_step
    FROM assets
    WHERE is_active
"""

internal class AssetCatalogRepository(private val dataSource: DataSource) {
    /** Returns null when the supplied type does not exist, and an empty list when no assets match. */
    suspend fun listActive(type: String?, search: String?): List<CatalogAsset>? = withContext(Dispatchers.IO) {
        dataSource.connection.use { connection ->
            if (type != null) {
                val known = connection.prepareStatement("SELECT 1 FROM asset_types WHERE code = ?").use { statement ->
                    statement.setString(1, type)
                    statement.executeQuery().use { it.next() }
                }
                if (!known) return@withContext null
            }

            val sql = buildString {
                append(ACTIVE_ASSETS)
                if (type != null) append(" AND type_code = ?")
                if (search != null) append(" AND (strpos(lower(ticker), lower(?)) > 0 OR strpos(lower(name), lower(?)) > 0)")
                append(" ORDER BY ticker, market_code, id")
            }
            connection.prepareStatement(sql).use { statement ->
                var index = 1
                if (type != null) statement.setString(index++, type)
                if (search != null) {
                    statement.setString(index++, search)
                    statement.setString(index, search)
                }
                statement.executeQuery().use { rows ->
                    buildList {
                        while (rows.next()) add(rows.readAsset())
                    }
                }
            }
        }
    }

    suspend fun findActive(id: UUID): CatalogAsset? = withContext(Dispatchers.IO) {
        dataSource.connection.use { connection -> connection.findActiveAsset(id) }
    }
}

internal fun Connection.findActiveAsset(id: UUID, lockForTrade: Boolean = false): CatalogAsset? {
    val lock = if (lockForTrade) " FOR SHARE" else ""
    return prepareStatement("$ACTIVE_ASSETS AND id = ?$lock").use { statement ->
        statement.setObject(1, id)
        statement.executeQuery().use { rows -> if (rows.next()) rows.readAsset() else null }
    }
}

private fun ResultSet.readAsset() = CatalogAsset(
    id = getObject("id", UUID::class.java),
    typeCode = getString("type_code"),
    ticker = getString("ticker"),
    name = getString("name"),
    marketCode = getString("market_code"),
    quoteCurrency = getString("quote_currency"),
    unit = getString("unit"),
    quantityStep = getBigDecimal("quantity_step"),
)
