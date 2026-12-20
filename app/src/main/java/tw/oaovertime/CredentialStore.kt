package tw.oaovertime

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class Credentials(val username: String, val password: String)

/**
 * 帳密以 Android Keystore 內的 AES-256-GCM 金鑰加密，只存密文和 IV。
 * 金鑰不能匯出；app 解除安裝或金鑰失效時，帳密需要重新輸入。
 */
class CredentialStore(context: Context) {
    private val prefs = context.getSharedPreferences("credentials", Context.MODE_PRIVATE)

    fun hasCredentials(): Boolean = prefs.contains(KEY_USER) && prefs.contains(KEY_PASS)

    fun save(c: Credentials) {
        prefs.edit()
            .putString(KEY_USER, encrypt(c.username))
            .putString(KEY_PASS, encrypt(c.password))
            .apply()
    }

    /** 讀不到或解不開時回傳 null（例如換機、清除金鑰）。 */
    fun load(): Credentials? {
        val u = prefs.getString(KEY_USER, null) ?: return null
        val p = prefs.getString(KEY_PASS, null) ?: return null
        return try {
            Credentials(decrypt(u), decrypt(p))
        } catch (e: Exception) {
            null
        }
    }

    fun clear() = prefs.edit().clear().apply()

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(
                ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return b64(cipher.iv) + ":" + b64(ct)
    }

    private fun decrypt(stored: String): String {
        val (iv, ct) = stored.split(":", limit = 2)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, unb64(iv)))
        return String(cipher.doFinal(unb64(ct)), Charsets.UTF_8)
    }

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "oa_credentials_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_USER = "user"
        const val KEY_PASS = "pass"
    }
}
