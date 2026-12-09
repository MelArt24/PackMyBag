package com.am24

import com.am24.assets.AssetCatalogRepository
import com.am24.assets.assetCatalogRoutes
import com.am24.auth.TokenResponse
import com.am24.database.createDatabasePool
import com.am24.login.LoginRepository
import com.am24.login.LoginService
import com.am24.login.loginRoutes
import com.am24.logout.LogoutRepository
import com.am24.logout.LogoutService
import com.am24.logout.logoutRoutes
import com.am24.marketdata.history.HistoricalPriceException
import com.am24.marketdata.history.HistoryFailure
import com.am24.marketdata.history.assetHistoryRoutes
import com.am24.marketdata.liquidity.stockLiquidityCache
import com.am24.marketdata.quotes.marketQuoteCache
import com.am24.marketdata.runtime.configureMarketData
import com.am24.marketdata.runtime.configureMarketQuoteStream
import com.am24.marketdata.runtime.historicalPriceServiceKey
import com.am24.marketdata.stream.marketQuoteStreamRoutes
import com.am24.portfolio.PortfolioRepository
import com.am24.portfolio.PortfolioHistoryService
import com.am24.portfolio.PortfolioService
import com.am24.portfolio.configurePortfolioSnapshots
import com.am24.portfolio.portfolioRoutes
import com.am24.portfolio.portfolioHistoryRoutes
import com.am24.progression.AchievementEngine
import com.am24.progression.ProgressionRepository
import com.am24.progression.progressionRoutes
import com.am24.refresh.RefreshRepository
import com.am24.refresh.RefreshService
import com.am24.refresh.refreshRoutes
import com.am24.registration.RegistrationRepository
import com.am24.registration.RegistrationService
import com.am24.registration.registrationRoutes
import com.am24.simulation.SimulationRepository
import com.am24.simulation.SimulationService
import com.am24.simulation.simulationRoutes
import com.am24.trading.TradingRepository
import com.am24.trading.TradingService
import com.am24.trading.tradingRoutes
import com.am24.transactions.TransactionHistoryRepository
import com.am24.transactions.transactionHistoryRoutes
import io.ktor.server.application.*
import io.ktor.server.response.*
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

// During the development of this function,
// I lost someone dear to me. In loving memory.
// 22.11.2026

fun Application.configureRouting() {
    val accessTokens = AccessTokens(environment.config)
    configureSecurity(accessTokens)
    val pool = createDatabasePool()
    configureMarketData(pool)
    val quoteStream = configureMarketQuoteStream(pool)
    val repository = RegistrationRepository(pool)
    val registrationService = RegistrationService(repository)
    val loginService = LoginService(LoginRepository(pool), accessTokens)
    val refreshService = RefreshService(RefreshRepository(pool), accessTokens)
    val logoutService = LogoutService(LogoutRepository(pool))
    val assetCatalog = AssetCatalogRepository(pool)
    val portfolioRepository = PortfolioRepository(pool)
    val portfolioService = PortfolioService(portfolioRepository, marketQuoteCache)
    val achievements = AchievementEngine(
        ProgressionRepository(pool),
        activePortfolio = { userId ->
            val active = withContext(Dispatchers.IO) { portfolioRepository.findActiveWithStart(userId) }
            active?.let { (state, startedAt) -> portfolioService.value(state) to startedAt }
        },
        findActiveAsset = assetCatalog::findActive,
    )
    configurePortfolioSnapshots(pool, achievements::snapshotCaptured)
    val simulationService = SimulationService(SimulationRepository(pool), achievements::simulationCreated)
    val tradingService = TradingService(
        TradingRepository(pool), marketQuoteCache, stockLiquidityCache, onCommitted = achievements::tradeCommitted,
    )
    val portfolioHistory = PortfolioHistoryService(portfolioRepository::readActiveHistory, marketQuoteCache)
    val transactionHistory = TransactionHistoryRepository(pool)

    configureRoutes(loginService::login, refreshService::refresh, registrationService::register, logoutService::logout)
    routing {
        simulationRoutes(simulationService::findActive, simulationService::create)
        marketQuoteStreamRoutes(quoteStream)
        assetCatalogRoutes(assetCatalog::listActive, assetCatalog::findActive)
        assetHistoryRoutes { id, period ->
            val service = this@configureRouting.attributes.getOrNull(historicalPriceServiceKey)
                ?: throw HistoricalPriceException(HistoryFailure.HISTORY_PROVIDER_UNAVAILABLE)
            service.getHistory(id, period)
        }
        tradingRoutes(tradingService::execute)
        portfolioRoutes(portfolioService::findActivePortfolio)
        portfolioHistoryRoutes(portfolioHistory::findHistory)
        transactionHistoryRoutes(transactionHistory::findActivePage)
        progressionRoutes(achievements::refresh, achievements::handleEvent)
    }
}

internal fun Application.configureRoutes(
    login: (suspend (String, String) -> TokenResponse?)? = null,
    refresh: (suspend (String) -> TokenResponse?)? = null,
    register: suspend (String, String, String) -> UUID,
    logout: (suspend (UUID, UUID) -> Unit)? = null,
) {
    routing {
        get("/") {
            call.respondText("Hello, World!")
        }
        get("/json/kotlinx-serialization") {
            call.respond(mapOf("hello" to "world"))
        }
        registrationRoutes(register)
        if (login != null) loginRoutes(login)
        if (refresh != null) refreshRoutes(refresh)
        if (logout != null) logoutRoutes(logout)
    }
}
