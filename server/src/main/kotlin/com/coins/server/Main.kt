package com.coins.server

import com.coins.core.Crypto
import java.nio.file.Paths

fun main() {
    val host = System.getenv("HOST") ?: "127.0.0.1"
    val port = System.getenv("PORT")?.toInt() ?: 8080
    val dataDirectory = Paths.get(System.getenv("DATA_DIR") ?: "build/coins-redemptions")
    val donors = DonorDirectory()
    System.getenv("COINS_DONOR_KEYS")?.split(';')?.filter { it.isNotBlank() }?.forEach {
        donors.register(it)
    }
    val serverKey = ServerKeyStore.loadOrCreate(dataDirectory)
    val registry = FileRedemptionRegistry(
        dataDirectory.resolve("redemptions.db"),
        Crypto.encodePublicKey(serverKey.public),
    )
    val redemptionUrl = System.getenv("COINS_REDEMPTION_URL")
        ?: "http://$host:$port/v1/redemptions"
    val service = RedemptionService(
        donors = donors,
        registry = registry,
        redemptionUrl = redemptionUrl,
        serverKey = serverKey,
    )
    val server = RedemptionHttpServer(service, host, port)
    Runtime.getRuntime().addShutdownHook(Thread { server.stop() })
    server.start()
    println("Coins redemption service listening on http://${server.host}:${server.port}")
}
