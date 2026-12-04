package com.am24.packmybag.presentation

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import com.am24.packmybag.R
import com.am24.packmybag.domain.AssetCatalogProblem
import com.am24.packmybag.domain.QuoteStatus
import java.math.BigDecimal

internal val QuotedAsset.quoteLabel: Int
    get() = when {
        quote?.priceUsd == null || quote.quoteStatus == QuoteStatus.UNAVAILABLE -> R.string.asset_quote_unavailable
        !synchronized || quote.quoteStatus == QuoteStatus.STALE -> R.string.asset_quote_stale
        else -> R.string.asset_quote_fresh
    }

internal fun formatUsd(value: BigDecimal): String {
    val amount = value.stripTrailingZeros()
    return "$" + amount.setScale(maxOf(2, amount.scale())).toPlainString()
}

internal fun formatChange(value: BigDecimal): String {
    val prefix = if (value.signum() > 0) "+" else ""
    return prefix + value.stripTrailingZeros().toPlainString() + "%"
}

internal fun changeColor(value: BigDecimal): Color =
    if (value.signum() < 0) Color(0xFFFF8A9A) else Color(0xFF6ED7BD)

@Composable
internal fun AssetLoadError(problem: AssetCatalogProblem, onRetry: () -> Unit) {
    Column {
        Text(
            stringResource(when (problem) {
                AssetCatalogProblem.Connection -> R.string.asset_catalog_connection_error
                AssetCatalogProblem.SessionExpired -> R.string.asset_catalog_session_expired
                AssetCatalogProblem.Service -> R.string.asset_catalog_error
            }),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (problem != AssetCatalogProblem.SessionExpired) {
            TextButton(onClick = onRetry) { Text(stringResource(R.string.simulation_retry)) }
        }
    }
}
