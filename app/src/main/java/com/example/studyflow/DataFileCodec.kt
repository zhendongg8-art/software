package com.example.studyflow

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 本机数据文件加密：写入一律 AES-256-GCM，读取时自动识别旧的明文 JSON 并在下次写入时迁移。
 * 解密失败必须抛错，绝不静默清空或覆盖用户数据。
 */
internal object DataFileCodec {
    private const val MAGIC = "studyflow-data-1:"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    fun isEncrypted(raw: String): Boolean = raw.startsWith(MAGIC)

    fun seal(plain: String, key: SecretKey): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val body = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return MAGIC + Base64.getEncoder().encodeToString(cipher.iv + body)
    }

    fun open(raw: String, key: SecretKey): String {
        val bytes = runCatching { Base64.getDecoder().decode(raw.removePrefix(MAGIC)) }.getOrElse { throw unreadable() }
        if (bytes.size <= IV_BYTES) throw unreadable()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        return try {
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
            String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES), Charsets.UTF_8)
        } catch (error: Exception) {
            throw unreadable()
        }
    }

    private fun unreadable(): IllegalStateException = IllegalStateException(
        "本机数据无法解密（密钥已变更或文件损坏）。为保护学习记录，应用不会自动清空数据；请重启应用，若仍失败请用加密备份恢复。"
    )
}

/** 数据文件密钥：保存在 Android Keystore，不导出、不写入文件。 */
internal object DataKey {
    private const val ALIAS = "studyflow-data-v1"

    fun get(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build())
        }.generateKey()
    }
}
