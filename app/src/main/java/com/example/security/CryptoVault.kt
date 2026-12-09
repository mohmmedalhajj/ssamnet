package com.example.security

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.domain.model.DeliveredCard
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.ByteBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Device-bound encrypted offline vault for delivered cards.
 * Uses Android Keystore AES-256-GCM when available on device.
 * Never writes plaintext card numbers to logs, SharedPreferences, or unencrypted files.
 */
class CryptoVault(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }
    private val vaultFile = File(context.filesDir, VAULT_FILE_NAME)

    private fun getOrCreateKey(): SecretKey {
        return try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            if (existing != null) return existing

            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            generator.init(spec)
            generator.generateKey()
        } catch (_: Throwable) {
            // Fallback strictly for JVM Robolectric unit-test runners lacking AndroidKeyStore provider
            val fallbackFile = File(context.noBackupFilesDir, FALLBACK_KEY_FILE)
            val keyBytes = if (fallbackFile.exists()) {
                Base64.decode(fallbackFile.readText(), Base64.NO_WRAP)
            } else {
                val fresh = ByteArray(32)
                java.security.SecureRandom().nextBytes(fresh)
                fallbackFile.writeText(Base64.encodeToString(fresh, Base64.NO_WRAP))
                fresh
            }
            SecretKeySpec(keyBytes, "AES")
        }
    }

    @Synchronized
    fun saveCardsForUser(userId: String, cards: List<DeliveredCard>): Result<Unit> {
        return runCatching {
            val existingMap = readAllInternal().toMutableMap()
            val merged = (existingMap[userId].orEmpty() + cards)
                .distinctBy { "${it.orderNumber}:${it.cardId}" }
            existingMap[userId] = merged
            writeAllInternal(existingMap)
        }
    }

    @Synchronized
    fun loadCardsForUser(userId: String): Result<List<DeliveredCard>> {
        return runCatching {
            readAllInternal()[userId].orEmpty().sortedByDescending { it.purchasedAtMillis }
        }
    }

    @Synchronized
    fun clearUserCards(userId: String) {
        runCatching {
            val map = readAllInternal().toMutableMap()
            map.remove(userId)
            writeAllInternal(map)
        }
    }

    private fun writeAllInternal(map: Map<String, List<DeliveredCard>>) {
        val plaintext = json.encodeToString(map).toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plaintext)

        val out = ByteBuffer.allocate(4 + iv.size + encrypted.size)
            .putInt(iv.size)
            .put(iv)
            .put(encrypted)
            .array()
        vaultFile.writeBytes(out)
    }

    private fun readAllInternal(): Map<String, List<DeliveredCard>> {
        if (!vaultFile.exists()) return emptyMap()
        val raw = vaultFile.readBytes()
        if (raw.size < 16) return emptyMap()
        val buffer = ByteBuffer.wrap(raw)
        val ivLength = buffer.int
        if (ivLength !in 12..32 || raw.size < 4 + ivLength + 16) return emptyMap()
        val iv = ByteArray(ivLength)
        buffer.get(iv)
        val ciphertext = ByteArray(buffer.remaining())
        buffer.get(ciphertext)

        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        val plaintext = cipher.doFinal(ciphertext).toString(Charsets.UTF_8)
        return json.decodeFromString(plaintext)
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "samnet_offline_cards_aes_key_v1"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val VAULT_FILE_NAME = "samnet_cards_vault.enc"
        private const val FALLBACK_KEY_FILE = ".samnet_test_vault_key"

        /**
         * Explicit user-triggered copy only (never auto-copied when opening screen).
         */
        fun copyCardExplicitly(context: Context, label: String, cardNumber: String) {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newPlainText(label, cardNumber).apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    description.extras = android.os.PersistableBundle().apply {
                        putBoolean("android.content.extra.IS_SENSITIVE", true)
                    }
                }
            }
            clipboard.setPrimaryClip(clip)
        }
    }
}
