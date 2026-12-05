package com.fastets.mobile

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class Prefs(context: Context) {
    private val sp: SharedPreferences = try {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "fastets_secure",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (error: Exception) {
        context.getSharedPreferences("fastets", Context.MODE_PRIVATE)
    }

    var token: String
        get() = sp.getString("token", "").orEmpty()
        set(value) = sp.edit().putString("token", value).apply()

    var parentId: String
        get() = sp.getString("parent_id", "").orEmpty()
        set(value) = sp.edit().putString("parent_id", value).apply()

    var account: String
        get() = sp.getString("account", "").orEmpty()
        set(value) = sp.edit().putString("account", value).apply()

    fun clear() {
        sp.edit().clear().apply()
    }
}
