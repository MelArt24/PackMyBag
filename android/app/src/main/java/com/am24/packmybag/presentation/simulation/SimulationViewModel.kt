package com.am24.packmybag.presentation.simulation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.am24.packmybag.domain.Simulation
import com.am24.packmybag.domain.SimulationException
import com.am24.packmybag.domain.SimulationProblem
import com.am24.packmybag.domain.SimulationRepository
import com.am24.packmybag.domain.parseInitialBalance
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal sealed interface SimulationStatus {

    data object Loading : SimulationStatus

    data class ChooseAmount(
        val submitting: Boolean = false,
        val problem: SimulationProblem? = null,
    ) : SimulationStatus

    data class Active(val simulation: Simulation) : SimulationStatus

    data class Failed(val problem: SimulationProblem) : SimulationStatus
}

internal data class SimulationUiState(
    val sessionId: String,
    val status: SimulationStatus
)

internal class SimulationViewModel(
    val session: StateFlow<String?>,
    private val repository: SimulationRepository,
    scope: CoroutineScope? = null,
    private val onCreated: (String) -> Unit = {},
) : ViewModel() {
    private val workScope = scope ?: viewModelScope

    private val _state = MutableStateFlow<SimulationUiState?>(null)
    val state = _state.asStateFlow()

    private var request: Job? = null
    private val activeRefresh = Mutex()

    init {
        workScope.launch {
            session.collect { sessionId ->
                request?.cancel()
                request = null
                _state.value = null
                if (sessionId != null) startLookup(sessionId)
            }
        }
    }

    fun retry(sessionId: String) {
        val current = _state.value
        if (session.value == sessionId && current?.sessionId == sessionId &&
            current.status is SimulationStatus.Failed
        ) {
            startLookup(sessionId)
        }
    }

    fun activeSimulation(sessionId: String): Simulation? {
        val current = state.value?.takeIf { it.sessionId == sessionId && session.value == sessionId }
        return (current?.status as? SimulationStatus.Active)?.simulation
    }

    suspend fun refreshActive(sessionId: String): Boolean = activeRefresh.withLock {
        val requestedSimulation = activeSimulation(sessionId)?.id ?: return false
        val active = try {
            repository.getActive(sessionId)
        } catch (_: SimulationException) {
            return false
        } ?: return false
        if (activeSimulation(sessionId)?.id != requestedSimulation) return false
        publish(sessionId, SimulationStatus.Active(active))
        return true
    }

    fun create(sessionId: String, input: String) {
        val current = _state.value ?: return
        val selection = current.status as? SimulationStatus.ChooseAmount ?: return
        if (current.sessionId != sessionId || session.value != sessionId || selection.submitting) return

        val amount = parseInitialBalance(input)
        if (amount == null) {
            publish(sessionId, SimulationStatus.ChooseAmount(problem = SimulationProblem.InvalidAmount))
            return
        }
        publish(sessionId, SimulationStatus.ChooseAmount(submitting = true))
        request = workScope.launch {
            try {
                publish(
                    sessionId,
                    SimulationStatus.Active(
                        repository.create(sessionId, amount)
                    )
                )
                if (session.value == sessionId) onCreated(sessionId)
            } catch (failure: SimulationException) {
                if (session.value != sessionId) return@launch
                if (failure.problem == SimulationProblem.InvalidAmount) {
                    publish(sessionId, SimulationStatus.ChooseAmount(problem = failure.problem))
                } else {
                    publish(sessionId, SimulationStatus.Loading)
                    lookup(sessionId, failure.problem)
                }
            }
        }
    }

    private fun startLookup(sessionId: String) {
        publish(sessionId, SimulationStatus.Loading)
        request = workScope.launch {
            lookup(sessionId)
        }
    }

    private suspend fun lookup(
        sessionId: String,
        creationProblem: SimulationProblem? = null
    ) {
        try {
            val active = repository.getActive(sessionId)
            val result = if (active == null) SimulationStatus.ChooseAmount(problem = creationProblem)
            else SimulationStatus.Active(active)
            publish(sessionId, result)
        } catch (failure: SimulationException) {
            publish(sessionId, SimulationStatus.Failed(failure.problem))
        }
    }

    private fun publish(sessionId: String, status: SimulationStatus) {
        if (session.value == sessionId) _state.value = SimulationUiState(sessionId, status)
    }
}
