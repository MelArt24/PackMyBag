package com.am24.packmybag.data.simulation

import com.am24.packmybag.data.auth.AuthRepositoryImpl
import com.am24.packmybag.data.network.ApiHttpClient
import com.am24.packmybag.domain.AuthException
import com.am24.packmybag.domain.AuthProblem
import com.am24.packmybag.domain.Simulation
import com.am24.packmybag.domain.SimulationException
import com.am24.packmybag.domain.SimulationProblem
import com.am24.packmybag.domain.SimulationRepository
import java.math.BigDecimal
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

@Serializable
private data class CreateSimulationRequest(val initialCashUsd: String)

@Serializable
private data class SimulationResponse(
    val id: String,
    val initialCashUsd: String,
    val cashBalanceUsd: String,
    val startedAt: String,
)

@Serializable
private data class ErrorResponse(val error: String, val field: String? = null)

internal class SimulationRepositoryImpl(
    private val http: ApiHttpClient,
    private val auth: AuthRepositoryImpl,
) : SimulationRepository {
    private val json = Json { ignoreUnknownKeys = true }
    private val moneyFormat = Regex("[0-9]+\\.[0-9]{2}")

    override suspend fun getActive(sessionId: String): Simulation? {
        val (status, body) = request(sessionId, "GET", "simulations/active") {
            it == 200 || it == 404
        }
        return when (status) {
            200 -> simulation(body)
            404 if decode<ErrorResponse>(body)?.error == "Active simulation not found" -> null
            else -> throw SimulationException(SimulationProblem.Service)
        }
    }

    override suspend fun create(sessionId: String, amount: BigDecimal): Simulation {
        val (status, body) = request(
            sessionId, "POST", "simulations",
            json.encodeToString(CreateSimulationRequest(amount.setScale(2).toPlainString())),
        ) { it == 201 || it == 400 }
        return when (status) {
            201 -> simulation(body)
            409 -> throw SimulationException(SimulationProblem.Conflict)
            400 -> {
                val problem = if (decode<ErrorResponse>(body) == ErrorResponse("Invalid field", "initialCashUsd")) {
                    SimulationProblem.InvalidAmount
                } else SimulationProblem.Service
                throw SimulationException(problem)
            }
            else -> throw SimulationException(SimulationProblem.Service)
        }
    }

    private suspend fun request(
        sessionId: String,
        method: String,
        path: String,
        body: String? = null,
        readBody: (Int) -> Boolean,
    ) = try {
        auth.authenticatedRequest(sessionId) { token ->
            http.request(method, path, body, token, readBody = readBody)
        }
    } catch (failure: AuthException) {
        val problem = if (failure.problem == AuthProblem.Connection) SimulationProblem.Connection
        else SimulationProblem.Service
        throw SimulationException(problem)
    }

    private fun simulation(body: String): Simulation {
        val response = decode<SimulationResponse>(body)
            ?: throw SimulationException(SimulationProblem.Service)
        if (response.id.isBlank() ||
            response.startedAt.isBlank() ||
            !moneyFormat.matches(response.initialCashUsd) ||
            !moneyFormat.matches(response.cashBalanceUsd)
        ) {
            throw SimulationException(SimulationProblem.Service)
        }
        return Simulation(
            response.id,
            response.initialCashUsd.toBigDecimal(),
            response.cashBalanceUsd.toBigDecimal(),
            response.startedAt,
        )
    }

    private inline fun <reified T> decode(body: String): T? = try {
        json.decodeFromString<T>(body)
    } catch (_: SerializationException) {
        null
    }
}
