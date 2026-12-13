package ru.mealplan

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal data class AccountProfile(val id: String, val login: String, val displayName: String)
internal data class AccountSession(
    val profile: AccountProfile,
    val accessToken: String,
    val refreshToken: String,
    val refreshAfter: Long = System.currentTimeMillis() + 14 * 60 * 1000L
)

internal fun parseProfile(value: JSONObject) =
    AccountProfile(value.getString("id"), value.getString("login"), value.getString("displayName"))

internal fun parseSession(value: JSONObject) =
    AccountSession(parseProfile(value.getJSONObject("profile")), value.getString("accessToken"), value.getString("refreshToken"))

internal class AccountSessionStore(context: Context) {
    private val storage = context.getSharedPreferences("meal_plan_session", Context.MODE_PRIVATE)

    suspend fun token(api: MealApi, accountId: String): String = lock.withLock {
        val current = load()?.takeIf { it.profile.id == accountId }
            ?: throw ApiException("Войдите в аккаунт.", 401)
        if (current.accessToken.isNotEmpty() && System.currentTimeMillis() < current.refreshAfter)
            return@withLock current.accessToken
        val fresh = api.refresh(current.refreshToken)
        save(fresh)
        fresh.accessToken
    }

    suspend fun start(session: AccountSession) = lock.withLock { save(session) }

    suspend fun updateProfile(profile: AccountProfile) = lock.withLock {
        load()?.takeIf { it.profile.id == profile.id }?.let { save(it.copy(profile = profile)) }
    }

    suspend fun end(accountId: String) = lock.withLock {
        if (load()?.profile?.id == accountId) clear()
    }

    fun load(): AccountSession? {
        val saved = storage.getString("session", null) ?: return null
        return try {
            val data = JSONObject(saved)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, decode(data.getString("iv"))))
            val decrypted = cipher.doFinal(decode(data.getString("token"))).decodeToString()
            if (!decrypted.startsWith("{")) {
                AccountSession(parseProfile(data), "", decrypted, 0)
            } else {
                val tokens = JSONObject(decrypted)
                AccountSession(parseProfile(data), tokens.getString("access"), tokens.getString("refresh"),
                    tokens.getLong("refreshAfter"))
            }
        } catch (_: Exception) {
            clear()
            null
        }
    }

    private fun save(session: AccountSession) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val tokens = JSONObject().put("access", session.accessToken).put("refresh", session.refreshToken)
            .put("refreshAfter", session.refreshAfter)
        val data = JSONObject()
            .put("id", session.profile.id).put("login", session.profile.login)
            .put("displayName", session.profile.displayName)
            .put("iv", encode(cipher.iv))
            .put("token", encode(cipher.doFinal(tokens.toString().encodeToByteArray())))
        if (!storage.edit().putString("session", data.toString()).commit())
            throw ApiException("Не удалось сохранить сеанс на устройстве.")
    }

    private fun clear() { storage.edit().remove("session").commit() }

    private fun key(): SecretKey {
        val name = "MealPlan.Auth"
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(name, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(name, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build())
        }.generateKey()
    }

    private companion object { val lock = Mutex() }

    private fun encode(value: ByteArray) = Base64.encodeToString(value, Base64.NO_WRAP)
    private fun decode(value: String) = Base64.decode(value, Base64.NO_WRAP)
}
