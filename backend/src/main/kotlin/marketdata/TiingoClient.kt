package com.am24.marketdata

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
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

class TiingoException(message: String) : RuntimeException(message)

class TiingoClient internal constructor(
    private val apiToken: String,
    private val httpClient: HttpClient,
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

    private suspend fun requestQuotes(tickerSegment: String): String =
        try {
            httpClient.get("https://api.tiingo.com/tiingo/equity/intraday") {
                url { appendPathSegments(tickerSegment, encodeSlash = true) }
                header(HttpHeaders.Authorization, "Token $apiToken")
                accept(ContentType.Application.Json)
            }.let { response ->
                when (val status = response.status.value) {
                    200 -> response.bodyAsText()
                    204 -> throw TiingoException("Tiingo returned an empty response")
                    401, 403 -> throw TiingoException("Tiingo denied access (HTTP $status)")
                    429 -> throw TiingoException("Tiingo rate limit exceeded (HTTP 429)")
                    in 500..599 -> throw TiingoException("Tiingo server error (HTTP $status)")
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
            throw TiingoException(message)
        } catch (_: UnresolvedAddressException) {
            currentCoroutineContext().ensureActive()
            throw TiingoException("Tiingo host could not be resolved")
        }

    override fun close() {
        httpClient.close()
    }
}
