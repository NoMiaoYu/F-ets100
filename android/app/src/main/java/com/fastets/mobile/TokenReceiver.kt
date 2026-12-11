package com.fastets.mobile

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Receives the token the built-in Xposed module captures inside E听说.
 *
 * The token is stored as-is and used directly; the E-card lookup below is a
 * best-effort convenience so the account page can show a name. A lookup
 * failure never blocks or invalidates the token.
 */
class TokenReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_STATUS -> {
                val message = intent.getStringExtra(EXTRA_MESSAGE).orEmpty()
                if (message.isEmpty()) return
                Log.w(TAG, "status: $message")
                try {
                    Prefs(context).xposedStatus = message
                } catch (ignored: Exception) {
                }
            }

            ACTION_TOKEN -> {
                val token = intent.getStringExtra(EXTRA_TOKEN)?.trim().orEmpty()
                if (!token.startsWith("eyJ") || token.length < 80) {
                    Log.w(TAG, "token broadcast ignored: invalid shape")
                    return
                }
                Log.w(
                    TAG,
                    "token broadcast source=${intent.getStringExtra("source")} " +
                        "len=${token.length} hash=${hash8(token)} " +
                        "params=${intent.getStringExtra("params")?.length ?: 0}"
                )
                val pending = goAsync()
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    val prefs = Prefs(context)
                    val params = intent.getStringExtra("params").orEmpty()
                    if (params.isNotEmpty()) {
                        try {
                            prefs.requestParams = params
                            val json = JSONObject(params)
                            EtsClient.paramTemplate = json
                            val keys = mutableListOf<String>()
                            val iterator = json.keys()
                            while (iterator.hasNext()) keys.add(iterator.next())
                            Log.w(
                                TAG,
                                "params captured keys=$keys system=${json.opt("system")} " +
                                    "ets_app=${json.opt("ets_app")} " +
                                    "sign_response=${json.opt("sign_response")} " +
                                    "client=${json.opt("global_client_version")}"
                            )
                        } catch (error: Exception) {
                            Log.w(TAG, "request params invalid")
                        }
                    }
                    prefs.token = token
                    prefs.xposedStatus = "已收到 Token（未校验）"
                    Log.w(TAG, "token saved len=${token.length}")
                    try {
                        val accounts = EtsClient.accounts(token)
                        val account = accounts.firstOrNull { it.usable } ?: accounts.firstOrNull()
                        if (account == null) {
                            Log.w(TAG, "token saved, no usable E-card yet")
                        } else {
                            prefs.parentId = account.parentId
                            prefs.account = account.name
                            prefs.grade = account.grade
                            val message = "已从 E 听说 获取登录态：${account.grade} ${account.name}".trim()
                            prefs.xposedStatus = message
                            Log.w(TAG, message)
                            showToast(context, message)
                        }
                    } catch (error: Exception) {
                        Log.w(TAG, "token saved, account lookup deferred: ${error.message}")
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }

    private fun hash8(token: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(token.toByteArray(Charsets.UTF_8))
        return digest.take(4).joinToString("") { "%02x".format(it) }
    }

    private fun showToast(context: Context, message: String) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(context.applicationContext, message, Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        const val ACTION_TOKEN = "com.fastets.mobile.XPOSED_TOKEN"
        const val ACTION_STATUS = "com.fastets.mobile.XPOSED_STATUS"
        const val EXTRA_TOKEN = "token"
        const val EXTRA_MESSAGE = "message"
        private const val TAG = "FastETSX"
    }
}
