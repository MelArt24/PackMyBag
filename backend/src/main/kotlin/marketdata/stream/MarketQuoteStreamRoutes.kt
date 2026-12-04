package com.am24.marketdata.stream

import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.application.log
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.routing.Route
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.ChannelResult
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import java.time.Clock
import java.time.Instant
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toKotlinDuration

internal fun Application.configureMarketQuoteWebSockets() {
    install(WebSockets) {
        pingPeriodMillis = 20_000
        timeoutMillis = 15_000
        maxFrameSize = 64 * 1024L
        channels {
            incoming = bounded(8)
            outgoing = bounded(1)
        }
    }
}

internal fun Route.marketQuoteStreamRoutes(broadcaster: MarketQuoteBroadcaster, clock: Clock = Clock.systemUTC()) {
    authenticate {
        webSocket("/market/quotes/stream") {
            val logger = call.application.log
            val expiresAt = checkNotNull(call.principal<JWTPrincipal>()?.payload?.expiresAt).toInstant()
            try {
                val end = runUntilQuoteTokenExpires(expiresAt, clock) { streamQuotes(broadcaster) }
                    ?: CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Access token expired")
                if (end.code == RECONNECT) logger.warn("Market quote stream closed ({})", end.message)
                withTimeoutOrNull(2.seconds) { close(end) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                logger.warn("Market quote connection failed ({})", failure.javaClass.simpleName)
                withTimeoutOrNull(2.seconds) {
                    close(CloseReason(CloseReason.Codes.INTERNAL_ERROR, "Quote stream failed"))
                }
            }
        }
    }
}

internal suspend fun <T : Any> runUntilQuoteTokenExpires(
    expiresAt: Instant,
    clock: Clock,
    block: suspend () -> T,
): T? = withTimeoutOrNull(java.time.Duration.between(clock.instant(), expiresAt).toKotlinDuration()) { block() }

private suspend fun DefaultWebSocketServerSession.streamQuotes(broadcaster: MarketQuoteBroadcaster): CloseReason {
    val subscription = broadcaster.subscribe() ?: return CloseReason(RECONNECT, "Quotes initializing")
    try {
        return coroutineScope {
            val reader = launch { for (ignored in incoming) { /* This stream is server-to-client. */ } }
            try {
                var end: CloseReason? = null
                while (end == null) {
                    val result = select<ChannelResult<QuoteStreamMessage>?> {
                        reader.onJoin { null }
                        subscription.onReceiveCatching { it }
                    }
                    val message = result?.getOrNull()
                    end = when {
                        result == null -> CloseReason(CloseReason.Codes.NORMAL, "Disconnected")
                        result.exceptionOrNull() is SlowQuoteSubscriber -> CloseReason(RECONNECT, "Client too slow")
                        message == null -> CloseReason(CloseReason.Codes.GOING_AWAY, "Server stopping")
                        else -> {
                            val written = withTimeoutOrNull(5.seconds) {
                                send(Frame.Text(Json.encodeToString(message)))
                                flush()
                                true
                            }
                            if (written == true) null else CloseReason(RECONNECT, "Write timed out")
                        }
                    }
                }
                end
            } finally {
                reader.cancel()
            }
        }
    } finally {
        broadcaster.unsubscribe(subscription)
    }
}

private const val RECONNECT: Short = 1013
