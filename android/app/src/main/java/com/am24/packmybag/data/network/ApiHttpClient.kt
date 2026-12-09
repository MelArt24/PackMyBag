package com.am24.packmybag.data.network

import com.am24.packmybag.domain.AuthException
import com.am24.packmybag.domain.AuthProblem
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

internal data class HttpResponse(val status: Int, val body: String, val retryAfter: String? = null)

internal class ApiHttpClient(
    private val baseUrl: String,
    private val debug: Boolean,
) {
    fun request(
        method: String,
        path: String,
        body: String? = null,
        bearer: String? = null,
        readTimeoutMillis: Int = 10_000,
        readBody: (Int) -> Boolean,
    ): HttpResponse {
        val base = validatedApiBaseUrl(baseUrl, debug)

        try {
            val connection = URI.create("${base.toASCIIString().trimEnd('/')}/$path")
                .toURL().openConnection() as HttpURLConnection
            try {
                connection.requestMethod = method
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = 10_000
                connection.readTimeout = readTimeoutMillis
                connection.setRequestProperty("Accept", "application/json")
                if (bearer != null) connection.setRequestProperty("Authorization", "Bearer $bearer")
                if (body != null) connection.setRequestProperty("Content-Type", "application/json")
                if (method == "POST") {
                    val bytes = body?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
                    connection.doOutput = true
                    connection.setFixedLengthStreamingMode(bytes.size)
                    connection.outputStream.use { it.write(bytes) }
                }
                val status = connection.responseCode
                val response = if (readBody(status)) {
                    val stream = if (status >= 400) connection.errorStream else connection.inputStream
                    stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                } else ""
                return HttpResponse(status, response, connection.getHeaderField("Retry-After"))
            } finally {
                connection.disconnect()
            }
        } catch (_: IOException) {
            throw AuthException(AuthProblem.Connection)
        }
    }
}

internal fun validatedApiBaseUrl(baseUrl: String, debug: Boolean): URI {
    val base = try {
        URI.create(baseUrl)
    } catch (_: IllegalArgumentException) {
        throw AuthException(AuthProblem.Configuration)
    }
    val localDebug = debug && base.scheme == "http" &&
        base.host in setOf("10.0.2.2", "localhost", "127.0.0.1")
    if ((base.scheme != "https" && !localDebug) || base.host == null ||
        base.userInfo != null || base.query != null || base.fragment != null
    ) {
        throw AuthException(AuthProblem.Configuration)
    }
    return base
}
