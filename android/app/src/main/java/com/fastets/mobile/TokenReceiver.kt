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

class TokenReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_STATUS -> {
                val message = intent.getStringExtra(EXTRA_MESSAGE).orEmpty()
                if (message.isEmpty()) return
                Log.d(TAG, "status: $message")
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
                Log.d(TAG, "token broadcast received: ${token.length} chars")
                val pending = goAsync()
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    val prefs = Prefs(context)
                    try {
                        val accounts = EtsClient.accounts(token)
                        val account = accounts.firstOrNull { it.usable } ?: accounts.firstOrNull()
                        if (account == null) {
                            val message = "收到 Token，但没有可用 E 卡"
                            prefs.xposedStatus = message
                            Log.w(TAG, message)
                            showToast(context, message)
                            return@launch
                        }
                        prefs.token = token
                        prefs.parentId = account.parentId
                        prefs.account = account.name
                        prefs.grade = account.grade
                        val message = "已从 E 听说 获取登录态：${account.grade} ${account.name}".trim()
                        prefs.xposedStatus = message
                        Log.d(TAG, message)
                        showToast(context, message)
                    } catch (error: Exception) {
                        val message = "收到 Token，但校验失败：${error.message}"
                        prefs.xposedStatus = message
                        Log.w(TAG, message)
                        showToast(context, message)
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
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
