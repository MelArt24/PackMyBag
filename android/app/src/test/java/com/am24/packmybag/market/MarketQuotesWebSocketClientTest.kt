package com.am24.packmybag.market

import com.am24.packmybag.data.market.MarketQuotesWebSocketClient
import com.am24.packmybag.data.market.QuoteBatchType
import com.am24.packmybag.data.market.QuoteStreamEnd
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketQuotesWebSocketClientTest {
    @Test
    fun reportsHttp401FromUpgrade() = withServer(
        respond = { socket, _ ->
            socket.outputStream.write(
                "HTTP/1.1 401 Unauthorized\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                    .toByteArray(Charsets.US_ASCII)
            )
        },
        verify = { client ->
            val end = client.stream("test-token", { error("Unexpected upgrade") }, { error("Unexpected batch") })
            assertEquals(QuoteStreamEnd.AUTH_REJECTED, end)
        },
    )

    @Test
    fun handlesSnapshotHeartbeatAndPolicyViolationClose() = withServer(
        respond = { socket, headers ->
            val key = headers.getValue("sec-websocket-key")
            val digest = MessageDigest.getInstance("SHA-1")
                .digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray(Charsets.US_ASCII))
            val accept = Base64.getEncoder().encodeToString(digest)
            val snapshot = """{"type":"SNAPSHOT","quotes":[]}""".toByteArray(Charsets.UTF_8)
            val output = socket.outputStream
            output.write(
                ("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\n" +
                    "Connection: Upgrade\r\nSec-WebSocket-Accept: $accept\r\n\r\n").toByteArray(Charsets.US_ASCII)
            )
            output.write(byteArrayOf(0x81.toByte(), snapshot.size.toByte()) + snapshot)
            output.write(byteArrayOf(0x89.toByte(), 0))
            output.flush()
            val input = socket.inputStream
            assertEquals(0x8A, input.read())
            assertEquals(0x80, input.read())
            assertEquals(4, input.readNBytes(4).size)
            output.write(byteArrayOf(0x88.toByte(), 2, 0x03, 0xF0.toByte()))
            output.flush()
            // Give the client time to acknowledge the server's close frame.
            socket.inputStream.read()
        },
        verify = { client ->
            var connected = false
            val batches = mutableListOf<QuoteBatchType>()
            val end = client.stream("test-token", { connected = true }, { batches += it.type })
            assertTrue(connected)
            assertEquals(listOf(QuoteBatchType.SNAPSHOT), batches)
            assertEquals(QuoteStreamEnd.AUTH_REJECTED, end)
        },
    )

    private fun withServer(
        respond: (Socket, Map<String, String>) -> Unit,
        verify: suspend (MarketQuotesWebSocketClient) -> Unit,
    ) {
        runBlocking {
            ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
                server.soTimeout = 5_000
                val peer = async(Dispatchers.IO) {
                    server.accept().use { socket ->
                        socket.soTimeout = 5_000
                        val reader = socket.inputStream.bufferedReader(Charsets.US_ASCII)
                        assertEquals("GET /market/quotes/stream HTTP/1.1", reader.readLine())
                        val headers = generateSequence { reader.readLine()?.takeIf { it.isNotEmpty() } }
                            .associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
                        assertEquals("Bearer test-token", headers["authorization"])
                        respond(socket, headers)
                    }
                }
                val client = MarketQuotesWebSocketClient("http://127.0.0.1:${server.localPort}", debug = true)
                try {
                    withTimeout(5_000) { verify(client) }
                    peer.await()
                } finally {
                    client.close()
                }
            }
        }
    }
}
