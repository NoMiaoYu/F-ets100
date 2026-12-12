package com.fastets.mobile

import java.io.File

/**
 * Runs inside the Shizuku server process, so it inherits root or shell
 * privileges. Shizuku instantiates it reflectively; no manifest entry.
 */
class TokenService : ITokenService.Stub() {
    override fun readPrefs(path: String?): String? {
        if (path.isNullOrEmpty()) return null
        return try {
            File(path).readText(Charsets.UTF_8)
        } catch (error: Throwable) {
            null
        }
    }
}
