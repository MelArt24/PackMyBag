package com.am24.simulation

import kotlinx.coroutines.runBlocking
import java.sql.SQLException
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class SimulationServiceTest {
    @Test
    fun progressionRunsOnlyAfterSuccessfulCreationAndCannotFailTheResponse() = runBlocking {
        val userId = UUID.randomUUID()
        val cash = "100".toBigDecimal()
        val simulation = Simulation(UUID.randomUUID(), cash, cash, Instant.EPOCH)
        var created: Simulation? = null
        var calls = 0
        var fail = false
        val service = SimulationService(
            readActive = { created },
            createSimulation = { _, _ ->
                if (fail) throw SQLException("Injected creation failure")
                if (created != null) null else simulation.also { created = it }
            },
            onCreated = { owner ->
                assertEquals(userId, owner)
                assertEquals(simulation, created)
                calls++
                error("Injected progression failure")
            },
        )

        assertEquals(simulation, service.create(userId, cash))
        assertNull(service.create(userId, cash))
        fail = true
        assertFailsWith<SQLException> { service.create(userId, cash) }
        assertEquals(1, calls)
    }
}
