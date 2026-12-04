package com.am24.packmybag.data.market

import com.am24.packmybag.domain.AuthException
import com.am24.packmybag.domain.AuthProblem
import com.am24.packmybag.domain.MarketQuotesState
import com.am24.packmybag.domain.QuoteConnectionStatus
import com.am24.packmybag.domain.QuoteStatus
import com.am24.packmybag.domain.QuoteSyncStatus
import java.util.Collections
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

internal interface MarketQuotesAuth {
    val authenticatedSessionId: StateFlow<String?>
    suspend fun accessTokenFor(expectedSession: String, rejectedToken: String? = null): String
    suspend fun rejectAccessToken(expectedSession: String, token: String)
}

/** Start, stop and stream callbacks run on the supplied main-thread scope. */
internal class MarketQuotesRepository(
    scope: CoroutineScope,
    private val auth: MarketQuotesAuth,
    private val transport: MarketQuotesTransport,
    private val waitBeforeRetry: suspend (Long) -> Unit = { delay(it) },
) {
    private val request = MutableStateFlow<Request?>(null)
    private val mutableState = MutableStateFlow(MarketQuotesState())
    val state = mutableState.asStateFlow()
    private var stateSession: String? = null

    init {
        scope.launch {
            try {
                combine(request, auth.authenticatedSessionId) { wanted, session ->
                    if (stateSession != session) {
                        stateSession = session
                        mutableState.value = MarketQuotesState()
                    }
                    wanted?.takeIf { it.session == session }
                }.collectLatest { wanted ->
                    if (wanted != null) connect(wanted)
                }
            } finally {
                stop()
            }
        }
    }

    fun start(session: String) {
        if (request.value?.session != session && auth.authenticatedSessionId.value == session) {
            request.value = Request(session)
        }
    }

    fun stop() {
        request.value = null
        publishOffline(QuoteConnectionStatus.STOPPED)
    }

    private suspend fun connect(wanted: Request) {
        var backoff = 1_000L
        var rejectedToken: String? = null
        val context = currentCoroutineContext()
        fun isCurrent(): Boolean {
            if (request.value !== wanted || auth.authenticatedSessionId.value != wanted.session) return false
            context.ensureActive()
            return true
        }

        while (isCurrent()) {
            publishOffline(QuoteConnectionStatus.CONNECTING)
            var synchronizedAt: Long? = null
            var receiving = false
            try {
                val token = auth.accessTokenFor(wanted.session, rejectedToken)
                if (!isCurrent()) return
                receiving = true
                val end = transport.stream(
                    token,
                    onConnected = {
                        if (receiving && isCurrent()) {
                            mutableState.value = mutableState.value.copy(
                                connection = QuoteConnectionStatus.CONNECTED,
                                synchronization = QuoteSyncStatus.AWAITING_SNAPSHOT,
                            )
                        }
                    },
                    onBatch = { batch ->
                        if (receiving && isCurrent()) {
                            require((batch.type == QuoteBatchType.SNAPSHOT) == (synchronizedAt == null))
                            val quotes = if (synchronizedAt != null) mutableState.value.quotes + batch.quotes else batch.quotes
                            mutableState.value = MarketQuotesState(
                                quotes = Collections.unmodifiableMap(LinkedHashMap(quotes)),
                                connection = QuoteConnectionStatus.CONNECTED,
                                synchronization = QuoteSyncStatus.SYNCHRONIZED,
                            )
                            if (synchronizedAt == null) {
                                synchronizedAt = System.nanoTime()
                                rejectedToken = null
                            }
                        }
                    },
                )
                receiving = false
                if (!isCurrent()) return
                if (end == QuoteStreamEnd.AUTH_REJECTED) {
                    if (rejectedToken != null) {
                        publishOffline(QuoteConnectionStatus.AUTH_REQUIRED)
                        auth.rejectAccessToken(wanted.session, token)
                        return
                    }
                    rejectedToken = token
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: AuthException) {
                if (!isCurrent()) return
                when (failure.problem) {
                    AuthProblem.SessionExpired -> {
                        publishOffline(QuoteConnectionStatus.AUTH_REQUIRED)
                        return
                    }
                    AuthProblem.Connection, AuthProblem.Service, AuthProblem.RateLimited -> Unit
                    else -> {
                        publishOffline(QuoteConnectionStatus.FAILED)
                        return
                    }
                }
            } catch (failure: Exception) {
                if (!isCurrent()) return
                // Loss of transport or an invalid batch requires a new snapshot.
            } finally {
                receiving = false
            }
            publishOffline(QuoteConnectionStatus.RETRYING)
            if (synchronizedAt?.let { System.nanoTime() - it >= 30_000_000_000L } == true) {
                backoff = 1_000L
            }
            waitBeforeRetry(backoff)
            backoff = (backoff * 2).coerceAtMost(60_000L)
        }
    }

    private fun publishOffline(status: QuoteConnectionStatus) {
        val previous = mutableState.value
        val quotes = if (stateSession != auth.authenticatedSessionId.value) emptyMap() else
            previous.quotes.mapValues { (_, quote) ->
                if (quote.quoteStatus == QuoteStatus.FRESH || quote.isTradable) {
                    quote.copy(
                        quoteStatus = if (quote.quoteStatus == QuoteStatus.FRESH) QuoteStatus.STALE else quote.quoteStatus,
                        isTradable = false,
                    )
                } else quote
            }
        mutableState.value = MarketQuotesState(
            quotes = Collections.unmodifiableMap(quotes),
            connection = status,
        )
    }

    private class Request(val session: String)
}