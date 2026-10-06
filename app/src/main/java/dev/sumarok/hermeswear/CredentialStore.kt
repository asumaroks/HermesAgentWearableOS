package dev.sumarok.hermeswear

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.google.gson.Gson
import dev.sumarok.hermeswear.core.Credential
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class SavedConnection(
    val endpoint: String = "", val credential: Credential = Credential(), val session: String = "",
    val notifications: Boolean = false, val reconnect: Boolean = false, val allowHttp: Boolean = false, val draft: String = ""
)

class CredentialStore(context: Context) {
    private val prefs = context.getSharedPreferences("connection", Context.MODE_PRIVATE)
    private fun key(): SecretKey {
        val keystore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keystore.getKey("hermes-wear", null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder("hermes-wear", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    fun load(): SavedConnection {
        val data = prefs.getString("encrypted", null) ?: return SavedConnection()
        val bytes = Base64.decode(data, Base64.NO_WRAP)
        require(bytes.size > 28) { "Повреждены сохранённые данные подключения" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        return Gson().fromJson(cipher.doFinal(bytes.copyOfRange(12, bytes.size)).toString(Charsets.UTF_8), SavedConnection::class.java)
    }
    fun save(connection: SavedConnection) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.iv + cipher.doFinal(Gson().toJson(connection).toByteArray())
        check(prefs.edit().putString("encrypted", Base64.encodeToString(encrypted, Base64.NO_WRAP)).commit()) { "Не удалось сохранить подключение" }
    }
    fun clear() { check(prefs.edit().clear().commit()) }
}
