package com.fastets.xposed

import android.app.AndroidAppHelper
import android.content.Intent
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage

/**
 * Read-only companion for FastETS Mobile.
 *
 * The module never changes the ETS process. It observes the decrypted values
 * the official app reads from its preferences and the plain text of its HTTP
 * responses, extracts a JWT and forwards it to our own app. The official
 * login, homework data and storage stay untouched.
 */
class MainHook : IXposedHookLoadPackage {
    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName != TARGET_PACKAGE) return
        XposedBridge.log("FastETS Xposed: attached to $TARGET_PACKAGE")
        status("attached to $TARGET_PACKAGE")
        hookApplication(lpparam.classLoader)
        hookEncryptedPreferences(lpparam.classLoader)
        hookSharedPreferences(lpparam.classLoader)
        hookOkHttp(lpparam.classLoader)
    }

    private fun hookApplication(loader: ClassLoader) {
        try {
            XposedHelpers.findAndHookMethod(
                "android.app.Application",
                loader,
                "onCreate",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        flushStatus()
                    }
                }
            )
            status("Application.onCreate hook installed")
        } catch (error: Throwable) {
            status("Application hook failed: ${error.message}")
        }
    }

    private fun hookEncryptedPreferences(loader: ClassLoader) {
        val clazz = XposedHelpers.findClassIfExists(
            "androidx.security.crypto.EncryptedSharedPreferences",
            loader
        )
        if (clazz == null) {
            status("EncryptedSharedPreferences not found")
            return
        }
        status("EncryptedSharedPreferences found")
        try {
            XposedHelpers.findAndHookMethod(
                clazz,
                "getString",
                String::class.java,
                String::class.java,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        scan(param.result as? String)
                    }
                }
            )
            status("EncryptedSharedPreferences.getString hooked")
        } catch (error: Throwable) {
            status("getString hook failed: ${error.message}")
        }
        try {
            XposedHelpers.findAndHookMethod(
                clazz,
                "getAll",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val map = param.result as? Map<*, *> ?: return
                        for (value in map.values) {
                            if (value is String) scan(value)
                        }
                    }
                }
            )
            status("EncryptedSharedPreferences.getAll hooked")
        } catch (error: Throwable) {
            status("getAll hook failed: ${error.message}")
        }
    }

    private fun hookSharedPreferences(loader: ClassLoader) {
        try {
            XposedHelpers.findAndHookMethod(
                "android.app.SharedPreferencesImpl",
                loader,
                "getString",
                String::class.java,
                String::class.java,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        scan(param.result as? String)
                    }
                }
            )
            status("SharedPreferencesImpl.getString hooked")
        } catch (error: Throwable) {
            status("SharedPreferencesImpl hook failed: ${error.message}")
        }
    }

    private fun hookOkHttp(loader: ClassLoader) {
        val clazz = XposedHelpers.findClassIfExists("okhttp3.ResponseBody", loader)
        if (clazz == null) {
            status("okhttp3.ResponseBody not found")
            return
        }
        try {
            XposedHelpers.findAndHookMethod(
                clazz,
                "string",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val value = param.result as? String ?: return
                        if (value.length in 80..2_000_000) scan(value)
                    }
                }
            )
            status("okhttp ResponseBody.string hooked")
        } catch (error: Throwable) {
            status("okhttp hook failed: ${error.message}")
        }
    }

    private fun scan(value: String?) {
        if (value == null || value.length < 80) return
        val match = JWT.find(value) ?: return
        val token = match.value
        synchronized(LOCK) {
            val now = System.currentTimeMillis()
            if (token == lastToken && now - lastSentAt < 60_000L) return
            lastToken = token
            lastSentAt = now
        }
        status("token captured (${token.length} chars)")
        val app = AndroidAppHelper.currentApplication()
        if (app == null) {
            synchronized(LOCK) { pendingToken = token }
            status("application not ready, token queued")
            return
        }
        sendToken(app, token)
    }

    private fun sendToken(app: android.content.Context, token: String) {
        try {
            app.sendBroadcast(
                Intent(ACTION_TOKEN)
                    .setPackage(COMPANION_PACKAGE)
                    .putExtra(EXTRA_TOKEN, token)
            )
            status("token broadcast sent")
        } catch (error: Throwable) {
            status("token broadcast failed: ${error.message}")
        }
    }

    private fun status(message: String) {
        XposedBridge.log("FastETS Xposed: $message")
        val app = AndroidAppHelper.currentApplication()
        if (app == null) {
            synchronized(LOCK) {
                pendingStatus.add(message)
                while (pendingStatus.size > 40) pendingStatus.removeAt(0)
            }
            return
        }
        sendStatus(app, message)
    }

    private fun sendStatus(app: android.content.Context, message: String) {
        try {
            app.sendBroadcast(
                Intent(ACTION_STATUS)
                    .setPackage(COMPANION_PACKAGE)
                    .putExtra(EXTRA_MESSAGE, message)
            )
        } catch (error: Throwable) {
            XposedBridge.log("FastETS Xposed: status broadcast failed: ${error.message}")
        }
    }

    private fun flushStatus() {
        val app = AndroidAppHelper.currentApplication() ?: return
        val messages: List<String>
        val token: String
        synchronized(LOCK) {
            messages = pendingStatus.toList()
            pendingStatus.clear()
            token = pendingToken
            pendingToken = ""
        }
        for (message in messages) sendStatus(app, message)
        if (token.isNotEmpty()) sendToken(app, token)
    }

    companion object {
        private const val TARGET_PACKAGE = "com.ets100.secondary"
        private const val COMPANION_PACKAGE = "com.fastets.mobile"
        private const val ACTION_TOKEN = "com.fastets.mobile.XPOSED_TOKEN"
        private const val ACTION_STATUS = "com.fastets.mobile.XPOSED_STATUS"
        private const val EXTRA_TOKEN = "token"
        private const val EXTRA_MESSAGE = "message"
        private val JWT = Regex(
            "eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}"
        )
        private val LOCK = Any()
        private var lastToken: String = ""
        private var lastSentAt: Long = 0L
        private var pendingToken: String = ""
        private val pendingStatus = mutableListOf<String>()
    }
}
