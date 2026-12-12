package com.fastets.desktop

import java.io.File
import java.net.InetSocketAddress
import java.net.Socket

/** Starts the bundled Python backend when the app runs from a package. */
object Backend {
    private const val PORT = 8765
    private var process: Process? = null

    /** Returns an empty string when the local API answers, otherwise the reason. */
    fun ensureRunning(): String {
        if (reachable()) return ""
        val command = locate() ?: return "未找到本地服务：请先运行 python app/run_api.py"
        return try {
            val builder = ProcessBuilder(command)
            File(command.last()).parentFile?.let(builder::directory)
            builder.redirectErrorStream(true)
            builder.redirectOutput(ProcessBuilder.Redirect.DISCARD)
            process = builder.start()
            Runtime.getRuntime().addShutdownHook(Thread { process?.destroy() })
            repeat(160) {
                if (reachable()) return ""
                Thread.sleep(250)
            }
            "本地服务启动超时"
        } catch (error: Exception) {
            "本地服务启动失败：${error.message}"
        }
    }

    private fun locate(): List<String>? {
        appRoot()?.let { root ->
            val candidates = listOf(
                File(root, "backend/fastets-api.exe"),
                File(root, "backend/fastets-api/fastets-api.exe"),
                File(root, "backend/fastets-api")
            )
            candidates.firstOrNull { it.isFile }?.let { return listOf(it.absolutePath) }
        }
        System.getenv("FASTETS_API_CMD")?.takeIf { it.isNotBlank() }?.let { return listOf(it) }
        val script = devScript() ?: return null
        return listOf("python", script.absolutePath)
    }

    private fun appRoot(): File? {
        System.getProperty("jpackage.app-path")?.let { path ->
            val launcher = File(path)
            if (launcher.exists()) return launcher.parentFile
        }
        val home = System.getProperty("java.home")?.let(::File) ?: return null
        val parent = home.parentFile ?: return null
        return if (File(parent, "runtime").isDirectory || File(parent, "app").isDirectory) parent else null
    }

    private fun devScript(): File? {
        var dir: File? = File("").absoluteFile
        repeat(6) {
            val current = dir ?: return null
            val script = File(current, "app/run_api.py")
            if (script.isFile) return script
            dir = current.parentFile
        }
        return null
    }

    private fun reachable(): Boolean = try {
        Socket().use { socket ->
            socket.connect(InetSocketAddress("127.0.0.1", PORT), 400)
            true
        }
    } catch (error: Exception) {
        false
    }
}
