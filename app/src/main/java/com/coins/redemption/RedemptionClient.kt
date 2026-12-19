package com.coins.redemption

import com.coins.core.RedemptionReceipt
import com.coins.core.TokenCodec
import com.coins.core.TokenFactory
import com.coins.core.TokenVerifier
import com.coins.identity.DeviceIdentity
import com.coins.model.Coin
import com.coins.model.CoinTokenMapper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

class RedemptionClient(private val identity: DeviceIdentity) {
    suspend fun redeem(coin: Coin): RedemptionReceipt = withContext(Dispatchers.IO) {
        val bundle = CoinTokenMapper.toBundle(coin)
        val request = TokenFactory.redemptionRequest(
            bundle = bundle,
            holderKey = identity.keyPair,
            trust = identity::trust,
        )
        val serverKey = fetchServerKey(bundle.token.donorEndpoint)
        require(identity.trustRedemptionService(bundle.token.donorEndpoint, serverKey)) {
            "Redemption service key changed"
        }
        val connection = open(bundle.token.donorEndpoint)
        try {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "text/plain; charset=utf-8")
            val body = TokenCodec.encodeRedemptionRequest(request).toByteArray(Charsets.UTF_8)
            connection.setFixedLengthStreamingMode(body.size)
            connection.outputStream.use { it.write(body) }
            val status = connection.responseCode
            val responseBody = readLimited(
                if (status >= 400) connection.errorStream else connection.inputStream
            )
            if (status != HttpURLConnection.HTTP_OK) {
                throw IOException("Redemption rejected ($status): $responseBody")
            }
            val receipt = TokenCodec.decodeReceipt(responseBody)
            require(receipt.tokenId == coin.coinId && receipt.redeemerId == identity.holderId)
            require(TokenVerifier.verifyReceipt(receipt)) { "Invalid redemption receipt" }
            require(serverKey == receipt.serverPublicKey) { "Redemption receipt key mismatch" }
            receipt
        } finally {
            connection.disconnect()
        }
    }

    private fun fetchServerKey(redemptionEndpoint: String): String {
        val endpoint = URI.create(redemptionEndpoint).resolve("/v1/server-key").toString()
        val connection = open(endpoint)
        return try {
            connection.requestMethod = "GET"
            val status = connection.responseCode
            if (status != HttpURLConnection.HTTP_OK) {
                throw IOException("Unable to fetch redemption server key ($status)")
            }
            readLimited(connection.inputStream)
        } finally {
            connection.disconnect()
        }
    }

    private fun open(endpoint: String): HttpURLConnection {
        return (URL(endpoint).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
            instanceFollowRedirects = false
        }
    }

    private fun readLimited(stream: InputStream?): String {
        if (stream == null) return ""
        return stream.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                output.write(buffer, 0, count)
                if (output.size() > MAX_RESPONSE_BYTES) throw IOException("Response too large")
            }
            output.toString(Charsets.UTF_8.name())
        }
    }

    private companion object {
        const val MAX_RESPONSE_BYTES = 1_048_576
    }
}
