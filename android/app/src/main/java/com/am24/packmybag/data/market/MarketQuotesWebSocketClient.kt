package com.am24.packmybag.data.market

import com.am24.packmybag.data.network.validatedApiBaseUrl
import com.am24.packmybag.domain.MarketQuote
import com.am24.packmybag.domain.QuoteChangeBasis
import com.am24.packmybag.domain.QuoteSource
import com.am24.packmybag.domain.QuoteStatus
import com.am24.packmybag.domain.TradingSessionStatus
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.call.body
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.prepareGet
import io.ktor.http.HttpStatusCode
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import java.io.IOException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.Duration.Companion.milliseconds

internal enum class QuoteBatchType { SNAPSHOT, UPDATE }
internal data class QuoteBatch(val type: QuoteBatchType, val quotes: Map<String, MarketQuote>)
internal enum class QuoteStreamEnd { AUTH_REJECTED, DISCONNECTED }

internal interface MarketQuotesTransport {
    suspend fun stream(
        accessToken: String,
        onConnected: () -> Unit,
        onBatch: (QuoteBatch) -> Unit,
    ): QuoteStreamEnd
}

internal class MarketQuotesWebSocketClient(
    private val baseUrl: String,
    private val debug: Boolean,
) : MarketQuotesTransport {
    private val client = HttpClient(CIO) {
        followRedirects = false
        install(WebSockets) {
            maxFrameSize = 1024L * 1024
            pingIntervalMillis = 20_000
        }
    }

    fun close() = client.close()

    override suspend fun stream(
        accessToken: String,
        onConnected: () -> Unit,
        onBatch: (QuoteBatch) -> Unit,
    ): QuoteStreamEnd {
        val base = validatedApiBaseUrl(baseUrl, debug)
        val scheme = if (base.scheme == "https") "wss" else "ws"
        val endpoint = "$scheme:${base.toASCIIString().substringAfter(':').trimEnd('/')}/market/quotes/stream"
        return client.prepareGet(endpoint) { bearerAuth(accessToken) }.execute { response ->
            when (response.status) {
                HttpStatusCode.Unauthorized -> QuoteStreamEnd.AUTH_REJECTED
                HttpStatusCode.SwitchingProtocols -> {
                    val session = response.body<DefaultClientWebSocketSession>()
                    try {
                        receiveQuotes(session, onConnected, onBatch)
                    } finally {
                        if (!session.closeReason.isCompleted) session.cancel()
                    }
                }
                else -> QuoteStreamEnd.DISCONNECTED
            }
        }
    }

    private suspend fun receiveQuotes(
        session: DefaultClientWebSocketSession,
        onConnected: () -> Unit,
        onBatch: (QuoteBatch) -> Unit,
    ): QuoteStreamEnd {
        onConnected()
        val first = withTimeoutOrNull(15_000.milliseconds) { session.incoming.receiveCatching() }
            ?: throw IOException("Market quote snapshot timed out")
        first.exceptionOrNull()?.let { throw it }
        first.getOrNull()?.let { frame ->
            onBatch(decodeFrame(frame))
            for (update in session.incoming) onBatch(decodeFrame(update))
        }
        return if (session.closeReason.await()?.code?.toInt() == 1008) QuoteStreamEnd.AUTH_REJECTED
        else QuoteStreamEnd.DISCONNECTED
    }


    private fun decodeFrame(frame: Frame): QuoteBatch {
        if (frame !is Frame.Text) throw IOException("Expected a market quote text frame")
        return decodeQuoteBatch(frame.readText())
    }
}

private val quoteJson = Json { ignoreUnknownKeys = true }

internal fun decodeQuoteBatch(text: String): QuoteBatch {
    val message = quoteJson.decodeFromString<QuoteBatchDto>(text)
    val quotes = message.quotes.associate { dto -> dto.assetId to dto.toDomain() }
    require(quotes.size == message.quotes.size)
    require(message.type == QuoteBatchType.SNAPSHOT || quotes.isNotEmpty())
    return QuoteBatch(message.type, quotes)
}

@Serializable
private data class QuoteBatchDto(val type: QuoteBatchType, val quotes: List<QuoteDto>)

@Serializable
private data class QuoteDto(
    val assetId: String,
    val ticker: String,
    val priceUsd: String?,
    val quotedAt: String?,
    val dayChangePct: String?,
    val changeBasis: QuoteChangeBasis?,
    val source: QuoteSource?,
    val quoteStatus: QuoteStatus,
    val tradingSessionStatus: TradingSessionStatus,
    val isTradable: Boolean,
) {
    fun toDomain(): MarketQuote {
        val price = priceUsd?.toBigDecimal()
        val change = dayChangePct?.toBigDecimal()
        require(assetId.isNotBlank() && ticker.isNotBlank())
        require((change == null) == (changeBasis == null))
        if (quoteStatus == QuoteStatus.UNAVAILABLE) {
            require(price == null && quotedAt == null && change == null && source == null)
        } else {
            require(price != null && price.signum() > 0 && !quotedAt.isNullOrBlank() && source != null)
        }
        require(isTradable == (quoteStatus == QuoteStatus.FRESH && tradingSessionStatus == TradingSessionStatus.OPEN))
        return MarketQuote(assetId, ticker, price, quotedAt, change, changeBasis, source, quoteStatus, tradingSessionStatus, isTradable)
    }
}
