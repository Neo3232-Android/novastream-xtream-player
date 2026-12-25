package com.neo.novastream.player

import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom

private const val PROBE_WAIT_MS = 6_000
private const val PROBE_TOKEN_BYTES = 16
private const val PROBE_BODY_BYTES = 64
private const val PROBE_POLL_MS = 100L
private const val PROBE_SOCKET_TIMEOUT_MS = 2_000

/**
 * One-shot probe server: serves a tiny token URL so the TV
 * can prove it can fetch video back from the phone across
 * bands/subnets. The token is secret and dies with the
 * check; no stream or credentials are involved.
 */
class FetchProbe(private val phoneIp: String) {
    private val token = ByteArray(PROBE_TOKEN_BYTES).also {
        SecureRandom().nextBytes(it)
    }.joinToString("") { "%02x".format(it) }
    private var socket: ServerSocket? = null

    @Volatile var fetchedBy: String = ""
        private set

    fun start(): String {
        val server = ServerSocket(0)
        socket = server
        val thread = Thread {
            runCatching {
                server.soTimeout = PROBE_WAIT_MS
                while (fetchedBy.isBlank()) {
                    val client = server.accept()
                    handle(client)
                }
            }
        }
        thread.isDaemon = true
        thread.start()
        return "http://$phoneIp:${server.localPort}" +
            "/probe/$token/video.mp4"
    }

    private fun handle(client: Socket) {
        client.use {
            it.soTimeout = PROBE_SOCKET_TIMEOUT_MS
            val reader = it.getInputStream().bufferedReader()
            val line = reader.readLine().orEmpty()
            if (line.contains(token)) {
                fetchedBy = it.inetAddress?.hostAddress.orEmpty()
            }
            val body = ByteArray(PROBE_BODY_BYTES)
            val head = "HTTP/1.1 200 OK\r\n" +
                "Content-Type: video/mp4\r\n" +
                "Content-Length: ${body.size}\r\n" +
                "Connection: close\r\n\r\n"
            it.getOutputStream().apply {
                write(head.toByteArray(Charsets.US_ASCII))
                if (!line.startsWith("HEAD")) write(body)
                flush()
            }
        }
    }

    fun awaitFetch(): Boolean {
        val deadline = System.currentTimeMillis() + PROBE_WAIT_MS
        while (System.currentTimeMillis() < deadline) {
            if (fetchedBy.isNotBlank()) return true
            Thread.sleep(PROBE_POLL_MS)
        }
        return fetchedBy.isNotBlank()
    }

    fun close() {
        runCatching { socket?.close() }
        socket = null
    }
}
