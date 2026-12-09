package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.UserProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.sessionDataStore: DataStore<Preferences> by preferencesDataStore(name = "campus_session_prefs")

data class StoredSession(
    val baseUrl: String = DEFAULT_BASE_URL,
    val accessToken: String? = null,
    val user: UserProfile? = null
) {
    companion object {
        const val DEFAULT_BASE_URL = "http://10.0.2.2:8000"
    }
}

interface SessionStorage {
    val sessionFlow: Flow<StoredSession>
    suspend fun readSession(): StoredSession
    suspend fun saveBaseUrl(url: String)
    suspend fun saveAuth(token: String, user: UserProfile)
    suspend fun clearAuth()
}

class DataStoreSessionStorage(context: Context) : SessionStorage {
    private val dataStore = context.applicationContext.sessionDataStore

    private object Keys {
        val BASE_URL = stringPreferencesKey("base_url")
        val ACCESS_TOKEN = stringPreferencesKey("access_token")
        val USER_ID = intPreferencesKey("user_id")
        val USER_LOGIN = stringPreferencesKey("user_login")
        val USER_DISPLAY_NAME = stringPreferencesKey("user_display_name")
    }

    override val sessionFlow: Flow<StoredSession> = dataStore.data.map { prefs ->
        val token = prefs[Keys.ACCESS_TOKEN]
        val userId = prefs[Keys.USER_ID]
        val login = prefs[Keys.USER_LOGIN]
        val displayName = prefs[Keys.USER_DISPLAY_NAME]
        val user = if (userId != null && login != null && displayName != null) {
            UserProfile(id = userId, login = login, displayName = displayName)
        } else {
            null
        }
        StoredSession(
            baseUrl = prefs[Keys.BASE_URL] ?: StoredSession.DEFAULT_BASE_URL,
            accessToken = token,
            user = user
        )
    }

    override suspend fun readSession(): StoredSession = sessionFlow.first()

    override suspend fun saveBaseUrl(url: String) {
        dataStore.edit { prefs ->
            prefs[Keys.BASE_URL] = normalizeBaseUrl(url)
        }
    }

    override suspend fun saveAuth(token: String, user: UserProfile) {
        dataStore.edit { prefs ->
            prefs[Keys.ACCESS_TOKEN] = token
            prefs[Keys.USER_ID] = user.id
            prefs[Keys.USER_LOGIN] = user.login
            prefs[Keys.USER_DISPLAY_NAME] = user.displayName
        }
    }

    override suspend fun clearAuth() {
        dataStore.edit { prefs ->
            prefs.remove(Keys.ACCESS_TOKEN)
            prefs.remove(Keys.USER_ID)
            prefs.remove(Keys.USER_LOGIN)
            prefs.remove(Keys.USER_DISPLAY_NAME)
        }
    }
}

fun normalizeBaseUrl(raw: String): String {
    val trimmed = raw.trim().trimEnd('/')
    if (trimmed.isEmpty()) return StoredSession.DEFAULT_BASE_URL
    return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
        trimmed
    } else {
        "https://$trimmed"
    }
}
