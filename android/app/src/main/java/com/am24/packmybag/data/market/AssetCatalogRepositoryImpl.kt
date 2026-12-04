package com.am24.packmybag.data.market

import com.am24.packmybag.data.auth.AuthRepositoryImpl
import com.am24.packmybag.data.network.ApiHttpClient
import com.am24.packmybag.domain.AssetCatalogException
import com.am24.packmybag.domain.AssetCatalogProblem
import com.am24.packmybag.domain.AssetCatalogRepository
import com.am24.packmybag.domain.AuthException
import com.am24.packmybag.domain.AuthProblem
import com.am24.packmybag.domain.CatalogAsset
import java.net.URLEncoder
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

internal class AssetCatalogRepositoryImpl(
    private val http: ApiHttpClient,
    private val auth: AuthRepositoryImpl,
) : AssetCatalogRepository {
    override suspend fun list(sessionId: String, type: String?, search: String?): List<CatalogAsset> {
        val parameters = buildList {
            type?.let { add("type=" + URLEncoder.encode(it, "UTF-8")) }
            search?.trim()?.takeIf { it.isNotEmpty() }?.let { add("search=" + URLEncoder.encode(it, "UTF-8")) }
        }
        val path = if (parameters.isEmpty()) "assets" else parameters.joinToString("&", prefix = "assets?")
        val response = request(sessionId, path)
        if (response.status != 200) invalidCatalogResponse()
        return decodeAssetList(response.body)
    }

    override suspend fun find(sessionId: String, id: UUID): CatalogAsset? {
        val response = request(sessionId, "assets/$id")
        return when (response.status) {
            200 -> decodeAsset(response.body).also { if (it.id != id) invalidCatalogResponse() }
            404 -> null
            else -> invalidCatalogResponse()
        }
    }

    private suspend fun request(sessionId: String, path: String) = try {
        auth.authenticatedRequest(sessionId) { token ->
            http.request("GET", path, bearer = token) { it == 200 }
        }
    } catch (failure: AuthException) {
        val problem = when (failure.problem) {
            AuthProblem.Connection -> AssetCatalogProblem.Connection
            AuthProblem.SessionExpired -> AssetCatalogProblem.SessionExpired
            else -> AssetCatalogProblem.Service
        }
        throw AssetCatalogException(problem)
    }
}

private val catalogJson = Json { ignoreUnknownKeys = true }
private val decimal = Regex("[0-9]+(?:\\.[0-9]+)?")

internal fun decodeAsset(body: String): CatalogAsset = decodeCatalog<AssetResponse>(body).toDomain()

internal fun decodeAssetList(body: String): List<CatalogAsset> =
    decodeCatalog<List<AssetResponse>>(body).map { it.toDomain() }

private inline fun <reified T> decodeCatalog(body: String): T = try {
    catalogJson.decodeFromString<T>(body)
} catch (_: SerializationException) {
    invalidCatalogResponse()
}

private fun invalidCatalogResponse(): Nothing = throw AssetCatalogException(AssetCatalogProblem.Service)

@Serializable
private data class AssetResponse(
    val id: String,
    val typeCode: String,
    val ticker: String,
    val name: String,
    val marketCode: String,
    val quoteCurrency: String,
    val unit: String,
    val quantityStep: String,
) {
    fun toDomain(): CatalogAsset {
        val uuid = try {
            UUID.fromString(id)
        } catch (_: IllegalArgumentException) {
            invalidCatalogResponse()
        }
        if (!uuid.toString().equals(id, ignoreCase = true) || !decimal.matches(quantityStep)) {
            invalidCatalogResponse()
        }
        val step = quantityStep.toBigDecimal()
        if (step.signum() <= 0) invalidCatalogResponse()
        return CatalogAsset(uuid, typeCode, ticker, name, marketCode, quoteCurrency, unit, step)
    }
}