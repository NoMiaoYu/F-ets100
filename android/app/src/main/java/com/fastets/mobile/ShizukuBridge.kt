package com.fastets.mobile

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.IBinder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import rikka.shizuku.Shizuku

/** Binds the Shizuku user service that reads files with Shizuku's privileges. */
object ShizukuBridge {
    @Volatile
    private var service: ITokenService? = null
    private var connection: ServiceConnection? = null

    fun readPrefs(context: Context, path: String): String? {
        val bound = service ?: bind(context) ?: return null
        return try {
            bound.readPrefs(path)
        } catch (error: Throwable) {
            service = null
            null
        }
    }

    private fun bind(context: Context): ITokenService? {
        if (!Shizuku.pingBinder()) return null
        val app = context.applicationContext
        val latch = CountDownLatch(1)
        val args = Shizuku.UserServiceArgs(
            ComponentName(app.packageName, TokenService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("token")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
            .tag("fastets-token")
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                service = if (binder == null) null else ITokenService.Stub.asInterface(binder)
                latch.countDown()
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                service = null
            }
        }
        connection = conn
        return try {
            Shizuku.bindUserService(args, conn)
            if (latch.await(15, TimeUnit.SECONDS)) service else null
        } catch (error: Throwable) {
            null
        }
    }
}
