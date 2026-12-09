package com.am24.simulation

import com.am24.progression.evaluateProgressionSafely
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.util.UUID

internal class SimulationService(
    private val readActive: (UUID) -> Simulation?,
    private val createSimulation: (UUID, BigDecimal) -> Simulation?,
    private val onCreated: suspend (UUID) -> Unit = {},
) {
    constructor(repository: SimulationRepository, onCreated: suspend (UUID) -> Unit = {}) :
        this(repository::findActive, repository::create, onCreated)

    suspend fun findActive(userId: UUID): Simulation? = withContext(Dispatchers.IO) {
        readActive(userId)
    }

    suspend fun create(userId: UUID, initialCashUsd: BigDecimal): Simulation? {
        val simulation = withContext(Dispatchers.IO) {
            createSimulation(userId, initialCashUsd)
        }
        if (simulation != null) evaluateProgressionSafely("simulation creation") { onCreated(userId) }
        return simulation
    }
}

private val initialCashFormat = Regex("""[0-9]+(\.[0-9]{1,2})?""")
private val minimumInitialCash = BigDecimal("100")
private val maximumInitialCash = BigDecimal("20000")

internal fun parseInitialCash(value: String): BigDecimal? {
    if (!initialCashFormat.matches(value)) return null
    return value.toBigDecimalOrNull()?.takeIf { it in minimumInitialCash..maximumInitialCash }
}
