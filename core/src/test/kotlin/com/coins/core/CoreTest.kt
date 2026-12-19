package com.coins.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPair

class CoreTest {
    private val donor = Crypto.generateKeyPair()
    private val firstHolder = Crypto.generateKeyPair()
    private val secondHolder = Crypto.generateKeyPair()
    private val server = Crypto.generateKeyPair()

    @Test
    fun tokenBundleAndRedemptionRoundTrip() {
        val bundle = createBundle()
        val encodedBundle = TokenCodec.encodeBundle(bundle)
        assertEquals(bundle, TokenCodec.decodeBundle(encodedBundle))

        val verification = TokenVerifier.verify(bundle)
        assertTrue(verification is VerificationResult.Valid)
        assertEquals(holderId(secondHolder), (verification as VerificationResult.Valid).holder.id)

        val request = TokenFactory.redemptionRequest(
            bundle = bundle,
            holderKey = secondHolder,
            requestedAt = 2_000_000L,
            nonce = "test-nonce",
        )
        assertEquals(request, TokenCodec.decodeRedemptionRequest(TokenCodec.encodeRedemptionRequest(request)))
        assertTrue(TokenVerifier.verifyRedemption(request, now = 2_000_000L) is VerificationResult.Valid)

        val receipt = TokenFactory.receipt(
            tokenId = bundle.token.tokenId,
            redeemerId = request.redeemerId,
            serverKey = server,
            redeemedAt = 2_000_001L,
            receiptId = "22222222-2222-4222-8222-222222222222",
        )
        assertEquals(receipt, TokenCodec.decodeReceipt(TokenCodec.encodeReceipt(receipt)))
        assertTrue(TokenVerifier.verifyReceipt(receipt))
    }

    @Test
    fun tamperingIsRejected() {
        val bundle = createBundle()
        val changedToken = bundle.copy(
            token = bundle.token.copy(amountCents = bundle.token.amountCents + 1)
        )
        assertTrue(TokenVerifier.verify(changedToken) is VerificationResult.Invalid)

        val changedCustody = bundle.copy(
            custody = bundle.custody.mapIndexed { index, record ->
                if (index == 0) record.copy(toHolderId = holderId(secondHolder)) else record
            }
        )
        assertTrue(TokenVerifier.verify(changedCustody) is VerificationResult.Invalid)

        val request = TokenFactory.redemptionRequest(bundle, secondHolder, requestedAt = 2_000_000L)
        val changedRequest = request.copy(signature = request.signature.dropLast(2) + "AA")
        assertTrue(TokenVerifier.verifyRedemption(changedRequest, now = 2_000_000L) is VerificationResult.Invalid)
    }

    @Test
    fun tofuRejectsChangedHolderKey() {
        val bundle = createBundle()
        val changedKey = Crypto.encodePublicKey(Crypto.generateKeyPair().public)
        val result = TokenVerifier.verify(bundle) { holderId, publicKey ->
            if (holderId == holderId(secondHolder)) publicKey == changedKey else true
        }
        assertTrue(result is VerificationResult.Invalid)
    }

    @Test
    fun policyEnforcesLimitAndLocation() {
        assertTrue(WalletPolicy.canAccept(49, 1))
        assertFalse(WalletPolicy.canAccept(50, 1))
        assertFalse(WalletPolicy.canAccept(0, Int.MAX_VALUE))
        assertFalse(WalletPolicy.canAccept(Int.MAX_VALUE, 1))
        val token = createBundle().token
        assertTrue(WalletPolicy.isWithinZone(token, 48.8566, 2.3522))
        assertFalse(WalletPolicy.isWithinZone(token, 51.5074, -0.1278))
    }

    @Test
    fun base64MatchesJvmImplementation() {
        val values = listOf(
            byteArrayOf(),
            byteArrayOf(0),
            byteArrayOf(0, 1),
            byteArrayOf(0, 1, 2),
            byteArrayOf(0, 1, 2, 3, 4, 5, -1, -2, -3),
        )
        values.forEach { value ->
            val expected = java.util.Base64.getEncoder().encodeToString(value)
            assertEquals(expected, Base64Codec.encode(value))
            assertTrue(Base64Codec.decode(expected).contentEquals(value))
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun codecRejectsMissingFields() {
        TokenCodec.decodeToken("version=1")
    }

    private fun createBundle(): TokenBundle {
        val token = TokenFactory.issue(
            tokenId = "11111111-1111-4111-8111-111111111111",
            amountCents = 100,
            donorKey = donor,
            donorEndpoint = "http://127.0.0.1:8080/v1/redemptions",
            zoneId = "street-zone",
            centerLatitude = 48.8566,
            centerLongitude = 2.3522,
            issuedAt = 1_000_000L,
        )
        val firstTransfer = TokenFactory.transfer(
            bundle = TokenBundle(token, emptyList()),
            fromKey = donor,
            toHolderId = holderId(firstHolder),
            toHolderPublicKey = Crypto.encodePublicKey(firstHolder.public),
            latitude = 48.8566,
            longitude = 2.3522,
            transferredAt = 1_000_001L,
        )
        return TokenFactory.transfer(
            bundle = firstTransfer,
            fromKey = firstHolder,
            toHolderId = holderId(secondHolder),
            toHolderPublicKey = Crypto.encodePublicKey(secondHolder.public),
            latitude = 48.8566,
            longitude = 2.3522,
            transferredAt = 1_000_002L,
        )
    }

    private fun holderId(key: KeyPair): String = Crypto.fingerprint(Crypto.encodePublicKey(key.public))
}
