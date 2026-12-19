package com.coins.model

import com.coins.bluetooth.CoinSerializer
import com.coins.core.Crypto
import com.coins.core.TokenBundle
import com.coins.core.TokenCodec
import com.coins.core.TokenFactory
import com.coins.core.TokenVerifier
import com.coins.core.VerificationResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TokenIntegrationTest {
    @Test
    fun signedBundleSurvivesCoinSerialization() {
        val donor = Crypto.generateKeyPair()
        val receiver = Crypto.generateKeyPair()
        val receiverPublicKey = Crypto.encodePublicKey(receiver.public)
        val token = TokenFactory.issue(
            amountCents = 100,
            donorKey = donor,
            donorEndpoint = "http://127.0.0.1:8080/v1/redemptions",
            zoneId = "test-zone",
            centerLatitude = 48.8566,
            centerLongitude = 2.3522,
            issuedAt = 1_000_000L,
        )
        val bundle = TokenFactory.transfer(
            bundle = TokenBundle(token, emptyList()),
            fromKey = donor,
            toHolderId = Crypto.fingerprint(receiverPublicKey),
            toHolderPublicKey = receiverPublicKey,
            latitude = 48.8566,
            longitude = 2.3522,
            transferredAt = 1_000_001L,
        )
        val coin = CoinTokenMapper.toCoin(bundle)
        val serialized = CoinSerializer.instance.serialize(coin)
        val decoded = CoinSerializer.instance.deserialize(serialized)

        assertNotNull(decoded)
        assertEquals(coin.coinId, decoded?.coinId)
        assertEquals(TokenCodec.encodeBundle(bundle), decoded?.tokenBundle)
        assertEquals(bundle, CoinTokenMapper.toBundle(decoded!!))
        assertTrue(TokenVerifier.verify(bundle) is VerificationResult.Valid)
    }

    @Test
    fun walletRejectsIncomingCoinAtLimit() {
        val wallet = Wallet(userId = "holder", fullName = "Holder", maxCoinsValue = 1)
        val gps = "48.8566,2.3522"
        assertNotNull(wallet.generateCoin(gps, 1_000_000L))

        val incoming = Coin(coinId = "incoming", giverId = "donor", gpsCoordinate = gps)
        assertFalse(wallet.receiveCoin(incoming, gps))
        assertEquals(1, wallet.calculateCurrentValue())
    }
}
