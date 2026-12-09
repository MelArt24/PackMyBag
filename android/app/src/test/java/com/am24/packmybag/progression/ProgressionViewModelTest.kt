package com.am24.packmybag.progression

import com.am24.packmybag.domain.*
import com.am24.packmybag.presentation.progression.ProgressionBanner
import com.am24.packmybag.presentation.progression.ProgressionViewModel
import java.time.Instant
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class ProgressionViewModelTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val session = MutableStateFlow<String?>(null)
    private val pollTicks = Channel<Unit>(Channel.UNLIMITED)
    private val backend = FakeProgression()
    private val model = ProgressionViewModel(session, backend, scope) { pollTicks.receive() }
    private val state get() = model.state.value

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun establishesBaselineAndQueuesNewCodesBeforeFinalLevel() {
        val existing = unlock("EXISTING")
        backend.catalog = { listOf(existing) }
        backend.current = progress(1, 1)
        session.value = "first"
        assertTrue(state.queue.isEmpty())

        val first = unlock("FIRST")
        val second = unlock("SECOND")
        backend.catalog = { listOf(existing, second, first) }
        backend.current = progress(3, 3)
        model.refresh("first")
        val expected = listOf(ProgressionBanner.Unlock(first), ProgressionBanner.Unlock(second), ProgressionBanner.LevelUp(3))
        assertEquals(expected, state.queue)
        model.refresh("first")
        assertEquals(expected, state.queue)
        model.dismiss("first", expected.first())
        assertEquals(expected.drop(1), state.queue)
    }

    @Test
    fun defersLevelUntilCatalogCatchesUpWithProfile() {
        session.value = "first"
        backend.current = progress(3, 1)
        model.refresh("first")
        assertEquals(3L, state.progression?.level)
        assertTrue(state.queue.isEmpty())
        val earned = unlock("NEW")
        backend.catalog = { listOf(earned) }
        model.refresh("first")
        assertEquals(listOf(ProgressionBanner.Unlock(earned), ProgressionBanner.LevelUp(3)), state.queue)
    }

    @Test
    fun explicitUnlockSurvivesFailedBaselineAndSubsequentCatalogResponses() {
        val earned = unlock("LONG_VIEW")
        backend.catalog = { throw ProgressionException(ProgressionProblem.Connection) }
        backend.profileProblem = ProgressionProblem.Service
        session.value = "first"
        backend.event = { ProgressionEventResult(listOf(earned), progress(1, 1)) }
        model.yearHistoryDisplayed("first", "asset") { true }
        assertEquals(listOf(ProgressionBanner.Unlock(earned)), state.queue)
        assertEquals(1, state.progression?.unlockedAchievements)
        assertNull(state.profile)
        assertEquals(ProgressionProblem.Connection, state.catalogProblem)

        backend.catalog = { listOf(earned, unlock("EXISTING")) }
        backend.profileProblem = null
        backend.current = progress(1, 2)
        model.refresh("first")
        model.yearHistoryDisplayed("first", "otherAsset") { true }
        assertEquals(1, backend.submissions)
        assertEquals(2, state.catalog?.size)
        assertEquals(listOf(ProgressionBanner.Unlock(earned)), state.queue)
    }

    @Test
    fun serializesRefreshWithAnInFlightEventAndRetainsItsUnlock() {
        val earned = unlock("LONG_VIEW")
        backend.catalog = { listOf(earned.copy(isUnlocked = false, unlockedAt = null)) }
        session.value = "first"
        val pending = CompletableDeferred<ProgressionEventResult>()
        backend.event = { pending.await() }
        model.yearHistoryDisplayed("first", "asset") { true }
        model.refresh("first")
        assertEquals(1, backend.catalogCalls)
        backend.current = progress(2, 1)
        pending.complete(ProgressionEventResult(listOf(earned), backend.current))
        assertEquals(earned, state.catalog?.single())
        val expected = listOf(ProgressionBanner.Unlock(earned), ProgressionBanner.LevelUp(2))
        assertEquals(expected, state.queue)
        backend.catalog = { listOf(earned) }
        model.refresh("first")
        assertEquals(expected, state.queue)
    }

    @Test
    fun coalescesRefreshesAndFollowsUpAfterSuccessfulMutations() {
        val pending = CompletableDeferred<List<Achievement>>()
        backend.catalog = { pending.await() }
        session.value = "first"
        model.refresh("first")
        model.refresh("first", afterMutation = true)
        model.refresh("first", afterMutation = true)
        assertEquals(1, backend.catalogCalls)
        pending.complete(emptyList())
        assertEquals(2, backend.catalogCalls)
        assertFalse(state.refreshing)
    }

    @Test
    fun preservesProfileAndCatalogIndependentlyOnFailure() {
        val earned = unlock("EXISTING")
        backend.catalog = { listOf(earned) }
        session.value = "first"
        backend.profileProblem = ProgressionProblem.MissingProfile
        backend.catalog = { emptyList() }
        model.refresh("first")
        assertEquals("first", state.profile?.userId)
        assertEquals(ProgressionProblem.MissingProfile, state.profileProblem)
        assertNull(state.catalogProblem)

        backend.profileProblem = null
        backend.catalog = { throw ProgressionException(ProgressionProblem.Connection) }
        model.refresh("first")
        assertNull(state.profileProblem)
        assertEquals(listOf(earned), state.catalog)
        assertEquals(ProgressionProblem.Connection, state.catalogProblem)
    }

    @Test
    fun resubmitsOnlyOnExplicitRetryAndSuppressesDuplicateEvents() {
        session.value = "first"
        val pending = CompletableDeferred<ProgressionEventResult>()
        backend.event = { pending.await() }
        model.yearHistoryDisplayed("first", "asset") { true }
        model.yearHistoryDisplayed("first", "asset") { true }
        assertEquals(1, backend.submissions)
        pending.completeExceptionally(ProgressionException(ProgressionProblem.Connection))
        assertEquals(ProgressionProblem.Connection, state.eventProblem)
        model.yearHistoryDisplayed("first", "asset") { true }
        assertEquals(1, backend.submissions)

        val earned = unlock("LONG_VIEW")
        backend.event = {
            backend.catalog = { listOf(earned) }
            backend.current = progress(2, 1)
            ProgressionEventResult(listOf(earned), backend.current)
        }
        model.yearHistoryDisplayed("first", "asset", retry = true) { true }
        model.refresh("first")
        model.yearHistoryDisplayed("first", "another") { true }
        assertEquals(2, backend.submissions)
        assertNull(state.eventProblem)
        assertEquals(listOf(ProgressionBanner.Unlock(earned), ProgressionBanner.LevelUp(2)), state.queue)
    }

    @Test
    fun rechecksVisibilityBeforeSendingAnEventWaitingForRefresh() {
        val pending = CompletableDeferred<List<Achievement>>()
        backend.catalog = { pending.await() }
        session.value = "first"
        var visible = true
        model.yearHistoryDisplayed("first", "asset") { visible }
        visible = false
        pending.complete(emptyList())
        assertEquals(0, backend.submissions)
    }

    @Test
    fun stopsPollingWhenForegroundCollectionEndsAndWhenSignedOut() {
        session.value = "first"
        val foreground = scope.launch { model.pollWhileForeground() }
        val started = backend.catalogCalls
        pollTicks.trySend(Unit)
        assertEquals(started + 1, backend.catalogCalls)
        foreground.cancel()
        pollTicks.trySend(Unit)
        assertEquals(started + 1, backend.catalogCalls)

        session.value = null
        scope.launch { model.pollWhileForeground() }
        pollTicks.trySend(Unit)
        assertEquals(started + 1, backend.catalogCalls)
        session.value = "second"
        assertTrue(backend.catalogCalls > started + 1)
    }

    @Test
    fun rejectsObsoleteResponsesAndClearsQueueOnLogout() {
        lateinit var result: Continuation<List<Achievement>>
        backend.catalog = { id -> if (id == "first") suspendCoroutine { result = it } else emptyList() }
        session.value = "first"
        session.value = "second"
        result.resume(listOf(unlock("FIRST_ACCOUNT")))
        assertEquals("second", state.profile?.userId)
        assertEquals(emptyList<Achievement>(), state.catalog)
        assertTrue(state.queue.isEmpty())

        backend.catalog = { listOf(unlock("SECOND_ACCOUNT")) }
        backend.current = progress(2, 1)
        model.refresh("second")
        assertEquals(2, state.queue.size)
        session.value = null
        assertTrue(state.queue.isEmpty())
        assertNull(state.profile)
        assertNull(state.catalog)
        assertNull(state.eventProblem)
    }

    private class FakeProgression : ProgressionRepository {
        var current = progress(1, 0)
        var catalog: suspend (String) -> List<Achievement> = { emptyList() }
        var event: suspend () -> ProgressionEventResult = { error("Unexpected progression event") }
        var profileProblem: ProgressionProblem? = null
        var catalogCalls = 0
        var submissions = 0

        override suspend fun profile(sessionId: String): AccountProfile {
            profileProblem?.let { throw ProgressionException(it) }
            return AccountProfile(sessionId, "Investor", "test@example.com", Instant.EPOCH, current)
        }

        override suspend fun achievements(sessionId: String): List<Achievement> {
            catalogCalls++
            return catalog(sessionId)
        }

        override suspend fun viewYearHistory(sessionId: String, assetId: String): ProgressionEventResult {
            submissions++
            return event()
        }
    }
}

private fun progress(level: Long, unlocked: Int) =
    Progression(20, level, 0, 100, 20, 80, 100, 0.2, unlocked, 12)

private fun unlock(code: String) =
    Achievement(code, code, "Description", 20, "icon", null, true, Instant.EPOCH)
