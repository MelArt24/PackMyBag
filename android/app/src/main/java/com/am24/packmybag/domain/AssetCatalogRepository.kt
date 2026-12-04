package com.am24.packmybag.domain

import java.math.BigDecimal
import java.util.UUID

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

internal enum class AssetCatalogProblem { Connection, SessionExpired, Service }

internal class AssetCatalogException(val problem: AssetCatalogProblem) : Exception()

internal interface AssetCatalogRepository {
    suspend fun list(sessionId: String, type: String? = null, search: String? = null): List<CatalogAsset>
    suspend fun find(sessionId: String, id: UUID): CatalogAsset?
}