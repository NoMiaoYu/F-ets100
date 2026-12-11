package com.fastets.mobile

import android.content.Context
import android.content.pm.PackageManager
import java.io.File

/** Tells the user whether this device can run the built-in Xposed module. */
object LspStatus {
    private val MANAGER_PACKAGES = listOf("org.lsposed.manager", "com.android.shell")
    private const val MANAGER_ACTIVITY = "org.lsposed.manager.ui.activity.MainActivity"
    private val SU_PATHS = listOf(
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/debug_ramdisk/su"
    )

    fun detect(context: Context): String {
        val pm = context.packageManager
        val hasManager = MANAGER_PACKAGES.any { pkg ->
            runCatching {
                if (pkg == "org.lsposed.manager") {
                    pm.getPackageInfo(pkg, 0)
                    true
                } else {
                    val info = pm.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES)
                    info.activities?.any { it.name == MANAGER_ACTIVITY } == true
                }
            }.getOrDefault(false)
        }
        val hasSu = SU_PATHS.any { File(it).exists() }
        return when {
            hasManager ->
                "已检测到 LSPosed：模块已内置在本应用里，请在 LSPosed 模块列表启用 FastETS Mobile，作用域只选 E 听说"
            hasSu ->
                "检测到 root，但未检测到 LSPosed：不支持自动获取 Token，请用电脑 Token 或账号密码登录"
            else ->
                "未检测到 LSPosed：不支持自动获取 Token，请用电脑 Token 或账号密码登录"
        }
    }
}
