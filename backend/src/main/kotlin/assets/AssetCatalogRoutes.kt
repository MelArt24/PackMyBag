package com.am24.assets

import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
internal data class AssetResponse(
    val id: String,
    val typeCode: String,
    val ticker: String,
    val name: String,
    val marketCode: String,
    val quoteCurrency: String,
    val unit: String,
    val quantityStep: String,
)

internal fun Route.assetCatalogRoutes(
    listActive: suspend (String?, String?) -> List<CatalogAsset>?,
    findActive: suspend (UUID) -> CatalogAsset?,
) {
    authenticate {
        get("/assets") {
            val type = call.request.queryParameters["type"]
            val search = call.request.queryParameters["search"]?.trim()?.takeIf { it.isNotEmpty() }
            if (search != null && search.codePointCount(0, search.length) > 150) {
                call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Invalid field", "field" to "search"))
                return@get
            }

            val assets = listActive(type, search)
            if (assets == null) {
                call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Invalid field", "field" to "type"))
            } else {
                call.respond(assets.map { it.toResponse() })
            }
        }

        get("/assets/{id}") {
            val rawId = call.parameters["id"]
            val id = rawId?.let(::parseAssetId)
            if (id == null) {
                call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Invalid field", "field" to "id"))
                return@get
            }

            val asset = findActive(id)
            if (asset == null) {
                call.respond(HttpStatusCode.NotFound, mapOf("error" to "Asset not found"))
            } else {
                call.respond(asset.toResponse())
            }
        }
    }
}

internal fun parseAssetId(value: String): UUID? = try {
    UUID.fromString(value).takeIf { it.toString().equals(value, ignoreCase = true) }
} catch (_: IllegalArgumentException) {
    null
}

private fun CatalogAsset.toResponse() = AssetResponse(
    id = id.toString(),
    typeCode = typeCode,
    ticker = ticker,
    name = name,
    marketCode = marketCode,
    quoteCurrency = quoteCurrency,
    unit = unit,
    quantityStep = quantityStep.toPlainString(),
)
