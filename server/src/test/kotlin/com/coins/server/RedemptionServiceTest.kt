package com.coins.server

import com.coins.core.Crypto
import com.coins.core.RedemptionRequest
import com.coins.core.TokenCodec
import com.coins.core.TokenFactory
import com.coins.core.TokenVerifier
import com.coins.core.VerificationResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyPair
import java.util.Comparator

class RedemptionServiceTest {
    private lateinit var temporaryDirectory: Path
    private lateinit var donor: KeyPair
    private lateinit var holder: KeyPair
    private lateinit var serverKey: KeyPair
    private lateinit var donors: DonorDirectory

    @Before
    fun setUp() {
        temporaryDirectory = Files.createTempDirectory("coins-redemption-test")
        donor = Crypto.generateKeyPair()
        holder = Crypto.generateKeyPair()
        serverKey = Crypto.generateKeyPair()
        donors = DonorDirectory()
        donors.register(Crypto.encodePublicKey(donor.public))
    }

    @After
    fun tearDown() {
        Files.walk(temporaryDirectory).sorted(Comparator.reverseOrder()).forEach {
            Files.deleteIfExists(it)
        }
    }

    @Test
    fun duplicateRedemptionIsRejectedAndPersisted() {
        val port = freePort()
        val expectedKey = Crypto.encodePublicKey(serverKey.public)
        val registry = FileRedemptionRegistry(temporaryDirectory.resolve("redemptions.db"), expectedKey)
        val service = service(port, registry)
        val request = request(port)

        assertTrue(service.redeem(request) is ServiceResult.Redeemed)
        assertTrue(service.redeem(request) is ServiceResult.AlreadyRedeemed)

        val reloaded = FileRedemptionRegistry(temporaryDirectory.resolve("redemptions.db"), expectedKey)
        assertNotNull(reloaded.find(request.bundle.token.tokenId))
        assertTrue(service(port, reloaded).redeem(request) is ServiceResult.AlreadyRedeemed)
    }

    @Test
    fun serverKeySurvivesRestart() {
        val first = ServerKeyStore.loadOrCreate(temporaryDirectory)
        val second = ServerKeyStore.loadOrCreate(temporaryDirectory)

        assertEquals(Crypto.encodePublicKey(first.public), Crypto.encodePublicKey(second.public))
        assertTrue(first.private.encoded.contentEquals(second.private.encoded))
    }

    @Test
    fun invalidBundleAndEndpointAreRejected() {
        val port = freePort()
        val service = service(port, FileRedemptionRegistry(temporaryDirectory.resolve("redemptions.db")))
        val request = request(port)
        val changedBundle = request.bundle.copy(
            token = request.bundle.token.copy(amountCents = request.bundle.token.amountCents + 1)
        )
        assertTrue(service.redeem(request.copy(bundle = changedBundle)) is ServiceResult.Rejected)

        val wrongEndpoint = request.copy(
            bundle = request.bundle.copy(
                token = request.bundle.token.copy(donorEndpoint = "http://127.0.0.1:9999/v1/redemptions")
            )
        )
        assertTrue(service.redeem(wrongEndpoint) is ServiceResult.Rejected)
    }

    @Test
    fun httpReturnsReceiptThenConflict() {
        val port = freePort()
        val service = service(port, FileRedemptionRegistry(temporaryDirectory.resolve("redemptions.db")))
        val server = RedemptionHttpServer(service, "127.0.0.1", port)
        server.start()
        try {
            val request = request(port)
            val first = post(port, request)
            assertEquals(200, first.first)
            val receipt = TokenCodec.decodeReceipt(first.second)
            assertTrue(TokenVerifier.verifyReceipt(receipt))
            assertEquals(request.bundle.token.tokenId, receipt.tokenId)

            val second = post(port, request)
            assertEquals(409, second.first)
            assertEquals(receipt, TokenCodec.decodeReceipt(second.second))
        } finally {
            server.stop()
        }
    }

    private fun service(port: Int, registry: FileRedemptionRegistry): RedemptionService {
        return RedemptionService(
            donors = donors,
            registry = registry,
            redemptionUrl = "http://127.0.0.1:$port/v1/redemptions",
            serverKey = serverKey,
            clock = { 2_000_000L },
        )
    }

    private fun request(port: Int): RedemptionRequest {
        val token = TokenFactory.issue(
            tokenId = "11111111-1111-4111-8111-111111111111",
            amountCents = 100,
            donorKey = donor,
            donorEndpoint = "http://127.0.0.1:$port/v1/redemptions",
            zoneId = "street-zone",
            centerLatitude = 48.8566,
            centerLongitude = 2.3522,
            issuedAt = 1_000_000L,
        )
        val bundle = TokenFactory.transfer(
            bundle = com.coins.core.TokenBundle(token, emptyList()),
            fromKey = donor,
            toHolderId = Crypto.fingerprint(Crypto.encodePublicKey(holder.public)),
            toHolderPublicKey = Crypto.encodePublicKey(holder.public),
            latitude = 48.8566,
            longitude = 2.3522,
            transferredAt = 1_000_001L,
        )
        val request = TokenFactory.redemptionRequest(
            bundle = bundle,
            holderKey = holder,
            requestedAt = 2_000_000L,
            nonce = "test-nonce",
        )
        assertTrue(TokenVerifier.verifyRedemption(request, now = 2_000_000L) is VerificationResult.Valid)
        return request
    }

    private fun post(port: Int, request: RedemptionRequest): Pair<Int, String> {
        val connection = URL("http://127.0.0.1:$port/v1/redemptions").openConnection() as HttpURLConnection
        return try {
            connection.requestMethod = "POST"
            connection.doOutput = true
            val body = TokenCodec.encodeRedemptionRequest(request).toByteArray()
            connection.setFixedLengthStreamingMode(body.size)
            connection.outputStream.use { it.write(body) }
            val status = connection.responseCode
            val stream = if (status >= 400) connection.errorStream else connection.inputStream
            status to stream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun freePort(): Int = ServerSocket(0).use { it.localPort }
}
