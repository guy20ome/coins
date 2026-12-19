package com.coins.core

data class CoinToken(
    val tokenId: String,
    val amountCents: Int,
    val donorId: String,
    val donorEndpoint: String,
    val zoneId: String,
    val centerLatitude: Double,
    val centerLongitude: Double,
    val radiusMeters: Int,
    val issuedAt: Long,
    val issuerPublicKey: String,
    val issuerSignature: String,
)

data class CustodyRecord(
    val tokenId: String,
    val sequence: Int,
    val fromHolderId: String,
    val toHolderId: String,
    val fromHolderPublicKey: String,
    val toHolderPublicKey: String,
    val latitude: Double,
    val longitude: Double,
    val transferredAt: Long,
    val previousHash: String,
    val signature: String,
)

data class TokenBundle(
    val token: CoinToken,
    val custody: List<CustodyRecord>,
)

data class Holder(
    val id: String,
    val publicKey: String,
)

data class RedemptionRequest(
    val bundle: TokenBundle,
    val redeemerId: String,
    val redeemerPublicKey: String,
    val requestedAt: Long,
    val nonce: String,
    val signature: String,
)

data class RedemptionReceipt(
    val tokenId: String,
    val redeemerId: String,
    val redeemedAt: Long,
    val receiptId: String,
    val serverPublicKey: String,
    val signature: String,
)

sealed class VerificationResult {
    data class Valid(val holder: Holder) : VerificationResult()
    data class Invalid(val reason: String) : VerificationResult()
}
