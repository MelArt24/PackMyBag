package com.am24.simulation

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.util.UUID

internal class SimulationService(private val repository: SimulationRepository) {
    suspend fun findActive(userId: UUID): Simulation? = withContext(Dispatchers.IO) {
        repository.findActive(userId)
    }

    suspend fun create(userId: UUID, initialCashUsd: BigDecimal): Simulation? =
        withContext(Dispatchers.IO) {
            repository.create(userId, initialCashUsd)
        }
}

private val initialCashFormat = Regex("""[0-9]+(\.[0-9]{1,2})?""")
private val minimumInitialCash = BigDecimal("100")
private val maximumInitialCash = BigDecimal("20000")

internal fun parseInitialCash(value: String): BigDecimal? {
    if (!initialCashFormat.matches(value)) return null
    return value.toBigDecimalOrNull()?.takeIf { it in minimumInitialCash..maximumInitialCash }
}
