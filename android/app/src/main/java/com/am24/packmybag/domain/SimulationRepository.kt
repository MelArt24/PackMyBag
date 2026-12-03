package com.am24.packmybag.domain

import java.math.BigDecimal

internal data class Simulation(
    val id: String,
    val initialCashUsd: BigDecimal,
    val cashBalanceUsd: BigDecimal,
    val startedAt: String,
)

internal enum class SimulationProblem {
    InvalidAmount,
    Connection,
    Service,
    Conflict,
}

internal class SimulationException(val problem: SimulationProblem) : Exception()

internal interface SimulationRepository {
    suspend fun getActive(sessionId: String): Simulation?
    suspend fun create(sessionId: String, amount: BigDecimal): Simulation
}

private val amountFormat = Regex("[0-9]+(\\.[0-9]{1,2})?")
private val startingBalanceRange = BigDecimal("100")..BigDecimal("20000")

internal fun parseInitialBalance(input: String): BigDecimal? {
    if (!amountFormat.matches(input)) return null
    return input.toBigDecimalOrNull()?.takeIf { it in startingBalanceRange }
}
