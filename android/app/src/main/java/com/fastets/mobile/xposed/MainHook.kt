package com.fastets.mobile.xposed

import android.app.AndroidAppHelper
import android.content.Intent
import android.util.Log
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.security.MessageDigest

/**
 * Read-only companion for FastETS Mobile.
 *
 * The module never changes the ETS process. It observes the values the
 * official app reads from its preferences and the requests it sends, extracts
 * a JWT and forwards it to our own app together with the parameters the
 * official app used. The official login, homework data and storage stay
 * untouched.
 */
class MainHook : IXposedHookLoadPackage {
    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName != TARGET_PACKAGE) return
        status("attach package=$TARGET_PACKAGE process=${lpparam.processName}")
        hookApplication(lpparam.classLoader)
        hookEncryptedPreferences(lpparam.classLoader)
        hookSharedPreferences(lpparam.classLoader)
        hookOkHttp(lpparam.classLoader)
        hookOkHttpRequests(lpparam.classLoader)
    }

    private fun hookApplication(loader: ClassLoader) {
        try {
            XposedHelpers.findAndHookMethod(
                "android.app.Application",
                loader,
                "onCreate",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        status("Application.onCreate fired")
                        flushStatus()
                    }
                }
            )
            status("hook Application.onCreate ok")
        } catch (error: Throwable) {
            status("hook Application.onCreate FAILED: ${error.javaClass.simpleName} ${error.message}")
        }
    }

    private fun hookEncryptedPreferences(loader: ClassLoader) {
        val clazz = XposedHelpers.findClassIfExists(
            "androidx.security.crypto.EncryptedSharedPreferences",
            loader
        )
        if (clazz == null) {
            status("EncryptedSharedPreferences class NOT found")
            return
        }
        status("EncryptedSharedPreferences class found")
        try {
            XposedHelpers.findAndHookMethod(
                clazz,
                "getString",
                String::class.java,
                String::class.java,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val key = param.args.firstOrNull() as? String
                        val value = param.result as? String
                        log("prefs getString key=$key len=${value?.length ?: -1}")
                        scan(value, "prefs")
                    }
                }
            )
            status("hook EncryptedSharedPreferences.getString ok")
        } catch (error: Throwable) {
            status("hook getString FAILED: ${error.javaClass.simpleName} ${error.message}")
        }
        try {
            XposedHelpers.findAndHookMethod(
                clazz,
                "getAll",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val map = param.result as? Map<*, *> ?: return
                        log("prefs getAll size=${map.size}")
                        for ((key, value) in map) {
                            if (value is String) {
                                log("prefs getAll key=$key len=${value.length}")
                                scan(value, "prefs")
                            }
                        }
                    }
                }
            )
            status("hook EncryptedSharedPreferences.getAll ok")
        } catch (error: Throwable) {
            status("hook getAll FAILED: ${error.javaClass.simpleName} ${error.message}")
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
                        val key = param.args.firstOrNull() as? String
                        val value = param.result as? String
                        log("sharedprefs getString key=$key len=${value?.length ?: -1}")
                        scan(value, "prefs")
                    }
                }
            )
            status("hook SharedPreferencesImpl.getString ok")
        } catch (error: Throwable) {
            status("hook SharedPreferencesImpl FAILED: ${error.javaClass.simpleName} ${error.message}")
        }
    }

    private fun hookOkHttp(loader: ClassLoader) {
        val clazz = XposedHelpers.findClassIfExists("okhttp3.ResponseBody", loader)
        if (clazz == null) {
            status("okhttp3.ResponseBody class NOT found")
            return
        }
        try {
            XposedHelpers.findAndHookMethod(
                clazz,
                "string",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val value = param.result as? String ?: return
                        log("response string len=${value.length}")
                        if (value.length in 80..2_000_000) scan(value, "response")
                    }
                }
            )
            status("hook ResponseBody.string ok")
        } catch (error: Throwable) {
            status("hook ResponseBody.string FAILED: ${error.javaClass.simpleName} ${error.message}")
        }
    }

    private fun hookOkHttpRequests(loader: ClassLoader) {
        val client = XposedHelpers.findClassIfExists("okhttp3.OkHttpClient", loader)
        val request = XposedHelpers.findClassIfExists("okhttp3.Request", loader)
        if (client == null || request == null) {
            status("okhttp request classes NOT found client=${client != null} request=${request != null}")
            return
        }
        try {
            XposedHelpers.findAndHookMethod(
                client,
                "newCall",
                request,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val target = param.args.firstOrNull() ?: return
                        scanRequest(target)
                    }
                }
            )
            status("hook OkHttpClient.newCall ok")
        } catch (error: Throwable) {
            status("hook OkHttpClient.newCall FAILED: ${error.javaClass.simpleName} ${error.message}")
        }
    }

    private fun scanRequest(request: Any) {
        val method = runCatching { XposedHelpers.callMethod(request, "method") }.getOrNull()
        val url = runCatching { XposedHelpers.callMethod(request, "url").toString() }.getOrNull()
        val headerNames = mutableListOf<String>()
        try {
            val headers = XposedHelpers.callMethod(request, "headers")
            val count = XposedHelpers.callMethod(headers, "size") as? Int ?: 0
            for (index in 0 until count) {
                val name = XposedHelpers.callMethod(headers, "name", index) as? String ?: continue
                headerNames.add(name)
                val value = XposedHelpers.callMethod(headers, "value", index) as? String
                scan(value, "header")
            }
        } catch (error: Throwable) {
            log("request headers unreadable: ${error.javaClass.simpleName} ${error.message}")
        }
        var bodyClass = "none"
        try {
            val body = XposedHelpers.callMethod(request, "body")
            if (body == null) {
                log("request $method $url body=none headers=$headerNames")
                return
            }
            bodyClass = body.javaClass.name
            val count = runCatching { XposedHelpers.callMethod(body, "size") as? Int }.getOrNull()
            if (count == null) {
                val contentType = runCatching {
                    XposedHelpers.callMethod(body, "contentType")?.toString()
                }.getOrNull()
                log("request $method $url body=$bodyClass contentType=$contentType headers=$headerNames")
                scan(runCatching { body.toString() }.getOrNull(), "request")
                return
            }
            log("request $method $url body=$bodyClass fields=$count headers=$headerNames")
            for (index in 0 until count) {
                val name = XposedHelpers.callMethod(body, "name", index) as? String ?: continue
                val value = XposedHelpers.callMethod(body, "value", index) as? String ?: continue
                log("body field name=$name len=${value.length}")
                if (name == "body") {
                    val decoded = runCatching {
                        String(
                            android.util.Base64.decode(value, android.util.Base64.DEFAULT),
                            Charsets.UTF_8
                        )
                    }.getOrNull()
                    if (decoded == null) {
                        log("body base64 decode FAILED")
                        scan(value, "request")
                    } else {
                        log("body base64 ok len=${decoded.length}")
                        captureParams(decoded)
                        scan(decoded, "request")
                    }
                } else {
                    scan(value, "request")
                }
            }
        } catch (error: Throwable) {
            log("request body unreadable ($bodyClass): ${error.javaClass.simpleName} ${error.message}")
        }
    }

    private fun captureParams(decoded: String) {
        try {
            val array = org.json.JSONArray(decoded)
            val first = array.optJSONObject(0)
            val route = first?.optString("r").orEmpty()
            val params = first?.optJSONObject("params")
            if (params == null) {
                log("params missing route=$route")
                return
            }
            val keys = mutableListOf<String>()
            val iterator = params.keys()
            while (iterator.hasNext()) keys.add(iterator.next())
            val token = params.optString("token")
            log(
                "params route=$route keys=$keys system=${params.opt("system")} " +
                    "ets_app=${params.opt("ets_app")} sign_response=${params.opt("sign_response")} " +
                    "client=${params.opt("global_client_version")} token=${token.isNotEmpty()}"
            )
            synchronized(LOCK) { requestParams = params.toString() }
            if (token.isNotEmpty()) scan(token, "request")
        } catch (error: Throwable) {
            log("params parse FAILED: ${error.javaClass.simpleName} ${error.message}")
        }
    }

    private fun scan(value: String?, source: String) {
        if (value == null || value.length < 80) return
        val match = JWT.find(value)
        if (match == null) {
            log("scan miss source=$source len=${value.length}")
            return
        }
        val token = match.value
        val hash = hash8(token)
        val duplicate = synchronized(LOCK) {
            val now = System.currentTimeMillis()
            if (token == lastToken && now - lastSentAt < 60_000L) {
                true
            } else {
                lastToken = token
                lastSentAt = now
                false
            }
        }
        if (duplicate) {
            log("token duplicate source=$source len=${token.length} hash=$hash")
            return
        }
        status("token found source=$source len=${token.length} hash=$hash")
        val app = AndroidAppHelper.currentApplication()
        if (app == null) {
            synchronized(LOCK) { pendingToken = token }
            status("application not ready, token queued")
            return
        }
        sendToken(app, token, source)
    }

    private fun sendToken(app: android.content.Context, token: String, source: String) {
        try {
            val params = synchronized(LOCK) { requestParams }
            val visible = runCatching {
                app.packageManager.getPackageInfo(COMPANION_PACKAGE, 0)
                true
            }.getOrDefault(false)
            app.sendBroadcast(
                Intent(ACTION_TOKEN)
                    .setPackage(COMPANION_PACKAGE)
                    .putExtra(EXTRA_TOKEN, token)
                    .putExtra(EXTRA_PARAMS, params)
                    .putExtra(EXTRA_SOURCE, source)
            )
            status(
                "token broadcast sent source=$source len=${token.length} " +
                    "hash=${hash8(token)} params=${params.length} visible=$visible"
            )
        } catch (error: Throwable) {
            status("token broadcast FAILED: ${error.javaClass.simpleName} ${error.message}")
        }
    }

    private fun status(message: String) {
        Log.i(TAG, message)
        XposedBridge.log("FastETS Xposed: $message")
        val app = AndroidAppHelper.currentApplication()
        if (app == null) {
            synchronized(LOCK) {
                pendingStatus.add(message)
                while (pendingStatus.size > 40) pendingStatus.removeAt(0)
            }
            return
        }
        flush(app)
        sendStatus(app, message)
    }

    private fun log(message: String) {
        Log.i(TAG, message)
    }

    private fun sendStatus(app: android.content.Context, message: String) {
        try {
            app.sendBroadcast(
                Intent(ACTION_STATUS)
                    .setPackage(COMPANION_PACKAGE)
                    .putExtra(EXTRA_MESSAGE, message)
            )
        } catch (error: Throwable) {
            Log.w(TAG, "status broadcast failed: ${error.message}")
        }
    }

    private fun flushStatus() {
        val app = AndroidAppHelper.currentApplication() ?: return
        flush(app)
    }

    private fun flush(app: android.content.Context) {
        val messages: List<String>
        val token: String
        synchronized(LOCK) {
            messages = pendingStatus.toList()
            pendingStatus.clear()
            token = pendingToken
            pendingToken = ""
        }
        for (message in messages) sendStatus(app, message)
        if (token.isNotEmpty()) sendToken(app, token, "queued")
    }

    private fun hash8(token: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.UTF_8))
        return digest.take(4).joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val TARGET_PACKAGE = "com.ets100.secondary"
        private const val COMPANION_PACKAGE = "com.fastets.mobile"
        private const val ACTION_TOKEN = "com.fastets.mobile.XPOSED_TOKEN"
        private const val ACTION_STATUS = "com.fastets.mobile.XPOSED_STATUS"
        private const val EXTRA_TOKEN = "token"
        private const val EXTRA_PARAMS = "params"
        private const val EXTRA_SOURCE = "source"
        private const val EXTRA_MESSAGE = "message"
        private const val TAG = "FastETSX"
        private val JWT = Regex(
            "eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}"
        )
        private val LOCK = Any()
        private var lastToken: String = ""
        private var lastSentAt: Long = 0L
        private var pendingToken: String = ""
        private var requestParams: String = ""
        private val pendingStatus = mutableListOf<String>()
    }
}
