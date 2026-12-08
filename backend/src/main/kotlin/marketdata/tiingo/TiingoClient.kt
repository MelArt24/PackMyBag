package com.am24.marketdata.tiingo

import com.am24.marketdata.MarketQuote
import com.am24.marketdata.history.HistoricalPricePoint
import com.am24.marketdata.history.HistoryInterval
import com.am24.marketdata.history.HistoryWindow
import com.am24.marketdata.quotes.InitialStockQuote
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.accept
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.appendPathSegments
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException
import java.nio.channels.UnresolvedAddressException
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

class TiingoException internal constructor(
    message: String,
    internal val retryable: Boolean,
    internal val retryAfter: Duration? = null,
    internal val rateLimited: Boolean = false,
) : RuntimeException(message) {
    constructor(message: String) : this(message, retryable = false)
}

class TiingoClient internal constructor(
    private val apiToken: String,
    private val httpClient: HttpClient,
    private val requestGate: TiingoRequestGate? = null,
) : AutoCloseable {
    constructor() : this(
        apiToken = System.getenv("TIINGO_API_TOKEN")?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw TiingoException("TIINGO_API_TOKEN is missing"),
        httpClient = HttpClient(CIO) {
            expectSuccess = false
            followRedirects = false
            install(HttpTimeout) {
                connectTimeoutMillis = 3_000
                requestTimeoutMillis = 10_000
                socketTimeoutMillis = 10_000
            }
        },
        requestGate = TiingoRequestGate(),
    )

    suspend fun getQuote(ticker: String): MarketQuote {
        require(ticker.isNotBlank() && ticker != "." && ticker != "..") { "Invalid ticker" }
        return decodeTiingoQuote(requestQuotes(ticker), ticker)
    }

    suspend fun getQuotes(tickers: Collection<String>): List<MarketQuote> =
        getInitialQuotes(tickers).map { it.quote }

    internal suspend fun getInitialQuotes(tickers: Collection<String>): List<InitialStockQuote> {
        val requested = tickers.mapTo(linkedSetOf(), ::normalizeTiingoTicker)
        if (requested.isEmpty()) return emptyList()
        require(requested.none { it.isEmpty() || it == "." || it == ".." || ',' in it || '/' in it }) {
            "Invalid ticker"
        }
        return decodeTiingoQuotes(requestQuotes(requested.joinToString(",")), requested)
    }

    internal suspend fun getDailyVolumes(ticker: String, start: LocalDate, end: LocalDate): List<DailyStockVolume> {
        val symbol = historyTicker(ticker)
        return decodeDailyStockVolumes(request(listOf("tiingo", "daily", symbol, "prices"),
            mapOf("startDate" to start.toString(), "endDate" to end.toString())))
    }

    internal suspend fun getHistoricalPrices(
        ticker: String,
        interval: HistoryInterval,
        window: HistoryWindow,
    ): List<HistoricalPricePoint> {
        val symbol = historyTicker(ticker)
        val parameters = mutableMapOf("startDate" to window.start.toString(), "endDate" to window.end.toString())
        val path = if (interval == HistoryInterval.DAILY) {
            listOf("tiingo", "daily", symbol, "prices")
        } else {
            parameters["resampleFreq"] = interval.wireValue
            listOf("tiingo", "equity", "intraday", symbol, "prices")
        }
        return decodeHistoricalPrices(request(path, parameters), interval)
    }

    private fun historyTicker(ticker: String): String = normalizeTiingoTicker(ticker).also { symbol ->
        require(symbol.isNotEmpty() && symbol != "." && symbol != ".." && '/' !in symbol && ',' !in symbol)
    }

    private suspend fun requestQuotes(tickerSegment: String): String =
        request(listOf("tiingo", "equity", "intraday", tickerSegment))

    private suspend fun request(segments: List<String>, parameters: Map<String, String> = emptyMap()): String =
        requestGate?.run { requestOnce(segments, parameters) } ?: requestOnce(segments, parameters)

    private suspend fun requestOnce(segments: List<String>, parameters: Map<String, String>): String =
        try {
            httpClient.get("https://api.tiingo.com") {
                url {
                    appendPathSegments(segments, encodeSlash = true)
                    parameters.forEach { (key, value) -> this.parameters.append(key, value) }
                }
                header(HttpHeaders.Authorization, "Token $apiToken")
                accept(ContentType.Application.Json)
            }.let { response ->
                when (val status = response.status.value) {
                    200 -> response.bodyAsText()
                    204 -> throw TiingoException("Tiingo returned an empty response")
                    401, 403 -> throw TiingoException("Tiingo denied access (HTTP $status)")
                    429 -> throw TiingoException(
                        "Tiingo rate limit exceeded (HTTP 429)",
                        retryable = true,
                        retryAfter = response.headers[HttpHeaders.RetryAfter].retryAfter() ?: 60.seconds,
                        rateLimited = true,
                    )
                    408 -> throw TiingoException("Tiingo request timed out (HTTP 408)", retryable = true)
                    in 500..599 -> throw TiingoException(
                        "Tiingo server error (HTTP $status)",
                        retryable = true,
                        retryAfter = response.headers[HttpHeaders.RetryAfter].retryAfter(),
                    )
                    else -> throw TiingoException("Unexpected Tiingo status (HTTP $status)")
                }
            }
        } catch (exception: IOException) {
            currentCoroutineContext().ensureActive()
            val message = when (exception) {
                is HttpRequestTimeoutException, is ConnectTimeoutException, is SocketTimeoutException ->
                    "Tiingo request timed out"
                else -> "Tiingo network request failed"
            }
            throw TiingoException(message, retryable = true)
        } catch (_: UnresolvedAddressException) {
            currentCoroutineContext().ensureActive()
            throw TiingoException("Tiingo host could not be resolved", retryable = true)
        }

    override fun close() {
        httpClient.close()
    }
}

private fun String?.retryAfter(): Duration? {
    val value = this?.trim() ?: return null
    value.toLongOrNull()?.let { return it.coerceAtLeast(0).seconds }
    return try {
        val retryAt = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
        java.time.Duration.between(Instant.now(), retryAt).seconds.coerceAtLeast(0).seconds + 1.seconds
    } catch (_: DateTimeParseException) {
        null
    }
}
