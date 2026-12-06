package com.am24.packmybag.presentation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.am24.packmybag.R
import com.am24.packmybag.domain.Holding
import com.am24.packmybag.domain.HoldingQuoteStatus
import com.am24.packmybag.domain.Portfolio
import com.am24.packmybag.domain.PortfolioProblem
import com.am24.packmybag.domain.ValuationStatus
import com.am24.packmybag.ui.theme.CodaFontFamily
import java.math.BigDecimal
import java.math.MathContext

@Composable
internal fun PortfolioScreen(
    state: PortfolioUiState,
    onRefresh: () -> Unit,
    onHistory: () -> Unit,
    onNavigateToAsset: (String) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(stringResource(R.string.portfolio_title), fontFamily = CodaFontFamily, fontSize = 30.sp)
            Row {
                TextButton(onClick = onHistory) { Text(stringResource(R.string.history_title)) }
                TextButton(onClick = onRefresh, enabled = !state.loading) {
                    Text(stringResource(R.string.portfolio_refresh))
                }
            }
            PortfolioFeedback(state)
        }
        val portfolio = state.portfolio
        if (portfolio != null) {
            item { PortfolioTotal(portfolio) }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            stringResource(R.string.trade_cash_balance, portfolioMoney(portfolio.cashBalanceUsd)),
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                        Text(
                            stringResource(R.string.portfolio_holdings_value, portfolioMoney(portfolio.holdingsValueUsd)),
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(portfolioPnl(R.string.portfolio_pnl, portfolio.totalPnlUsd, portfolio.totalPnlPct))
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text(stringResource(R.string.portfolio_holdings), fontFamily = CodaFontFamily, fontSize = 22.sp)
                    Text(
                        stringResource(R.string.portfolio_assets_count, portfolio.holdings.size),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (portfolio.holdings.isEmpty()) Text(stringResource(R.string.portfolio_empty))
            }
            items(portfolio.holdings, key = { it.assetId }) { holding ->
                HoldingCard(holding) { onNavigateToAsset(holding.assetId) }
            }
        }
    }
}

@Composable
private fun PortfolioTotal(portfolio: Portfolio) {
    val total = portfolio.totalValueUsd
    val cash = portfolio.cashBalanceUsd
    val holdings = portfolio.holdingsValueUsd
    val cashSweep = if (total != null && total.signum() > 0 && cash.signum() >= 0 &&
        holdings != null && holdings.signum() >= 0
    ) {
        cash.divide(total, MathContext.DECIMAL32).toFloat().coerceIn(0f, 1f) * 360f
    } else null
    val cashColor = MaterialTheme.colorScheme.tertiary
    val holdingsColor = MaterialTheme.colorScheme.primary
    Box(Modifier.fillMaxWidth().height(if (cashSweep == null) 96.dp else 224.dp), contentAlignment = Alignment.Center) {
        if (cashSweep != null) {
            Canvas(Modifier.size(208.dp).padding(10.dp)) {
                val stroke = Stroke(18.dp.toPx())
                drawArc(holdingsColor, -90f, 360f, useCenter = false, style = stroke)
                drawArc(cashColor, -90f, cashSweep, useCenter = false, style = stroke)
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.portfolio_total), style = MaterialTheme.typography.bodySmall)
            Text(portfolioMoney(total), style = MaterialTheme.typography.headlineSmall)
        }
    }
}

@Composable
internal fun PortfolioFeedback(state: PortfolioUiState) {
    if (state.loading) {
        Text(stringResource(if (state.portfolio == null) R.string.portfolio_loading else R.string.portfolio_refreshing))
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    if (state.missing) Text(stringResource(R.string.portfolio_missing))
    state.problem?.let {
        PortfolioWarning(if (state.portfolio != null) R.string.portfolio_outdated else it.message)
    }
    when (state.portfolio?.valuationStatus) {
        ValuationStatus.STALE_QUOTES -> PortfolioWarning(R.string.portfolio_stale)
        ValuationStatus.UNAVAILABLE -> PortfolioWarning(R.string.portfolio_unavailable)
        else -> Unit
    }
}

@Composable
internal fun HoldingCard(holding: Holding, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("${holding.ticker} · ${holding.name}", style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.portfolio_quantity, holding.quantity.displayDecimal()))
            Text(stringResource(R.string.portfolio_average_cost, formatUsd(holding.averageCostUsd)))
            Text(stringResource(R.string.portfolio_holding_value, portfolioMoney(holding.marketValueUsd)))
            Text(portfolioPnl(R.string.portfolio_unrealized_pnl, holding.unrealizedPnlUsd, holding.unrealizedPnlPct))
            when (holding.quoteStatus) {
                HoldingQuoteStatus.STALE -> PortfolioWarning(R.string.portfolio_quote_stale)
                HoldingQuoteStatus.UNAVAILABLE -> PortfolioWarning(R.string.portfolio_quote_unavailable)
                HoldingQuoteStatus.FRESH -> Unit
            }
        }
    }
}

@Composable
internal fun PortfolioWarning(label: Int) {
    Text(stringResource(label), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}

internal val PortfolioProblem.message: Int
    get() = when (this) {
        PortfolioProblem.Connection -> R.string.portfolio_connection
        PortfolioProblem.SessionExpired -> R.string.portfolio_session_expired
        PortfolioProblem.Service -> R.string.portfolio_service
        PortfolioProblem.SimulationChanged -> R.string.portfolio_simulation_changed
    }

@Composable
internal fun portfolioMoney(value: BigDecimal?): String =
    value?.let(::formatUsd) ?: stringResource(R.string.portfolio_placeholder)

@Composable
internal fun portfolioPnl(label: Int, amount: BigDecimal?, percent: BigDecimal?): String =
    stringResource(label, portfolioMoney(amount), percent?.let { "${it.toPlainString()}%" }
        ?: stringResource(R.string.portfolio_placeholder))

internal fun BigDecimal.displayDecimal(): String = stripTrailingZeros().toPlainString()
