package com.am24.marketdata

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.ResponseException
import io.ktor.client.plugins.websocket.WebSocketException
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.ClosedSendChannelException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.slf4j.LoggerFactory
import java.io.IOException
import java.nio.channels.UnresolvedAddressException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

class TiingoWebSocketClient {
    private val collecting = AtomicBoolean()

    /** Collect once at a time per client. Cancelling collection releases the connection. */
    fun priceUpdates(tickers: Collection<String>): Flow<MarketPriceUpdate> =
        priceUpdates(tickers) {}

    internal fun priceUpdates(
        tickers: Collection<String>,
        onReconnect: () -> Unit,
    ): Flow<MarketPriceUpdate> {
        val subscribedTickers = tickers.mapTo(linkedSetOf(), ::normalizeTiingoTicker)

        require(subscribedTickers.isNotEmpty() && subscribedTickers.none { it.isEmpty() }) {
            "At least one ticker is required and tickers must not be blank"
        }

        return channelFlow {
            check(collecting.compareAndSet(false, true)) { "A Tiingo stream is already active" }
            try {
                val apiToken = System.getenv("TIINGO_API_TOKEN")?.trim()?.takeIf { it.isNotEmpty() }
                    ?: throw TiingoException("TIINGO_API_TOKEN is missing")
                val subscription = buildJsonObject {
                    put("eventName", "subscribe")
                    put("authorization", apiToken)
                    putJsonObject("eventData") {
                        put("thresholdLevel", 6)
                        putJsonArray("tickers") { subscribedTickers.forEach { add(it) } }
                    }
                }.toString()
                HttpClient(CIO) {
                    expectSuccess = true
                    followRedirects = false
                    install(HttpTimeout) { connectTimeoutMillis = 3_000 }
                    install(WebSockets) {
                        pingIntervalMillis = 20_000
                        maxFrameSize = 64 * 1024L
                    }
                }.use { client ->
                    var previouslyConfirmed = false
                    var backoff = 1.seconds
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        var confirmedAt: TimeSource.Monotonic.ValueTimeMark? = null
                        try {
                            client.webSocket("wss://api.tiingo.com/equity/intraday") {
                                send(Frame.Text(subscription))
                                val deadline = TimeSource.Monotonic.markNow() + 30.seconds
                                while (true) {
                                    val frame = if (confirmedAt == null) {
                                        withTimeoutOrNull(-deadline.elapsedNow()) { incoming.receiveCatching() }
                                            ?: break
                                    } else {
                                        incoming.receiveCatching()
                                    }
                                    frame.exceptionOrNull()?.let { throw it }
                                    val value = frame.getOrNull()
                                    if (value == null) {
                                        val code = withTimeoutOrNull(1.seconds) { closeReason.await() }?.code?.toInt()
                                        if (code in permanentCloseCodes) {
                                            throw TiingoException("Tiingo closed the WebSocket with policy or protocol error ($code)")
                                        }
                                        break
                                    }
                                    if (value !is Frame.Text) continue
                                    when (val message = decodeTiingoWebSocketMessage(value.readText(), subscribedTickers)) {
                                        is TiingoWebSocketMessage.Price -> this@channelFlow.send(message.update)
                                        TiingoWebSocketMessage.Subscribed -> {
                                            if (confirmedAt == null) {
                                                confirmedAt = TimeSource.Monotonic.markNow()
                                                if (previouslyConfirmed) onReconnect()
                                                previouslyConfirmed = true
                                                logger.info("Tiingo WebSocket subscription confirmed")
                                            }
                                        }
                                        is TiingoWebSocketMessage.Error -> {
                                            if (message.code?.isRetryable() != true) {
                                                throw TiingoException("Tiingo rejected the WebSocket stream (${message.code ?: "unknown code"})")
                                            }
                                            break
                                        }
                                        TiingoWebSocketMessage.Heartbeat, TiingoWebSocketMessage.Ignored -> Unit
                                    }
                                }
                            }
                        } catch (error: ResponseException) {
                            val status = error.response.status.value
                            if (!status.isRetryable()) {
                                throw TiingoException("Tiingo rejected the WebSocket upgrade (HTTP $status)")
                            }
                        } catch (_: IOException) {
                            // Retry network failures without logging provider payloads.
                        } catch (_: UnresolvedAddressException) {
                            // DNS failures may recover.
                        } catch (_: WebSocketException) {
                            // The upgrade or socket failed before a stream could continue.
                        } catch (_: ClosedSendChannelException) {
                            // The peer may close before the subscription can be sent.
                        } catch (_: CancellationException) {
                            // A socket can cancel its channels independently of the collector.
                            currentCoroutineContext().ensureActive()
                        }
                        currentCoroutineContext().ensureActive()
                        if (confirmedAt?.elapsedNow()?.let { it >= 60.seconds } == true) {
                            backoff = 1.seconds
                        }
                        logger.warn("Tiingo WebSocket ended or failed. Reconnecting in {}.", backoff)
                        delay(backoff)
                        backoff = (backoff * 2).coerceAtMost(60.seconds)
                    }
                }
            } finally {
                collecting.set(false)
            }
        }
    }

    private companion object {
        val logger = LoggerFactory.getLogger(TiingoWebSocketClient::class.java)
        val permanentCloseCodes = setOf(1002, 1003, 1007, 1008, 1009)

        fun Int.isRetryable(): Boolean = this == 408 || this == 429 || this in 500..599
    }
}
