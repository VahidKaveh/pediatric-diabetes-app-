package ir.ckar.diabetesapp.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Keystore-backed secret storage, byte-compatible with the 1.8.21
 * SecureTokenPlugin so an in-place upgrade (same applicationId, same
 * signing key) keeps the pairing token:
 *
 *   SharedPreferences file : "secure-token"
 *   keys                   : "cipher", "iv"  (Base64 NO_WRAP)
 *   Keystore alias         : "diabetes-sync-token"
 *   algorithm              : AES-256-GCM, 128-bit tag, IV stored beside
 *
 * Android keeps the app data directory and Keystore keys across an
 * upgrade install; they are lost on uninstall, clear-data, or a signing
 * key change. The token value is never logged or returned to UI.
 *
 * One deliberate difference from 1.8.21: unreadable ciphertext (key
 * invalidated) is reported as [ReadResult.Unreadable], not as "no
 * token", so boot can say "re-pair" instead of silently splitting into
 * a local-only log (bootRecoveryMode in 1.8.21 platform.ts).
 */
class SecureStore(context: Context) {

    sealed interface ReadResult {
        data class Present(val value: String) : ReadResult
        data object Absent : ReadResult
        data object Unreadable : ReadResult
    }

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Sync device token (legacy slot). */
    fun readToken(): ReadResult = when (val r = readSlot(PREF_CIPHER, PREF_IV)) {
        is ReadResult.Present -> ReadResult.Present(
            parseBound(r.value).first,
        )
        else -> r
    }

    /** test48: token + the connection identity it was issued for,
     *  stored as ONE encrypted value in one commit. A crash between
     *  token write and endpoint save can therefore never pair
     *  server B's token with server A's address: the binding is
     *  checked on every read. Legacy plain tokens are unbound. */
    fun readTokenBound(): Pair<ReadResult, String?> =
        when (val r = readSlot(PREF_CIPHER, PREF_IV)) {
            is ReadResult.Present -> {
                val (token, conn) = parseBound(r.value)
                ReadResult.Present(token) to conn
            }
            else -> r to null
        }

    fun writeToken(token: String): Boolean =
        if (token.isEmpty()) { clearToken(); true }
        else writeSlot(PREF_CIPHER, PREF_IV, token)

    fun writeTokenBound(token: String, connectionId: String?): Boolean =
        if (token.isEmpty()) { clearToken(); true }
        else if (connectionId.isNullOrBlank()) writeToken(token)
        else writeSlot(
            PREF_CIPHER, PREF_IV, "v2\n$connectionId\n$token",
        )

    private fun parseBound(raw: String): Pair<String, String?> {
        if (!raw.startsWith("v2\n")) return raw to null
        val rest = raw.removePrefix("v2\n")
        val nl = rest.indexOf('\n')
        if (nl <= 0) return raw to null
        return rest.substring(nl + 1) to rest.substring(0, nl)
    }
    fun clearToken() {
        prefs.edit().remove(PREF_CIPHER).remove(PREF_IV).commit()
    }

    /** Manager PIN hash (PBKDF2 string). Same key, separate slot. */
    fun readPinHash(): ReadResult = readSlot(PREF_PIN_CIPHER, PREF_PIN_IV)
    fun writePinHash(hash: String?): Boolean =
        if (hash.isNullOrEmpty()) {
            prefs.edit().remove(PREF_PIN_CIPHER).remove(PREF_PIN_IV).apply(); true
        } else writeSlot(PREF_PIN_CIPHER, PREF_PIN_IV, hash)

    private fun readSlot(cipherKey: String, ivKey: String): ReadResult {
        val cipherB64 = prefs.getString(cipherKey, null)
        val ivB64 = prefs.getString(ivKey, null)
        if (cipherB64 == null && ivB64 == null) return ReadResult.Absent
        if (cipherB64 == null || ivB64 == null) return ReadResult.Unreadable
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE, key(),
                GCMParameterSpec(128, Base64.decode(ivB64, Base64.NO_WRAP)),
            )
            val plain = cipher.doFinal(Base64.decode(cipherB64, Base64.NO_WRAP))
            val value = String(plain, Charsets.UTF_8)
            if (value.isEmpty()) ReadResult.Absent else ReadResult.Present(value)
        } catch (e: Exception) {
            ReadResult.Unreadable
        }
    }

    private fun writeSlot(cipherKey: String, ivKey: String, value: String): Boolean =
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
            prefs.edit()
                .putString(cipherKey, Base64.encodeToString(encrypted, Base64.NO_WRAP))
                .putString(ivKey, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
                .commit()
        } catch (e: Exception) {
            false
        }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore")
        ks.load(null)
        (ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)
            ?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore",
        )
        gen.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    companion object {
        // Legacy-exact names: changing any of these orphans the token
        // stored by 1.8.21 on the family phones.
        const val PREFS = "secure-token"
        const val KEY_ALIAS = "diabetes-sync-token"
        const val PREF_CIPHER = "cipher"
        const val PREF_IV = "iv"
        const val PREF_PIN_CIPHER = "pinCipher"
        const val PREF_PIN_IV = "pinIv"
    }
}
