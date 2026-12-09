package com.am24.packmybag.data.progression

import com.am24.packmybag.data.auth.AuthRepositoryImpl
import com.am24.packmybag.data.network.ApiHttpClient
import com.am24.packmybag.data.network.HttpResponse
import com.am24.packmybag.domain.*
import java.time.Instant
import java.time.format.DateTimeParseException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal class ProgressionApi(
    private val send: suspend (sessionId: String, method: String, path: String, body: String?) -> HttpResponse,
) : ProgressionRepository {
    constructor(http: ApiHttpClient, auth: AuthRepositoryImpl) : this({ session, method, path, body ->
        auth.authenticatedRequest(session) { token ->
            http.request(method, path, body = body, bearer = token) { it == 200 }
        }
    })

    override suspend fun profile(sessionId: String): AccountProfile =
        request(sessionId, "profile") { json.decodeFromString<ProfileDto>(it).toDomain() }

    override suspend fun achievements(sessionId: String): List<Achievement> =
        request(sessionId, "achievements") {
            json.decodeFromString<CatalogDto>(it).achievements.map(AchievementDto::toDomain)
        }

    override suspend fun viewYearHistory(sessionId: String, assetId: String): ProgressionEventResult =
        request(sessionId, "progression/events", json.encodeToString(HistoryViewedDto(
            type = "ASSET_HISTORY_VIEWED", assetId = assetId, period = "1Y",
        ))) {
            val dto = json.decodeFromString<EventResultDto>(it)
            ProgressionEventResult(dto.newlyUnlockedAchievements.map(AchievementDto::toDomain), dto.progression.toDomain())
        }

    private suspend fun <T> request(
        session: String,
        path: String,
        body: String? = null,
        decode: (String) -> T,
    ): T {
        try {
            val response = send(session, if (body == null) "GET" else "POST", path, body)
            if (response.status == 200) {
                if (path == "profile" && (response.body.isBlank() || response.body.trim() == "null")) {
                    throw ProgressionException(ProgressionProblem.MissingProfile)
                }
                return decode(response.body)
            }
            throw ProgressionException(when (response.status) {
                400, 415 -> ProgressionProblem.InvalidEvent
                401 -> ProgressionProblem.SessionExpired
                404 -> if (path == "profile") ProgressionProblem.MissingProfile else ProgressionProblem.AssetNotFound
                422 -> ProgressionProblem.UnsupportedAsset
                else -> ProgressionProblem.Service
            })
        } catch (failure: AuthException) {
            throw ProgressionException(when (failure.problem) {
                AuthProblem.Connection -> ProgressionProblem.Connection
                AuthProblem.SessionExpired -> ProgressionProblem.SessionExpired
                else -> ProgressionProblem.Service
            })
        } catch (_: IllegalArgumentException) {
            throw ProgressionException(ProgressionProblem.Service)
        } catch (_: DateTimeParseException) {
            throw ProgressionException(ProgressionProblem.Service)
        }
    }
}

private val json = Json { ignoreUnknownKeys = true }

@Serializable
private data class ProfileDto(
    val userId: String,
    val nickname: String,
    val email: String,
    val createdAt: String,
    val totalXp: Long,
    val level: Long,
    val currentLevelMinXp: Long,
    val nextLevelMinXp: Long,
    val xpIntoLevel: Long,
    val xpToNextLevel: Long,
    val xpRequiredForLevel: Long,
    val levelProgress: Double,
    val unlockedAchievements: Int,
    val totalAchievements: Int,
) {
    fun toDomain() = AccountProfile(userId, nickname, email, Instant.parse(createdAt),
        ProgressionDto(totalXp, level, currentLevelMinXp, nextLevelMinXp, xpIntoLevel,
            xpToNextLevel, xpRequiredForLevel, levelProgress, unlockedAchievements, totalAchievements).toDomain())
}

@Serializable
private data class ProgressionDto(
    val totalXp: Long,
    val level: Long,
    val currentLevelMinXp: Long,
    val nextLevelMinXp: Long,
    val xpIntoLevel: Long,
    val xpToNextLevel: Long,
    val xpRequiredForLevel: Long,
    val levelProgress: Double,
    val unlockedAchievements: Int,
    val totalAchievements: Int,
) {
    fun toDomain(): Progression {
        require(levelProgress in 0.0..<1.0)
        return Progression(totalXp, level, currentLevelMinXp, nextLevelMinXp, xpIntoLevel,
            xpToNextLevel, xpRequiredForLevel, levelProgress, unlockedAchievements, totalAchievements)
    }
}

@Serializable
private data class AchievementDto(
    val code: String,
    val name: String,
    val description: String,
    val xpReward: Long,
    val iconKey: String,
    val unlockedColor: String?,
    val isUnlocked: Boolean,
    val unlockedAt: String?,
) {
    fun toDomain() = Achievement(code, name, description, xpReward, iconKey,
        unlockedColor, isUnlocked, unlockedAt?.let(Instant::parse))
}

@Serializable
private data class CatalogDto(val achievements: List<AchievementDto>)

@Serializable
private data class HistoryViewedDto(val type: String, val assetId: String, val period: String)

@Serializable
private data class EventResultDto(
    val newlyUnlockedAchievements: List<AchievementDto>,
    val progression: ProgressionDto,
)
