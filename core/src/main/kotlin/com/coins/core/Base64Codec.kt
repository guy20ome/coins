package com.coins.core

import java.io.ByteArrayOutputStream

object Base64Codec {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    fun encode(data: ByteArray): String {
        val output = StringBuilder((data.size + 2) / 3 * 4)
        var index = 0
        while (index < data.size) {
            val first = data[index].toInt() and 0xff
            val second = if (index + 1 < data.size) data[index + 1].toInt() and 0xff else 0
            val third = if (index + 2 < data.size) data[index + 2].toInt() and 0xff else 0
            output.append(ALPHABET[first ushr 2])
            output.append(ALPHABET[((first and 0x03) shl 4) or (second ushr 4)])
            output.append(
                if (index + 1 < data.size) {
                    ALPHABET[((second and 0x0f) shl 2) or (third ushr 6)]
                } else {
                    '='
                }
            )
            output.append(if (index + 2 < data.size) ALPHABET[third and 0x3f] else '=')
            index += 3
        }
        return output.toString()
    }

    fun decode(value: String): ByteArray {
        val input = value.filterNot { it.isWhitespace() }
        require(input.length % 4 == 0) { "Invalid Base64 length" }
        val output = ByteArrayOutputStream(input.length / 4 * 3)
        var index = 0
        while (index < input.length) {
            val first = decodeChar(input[index])
            val second = decodeChar(input[index + 1])
            val thirdPadding = input[index + 2] == '='
            val fourthPadding = input[index + 3] == '='
            val third = if (thirdPadding) 0 else decodeChar(input[index + 2])
            val fourth = if (fourthPadding) 0 else decodeChar(input[index + 3])
            require(!thirdPadding || fourthPadding) { "Invalid Base64 padding" }
            require(!thirdPadding || index + 4 == input.length) { "Invalid Base64 padding" }
            require(!fourthPadding || index + 4 == input.length) { "Invalid Base64 padding" }
            val bits = (first shl 18) or (second shl 12) or (third shl 6) or fourth
            output.write(bits ushr 16)
            if (!thirdPadding) output.write((bits ushr 8) and 0xff)
            if (!fourthPadding) output.write(bits and 0xff)
            index += 4
        }
        return output.toByteArray()
    }

    private fun decodeChar(value: Char): Int {
        val index = ALPHABET.indexOf(value)
        require(index >= 0) { "Invalid Base64 character" }
        return index
    }
}
