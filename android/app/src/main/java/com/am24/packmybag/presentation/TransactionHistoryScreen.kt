package com.am24.packmybag.presentation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.am24.packmybag.R
import com.am24.packmybag.data.trading.TradeSide
import com.am24.packmybag.ui.theme.CodaFontFamily

@Composable
internal fun TransactionHistoryScreen(
    state: HistoryUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onLoadNextPage: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(stringResource(R.string.history_title), fontFamily = CodaFontFamily, fontSize = 30.sp)
            Row {
                TextButton(onClick = onBack) { Text(stringResource(R.string.history_back)) }
                TextButton(onClick = onRefresh, enabled = !state.loading) {
                    Text(stringResource(R.string.portfolio_refresh))
                }
            }
            if (state.missing) Text(stringResource(R.string.portfolio_missing))
            if (state.entries.isEmpty() && state.nextOffset == null && state.problem == null) {
                Text(stringResource(R.string.history_empty))
            }
        }
        items(state.entries, key = { it.trade.transactionId }) { entry ->
            val trade = entry.trade
            val side = if (trade.side == TradeSide.BUY) R.string.trade_buy else R.string.trade_sell
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(side, entry.ticker), style = MaterialTheme.typography.titleMedium)
                    Text(entry.name)
                    Text(stringResource(R.string.portfolio_quantity, trade.quantity.displayDecimal()))
                    Text(stringResource(R.string.trade_unit_price, formatUsd(trade.unitPriceUsd)))
                    Text(stringResource(R.string.trade_gross, formatUsd(trade.grossAmountUsd)))
                    if (trade.feeUsd.signum() != 0) Text(stringResource(R.string.trade_fee, formatUsd(trade.feeUsd)))
                    Text(stringResource(R.string.trade_executed_at, trade.executedAt))
                }
            }
        }
        item {
            when {
                state.loading -> {
                    Text(stringResource(R.string.history_loading))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                state.problem != null -> {
                    PortfolioWarning(state.problem.message)
                    TextButton(onClick = onLoadNextPage) { Text(stringResource(R.string.simulation_retry)) }
                }
                !state.missing && state.nextOffset != null && state.entries.isNotEmpty() ->
                    TextButton(onClick = onLoadNextPage) { Text(stringResource(R.string.history_load_more)) }
            }
        }
    }
}
