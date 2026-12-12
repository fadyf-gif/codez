package com.yuta4k.companion.data

import android.content.Context
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** All credentials and keys live here, encrypted at rest. Never log any of these values. */
class SecureStore(ctx: Context) {
    private val sp = EncryptedSharedPreferences.create(
        ctx, "secure_prefs",
        MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    private fun str(k: String, d: String = "") = sp.getString(k, d) ?: d

    var serverUrl: String
        get() = str("server"); set(v) = sp.edit { putString("server", v.trim().trimEnd('/')) }
    var username: String
        get() = str("user"); set(v) = sp.edit { putString("user", v.trim()) }
    var password: String
        get() = str("pass"); set(v) = sp.edit { putString("pass", v) }

    /** OpenSubtitles.com credentials: the user supplies their own API key (never bundled in the app). */
    var osApiKey: String
        get() = str("os_key"); set(v) = sp.edit { putString("os_key", v.trim()) }
    var osUser: String
        get() = str("os_user"); set(v) = sp.edit { putString("os_user", v.trim()) }
    var osPass: String
        get() = str("os_pass"); set(v) = sp.edit { putString("os_pass", v) }
    var subLang: String
        get() = str("sub_lang", "en"); set(v) = sp.edit { putString("sub_lang", v) }

    /** User's confirmation that their provider permits downloads. Xtream has no such flag. */
    var downloadsPermitted: Boolean
        get() = sp.getBoolean("dl_ok", false); set(v) = sp.edit { putBoolean("dl_ok", v) }

    /** Persisted SAF tree URI chosen by the user; null = app-specific storage. */
    var destTree: String?
        get() = sp.getString("dest", null); set(v) = sp.edit { if (v == null) remove("dest") else putString("dest", v) }

    fun isLoggedIn() = serverUrl.isNotEmpty() && username.isNotEmpty() && password.isNotEmpty()
    fun osConfigured() = osApiKey.isNotEmpty() && osUser.isNotEmpty() && osPass.isNotEmpty()

    fun logout() = sp.edit { remove("server"); remove("user"); remove("pass") }
}
