package com.coins.server

import com.coins.core.Crypto
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermission
import java.security.KeyFactory
import java.security.KeyPair
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

object ServerKeyStore {
    fun loadOrCreate(directory: Path): KeyPair {
        Files.createDirectories(directory)
        val file = directory.resolve("server-key.txt")
        if (Files.exists(file)) {
            restrictPermissions(file)
            return read(file)
        }
        val keyPair = Crypto.generateKeyPair()
        val privateKey = Base64.getEncoder().encodeToString(keyPair.private.encoded)
        val publicKey = Crypto.encodePublicKey(keyPair.public)
        val content = "private=$privateKey\npublic=$publicKey\n"
        Files.write(
            file,
            content.toByteArray(StandardCharsets.UTF_8),
            StandardOpenOption.CREATE_NEW,
            StandardOpenOption.WRITE,
        )
        restrictPermissions(file)
        return keyPair
    }

    private fun read(file: Path): KeyPair {
        val rows = mutableMapOf<String, String>()
        Files.readAllLines(file, StandardCharsets.UTF_8).forEach { row ->
            if (row.isNotBlank()) {
                val parts = row.split('=', limit = 2)
                require(parts.size == 2 && !rows.containsKey(parts[0])) { "Invalid server key file" }
                rows[parts[0]] = parts[1]
            }
        }
        require(rows.keys == setOf("private", "public")) { "Invalid server key file" }
        val keyFactory = KeyFactory.getInstance("EC")
        val privateKey = keyFactory.generatePrivate(
            PKCS8EncodedKeySpec(Base64.getDecoder().decode(rows.getValue("private")))
        )
        val publicKey = keyFactory.generatePublic(
            X509EncodedKeySpec(Base64.getDecoder().decode(rows.getValue("public")))
        )
        require(Crypto.encodePublicKey(publicKey) == rows.getValue("public")) {
            "Invalid server public key"
        }
        val probe = "coins-server-key-check"
        require(Crypto.verify(rows.getValue("public"), probe, Crypto.sign(privateKey, probe))) {
            "Server key pair mismatch"
        }
        return KeyPair(publicKey, privateKey)
    }

    private fun restrictPermissions(file: Path) {
        try {
            Files.setPosixFilePermissions(
                file,
                setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
            )
        } catch (_: Exception) {
        }
    }
}
