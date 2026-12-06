package com.am24.packmybag.data.portfolio

import com.am24.packmybag.data.auth.AuthRepositoryImpl
import com.am24.packmybag.data.network.ApiHttpClient
import com.am24.packmybag.data.network.HttpResponse
import com.am24.packmybag.data.trading.TradeExecution
import com.am24.packmybag.data.trading.TradeSide
import com.am24.packmybag.domain.AuthException
import com.am24.packmybag.domain.AuthProblem
import com.am24.packmybag.domain.HistoryEntry
import com.am24.packmybag.domain.Holding
import com.am24.packmybag.domain.HoldingQuoteStatus
import com.am24.packmybag.domain.Portfolio
import com.am24.packmybag.domain.PortfolioException
import com.am24.packmybag.domain.PortfolioProblem
import com.am24.packmybag.domain.PortfolioRepository
import com.am24.packmybag.domain.TransactionPage
import com.am24.packmybag.domain.ValuationStatus
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

internal class PortfolioApi(
    private val get: suspend (sessionId: String, path: String) -> HttpResponse,
) : PortfolioRepository {
    constructor(http: ApiHttpClient, auth: AuthRepositoryImpl) : this({ sessionId, path ->
        auth.authenticatedRequest(sessionId) { token ->
            http.request("GET", path, bearer = token) { it == 200 }
        }
    })

    override suspend fun getPortfolio(sessionId: String): Portfolio? =
        request(sessionId, "portfolio") { decode<PortfolioResponse>(it).toDomain() }

    override suspend fun getTransactions(sessionId: String, limit: Int, offset: Int): TransactionPage? =
        request(sessionId, "transactions?limit=$limit&offset=$offset") {
            val page = decode<TransactionResponse>(it).toDomain()
            if (page.limit != limit || page.offset != offset || page.transactions.size > limit) {
                throw PortfolioException(PortfolioProblem.Service)
            }
            page
        }

    private suspend fun <T> request(sessionId: String, path: String, map: (String) -> T): T? {
        try {
            val response = get(sessionId, path)
            return when (response.status) {
                200 -> map(response.body)
                404 -> null
                else -> throw PortfolioException(PortfolioProblem.Service)
            }
        } catch (failure: AuthException) {
            throw PortfolioException(when (failure.problem) {
                AuthProblem.Connection -> PortfolioProblem.Connection
                AuthProblem.SessionExpired -> PortfolioProblem.SessionExpired
                else -> PortfolioProblem.Service
            })
        } catch (_: SerializationException) {
            throw PortfolioException(PortfolioProblem.Service)
        } catch (_: NumberFormatException) {
            throw PortfolioException(PortfolioProblem.Service)
        }
    }
}

private val json = Json { ignoreUnknownKeys = true }
private inline fun <reified T> decode(body: String): T = json.decodeFromString<T>(body)

@Serializable
private data class PortfolioResponse(
    val simulationId: String,
    val initialCashUsd: String,
    val cashBalanceUsd: String,
    val holdingsValueUsd: String?,
    val totalValueUsd: String?,
    val totalPnlUsd: String?,
    val totalPnlPct: String?,
    val valuationStatus: ValuationStatus,
    val valuedAt: String,
    val holdings: List<HoldingResponse>,
) {
    fun toDomain() = Portfolio(
        simulationId, initialCashUsd.toBigDecimal(), cashBalanceUsd.toBigDecimal(),
        holdingsValueUsd?.toBigDecimal(), totalValueUsd?.toBigDecimal(),
        totalPnlUsd?.toBigDecimal(), totalPnlPct?.toBigDecimal(), valuationStatus, valuedAt,
        holdings.map { it.toDomain() },
    )
}

@Serializable
private data class HoldingResponse(
    val assetId: String,
    val ticker: String,
    val name: String,
    val quantity: String,
    val averageCostUsd: String,
    val costBasisUsd: String,
    val currentPriceUsd: String?,
    val marketValueUsd: String?,
    val unrealizedPnlUsd: String?,
    val unrealizedPnlPct: String?,
    val quotedAt: String?,
    val quoteStatus: HoldingQuoteStatus,
) {
    fun toDomain() = Holding(
        assetId, ticker, name, quantity.toBigDecimal(), averageCostUsd.toBigDecimal(),
        costBasisUsd.toBigDecimal(), currentPriceUsd?.toBigDecimal(), marketValueUsd?.toBigDecimal(),
        unrealizedPnlUsd?.toBigDecimal(), unrealizedPnlPct?.toBigDecimal(), quotedAt, quoteStatus,
    )
}

@Serializable
private data class TransactionResponse(
    val simulationId: String,
    val limit: Int,
    val offset: Int,
    val transactions: List<TransactionEntryResponse>,
) {
    fun toDomain() = TransactionPage(simulationId, limit, offset, transactions.map { it.toDomain() })
}

@Serializable
private data class TransactionEntryResponse(
    val transactionId: String,
    val clientRequestId: String,
    val simulationId: String,
    val assetId: String,
    val ticker: String,
    val name: String,
    val side: TradeSide,
    val quantity: String,
    val unitPriceUsd: String,
    val grossAmountUsd: String,
    val feeUsd: String,
    val executedAt: String,
) {
    fun toDomain() = HistoryEntry(
        TradeExecution(
            transactionId, clientRequestId, simulationId, assetId, side, quantity.toBigDecimal(),
            unitPriceUsd.toBigDecimal(), grossAmountUsd.toBigDecimal(), feeUsd.toBigDecimal(), executedAt,
        ),
        ticker,
        name,
    )
}
