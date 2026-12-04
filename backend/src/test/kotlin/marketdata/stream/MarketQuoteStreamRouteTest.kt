package com.am24.marketdata.stream

import com.am24.AccessTokens
import com.am24.configureSecurity
import com.am24.marketdata.MarketDataSource
import com.am24.marketdata.quotes.QuoteStatus
import com.am24.marketdata.quotes.TradingSessionStatus
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.websocket.WebSocketException
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.routing.routing
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.Base64
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.time.Duration.Companion.seconds

class MarketQuoteStreamRouteTest {
    @Test
    fun authenticatesUpgradeStreamsQuotesAndClosesAtExpiry() = runBlocking {
        val config = MapApplicationConfig(
            "auth.jwtSigningKey" to Base64.getEncoder().encodeToString(ByteArray(32) { 1 }),
        )
        val tokens = AccessTokens(config)
        val asset = QuoteStreamState(
            UUID.randomUUID().toString(), "AAPL", null, null, null, null, null,
            QuoteStatus.UNAVAILABLE, TradingSessionStatus.OPEN, false,
        )
        val broadcaster = MarketQuoteBroadcaster(1.seconds)
        broadcaster.publish(listOf(asset))
        val issuedAt = Instant.now().truncatedTo(ChronoUnit.SECONDS)
        val expiresAt = issuedAt.plusSeconds(AccessTokens.LIFETIME_SECONDS)
        val nearExpiry = Clock.fixed(expiresAt.minusSeconds(2), ZoneOffset.UTC)
        val server = embeddedServer(Netty, host = "127.0.0.1", port = 0) {
            configureSecurity(tokens)
            configureMarketQuoteWebSockets()
            routing { marketQuoteStreamRoutes(broadcaster, nearExpiry) }
        }.start(wait = false)
        try {
            val port = server.engine.resolvedConnectors().single().port
            val url = "ws://127.0.0.1:$port/market/quotes/stream"
            HttpClient(CIO) { install(WebSockets) }.use { socketClient ->
                val expired = tokens.issue(UUID.randomUUID(), UUID.randomUUID(), issuedAt.minusSeconds(60), 30)
                withTimeout(5.seconds) {
                    for (token in listOf(null, "invalid", expired)) {
                        val failure = assertFailsWith<WebSocketException> {
                            socketClient.webSocketSession(url) {
                                if (token != null) header(HttpHeaders.Authorization, "Bearer $token")
                            }
                        }
                        assertEquals("Handshake exception, expected status code 101 but was 401", failure.message)
                    }
                    val valid = tokens.issue(UUID.randomUUID(), UUID.randomUUID(), issuedAt)
                    socketClient.webSocket(url, request = { header(HttpHeaders.Authorization, "Bearer $valid") }) {
                        val first = assertIs<Frame.Text>(incoming.receive())
                        assertEquals(
                            QuoteStreamMessage(QuoteMessageType.SNAPSHOT, listOf(asset)),
                            Json.decodeFromString<QuoteStreamMessage>(first.readText()),
                        )
                        val updated = asset.copy(
                            priceUsd = "1.000000000000001",
                            quotedAt = Instant.now().toString(),
                            source = MarketDataSource.TIINGO,
                            quoteStatus = QuoteStatus.FRESH,
                            isTradable = true,
                        )
                        broadcaster.publish(listOf(updated))
                        val next = assertIs<Frame.Text>(incoming.receive())
                        assertEquals(
                            QuoteStreamMessage(QuoteMessageType.UPDATE, listOf(updated)),
                            Json.decodeFromString<QuoteStreamMessage>(next.readText()),
                        )
                        assertEquals(CloseReason.Codes.VIOLATED_POLICY.code, closeReason.await()?.code)
                    }
                }
            }
        } finally {
            broadcaster.stop()
            server.stop(0, 1_000)
        }
    }
}
