package com.am24.packmybag.market

import com.am24.packmybag.data.market.MarketQuotesAuth
import com.am24.packmybag.data.market.MarketQuotesRepository
import com.am24.packmybag.data.market.MarketQuotesTransport
import com.am24.packmybag.data.market.QuoteBatch
import com.am24.packmybag.data.market.QuoteBatchType
import com.am24.packmybag.data.market.QuoteStreamEnd
import com.am24.packmybag.data.market.decodeQuoteBatch
import com.am24.packmybag.domain.QuoteChangeBasis
import com.am24.packmybag.domain.QuoteConnectionStatus
import com.am24.packmybag.domain.QuoteSource
import com.am24.packmybag.domain.QuoteStatus
import com.am24.packmybag.domain.QuoteSyncStatus
import com.am24.packmybag.domain.TradingSessionStatus
import java.math.BigDecimal
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketQuotesTest {
    @Test
    fun decodesSnapshotWithExactDecimalsAndNullableQuotes() {
        val batch = decodeQuoteBatch("""{"type":"SNAPSHOT","quotes":[$fresh,$unavailable]}""")
        assertEquals(QuoteBatchType.SNAPSHOT, batch.type)
        val available = batch.quotes.getValue("a")
        assertEquals(BigDecimal("123.456789012345678900"), available.priceUsd)
        assertEquals(BigDecimal("-0.000000000000000001"), available.dayChangePct)
        assertEquals(QuoteChangeBasis.PREVIOUS_CLOSE, available.changeBasis)
        assertEquals(QuoteSource.TIINGO, available.source)
        val missing = batch.quotes.getValue("b")
        assertEquals(QuoteStatus.UNAVAILABLE, missing.quoteStatus)
        assertEquals(TradingSessionStatus.CALENDAR_UNAVAILABLE, missing.tradingSessionStatus)
        assertNull(missing.priceUsd)
        assertNull(missing.quotedAt)
        assertNull(missing.dayChangePct)
        assertNull(missing.changeBasis)
        assertNull(missing.source)
    }

    @Test
    fun decodesUpdateWithRollingComparisonAndClosedSession() {
        val quote = fresh.replace("PREVIOUS_CLOSE", "ROLLING_24H")
            .replace("\"OPEN\"", "\"CLOSED\"").replace("true", "false")
        val batch = message("UPDATE", quote)
        assertEquals(QuoteBatchType.UPDATE, batch.type)
        assertEquals(QuoteChangeBasis.ROLLING_24H, batch.quotes.getValue("a").changeBasis)
        assertEquals(TradingSessionStatus.CLOSED, batch.quotes.getValue("a").tradingSessionStatus)
    }

    @Test
    fun appliesStatusOnlyUpdatesAndRequiresReplacementSnapshotAfterDisconnect() = scenario {
        repository.start("session")
        val first = attempts.receive()
        first.send(message("SNAPSHOT", fresh, unavailable))
        repository.state.first { it.synchronization == QuoteSyncStatus.SYNCHRONIZED }
        val stale = fresh.replace("FRESH", "STALE").replace("true", "false")
        first.send(message("UPDATE", stale))
        val updated = repository.state.first { it.quotes["a"]?.quoteStatus == QuoteStatus.STALE }
        assertEquals(setOf("a", "b"), updated.quotes.keys)
        assertEquals(message("SNAPSHOT", fresh).quotes.getValue("a").priceUsd, updated.quotes.getValue("a").priceUsd)
        assertEquals(message("SNAPSHOT", fresh).quotes.getValue("a").quotedAt, updated.quotes.getValue("a").quotedAt)
        first.send(message("UPDATE", fresh))
        repository.state.first { it.quotes["a"]?.isTradable == true }
        first.send(QuoteStreamEnd.DISCONNECTED)
        assertEquals(1_000L, retries.receive())
        assertEquals(QuoteConnectionStatus.RETRYING, repository.state.value.connection)
        assertFalse(repository.state.value.quotes.getValue("a").isTradable)
        assertEquals(QuoteStatus.STALE, repository.state.value.quotes.getValue("a").quoteStatus)
        retryPermits.send(Unit)

        val premature = attempts.receive()
        repository.state.first { it.synchronization == QuoteSyncStatus.AWAITING_SNAPSHOT }
        assertFalse(repository.state.value.quotes.getValue("a").isTradable)
        obsoleteCallbacks.first()(message("UPDATE", fresh))
        assertEquals(QuoteSyncStatus.AWAITING_SNAPSHOT, repository.state.value.synchronization)
        premature.send(message("UPDATE", unavailable))
        assertEquals(2_000L, retries.receive())
        assertEquals(setOf("a", "b"), repository.state.value.quotes.keys)
        retryPermits.send(Unit)

        attempts.receive().send(message("SNAPSHOT", unavailable))
        val replaced = repository.state.first { it.synchronization == QuoteSyncStatus.SYNCHRONIZED }
        assertEquals(setOf("b"), replaced.quotes.keys)
        assertEquals(1, maxActive)
    }

    @Test
    fun refreshesRejectedTokenOnceThenClearsInvalidSession() = scenario {
        repository.start("session")
        attempts.receive().send(QuoteStreamEnd.AUTH_REJECTED)
        retries.receive()
        retryPermits.send(Unit)
        val second = attempts.receive()
        assertEquals(listOf(null, "old"), rejectedTokens)
        assertEquals(listOf("old", "renewed"), usedTokens)
        second.send(QuoteStreamEnd.AUTH_REJECTED)
        repository.state.first { it.connection == QuoteConnectionStatus.STOPPED }
        assertEquals("renewed", invalidatedToken)
        assertTrue(repository.state.value.quotes.isEmpty())
        assertTrue(attempts.tryReceive().isFailure)
    }

    @Test
    fun stopsOnBackgroundAndLogoutAndIgnoresObsoleteCallbacks() = scenario {
        repository.start("session")
        repository.start("session")
        val first = attempts.receive()
        first.send(message("SNAPSHOT", fresh))
        repository.state.first { it.synchronization == QuoteSyncStatus.SYNCHRONIZED }
        assertTrue(attempts.tryReceive().isFailure)

        repository.stop()
        repository.start("session")
        val second = attempts.receive()
        assertEquals(1, maxActive)
        obsoleteCallbacks.first()(message("UPDATE", fresh))
        assertEquals(QuoteSyncStatus.AWAITING_SNAPSHOT, repository.state.value.synchronization)
        second.send(message("SNAPSHOT", fresh))
        repository.state.first { it.synchronization == QuoteSyncStatus.SYNCHRONIZED }
        second.send(QuoteStreamEnd.DISCONNECTED)
        retries.receive()
        sessions.value = null
        repository.state.first { it.quotes.isEmpty() && it.connection == QuoteConnectionStatus.STOPPED }
        repository.start("session")
        assertTrue(attempts.tryReceive().isFailure)
    }

    @Test
    fun cancellationStopsTransportAndDoesNotReconnect() = scenario {
        repository.start("session")
        attempts.receive()
        job.cancelAndJoin()
        assertEquals(0, active)
        assertEquals(QuoteConnectionStatus.STOPPED, repository.state.value.connection)
        assertTrue(retries.tryReceive().isFailure)
    }

    @Test
    fun capsBackoffAndCancelsPendingRetryWhenStopped() = scenario {
        repository.start("session")
        val delays = listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 32_000L, 60_000L, 60_000L)
        for ((index, expected) in delays.withIndex()) {
            attempts.receive().send(QuoteStreamEnd.DISCONNECTED)
            assertEquals(expected, retries.receive())
            if (index < delays.lastIndex) retryPermits.send(Unit)
        }
        repository.stop()
        assertEquals(QuoteConnectionStatus.STOPPED, repository.state.value.connection)
        assertTrue(attempts.tryReceive().isFailure)
    }

    private fun scenario(test: suspend Fixture.() -> Unit) {
        runBlocking {
            withTimeout(5_000) {
                val job = Job(coroutineContext[Job])
                val fixture = Fixture(kotlinx.coroutines.CoroutineScope(coroutineContext + job), job)
                try {
                    fixture.test()
                } finally {
                    job.cancelAndJoin()
                }
            }
        }
    }

    private class Fixture(scope: kotlinx.coroutines.CoroutineScope, val job: Job) {
        val sessions = MutableStateFlow<String?>("session")
        val attempts = Channel<Channel<Any>>(Channel.UNLIMITED)
        val retries = Channel<Long>(Channel.UNLIMITED)
        val retryPermits = Channel<Unit>()
        val usedTokens = mutableListOf<String>()
        val rejectedTokens = mutableListOf<String?>()
        val obsoleteCallbacks = mutableListOf<(QuoteBatch) -> Unit>()
        var invalidatedToken: String? = null
        var active = 0
        var maxActive = 0

        private val auth = object : MarketQuotesAuth {
            override val authenticatedSessionId = sessions
            override suspend fun accessTokenFor(expectedSession: String, rejectedToken: String?): String {
                assertEquals(sessions.value, expectedSession)
                rejectedTokens += rejectedToken
                return if (rejectedToken == null) "old" else "renewed"
            }

            override suspend fun rejectAccessToken(expectedSession: String, token: String) {
                invalidatedToken = token
                sessions.value = null
            }
        }

        private val transport = object : MarketQuotesTransport {
            override suspend fun stream(
                accessToken: String,
                onConnected: () -> Unit,
                onBatch: (QuoteBatch) -> Unit,
            ): QuoteStreamEnd {
                val events = Channel<Any>()
                usedTokens += accessToken
                obsoleteCallbacks += onBatch
                active++
                maxActive = maxOf(maxActive, active)
                try {
                    onConnected()
                    attempts.send(events)
                    while (true) {
                        when (val event = events.receive()) {
                            is QuoteBatch -> onBatch(event)
                            is QuoteStreamEnd -> return event
                        }
                    }
                } finally {
                    active--
                }
            }
        }

        val repository = MarketQuotesRepository(scope, auth, transport) {
            retries.send(it)
            retryPermits.receive()
        }
    }

    private companion object {
        val fresh = """
            {"assetId":"a","ticker":"AAPL","priceUsd":"123.456789012345678900",
             "quotedAt":"2026-12-04T16:00:00Z","dayChangePct":"-0.000000000000000001",
             "changeBasis":"PREVIOUS_CLOSE","source":"TIINGO","quoteStatus":"FRESH",
             "tradingSessionStatus":"OPEN","isTradable":true}
        """.trimIndent()
        val unavailable = """
            {"assetId":"b","ticker":"MSFT","priceUsd":null,"quotedAt":null,"dayChangePct":null,
             "changeBasis":null,"source":null,"quoteStatus":"UNAVAILABLE",
             "tradingSessionStatus":"CALENDAR_UNAVAILABLE","isTradable":false}
        """.trimIndent()

        fun message(type: String, vararg quotes: String) =
            decodeQuoteBatch("""{"type":"$type","quotes":[${quotes.joinToString()}]}""")
    }
}