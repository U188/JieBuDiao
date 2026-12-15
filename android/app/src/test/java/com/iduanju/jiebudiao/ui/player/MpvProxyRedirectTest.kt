package com.iduanju.jiebudiao.ui.player

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class MpvProxyRedirectTest {

    @Test
    fun proxyRedirectDropsCredentialHeadersButKeepsRangeAndBody() {
        val first = loopbackServer()
        val second = loopbackServer()
        val body = "redirected-body".toByteArray(Charsets.UTF_8)
        val secondUrl = "http://127.0.0.1:${second.localPort}/final.mp4"
        val firstRequest = serve(first) {
            "HTTP/1.1 302 Found\r\n" +
                "Location: $secondUrl\r\n" +
                "Content-Length: 0\r\n" +
                "Connection: close\r\n\r\n" to ByteArray(0)
        }
        val secondRequest = serve(second) {
            "HTTP/1.1 206 Partial Content\r\n" +
                "Content-Range: bytes 0-${body.lastIndex}/100\r\n" +
                "Content-Length: ${body.size}\r\n" +
                "Accept-Ranges: bytes\r\n" +
                "Connection: close\r\n\r\n" to body
        }
        val target = "http://127.0.0.1:${first.localPort}/start.mp4"
        val proxy = MpvHttpProxy(
            target = target,
            headers = mapOf(
                "Cookie" to "session=local-test",
                "Referer" to "http://player.invalid/watch",
            ),
            lan = false,
            parallelConnections = 1,
            parallelBlockBytes = 0,
            endpointPluginId = "com.example.p",
        )

        try {
            val connection = (java.net.URL(proxy.url).openConnection() as HttpURLConnection).apply {
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                instanceFollowRedirects = false
                setRequestProperty("Range", "bytes=0-13")
            }
            val response = try {
                assertEquals(HttpURLConnection.HTTP_PARTIAL, connection.responseCode)
                connection.inputStream.use { it.readBytes() }
            } finally {
                connection.disconnect()
            }

            assertArrayEquals(body, response)
            val firstHeaders = firstRequest.get(TIMEOUT_SECONDS, TimeUnit.SECONDS).headers
            val secondHeaders = secondRequest.get(TIMEOUT_SECONDS, TimeUnit.SECONDS).headers
            assertEquals("session=local-test", firstHeaders["cookie"])
            assertEquals("http://player.invalid/watch", firstHeaders["referer"])
            assertEquals("bytes=0-13", firstHeaders["range"])
            assertEquals("bytes=0-13", secondHeaders["range"])
            assertFalse(secondHeaders.containsKey("cookie"))
            assertFalse(secondHeaders.containsKey("referer"))
        } finally {
            proxy.close()
            first.close()
            second.close()
        }
    }

    private data class Request(val headers: Map<String, String>)

    private fun loopbackServer(): ServerSocket =
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).apply { soTimeout = TIMEOUT_MS }

    private fun serve(server: ServerSocket, response: () -> Pair<String, ByteArray>): FutureTask<Request> {
        val task = FutureTask<Request> {
            server.accept().use { socket ->
                socket.soTimeout = TIMEOUT_MS
                val headers = readHeaders(socket)
                val (head, body) = response()
                socket.getOutputStream().use { output ->
                    output.write(head.toByteArray(Charsets.ISO_8859_1))
                    output.write(body)
                    output.flush()
                }
                Request(headers)
            }
        }
        thread(isDaemon = true, name = "mpv-proxy-redirect-test") { task.run() }
        return task
    }

    private fun readHeaders(socket: Socket): Map<String, String> {
        val input = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.ISO_8859_1))
        input.readLine() ?: throw AssertionError("missing request line")
        val headers = linkedMapOf<String, String>()
        while (true) {
            val line = input.readLine() ?: throw AssertionError("incomplete request headers")
            if (line.isEmpty()) return headers
            val separator = line.indexOf(':')
            assertTrue(separator > 0)
            headers[line.substring(0, separator).trim().lowercase()] = line.substring(separator + 1).trim()
        }
    }

    private companion object {
        const val TIMEOUT_MS = 3_000
        const val TIMEOUT_SECONDS = 5L
    }
}
