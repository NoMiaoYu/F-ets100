package com.fastets.mobile

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import java.util.concurrent.TimeUnit
import rikka.shizuku.Shizuku

/** Reads the login token the official ETS app keeps in its own preferences. */
object EtsTokenReader {
    private const val PREFS =
        "/data/data/com.ets100.secondary/shared_prefs/sys_common_setup_key.xml"
    private val LOGIN_TOKEN =
        Regex("<string name=\"login_user_token\">(eyJ[^<]+)</string>")
    private const val TAG = "FastETS-TOKEN"

    data class Result(
        val token: String,
        val message: String,
        val needsShizukuPermission: Boolean = false
    )

    private var lastError = ""
    private var shizukuNote = ""
    private var needsShizukuPermission = false

    fun read(context: Context): Result {
        lastError = ""
        shizukuNote = ""
        needsShizukuPermission = false

        val attempts = listOf(
            arrayOf("/system/bin/su", "-M", "-c", "cat $PREFS"),
            arrayOf("su", "-M", "-c", "cat $PREFS"),
            arrayOf("/system/bin/su", "-c", "cat $PREFS"),
            arrayOf("su", "-c", "cat $PREFS")
        )
        val errors = mutableListOf<String>()
        for (command in attempts) {
            val token = run(command)
            if (token != null) return Result(token, "")
            errors += lastError
        }

        val shizuku = runShizuku(context)
        if (shizuku != null) return Result(shizuku, "")

        val detail = errors.filter { it.isNotEmpty() }.distinct().joinToString(" / ")
        val note = if (shizukuNote.isNotEmpty()) "\n$shizukuNote" else ""
        return Result(
            "",
            "读取失败：$detail$note\n请先在 KernelSU 管理器里授权 root，" +
                "或安装 Shizuku（root 启动）并授予本应用权限",
            needsShizukuPermission
        )
    }

    private fun run(command: Array<String>): String? {
        val process = try {
            ProcessBuilder(*command).redirectErrorStream(true).start()
        } catch (error: Exception) {
            lastError = "无法启动 su（" + error.javaClass.simpleName + "）"
            Log.w(TAG, "start failed: " + error.javaClass.simpleName + " " + error.message + " cmd=" + command.first())
            return null
        }
        if (!process.waitFor(30, TimeUnit.SECONDS)) {
            process.destroy()
            lastError = "su 超时"
            Log.w(TAG, "timeout cmd=" + command.first())
            return null
        }
        val output = process.inputStream.bufferedReader().use { it.readText() }
        val firstLine = output.lineSequence().firstOrNull { it.isNotBlank() }?.take(100).orEmpty()
        Log.w(
            TAG,
            "cmd=" + command.first() + " exit=" + process.exitValue() +
                " outLen=" + output.length + " head=" + firstLine
        )
        if (process.exitValue() != 0) {
            val line = output.lineSequence().firstOrNull { it.isNotBlank() }
                ?.replace(Regex("\\s+"), " ")
                ?.take(80)
                .orEmpty()
            lastError = "exit=" + process.exitValue() + " " + line
            return null
        }
        val token = LOGIN_TOKEN.find(output)?.groupValues?.get(1)
        if (token.isNullOrEmpty()) {
            lastError = "没有 login_user_token"
            return null
        }
        return token
    }

    private fun runShizuku(context: Context): String? {
        return try {
            if (!Shizuku.pingBinder()) {
                shizukuNote = "Shizuku 未运行"
                Log.w(TAG, "shizuku not running")
                return null
            }
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                needsShizukuPermission = true
                shizukuNote = "Shizuku 未授权本应用"
                Log.w(TAG, "shizuku permission missing")
                return null
            }
            val uid = Shizuku.getUid()
            if (uid != 0) {
                shizukuNote = "Shizuku 是 ADB 启动的（uid=" + uid + "），读不到其他应用的数据；请用 root 启动 Shizuku"
                Log.w(TAG, "shizuku adb uid=" + uid)
                return null
            }
            val text = ShizukuBridge.readPrefs(context, PREFS) ?: return null
            Log.w(TAG, "shizuku outLen=" + text.length)
            LOGIN_TOKEN.find(text)?.groupValues?.get(1)
        } catch (error: Throwable) {
            Log.w(TAG, "shizuku failed: " + error.javaClass.simpleName + " " + error.message)
            null
        }
    }
}