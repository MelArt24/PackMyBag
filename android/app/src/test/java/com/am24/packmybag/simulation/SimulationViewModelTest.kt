package com.am24.packmybag.simulation

import com.am24.packmybag.domain.Simulation
import com.am24.packmybag.domain.SimulationException
import com.am24.packmybag.domain.SimulationProblem
import com.am24.packmybag.domain.SimulationRepository
import com.am24.packmybag.domain.parseInitialBalance
import com.am24.packmybag.presentation.simulation.SimulationStatus
import com.am24.packmybag.presentation.simulation.SimulationViewModel
import java.math.BigDecimal
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SimulationViewModelTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val session = MutableStateFlow<String?>(null)
    private val repository = FakeRepository()
    private val progressionRefreshes = mutableListOf<String>()
    private val model = SimulationViewModel(session, repository, scope, onCreated = { progressionRefreshes += it })
    private val status get() = model.state.value?.status
    private val active = Simulation(
        "550e8400-e29b-41d4-a716-446655440001",
        BigDecimal("100.00"),
        BigDecimal("0.00"),
        "2026-12-03T08:00:00Z",
    )

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun validatesRangeAndPrecisionWithoutRounding() {
        for (input in listOf("100", "100.0", "100.01", "20000.00")) {
            assertEquals(BigDecimal(input), parseInitialBalance(input))
        }
        for (input in listOf("", "99.99", "20000.01", "100.000", "1e2", "+100", " 100", "100.", "100,50")) {
            assertNull(input, parseInitialBalance(input))
        }
    }

    @Test
    fun zeroCashIsActiveAndLogoutClearsState() {
        repository.lookup = { active }
        session.value = "first"
        assertEquals(SimulationStatus.Active(active), status)
        session.value = null
        assertNull(model.state.value)
        repository.lookup = { null }
        session.value = "second"
        assertEquals(SimulationStatus.ChooseAmount(), status)
    }

    @Test
    fun successfulCreationAcceptsOneSubmissionWhilePending() {
        session.value = "first"
        assertEquals(SimulationStatus.ChooseAmount(), status)
        model.create("first", "100.001")
        assertEquals(
            SimulationStatus.ChooseAmount(problem = SimulationProblem.InvalidAmount),
            status,
        )
        val result = CompletableDeferred<Simulation>()
        repository.post = { result.await() }
        model.create("first", "100.25")
        model.create("first", "500")
        assertEquals(SimulationStatus.ChooseAmount(submitting = true), status)
        assertEquals(listOf(BigDecimal("100.25")), repository.amounts)
        assertEquals(emptyList<String>(), progressionRefreshes)
        result.complete(active)
        assertEquals(SimulationStatus.Active(active), status)
        assertEquals(listOf("first"), progressionRefreshes)
    }

    @Test
    fun lookupFailuresRequireRetryBeforeSelection() {
        repository.lookup = { throw SimulationException(SimulationProblem.Connection) }
        session.value = "first"
        model.create("first", "100")
        assertEquals(SimulationStatus.Failed(SimulationProblem.Connection), status)
        assertEquals(emptyList<BigDecimal>(), repository.amounts)

        repository.lookup = { throw SimulationException(SimulationProblem.Service) }
        model.retry("first")
        assertEquals(SimulationStatus.Failed(SimulationProblem.Service), status)

        repository.lookup = { null }
        model.retry("first")
        assertEquals(SimulationStatus.ChooseAmount(), status)
    }

    @Test
    fun conflictRecoversWithExistingSimulation() {
        session.value = "first"
        repository.post = { throw SimulationException(SimulationProblem.Conflict) }
        repository.lookup = { active }
        model.create("first", "100")
        assertEquals(listOf("first", "first"), repository.lookups)
        assertEquals(SimulationStatus.Active(active), status)
    }

    @Test
    fun uncertainCreationBlocksAnotherPostUntilLookupConfirmsAbsence() {
        session.value = "first"
        repository.post = { throw SimulationException(SimulationProblem.Connection) }
        repository.lookup = { throw SimulationException(SimulationProblem.Service) }
        model.create("first", "100")
        assertEquals(SimulationStatus.Failed(SimulationProblem.Service), status)
        model.create("first", "100")
        assertEquals(1, repository.amounts.size)

        repository.lookup = { null }
        model.retry("first")
        assertEquals(SimulationStatus.ChooseAmount(), status)
    }

    @Test
    fun lateResultAndCallbacksFromPreviousSessionAreIgnored() {
        lateinit var lateResult: Continuation<Simulation?>
        repository.lookup = { id ->
            if (id == "first") suspendCoroutine { lateResult = it } else null
        }
        session.value = "first"
        assertEquals(SimulationStatus.Loading, status)
        session.value = null
        assertNull(model.state.value)
        session.value = "second"
        lateResult.resume(active)
        model.create("first", "100")
        assertEquals("second", model.state.value?.sessionId)
        assertEquals(SimulationStatus.ChooseAmount(), status)
        assertEquals(emptyList<BigDecimal>(), repository.amounts)
    }

    private class FakeRepository : SimulationRepository {
        val lookups = mutableListOf<String>()
        val amounts = mutableListOf<BigDecimal>()
        var lookup: suspend (String) -> Simulation? = { null }
        var post: suspend (BigDecimal) -> Simulation = { error("Unexpected creation request") }

        override suspend fun getActive(sessionId: String): Simulation? {
            lookups += sessionId
            return lookup(sessionId)
        }

        override suspend fun create(sessionId: String, amount: BigDecimal): Simulation {
            amounts += amount
            return post(amount)
        }
    }
}
