package com.am24.progression

import com.am24.assets.parseAssetId
import io.ktor.http.BadContentTypeFormatException
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.createRouteScopedPlugin
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.request.contentType
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID

private val ProgressionNoStore = createRouteScopedPlugin("ProgressionNoStore") {
    onCall { call -> call.response.header(HttpHeaders.CacheControl, "no-store") }
}

internal fun Route.progressionRoutes(
    refresh: suspend (UUID) -> AccountProgression,
    handleEvent: suspend (UUID, ProgressionEvent) -> ProgressionEventResult,
) {
    authenticate {
        get("/profile") {
            val account = refresh(call.progressionUserId())
            call.respond(buildJsonObject {
                put("userId", account.userId.toString())
                put("nickname", account.nickname)
                put("email", account.email)
                put("createdAt", account.createdAt.toString())
                putProgression(account)
            })
        }.install(ProgressionNoStore)
        get("/achievements") {
            val account = refresh(call.progressionUserId())
            call.respond(buildJsonObject {
                put("achievements", JsonArray(account.achievements.sortedBy { it.code }.map { it.toJson() }))
            })
        }.install(ProgressionNoStore)
        post("/progression/events") {
            val contentType = try {
                call.request.contentType().withoutParameters()
            } catch (_: BadContentTypeFormatException) {
                null
            }
            if (contentType != ContentType.Application.Json) {
                call.respond(HttpStatusCode.UnsupportedMediaType, mapOf("error" to "Expected application/json"))
                return@post
            }
            try {
                val result = handleEvent(call.progressionUserId(), call.receiveProgressionEvent())
                call.respond(buildJsonObject {
                    put("newlyUnlockedAchievements", JsonArray(result.newlyUnlockedAchievements.map { it.toJson() }))
                    put("progression", buildJsonObject { putProgression(result.account) })
                })
            } catch (failure: InvalidEventBody) {
                call.respondInvalidEvent(failure.message, failure.field)
            } catch (failure: InvalidProgressionEvent) {
                when (failure.reason) {
                    ProgressionEventFailure.INVALID_TYPE -> call.respondInvalidEvent("Unsupported event type", "type")
                    ProgressionEventFailure.INVALID_PERIOD -> call.respondInvalidEvent("Unsupported period", "period")
                    ProgressionEventFailure.ASSET_NOT_FOUND -> call.respond(
                        HttpStatusCode.NotFound, mapOf("error" to "Asset not found", "code" to failure.reason.name),
                    )
                    ProgressionEventFailure.UNSUPPORTED_ASSET -> call.respond(
                        HttpStatusCode.UnprocessableEntity,
                        mapOf("error" to "Unsupported asset", "code" to failure.reason.name),
                    )
                }
            }
        }.install(ProgressionNoStore)
    }
}

private fun ApplicationCall.progressionUserId(): UUID =
    UUID.fromString(requireNotNull(principal<JWTPrincipal>()).payload.subject)

private val eventFields = setOf("type", "assetId", "period")

private class InvalidEventBody(override val message: String, val field: String? = null) : Exception(message)

private suspend fun ApplicationCall.receiveProgressionEvent(): ProgressionEvent {
    val body = try {
        Json.parseToJsonElement(receiveText()) as? JsonObject
    } catch (_: SerializationException) {
        null
    } catch (_: BadRequestException) {
        null
    } ?: throw InvalidEventBody("Invalid event JSON")
    body.keys.firstOrNull { it !in eventFields }?.let { throw InvalidEventBody("Unknown field", it) }

    val type = body.requiredString("type")
    val assetId = parseAssetId(body.requiredString("assetId"))
        ?: throw InvalidEventBody("Invalid asset UUID", "assetId")
    return ProgressionEvent(type, assetId, body.requiredString("period"))
}

private fun JsonObject.requiredString(field: String): String {
    val value = this[field] ?: throw InvalidEventBody("Missing required field", field)
    return (value as? JsonPrimitive)?.takeIf { it.isString }?.content
        ?: throw InvalidEventBody("Expected a string", field)
}

private suspend fun ApplicationCall.respondInvalidEvent(error: String, field: String?) {
    respond(HttpStatusCode.BadRequest, buildJsonObject {
        put("error", error)
        if (field != null) put("field", field)
    })
}

private fun JsonObjectBuilder.putProgression(account: AccountProgression) {
    val progress = account.progress
    put("totalXp", progress.totalXp)
    put("level", progress.level)
    put("currentLevelMinXp", progress.currentLevelMinXp)
    put("nextLevelMinXp", progress.nextLevelMinXp)
    put("xpIntoLevel", progress.xpIntoLevel)
    put("xpToNextLevel", progress.xpToNextLevel)
    put("xpRequiredForLevel", progress.xpRequiredForLevel)
    put("levelProgress", progress.levelProgress)
    put("unlockedAchievements", account.unlockedAchievements)
    put("totalAchievements", account.totalAchievements)
}

private fun Achievement.toJson(): JsonObject = buildJsonObject {
    put("code", code)
    put("name", name)
    put("description", description)
    put("xpReward", xpReward)
    put("iconKey", iconKey)
    put("unlockedColor", unlockedColor?.let(::JsonPrimitive) ?: JsonNull)
    put("isUnlocked", isUnlocked)
    put("unlockedAt", unlockedAt?.let { JsonPrimitive(it.toString()) } ?: JsonNull)
}
