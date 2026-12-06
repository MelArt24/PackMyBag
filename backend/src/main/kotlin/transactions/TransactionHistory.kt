package com.am24.transactions

import com.am24.trading.ExecutedTrade
import java.util.UUID

internal data class TransactionHistoryEntry(
    val trade: ExecutedTrade,
    val ticker: String,
    val name: String,
)

internal data class TransactionHistoryPage(
    val simulationId: UUID,
    val limit: Int,
    val offset: Int,
    val transactions: List<TransactionHistoryEntry>,
)
