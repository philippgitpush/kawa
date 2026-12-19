package com.philippgitpush.kawa.data

import android.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object LockedRepo {
    private const val URL_PART_A = "==AstpV9pXjGiakYmV7D3rYHkAYUDP"
    private const val URL_PART_B = "IAc1okEad6hpIzL47GZQQGl8WMnMFJ"
    private const val URL_PART_C = "OM7exaNe9AM+NX45t1dWMdx5Peoa"
    private val URL_PARTS = listOf(URL_PART_C, URL_PART_A, URL_PART_B)

    private const val CODE_BLOB = "IBUK//fr3dHJvLKn"
    private const val PREFIX_BLOB = "CxQJESk6PWohTlNAC3Vlenh1k5Sclbe7uaGylNnCxbH65OL3FRJBSFoqIj8wVQ=="
    private const val SALT_BLOB = "4VVDghsF1U/8pg9Umq2gCA=="

    private const val URL_MASK = 0x6B
    private const val URL_STEP = 13
    private const val CODE_MASK = 0xA7
    private const val CODE_STEP = 11
    private const val PREFIX_MASK = 0x3D
    private const val PREFIX_STEP = 7
    private const val SALT_MASK = 0x91
    private const val SALT_STEP = 5

    private const val PBKDF2_ITERATIONS = 65536
    private const val KEY_BITS = 256

    private val pattern: IntArray by lazy {
        decodeBlob(CODE_BLOB, CODE_MASK, CODE_STEP).map { it.toInt() and 0xFF }.toIntArray()
    }

    private val expectedPrefix: String by lazy {
        String(decodeBlob(PREFIX_BLOB, PREFIX_MASK, PREFIX_STEP), Charsets.UTF_8)
    }

    private val salt: ByteArray by lazy {
        decodeBlob(SALT_BLOB, SALT_MASK, SALT_STEP)
    }

    val patternLength: Int get() = pattern.size

    fun matchesStep(progress: Int, direction: Int): Boolean =
        progress in pattern.indices && pattern[progress] == direction

    fun decryptUrl(pin: String): String? {
        if (pin.isBlank()) return null
        return runCatching {
            val payload = decodeUrlBytes()
            if (payload.size <= 16) return@runCatching null
            val iv = payload.copyOfRange(0, 16)
            val ciphertext = payload.copyOfRange(16, payload.size)
            val keySpec = PBEKeySpec(pin.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_BITS)
            val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1")
                .generateSecret(keySpec)
                .encoded
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
            val plain = String(cipher.doFinal(ciphertext), Charsets.UTF_8)
            plain.takeIf { it.startsWith(expectedPrefix) }
        }.getOrNull()
    }

    private fun decodeUrlBytes(): ByteArray {
        val blob = URL_PARTS[1] + URL_PARTS[2] + URL_PARTS[0]
        val decoded = Base64.decode(blob.reversed(), Base64.NO_WRAP)
        val reversed = decoded.reversedArray()
        return ByteArray(reversed.size) { i ->
            (reversed[i].toInt() xor ((URL_MASK + i * URL_STEP) and 0xFF)).toByte()
        }
    }

    private fun decodeBlob(blob: String, mask: Int, step: Int): ByteArray {
        val decoded = Base64.decode(blob, Base64.NO_WRAP)
        val reversed = decoded.reversedArray()
        return ByteArray(reversed.size) { i ->
            (reversed[i].toInt() xor ((mask + i * step) and 0xFF)).toByte()
        }
    }
}
