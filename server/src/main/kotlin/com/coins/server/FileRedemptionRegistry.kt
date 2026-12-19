package com.coins.server

import com.coins.core.RedemptionReceipt
import com.coins.core.TokenCodec
import com.coins.core.TokenVerifier
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.nio.channels.FileChannel

class FileRedemptionRegistry(
    private val file: Path,
    private val expectedServerPublicKey: String? = null,
) {
    private val receipts = mutableMapOf<String, RedemptionReceipt>()

    init {
        file.parent?.let { Files.createDirectories(it) }
        if (Files.exists(file)) load()
    }

    @Synchronized
    fun redeem(
        tokenId: String,
        redeemerId: String,
        receiptFactory: () -> RedemptionReceipt,
    ): RegistryResult {
        receipts[tokenId]?.let { return RegistryResult.Duplicate(it) }
        val receipt = receiptFactory()
        require(receipt.tokenId == tokenId && receipt.redeemerId == redeemerId)
        val row = buildString {
            append(receipt.tokenId)
            append('\t')
            append(receipt.redeemedAt)
            append('\t')
            append(URLEncoder.encode(TokenCodec.encodeReceipt(receipt), StandardCharsets.UTF_8.name()))
            append('\n')
        }
        FileChannel.open(
            file,
            StandardOpenOption.CREATE,
            StandardOpenOption.WRITE,
            StandardOpenOption.APPEND,
        ).use { channel ->
            val buffer = ByteBuffer.wrap(row.toByteArray(StandardCharsets.UTF_8))
            while (buffer.hasRemaining()) channel.write(buffer)
            channel.force(true)
        }
        receipts[tokenId] = receipt
        return RegistryResult.Success(receipt)
    }

    @Synchronized
    fun find(tokenId: String): RedemptionReceipt? = receipts[tokenId]

    private fun load() {
        Files.readAllLines(file, StandardCharsets.UTF_8).forEach { row ->
            if (row.isBlank()) return@forEach
            val parts = row.split('\t', limit = 3)
            require(parts.size == 3) { "Invalid redemption registry row" }
            val receipt = TokenCodec.decodeReceipt(
                URLDecoder.decode(parts[2], StandardCharsets.UTF_8.name())
            )
            require(receipt.tokenId == parts[0])
            require(receipt.redeemedAt == parts[1].toLong())
            require(TokenVerifier.verifyReceipt(receipt)) { "Invalid redemption receipt" }
            if (expectedServerPublicKey != null) {
                require(receipt.serverPublicKey == expectedServerPublicKey) {
                    "Redemption receipt key mismatch"
                }
            }
            require(!receipts.containsKey(receipt.tokenId)) { "Duplicate token in registry" }
            receipts[receipt.tokenId] = receipt
        }
    }
}

sealed class RegistryResult {
    data class Success(val receipt: RedemptionReceipt) : RegistryResult()
    data class Duplicate(val receipt: RedemptionReceipt) : RegistryResult()
}
