package com.am24.history

import io.ktor.server.request.queryString
import io.ktor.server.routing.RoutingCall
import java.net.URLDecoder
import java.nio.charset.StandardCharsets.UTF_8

internal fun RoutingCall.historyPeriod(): String? {
    var value: String? = null
    // Count bare keys and keys beyond Ktor's query parameter limit.
    return try {
        for (parameter in request.queryString().splitToSequence('&')) {
            if (URLDecoder.decode(parameter.substringBefore('='), UTF_8) != "period") continue
            if (value != null) return null
            value = URLDecoder.decode(parameter.substringAfter('=', ""), UTF_8)
        }
        value
    } catch (_: IllegalArgumentException) {
        null
    }
}

internal val invalidHistoryPeriod = mapOf("code" to "INVALID_PERIOD", "error" to "Invalid period")
