package com.fastets.mobile

import java.util.concurrent.TimeUnit

/** Reads the login token the official ETS app keeps in its own preferences. */
object EtsTokenReader {
    private const val PREFS =
        "/data/data/com.ets100.secondary/shared_prefs/sys_common_setup_key.xml"
    private val LOGIN_TOKEN =
        Regex("<string name=\"login_user_token\">(eyJ[^<]+)</string>")

    /** Empty when root is unavailable or the official app has no token yet. */
    fun read(): String {
        val process = try {
            ProcessBuilder("su", "-c", "cat $PREFS")
                .redirectErrorStream(true)
                .start()
        } catch (error: Exception) {
            return ""
        }
        if (!process.waitFor(60, TimeUnit.SECONDS)) {
            process.destroy()
            return ""
        }
        val output = process.inputStream.bufferedReader().use { it.readText() }
        return LOGIN_TOKEN.find(output)?.groupValues?.get(1).orEmpty()
    }
}
