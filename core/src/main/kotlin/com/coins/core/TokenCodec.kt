package com.coins.core

import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

object TokenCodec {
    private val tokenFields = setOf(
        "version",
        "tokenId",
        "amountCents",
        "donorId",
        "donorEndpoint",
        "zoneId",
        "centerLatitude",
        "centerLongitude",
        "radiusMeters",
        "issuedAt",
        "issuerPublicKey",
        "issuerSignature",
    )

    private val custodyFields = setOf(
        "version",
        "tokenId",
        "sequence",
        "fromHolderId",
        "toHolderId",
        "fromHolderPublicKey",
        "toHolderPublicKey",
        "latitude",
        "longitude",
        "transferredAt",
        "previousHash",
        "signature",
    )

    fun tokenPayload(token: CoinToken): String = canonical(
        listOf(
            "version" to "1",
            "tokenId" to token.tokenId,
            "amountCents" to token.amountCents.toString(),
            "donorId" to token.donorId,
            "donorEndpoint" to token.donorEndpoint,
            "zoneId" to token.zoneId,
            "centerLatitude" to token.centerLatitude.toString(),
            "centerLongitude" to token.centerLongitude.toString(),
            "radiusMeters" to token.radiusMeters.toString(),
            "issuedAt" to token.issuedAt.toString(),
            "issuerPublicKey" to token.issuerPublicKey,
        )
    )

    fun encodeToken(token: CoinToken): String = canonical(
        listOf(
            "version" to "1",
            "tokenId" to token.tokenId,
            "amountCents" to token.amountCents.toString(),
            "donorId" to token.donorId,
            "donorEndpoint" to token.donorEndpoint,
            "zoneId" to token.zoneId,
            "centerLatitude" to token.centerLatitude.toString(),
            "centerLongitude" to token.centerLongitude.toString(),
            "radiusMeters" to token.radiusMeters.toString(),
            "issuedAt" to token.issuedAt.toString(),
            "issuerPublicKey" to token.issuerPublicKey,
            "issuerSignature" to token.issuerSignature,
        )
    )

    fun decodeToken(value: String): CoinToken {
        val fields = decodeFields(value, tokenFields)
        requireVersion(fields)
        return CoinToken(
            tokenId = fields.string("tokenId"),
            amountCents = fields.int("amountCents"),
            donorId = fields.string("donorId"),
            donorEndpoint = fields.string("donorEndpoint"),
            zoneId = fields.string("zoneId"),
            centerLatitude = fields.double("centerLatitude"),
            centerLongitude = fields.double("centerLongitude"),
            radiusMeters = fields.int("radiusMeters"),
            issuedAt = fields.long("issuedAt"),
            issuerPublicKey = fields.string("issuerPublicKey"),
            issuerSignature = fields.string("issuerSignature"),
        )
    }

    fun tokenHash(token: CoinToken): String = Crypto.sha256Hex(encodeToken(token))

    fun custodyPayload(record: CustodyRecord): String = canonical(
        listOf(
            "version" to "1",
            "tokenId" to record.tokenId,
            "sequence" to record.sequence.toString(),
            "fromHolderId" to record.fromHolderId,
            "toHolderId" to record.toHolderId,
            "fromHolderPublicKey" to record.fromHolderPublicKey,
            "toHolderPublicKey" to record.toHolderPublicKey,
            "latitude" to record.latitude.toString(),
            "longitude" to record.longitude.toString(),
            "transferredAt" to record.transferredAt.toString(),
            "previousHash" to record.previousHash,
        )
    )

    fun encodeCustodyRecord(record: CustodyRecord): String = canonical(
        listOf(
            "version" to "1",
            "tokenId" to record.tokenId,
            "sequence" to record.sequence.toString(),
            "fromHolderId" to record.fromHolderId,
            "toHolderId" to record.toHolderId,
            "fromHolderPublicKey" to record.fromHolderPublicKey,
            "toHolderPublicKey" to record.toHolderPublicKey,
            "latitude" to record.latitude.toString(),
            "longitude" to record.longitude.toString(),
            "transferredAt" to record.transferredAt.toString(),
            "previousHash" to record.previousHash,
            "signature" to record.signature,
        )
    )

    fun decodeCustodyRecord(value: String): CustodyRecord {
        val fields = decodeFields(value, custodyFields)
        requireVersion(fields)
        return CustodyRecord(
            tokenId = fields.string("tokenId"),
            sequence = fields.int("sequence"),
            fromHolderId = fields.string("fromHolderId"),
            toHolderId = fields.string("toHolderId"),
            fromHolderPublicKey = fields.string("fromHolderPublicKey"),
            toHolderPublicKey = fields.string("toHolderPublicKey"),
            latitude = fields.double("latitude"),
            longitude = fields.double("longitude"),
            transferredAt = fields.long("transferredAt"),
            previousHash = fields.string("previousHash"),
            signature = fields.string("signature"),
        )
    }

    fun custodyHash(record: CustodyRecord): String = Crypto.sha256Hex(encodeCustodyRecord(record))

    fun encodeBundle(bundle: TokenBundle): String {
        val fields = mutableListOf(
            "version" to "1",
            "token" to encodeToken(bundle.token),
            "custodyCount" to bundle.custody.size.toString(),
        )
        bundle.custody.forEachIndexed { index, record ->
            fields.add("custody.$index" to encodeCustodyRecord(record))
        }
        return canonical(fields)
    }

    fun decodeBundle(value: String): TokenBundle {
        val rows = readRows(value)
        require(rows.string("version") == "1")
        val count = rows.int("custodyCount")
        require(count >= 0)
        val expected = mutableSetOf("version", "token", "custodyCount")
        repeat(count) { expected.add("custody.$it") }
        require(rows.keys == expected)
        return TokenBundle(
            token = decodeToken(rows.string("token")),
            custody = (0 until count).map { decodeCustodyRecord(rows.string("custody.$it")) },
        )
    }

    fun bundleHash(bundle: TokenBundle): String = Crypto.sha256Hex(encodeBundle(bundle))

    fun redemptionPayload(request: RedemptionRequest): String = canonical(
        listOf(
            "version" to "1",
            "bundleHash" to bundleHash(request.bundle),
            "redeemerId" to request.redeemerId,
            "redeemerPublicKey" to request.redeemerPublicKey,
            "requestedAt" to request.requestedAt.toString(),
            "nonce" to request.nonce,
        )
    )

    fun encodeRedemptionRequest(request: RedemptionRequest): String = canonical(
        listOf(
            "version" to "1",
            "bundle" to encodeBundle(request.bundle),
            "redeemerId" to request.redeemerId,
            "redeemerPublicKey" to request.redeemerPublicKey,
            "requestedAt" to request.requestedAt.toString(),
            "nonce" to request.nonce,
            "signature" to request.signature,
        )
    )

    fun decodeRedemptionRequest(value: String): RedemptionRequest {
        val fields = decodeFields(
            value,
            setOf(
                "version",
                "bundle",
                "redeemerId",
                "redeemerPublicKey",
                "requestedAt",
                "nonce",
                "signature",
            )
        )
        requireVersion(fields)
        return RedemptionRequest(
            bundle = decodeBundle(fields.string("bundle")),
            redeemerId = fields.string("redeemerId"),
            redeemerPublicKey = fields.string("redeemerPublicKey"),
            requestedAt = fields.long("requestedAt"),
            nonce = fields.string("nonce"),
            signature = fields.string("signature"),
        )
    }

    fun receiptPayload(receipt: RedemptionReceipt): String = canonical(
        listOf(
            "version" to "1",
            "tokenId" to receipt.tokenId,
            "redeemerId" to receipt.redeemerId,
            "redeemedAt" to receipt.redeemedAt.toString(),
            "receiptId" to receipt.receiptId,
            "serverPublicKey" to receipt.serverPublicKey,
        )
    )

    fun encodeReceipt(receipt: RedemptionReceipt): String = canonical(
        listOf(
            "version" to "1",
            "tokenId" to receipt.tokenId,
            "redeemerId" to receipt.redeemerId,
            "redeemedAt" to receipt.redeemedAt.toString(),
            "receiptId" to receipt.receiptId,
            "serverPublicKey" to receipt.serverPublicKey,
            "signature" to receipt.signature,
        )
    )

    fun decodeReceipt(value: String): RedemptionReceipt {
        val fields = decodeFields(
            value,
            setOf(
                "version",
                "tokenId",
                "redeemerId",
                "redeemedAt",
                "receiptId",
                "serverPublicKey",
                "signature",
            )
        )
        requireVersion(fields)
        return RedemptionReceipt(
            tokenId = fields.string("tokenId"),
            redeemerId = fields.string("redeemerId"),
            redeemedAt = fields.long("redeemedAt"),
            receiptId = fields.string("receiptId"),
            serverPublicKey = fields.string("serverPublicKey"),
            signature = fields.string("signature"),
        )
    }

    private fun canonical(fields: List<Pair<String, String>>): String {
        return fields.joinToString("\n") { (key, value) ->
            "$key=${URLEncoder.encode(value, StandardCharsets.UTF_8.name())}"
        }
    }

    private fun decodeFields(value: String, expected: Set<String>): Map<String, String> {
        val fields = readRows(value)
        require(fields.keys == expected)
        return fields
    }

    private fun readRows(value: String): Map<String, String> {
        require(value.isNotBlank())
        val result = mutableMapOf<String, String>()
        value.split("\n").forEach { line ->
            val parts = line.split("=", limit = 2)
            require(parts.size == 2 && parts[0].isNotBlank())
            require(!result.containsKey(parts[0]))
            result[parts[0]] = URLDecoder.decode(parts[1], StandardCharsets.UTF_8.name())
        }
        return result
    }

    private fun requireVersion(fields: Map<String, String>) {
        require(fields["version"] == "1")
    }

    private fun Map<String, String>.string(key: String): String {
        val value = getValue(key)
        require(value.isNotBlank()) { "$key must not be blank" }
        return value
    }

    private fun Map<String, String>.int(key: String): Int = string(key).toInt()

    private fun Map<String, String>.long(key: String): Long = string(key).toLong()

    private fun Map<String, String>.double(key: String): Double {
        val value = string(key).toDouble()
        require(value.isFinite())
        return value
    }
}
