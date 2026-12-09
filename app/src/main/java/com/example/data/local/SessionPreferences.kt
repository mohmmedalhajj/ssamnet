package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.CheckoutDraft
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.samNetDataStore by preferencesDataStore(name = "samnet_session")

class SessionPreferences(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val ACTIVE_USER_ID = stringPreferencesKey("active_user_id")
        val ACCESS_TOKEN = stringPreferencesKey("access_token")
        val SESSION_EXPIRES_AT = longPreferencesKey("session_expires_at")
        val BIOMETRIC_ENABLED_USER_ID = stringPreferencesKey("biometric_enabled_user_id")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val CHECKOUT_DRAFT_JSON = stringPreferencesKey("checkout_draft_json")
        val SANDBOX_OWNER_HASH = stringPreferencesKey("sandbox_owner_hash")
        val SANDBOX_OWNER_SALT = stringPreferencesKey("sandbox_owner_salt")
    }

    val onboardingCompleted: Flow<Boolean> =
        context.samNetDataStore.data.map { it[Keys.ONBOARDING_COMPLETED] ?: false }

    val darkThemeEnabled: Flow<Boolean> =
        context.samNetDataStore.data.map { it[Keys.DARK_THEME] ?: true }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.samNetDataStore.edit { it[Keys.ONBOARDING_COMPLETED] = completed }
    }

    suspend fun setDarkTheme(dark: Boolean) {
        context.samNetDataStore.edit { it[Keys.DARK_THEME] = dark }
    }

    suspend fun saveSession(userId: String, accessToken: String, expiresAtMillis: Long) {
        context.samNetDataStore.edit {
            it[Keys.ACTIVE_USER_ID] = userId
            it[Keys.ACCESS_TOKEN] = accessToken
            it[Keys.SESSION_EXPIRES_AT] = expiresAtMillis
        }
    }

    suspend fun getSavedSession(): Triple<String, String, Long>? {
        val prefs = context.samNetDataStore.data.first()
        val uid = prefs[Keys.ACTIVE_USER_ID] ?: return null
        val token = prefs[Keys.ACCESS_TOKEN].orEmpty()
        val exp = prefs[Keys.SESSION_EXPIRES_AT] ?: 0L
        return Triple(uid, token, exp)
    }

    suspend fun clearSession() {
        context.samNetDataStore.edit {
            it.remove(Keys.ACTIVE_USER_ID)
            it.remove(Keys.ACCESS_TOKEN)
            it.remove(Keys.SESSION_EXPIRES_AT)
        }
    }

    suspend fun setBiometricEnabledForUser(userId: String?) {
        context.samNetDataStore.edit {
            if (userId == null) it.remove(Keys.BIOMETRIC_ENABLED_USER_ID)
            else it[Keys.BIOMETRIC_ENABLED_USER_ID] = userId
        }
    }

    suspend fun getBiometricEnabledUserId(): String? {
        return context.samNetDataStore.data.first()[Keys.BIOMETRIC_ENABLED_USER_ID]
    }

    suspend fun saveCheckoutDraft(draft: CheckoutDraft?) {
        context.samNetDataStore.edit {
            if (draft == null) it.remove(Keys.CHECKOUT_DRAFT_JSON)
            else it[Keys.CHECKOUT_DRAFT_JSON] = json.encodeToString(draft)
        }
    }

    suspend fun getCheckoutDraft(): CheckoutDraft? {
        val raw = context.samNetDataStore.data.first()[Keys.CHECKOUT_DRAFT_JSON] ?: return null
        return runCatching { json.decodeFromString<CheckoutDraft>(raw) }.getOrNull()
    }

    suspend fun hasSandboxOwnerCredential(): Boolean {
        val prefs = context.samNetDataStore.data.first()
        return !prefs[Keys.SANDBOX_OWNER_HASH].isNullOrBlank()
    }

    suspend fun setSandboxOwnerCredential(saltBase64: String, hashBase64: String) {
        context.samNetDataStore.edit {
            it[Keys.SANDBOX_OWNER_SALT] = saltBase64
            it[Keys.SANDBOX_OWNER_HASH] = hashBase64
        }
    }

    suspend fun getSandboxOwnerCredential(): Pair<String, String>? {
        val prefs = context.samNetDataStore.data.first()
        val salt = prefs[Keys.SANDBOX_OWNER_SALT] ?: return null
        val hash = prefs[Keys.SANDBOX_OWNER_HASH] ?: return null
        return salt to hash
    }
}
