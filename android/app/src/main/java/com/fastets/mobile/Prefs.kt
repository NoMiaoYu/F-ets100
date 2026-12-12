package com.fastets.mobile

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONObject

class Prefs(context: Context) {
    private val appContext = context.applicationContext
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

    var grade: String
        get() = sp.getString("grade", "").orEmpty()
        set(value) = sp.edit().putString("grade", value).apply()

    var phone: String
        get() = sp.getString("phone", "").orEmpty()
        set(value) = sp.edit().putString("phone", value).apply()

    var password: String
        get() = sp.getString("password", "").orEmpty()
        set(value) = sp.edit().putString("password", value).apply()

    var deviceCode: String
        get() {
            val saved = sp.getString("device_code", "").orEmpty()
            if (saved.isNotEmpty()) return saved
            val generated = DeviceCode.generate(appContext)
            sp.edit().putString("device_code", generated).apply()
            return generated
        }
        set(value) = sp.edit().putString("device_code", value).apply()

    var settingsJson: String
        get() = sp.getString("settings", "").orEmpty()
        set(value) = sp.edit().putString("settings", value).apply()

    var pendingOverlayText: String
        get() = sp.getString("overlay_text", "").orEmpty()
        set(value) = sp.edit().putString("overlay_text", value).apply()

    var pendingOverlayTitle: String
        get() = sp.getString("overlay_title", "").orEmpty()
        set(value) = sp.edit().putString("overlay_title", value).apply()

    var xposedStatus: String
        get() = sp.getString("xposed_status", "").orEmpty()
        set(value) = sp.edit().putString("xposed_status", value).apply()

    var requestParams: String
        get() = sp.getString("request_params", "").orEmpty()
        set(value) = sp.edit().putString("request_params", value).apply()

    fun settings(): JSONObject {
        val defaults = JSONObject(SettingsDefaults.JSON)
        val stored = settingsJson
        if (stored.isNotEmpty()) {
            try {
                val saved = JSONObject(stored)
                val keys = saved.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    defaults.put(key, saved.opt(key))
                }
            } catch (ignored: Exception) {
            }
        }
        return defaults
    }

    fun saveSettings(value: JSONObject) {
        settingsJson = value.toString()
    }

    fun isLoggedIn(): Boolean = token.isNotEmpty()

    fun clearAuth() {
        sp.edit()
            .remove("token")
            .remove("parent_id")
            .remove("account")
            .remove("grade")
            .apply()
    }

    fun clearAll() {
        sp.edit().clear().apply()
    }
}

object SettingsDefaults {
    val JSON: String = JSONObject()
        .put("dry_run", true)
        .put("submit_audio_mode", "tts")
        .put("theme", "miuix")
        .put("dark_mode", "system")
        .put("key_color", 0xFF3478F6L)
        .put("score_mode", "target")
        .put("target_score_ratio", 0.95)
        .put("skip_last_n", 0)
        .put("answer_pick_mode", "first")
        .put("pace_enabled", true)
        .put("request_delay_ms", 400)
        .put("request_jitter_ratio", 0.4)
        .put("reading_wpm", 150)
        .put("section_pause_ms", 1500)
        .put("auto_start", false)
        .put("keep_audio_cache", false)
        .put("skip_ssl_verify", false)
        .put("ffmpeg_path", "")
        .put("ets_client_path", "")
        .put("tts_provider", "edge")
        .put("edge_voice", "en-US-AriaNeural")
        .put("tts_fallback", "none")
        .put("tts_speed", 1.0)
        .put("tts_pitch", 0)
        .put("minimax_api_key", "")
        .put("minimax_model", "")
        .put("minimax_base_url", "")
        .put("minimax_voice_id", "")
        .put("openai_base_url", "")
        .put("openai_api_key", "")
        .put("openai_model", "")
        .put("openai_voice", "")
        .put("default_voice", "")
        .toString()
}

object DeviceCode {
    fun generate(context: Context): String {
        val androidId = android.provider.Settings.Secure.getString(
            context.contentResolver,
            android.provider.Settings.Secure.ANDROID_ID
        ).orEmpty()
        val machine = listOf(
            androidId,
            android.os.Build.MANUFACTURER,
            android.os.Build.MODEL,
            android.os.Build.SERIAL
        ).joinToString("|")
        val macSource = androidId.ifEmpty { "${System.currentTimeMillis()}" }
        return "${middle16(machine)}|${middle16(macSource)}"
    }

    private fun middle16(text: String): String {
        val digest = java.security.MessageDigest.getInstance("MD5")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            .uppercase()
        return digest.substring(8, 24)
    }
}
