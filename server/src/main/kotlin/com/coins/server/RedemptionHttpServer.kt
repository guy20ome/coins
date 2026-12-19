package com.coins.server

import com.coins.core.TokenCodec
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets

class RedemptionHttpServer(
    private val service: RedemptionService,
    val host: String = "127.0.0.1",
    port: Int = 0,
) {
    private val server = HttpServer.create(InetSocketAddress(host, port), 0)
    val port: Int get() = server.address.port

    init {
        server.createContext("/v1/redemptions") { exchange -> handleRedemption(exchange) }
        server.createContext("/v1/server-key") { exchange ->
            if (exchange.requestMethod != "GET") {
                exchange.send(405, "METHOD_NOT_ALLOWED")
            } else {
                exchange.send(200, service.serverPublicKey())
            }
        }
        server.createContext("/health") { exchange ->
            if (exchange.requestMethod != "GET") {
                exchange.send(405, "METHOD_NOT_ALLOWED")
            } else {
                exchange.send(200, "OK")
            }
        }
    }

    fun start() = server.start()

    fun stop() = server.stop(0)

    private fun handleRedemption(exchange: HttpExchange) {
        if (exchange.requestMethod != "POST") {
            exchange.send(405, "METHOD_NOT_ALLOWED")
            return
        }
        try {
            val body = exchange.requestBody.readNBytes(MAX_BODY_BYTES + 1)
            if (body.size > MAX_BODY_BYTES) {
                exchange.send(413, "REQUEST_TOO_LARGE")
                return
            }
            val request = TokenCodec.decodeRedemptionRequest(body.toString(StandardCharsets.UTF_8))
            when (val result = service.redeem(request)) {
                is ServiceResult.Redeemed -> exchange.send(200, TokenCodec.encodeReceipt(result.receipt))
                is ServiceResult.AlreadyRedeemed -> exchange.send(409, TokenCodec.encodeReceipt(result.receipt))
                is ServiceResult.Rejected -> exchange.send(422, "REJECTED: ${result.reason}")
            }
        } catch (_: IllegalArgumentException) {
            exchange.send(400, "INVALID_REQUEST")
        } catch (_: Exception) {
            exchange.send(500, "REDEMPTION_FAILED")
        }
    }

    private fun HttpExchange.send(status: Int, body: String) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        responseHeaders.set("Content-Type", "text/plain; charset=utf-8")
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
        close()
    }

    private companion object {
        const val MAX_BODY_BYTES = 1_048_576
    }
}
