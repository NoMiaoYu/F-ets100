package com.fastets.mobile

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.lingala.zip4j.ZipFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

object OralAnswers {
    suspend fun build(
        context: Context,
        homework: Homework,
        baseUrl: String
    ): String = withContext(Dispatchers.IO) {
        val contents = homework.contents
        if (contents.length() == 0) {
            return@withContext "这个作业没有可下载的资源包（可能是词汇或读写作业）"
        }
        val sb = StringBuilder()
        for (index in 0 until contents.length()) {
            val content = contents.optJSONObject(index) ?: continue
            val group = content.optString("group_name")
            val rawUrl = content.optString("url")
            if (rawUrl.isEmpty()) continue
            val url = if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) {
                rawUrl
            } else {
                baseUrl.trimEnd('/') + "/" + rawUrl.trimStart('/')
            }
            sb.append("\n【").append(group.ifEmpty { "大题 ${index + 1}" }).append("】\n")
            try {
                val json = loadContent(context, url)
                sb.append(parse(json))
            } catch (error: Exception) {
                sb.append("解析失败：").append(error.message).append('\n')
            }
        }
        sb.toString().trim()
    }

    private suspend fun loadContent(context: Context, url: String): JSONObject {
        val hash = md5Hex(url.toByteArray(Charsets.UTF_8))
        val cacheDir = File(context.filesDir, "packs/$hash")
        findFile(cacheDir, "content.json")?.let {
            return readJson(it)
        }
        val zip = File(context.cacheDir, "$hash.zip")
        if (!zip.exists() || zip.length() < 1024) {
            EtsClient.download(url, zip)
        }
        val password = zipPassword(zip)
        if (cacheDir.exists()) cacheDir.deleteRecursively()
        cacheDir.mkdirs()
        ZipFile(zip, password.toCharArray()).extractAll(cacheDir.absolutePath)
        val content = findFile(cacheDir, "content.json")
            ?: throw EtsException("资源包里没有 content.json")
        return readJson(content)
    }

    private fun readJson(file: File): JSONObject {
        val text = file.readText(Charsets.UTF_8).removePrefix("\uFEFF")
        return JSONObject(text)
    }

    private fun zipPassword(file: File): String {
        RandomAccessFile(file, "r").use { raf ->
            if (raf.length() < 336) throw EtsException("资源包体积过小")
            raf.seek(raf.length() - 336)
            val footer = ByteArray(336)
            raf.readFully(footer)
            val magic1 = String(footer, 0, 8, Charsets.US_ASCII)
            val magic2 = String(footer, 144, 5, Charsets.US_ASCII)
            if (magic1 != "MSTCHINA" && magic2 != "EPLAT") {
                throw EtsException("资源包签名校验失败")
            }
            val seed = footer.copyOfRange(16, 144)
            val first = md5Hex(seed).uppercase()
            val second = md5Hex(first.toByteArray(Charsets.US_ASCII)).uppercase()
            return first + second
        }
    }

    private fun findFile(dir: File, name: String): File? {
        if (!dir.exists()) return null
        val files = dir.listFiles() ?: return null
        for (file in files) {
            if (file.isFile && file.name.equals(name, ignoreCase = true)) return file
        }
        for (file in files) {
            if (file.isDirectory) {
                findFile(file, name)?.let { return it }
            }
        }
        return null
    }

    private fun md5Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("MD5").digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun parse(payload: JSONObject): String {
        val type = payload.optString("structure_type")
        val info = payload.optJSONObject("info") ?: JSONObject()
        return when (type) {
            "collector.role", "collector.dialogue", "collector.3q5a" -> role(info)
            "collector.read" -> clean(info.optString("value"))
            "collector.picture" -> picture(info)
            "collector.choose" -> choose(info)
            "collector.fill" -> fill(info)
            "collector.repeat_essay", "collector.repeat_dialogue" -> repeat(info)
            else -> clean(info.optString("value")).ifEmpty { "（未识别题型：$type）" }
        }
    }

    private fun role(info: JSONObject): String {
        val questions = info.optJSONArray("question")
            ?: return clean(info.optString("value"))
        val sb = StringBuilder()
        for (index in 0 until questions.length()) {
            val question = questions.optJSONObject(index) ?: continue
            val std = question.optJSONArray("std")
            val answer = firstValue(std)
            val ask = question.optString("ask")
            val text = clean(answer).ifEmpty { clean(ask) }
            sb.append(index + 1).append(". ").append(text).append('\n')
        }
        return sb.toString().trim()
    }

    private fun picture(info: JSONObject): String {
        val answer = clean(firstValue(info.optJSONArray("std")))
        return answer.ifEmpty { clean(info.optString("value")) }
    }

    private fun choose(info: JSONObject): String {
        val items = info.optJSONArray("xtlist") ?: return ""
        val sb = StringBuilder()
        for (index in 0 until items.length()) {
            val item = items.optJSONObject(index) ?: continue
            sb.append(index + 1).append(". ")
                .append(clean(item.optString("xt_nr")).ifEmpty { "第 ${index + 1} 题" })
                .append("  →  ").append(clean(item.optString("answer")))
                .append('\n')
        }
        return sb.toString().trim()
    }

    private fun fill(info: JSONObject): String {
        val items = info.optJSONArray("std") ?: return ""
        val sb = StringBuilder()
        for (index in 0 until items.length()) {
            val item = items.optJSONObject(index) ?: continue
            sb.append(index + 1).append(". ")
                .append(clean(item.optString("value"))).append('\n')
        }
        return sb.toString().trim()
    }

    private fun repeat(info: JSONObject): String {
        val sublist = info.optJSONArray("sublist")
        if (sublist != null && sublist.length() > 0) {
            val sb = StringBuilder()
            for (index in 0 until sublist.length()) {
                val item = sublist.optJSONObject(index) ?: continue
                sb.append(index + 1).append(". ")
                    .append(clean(item.optString("text"))).append('\n')
            }
            return sb.toString().trim()
        }
        return clean(info.optString("value"))
    }

    private fun firstValue(items: JSONArray?): String {
        if (items == null || items.length() == 0) return ""
        val first = items.optJSONObject(0)
        return if (first != null) first.optString("value") else items.optString(0)
    }

    private fun clean(text: String): String {
        if (text.isEmpty()) return ""
        var value = text
            .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("</br>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]+>"), "")
        value = value
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
        return value.trim()
    }
}
