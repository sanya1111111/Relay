package com.example.crypto

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class EncryptedEnvelope(
    val ciphertextBase64: String,
    val ivBase64: String,
    val previewTag: String,
)

/**
 * Local E2EE identity & packet encryption manager.
 * - Generates a P-256 EC identity keypair once per device.
 * - Wraps the serialized private key at rest with an AndroidKeyStore AES-256-GCM master key.
 * - Derives per-peer AES-256 keys using ECDH + SHA-256 KDF.
 * - Encrypts message payloads with AES/GCM/NoPadding (12-byte random IV, 128-bit auth tag).
 * - Hashes per-chat PIN locks with a random 16-byte salt + SHA-256.
 */
class E2eeCryptoManager(context: Context) {

    private val prefs = context.getSharedPreferences("relay_keystore_wrap", Context.MODE_PRIVATE)
    private val secureRandom = SecureRandom()

    @Volatile
    private var cachedKeyPair: KeyPair? = null

    fun getOrCreateIdentityKeyPair(): KeyPair {
        cachedKeyPair?.let { return it }
        synchronized(this) {
            cachedKeyPair?.let { return it }
            val loaded = loadWrappedKeyPair()
            if (loaded != null) {
                cachedKeyPair = loaded
                return loaded
            }
            val kpg = KeyPairGenerator.getInstance("EC")
            kpg.initialize(ECGenParameterSpec("secp256r1"), secureRandom)
            val pair = kpg.generateKeyPair()
            saveWrappedKeyPair(pair)
            cachedKeyPair = pair
            return pair
        }
    }

    fun getLocalPublicKeyBase64(): String =
        Base64.encodeToString(getOrCreateIdentityKeyPair().public.encoded, Base64.NO_WRAP)

    fun computeSafetyNumber(peerPublicKeyBase64: String): String {
        val localPub = getLocalPublicKeyBase64()
        val combined = listOf(localPub, peerPublicKeyBase64.ifBlank { localPub })
            .sorted()
            .joinToString("|")
        val digest = MessageDigest.getInstance("SHA-256").digest(combined.toByteArray(Charsets.UTF_8))
        return buildString {
            for (i in 0 until 15 step 3) {
                val value = ((digest[i].toInt() and 0xFF) shl 16) or
                    ((digest[i + 1].toInt() and 0xFF) shl 8) or
                    (digest[i + 2].toInt() and 0xFF)
                val group = (value % 100000).toString().padStart(5, '0')
                if (isNotEmpty()) append(' ')
                append(group)
            }
        }
    }

    fun encryptForPeer(plaintext: String, peerPublicKeyBase64: String?): EncryptedEnvelope {
        val aesKey = deriveSharedKey(peerPublicKeyBase64)
        val iv = ByteArray(12).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, aesKey, GCMParameterSpec(128, iv))
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val b64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        return EncryptedEnvelope(
            ciphertextBase64 = b64,
            ivBase64 = ivB64,
            previewTag = "gcm:${b64.take(14)}…",
        )
    }

    fun decryptFromPeer(
        ciphertextBase64: String,
        ivBase64: String,
        peerPublicKeyBase64: String?,
    ): String? {
        return runCatching {
            val aesKey = deriveSharedKey(peerPublicKeyBase64)
            val iv = Base64.decode(ivBase64, Base64.NO_WRAP)
            val ciphertext = Base64.decode(ciphertextBase64, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(AES_GCM)
            cipher.init(Cipher.DECRYPT_MODE, aesKey, GCMParameterSpec(128, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrNull()
    }

    private fun deriveSharedKey(peerPublicKeyBase64: String?): SecretKey {
        val identity = getOrCreateIdentityKeyPair()
        val peerPub: PublicKey = if (!peerPublicKeyBase64.isNullOrBlank()) {
            runCatching {
                val decoded = Base64.decode(peerPublicKeyBase64, Base64.NO_WRAP)
                KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(decoded))
            }.getOrElse { identity.public }
        } else {
            identity.public
        }
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(identity.private)
        agreement.doPhase(peerPub, true)
        val sharedSecret = agreement.generateSecret()
        val derived = MessageDigest.getInstance("SHA-256").digest(sharedSecret)
        return SecretKeySpec(derived, "AES")
    }

    private fun saveWrappedKeyPair(pair: KeyPair) {
        val masterKey = getOrCreateMasterKey()
        val privBytes = pair.private.encoded
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, masterKey)
        val wrapped = cipher.doFinal(privBytes)
        prefs.edit()
            .putString(KEY_PUBLIC, Base64.encodeToString(pair.public.encoded, Base64.NO_WRAP))
            .putString(KEY_WRAPPED_PRIVATE, Base64.encodeToString(wrapped, Base64.NO_WRAP))
            .putString(KEY_WRAP_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .apply()
    }

    private fun loadWrappedKeyPair(): KeyPair? {
        val pubB64 = prefs.getString(KEY_PUBLIC, null) ?: return null
        val privB64 = prefs.getString(KEY_WRAPPED_PRIVATE, null) ?: return null
        val ivB64 = prefs.getString(KEY_WRAP_IV, null) ?: return null
        return runCatching {
            val masterKey = getOrCreateMasterKey()
            val iv = Base64.decode(ivB64, Base64.NO_WRAP)
            val wrapped = Base64.decode(privB64, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(AES_GCM)
            cipher.init(Cipher.DECRYPT_MODE, masterKey, GCMParameterSpec(128, iv))
            val privBytes = cipher.doFinal(wrapped)
            val pubBytes = Base64.decode(pubB64, Base64.NO_WRAP)
            val kf = KeyFactory.getInstance("EC")
            val pub: PublicKey = kf.generatePublic(X509EncodedKeySpec(pubBytes))
            val priv: PrivateKey = kf.generatePrivate(PKCS8EncodedKeySpec(privBytes))
            KeyPair(pub, priv)
        }.getOrNull()
    }

    private fun getOrCreateMasterKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(MASTER_KEY_ALIAS, null)
        if (existing is SecretKey) return existing
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            MASTER_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    fun generatePinSaltHex(): String {
        val salt = ByteArray(16).also { secureRandom.nextBytes(it) }
        return salt.toHex()
    }

    fun hashPin(pin: String, saltHex: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val input = "$saltHex:$pin".toByteArray(Charsets.UTF_8)
        return digest.digest(input).toHex()
    }

    fun verifyPin(pin: String, saltHex: String, expectedHashHex: String): Boolean {
        if (saltHex.isBlank() || expectedHashHex.isBlank()) return false
        val actual = hashPin(pin, saltHex)
        return MessageDigest.isEqual(actual.toByteArray(Charsets.UTF_8), expectedHashHex.toByteArray(Charsets.UTF_8))
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val MASTER_KEY_ALIAS = "relay_mesh_master_aes_key"
        private const val AES_GCM = "AES/GCM/NoPadding"
        private const val KEY_PUBLIC = "ec_pub_b64"
        private const val KEY_WRAPPED_PRIVATE = "ec_priv_wrapped_b64"
        private const val KEY_WRAP_IV = "ec_wrap_iv_b64"
    }
}
