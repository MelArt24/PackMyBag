package com.am24.packmybag.presentation.progression

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.am24.packmybag.domain.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class ProgressionUiState(
    val sessionId: String? = null,
    val profile: AccountProfile? = null,
    val progression: Progression? = null,
    val catalog: List<Achievement>? = null,
    val refreshing: Boolean = false,
    val profileProblem: ProgressionProblem? = null,
    val catalogProblem: ProgressionProblem? = null,
    val eventProblem: ProgressionProblem? = null,
    val eventInFlight: Boolean = false,
    val eventAsset: String? = null,
    val queue: List<ProgressionBanner> = emptyList(),
)

internal class ProgressionViewModel(
    private val session: StateFlow<String?>,
    private val repository: ProgressionRepository,
    scope: CoroutineScope? = null,
    private val waitForPoll: suspend () -> Unit = { delay(30_000) },
) : ViewModel() {
    private val workScope = scope ?: viewModelScope
    private val mutableState = MutableStateFlow(ProgressionUiState())
    val state = mutableState.asStateFlow()
    private var notifications = ProgressionNotifications()
    private var requests = Mutex()
    private var refreshJob: Job? = null
    private var eventJob: Job? = null
    private var refreshAgain = false
    private var yearViewAccepted = false
    private val failedEvents = mutableMapOf<String, ProgressionProblem>()
    private val eventUnlocks = mutableMapOf<String, Achievement>()

    init {
        workScope.launch { session.collect { syncSession() } }
    }

    private fun syncSession() {
        val id = session.value
        if (state.value.sessionId == id) return
        refreshJob?.cancel()
        eventJob?.cancel()
        refreshJob = null
        eventJob = null
        requests = Mutex()
        refreshAgain = false
        yearViewAccepted = false
        failedEvents.clear()
        eventUnlocks.clear()
        notifications = ProgressionNotifications()
        mutableState.value = ProgressionUiState(sessionId = id)
        if (id != null) refresh(id)
    }

    suspend fun pollWhileForeground() {
        session.collectLatest { id ->
            if (id != null) {
                refresh(id)
                while (currentCoroutineContext().isActive) {
                    waitForPoll()
                    refresh(id)
                }
            }
        }
    }

    fun refreshIfNeeded(id: String) {
        val current = state.value
        if (current.sessionId != id || current.profile == null || current.catalog == null ||
            current.profileProblem != null || current.catalogProblem != null
        ) refresh(id)
    }

    fun refresh(id: String, afterMutation: Boolean = false) {
        if (session.value != id) return
        if (state.value.sessionId != id) {
            syncSession()
            return
        }
        if (refreshJob?.isActive == true) {
            refreshAgain = refreshAgain || afterMutation
            return
        }
        mutableState.value = state.value.copy(refreshing = true)
        refreshJob = workScope.launch {
            do {
                refreshAgain = false
                requests.withLock {
                    if (session.value != id) return@launch
                    val catalog = fetch { repository.achievements(id) }
                    currentCoroutineContext().ensureActive()
                    if (session.value != id) return@launch
                    val profile = fetch { repository.profile(id) }
                    currentCoroutineContext().ensureActive()
                    if (session.value != id) return@launch
                    val current = state.value
                    val items = catalog.first?.let { latest ->
                        mergeCatalog(latest, current.catalog.orEmpty().filter { it.isUnlocked } + eventUnlocks.values)
                    }
                    val banners = items?.let { notifications.achievements(it) }.orEmpty()
                    val updatedProfile = profile.first ?: current.profile
                    val progression = profile.first?.progression ?: current.progression
                    val level = progression?.let { notifications.level(it, items ?: current.catalog) }
                    val longViewKnown = items.orEmpty().any { it.code == LONG_VIEW && it.isUnlocked }
                    mutableState.value = current.copy(
                        profile = updatedProfile,
                        progression = progression,
                        eventProblem = current.eventProblem.takeUnless { longViewKnown },
                        eventAsset = current.eventAsset.takeUnless { longViewKnown },
                        catalog = items ?: current.catalog,
                        profileProblem = profile.second,
                        catalogProblem = catalog.second,
                        queue = current.queue + banners + listOfNotNull(level),
                    )
                }
            } while (refreshAgain)
            mutableState.value = state.value.copy(refreshing = false)
        }
    }

    fun yearHistoryDisplayed(
        id: String,
        assetId: String,
        retry: Boolean = false,
        stillDisplayed: () -> Boolean,
    ) {
        val current = state.value
        if (session.value != id || current.sessionId != id || eventJob?.isActive == true ||
            !stillDisplayed() || yearViewAccepted || current.catalog.orEmpty().any { it.code == LONG_VIEW && it.isUnlocked }
        ) return
        val failure = failedEvents[assetId]
        if (failure != null && (!retry || !failure.canRetryEvent)) return
        mutableState.value = current.copy(eventInFlight = true)
        eventJob = workScope.launch {
            try {
                requests.withLock {
                    if (session.value != id || !stillDisplayed() ||
                        state.value.catalog.orEmpty().any { it.code == LONG_VIEW && it.isUnlocked }
                    ) return@withLock
                    mutableState.value = state.value.copy(eventProblem = null, eventAsset = assetId)
                    val (result, problem) = fetch { repository.viewYearHistory(id, assetId) }
                    currentCoroutineContext().ensureActive()
                    if (session.value != id) return@launch
                    val latest = state.value
                    if (result == null) {
                        failedEvents[assetId] = requireNotNull(problem)
                        mutableState.value = latest.copy(eventProblem = problem)
                        return@withLock
                    }
                    failedEvents.clear()
                    yearViewAccepted = true
                    val unlocks = result.newlyUnlockedAchievements
                    unlocks.filter { it.isUnlocked }.associateByTo(eventUnlocks) { it.code }
                    val banners = notifications.achievements(unlocks, explicit = true)
                    val catalog = latest.catalog?.let { mergeCatalog(it, unlocks) }
                    val level = notifications.level(result.progression, catalog)
                    mutableState.value = latest.copy(
                        profile = latest.profile?.copy(progression = result.progression),
                        progression = result.progression,
                        catalog = catalog,
                        eventAsset = null,
                        eventProblem = null,
                        queue = latest.queue + banners + listOfNotNull(level),
                    )
                    refresh(id, afterMutation = true)
                }
            } finally {
                if (session.value == id && state.value.sessionId == id) {
                    mutableState.value = state.value.copy(eventInFlight = false)
                }
            }
        }
    }

    fun dismiss(id: String, banner: ProgressionBanner) {
        val current = state.value
        if (session.value == id && current.sessionId == id && current.queue.firstOrNull() == banner) {
            mutableState.value = current.copy(queue = current.queue.drop(1))
        }
    }

    private suspend fun <T> fetch(block: suspend () -> T): Pair<T?, ProgressionProblem?> = try {
        block() to null
    } catch (failure: ProgressionException) {
        null to failure.problem
    }

    private fun mergeCatalog(latest: List<Achievement>, unlocks: List<Achievement>): List<Achievement> {
        val byCode = latest.associateBy { it.code }.toMutableMap()
        for (item in unlocks) {
            if (byCode[item.code]?.isUnlocked != true) byCode[item.code] = item
        }
        return byCode.values.sortedBy { it.code }
    }
}

internal val ProgressionProblem.canRetryEvent: Boolean
    get() = this == ProgressionProblem.Connection || this == ProgressionProblem.Service

private const val LONG_VIEW = "LONG_VIEW"
