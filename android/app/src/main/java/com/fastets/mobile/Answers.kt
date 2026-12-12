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

object PackLoader {
    suspend fun load(context: Context, url: String): JSONObject =
        withContext(Dispatchers.IO) {
            val dir = unpack(context, url)
            val content = findFile(dir, "content.json")
                ?: throw EtsException("资源包里没有 content.json")
            readJson(content)
        }

    /** The 卷面 ``res.json`` of a template zip (练习/专练 packs), empty when absent. */
    suspend fun loadTemplate(context: Context, url: String): JSONObject =
        withContext(Dispatchers.IO) {
            val hash = md5Hex(url.toByteArray(Charsets.UTF_8))
            val dir = File(context.filesDir, "templates/$hash")
            findFile(dir, "res.json")?.let { return@withContext readJson(it) }
            val zip = File(context.cacheDir, "tmpl_$hash.zip")
            if (!zip.exists() || zip.length() < 1024) {
                EtsClient.download(url, zip)
            }
            if (dir.exists()) dir.deleteRecursively()
            dir.mkdirs()
            val password = runCatching { zipPassword(zip) }.getOrNull()
            try {
                ZipFile(zip, (password ?: "").toCharArray())
                    .extractAll(dir.absolutePath)
            } catch (error: Exception) {
                if (dir.exists()) dir.deleteRecursively()
                dir.mkdirs()
                ZipFile(zip).extractAll(dir.absolutePath)
            }
            findFile(dir, "res.json")?.let { readJson(it) } ?: JSONObject()
        }

    /** The official 卷面 XML (``paper.res``) of the pack, empty when absent. */
    suspend fun loadRes(context: Context, url: String): String =
        withContext(Dispatchers.IO) {
            val dir = unpack(context, url)
            findFile(dir, "paper.res")?.readText(Charsets.UTF_8).orEmpty()
        }

    private suspend fun unpack(context: Context, url: String): File =
        withContext(Dispatchers.IO) {
            val hash = md5Hex(url.toByteArray(Charsets.UTF_8))
            val cacheDir = File(context.filesDir, "packs/$hash")
            if (findFile(cacheDir, "content.json") != null) return@withContext cacheDir
            val zip = File(context.cacheDir, "$hash.zip")
            if (!zip.exists() || zip.length() < 1024) {
                EtsClient.download(url, zip)
            }
            val password = zipPassword(zip)
            if (cacheDir.exists()) cacheDir.deleteRecursively()
            cacheDir.mkdirs()
            ZipFile(zip, password.toCharArray()).extractAll(cacheDir.absolutePath)
            cacheDir
        }

    private fun readJson(file: File): JSONObject {
        val text = file.readText(Charsets.UTF_8).removePrefix("\uFEFF")
        return JSONObject(text)
    }

    fun zipPassword(file: File): String {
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

    fun md5Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("MD5").digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    fun clean(text: String): String {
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

    fun firstValue(items: JSONArray?): String {
        if (items == null || items.length() == 0) return ""
        val first = items.optJSONObject(0)
        return if (first != null) clean(first.optString("value")) else clean(items.optString(0))
    }

    fun allValues(items: JSONArray?): List<String> {
        if (items == null) return emptyList()
        val result = mutableListOf<String>()
        for (index in 0 until items.length()) {
            val item = items.optJSONObject(index)
            val value = if (item != null) item.optString("value") else items.optString(index)
            val cleaned = clean(value)
            if (cleaned.isNotEmpty() && !result.contains(cleaned)) result.add(cleaned)
        }
        return result
    }
}

object WordPaper {
    fun build(homework: Homework, body: JSONObject): JSONObject {
        val questions = body.optJSONArray("word_question") ?: JSONArray()
        val grouped = LinkedHashMap<String, MutableList<JSONObject>>()
        for (index in 0 until questions.length()) {
            val raw = questions.optJSONObject(index) ?: continue
            val typeName = raw.optString("type_name").ifEmpty { "词汇" }
            val type = raw.optInt("question_type")
            val content = raw.optString("content")
            val list = grouped.getOrPut(typeName) { mutableListOf() }
            val question = JSONObject()
                .put("order", list.size + 1)
                .put("kind", typeName)
                .put("read_text", content)
                .put("max_score", raw.optInt("total_point", 100))
            if (type == 6) {
                val answer = raw.optString("answer")
                question.put("structure_type", "collector.choose")
                question.put("correct_answer", answer)
                question.put("answers", JSONArray().put(answer))
                question.put("options", options(raw.optString("option")))
            } else {
                question.put("structure_type", "collector.word")
                question.put("answers", JSONArray().put(content))
                question.put("read_text", content)
            }
            list.add(question)
        }

        val sections = JSONArray()
        for ((groupName, list) in grouped) {
            sections.put(
                JSONObject()
                    .put("group_name", groupName)
                    .put("structure_type", list.firstOrNull()?.optString("structure_type") ?: "")
                    .put("questions", JSONArray(list))
            )
        }
        return JSONObject()
            .put("id", homework.id)
            .put("name", homework.name)
            .put("sections", sections)
    }

    private fun options(raw: String): JSONArray {
        val result = JSONArray()
        if (raw.isEmpty()) return result
        try {
            val items = JSONArray(raw)
            for (index in 0 until items.length()) {
                val option = items.optJSONObject(index) ?: continue
                result.put(
                    JSONObject()
                        .put("label", option.optString("option_name"))
                        .put("text", option.optString("option_value"))
                )
            }
        } catch (ignored: Exception) {
        }
        return result
    }
}

object OralPaper {
    suspend fun build(
        context: Context,
        homework: Homework,
        baseUrl: String
    ): JSONObject {
        val item = HomeworkItem(
            id = homework.id,
            name = homework.name,
            status = homework.raw.optString("status"),
            contents = homework.contents,
            raw = homework.raw,
            baseUrl = baseUrl
        )
        return try {
            preview(item, PaperLoader.load(context, item))
        } catch (error: Exception) {
            errorPaper(item, error.message.orEmpty())
        }
    }

    private fun errorPaper(item: HomeworkItem, message: String): JSONObject {
        val question = JSONObject()
            .put("order", 1)
            .put("kind", "提示")
            .put("answers", JSONArray().put(message.ifEmpty { "解析失败" }))
        val section = JSONObject()
            .put("group_name", "解析结果")
            .put("structure_type", "error")
            .put("questions", JSONArray().put(question))
        return JSONObject()
            .put("id", item.id)
            .put("name", item.name)
            .put("sections", JSONArray().put(section))
    }

    private fun preview(item: HomeworkItem, paper: LoadedPaper): JSONObject {
        val sections = JSONArray()
        for (section in paper.sections) {
            val questions = JSONArray()
            for (question in section.questions) {
                val row = JSONObject()
                    .put("order", question.order)
                    .put("kind", question.kind)
                    .put("structure_type", question.structureType)
                    .put("answers", JSONArray(question.answers))
                    .put("read_text", question.readText)
                if (question.correctAnswer.isNotEmpty()) {
                    row.put("correct_answer", question.correctAnswer)
                }
                if (question.options.length() > 0) {
                    row.put("options", question.options)
                }
                if (question.answerCandidates.size > 1) {
                    row.put("answer_candidates", JSONArray(question.answerCandidates))
                }
                if (question.recordPerSegment) {
                    row.put("record_per_segment", true)
                    row.put("sentences", JSONArray(question.sentences))
                }
                questions.put(row)
            }
            sections.put(
                JSONObject()
                    .put("group_name", section.groupName)
                    .put("structure_type", section.structureType)
                    .put("questions", questions)
            )
        }
        return JSONObject()
            .put("id", item.id)
            .put("name", item.name)
            .put("sections", sections)
    }
}

object PaperText {
    fun render(paper: JSONObject): String {
        val builder = StringBuilder()
        val sections = paper.optJSONArray("sections") ?: return ""
        for (sectionIndex in 0 until sections.length()) {
            val section = sections.optJSONObject(sectionIndex) ?: continue
            val group = section.optString("group_name").ifEmpty { "大题 ${sectionIndex + 1}" }
            builder.append("【").append(group).append("】\n")
            val questions = section.optJSONArray("questions") ?: continue
            for (index in 0 until questions.length()) {
                val question = questions.optJSONObject(index) ?: continue
                val order = question.optInt("order", index + 1)
                builder.append(order).append(". ")
                if (question.optBoolean("record_per_segment")) {
                    val sentences = question.optJSONArray("sentences")
                    if (sentences != null && sentences.length() > 0) {
                        for (s in 0 until sentences.length()) {
                            if (s > 0) builder.append("\n   ")
                            builder.append(sentences.optString(s))
                        }
                    }
                } else {
                    val prompt = question.optString("read_text")
                    val answer = question.optJSONArray("answers")?.optString(0).orEmpty()
                    val correct = question.optString("correct_answer")
                    if (correct.isNotEmpty()) {
                        builder.append(prompt).append("  →  ").append(correct)
                        val options = question.optJSONArray("options")
                        if (options != null) {
                            for (o in 0 until options.length()) {
                                val option = options.optJSONObject(o) ?: continue
                                if (option.optString("label") == correct) {
                                    builder.append(". ").append(option.optString("text"))
                                    break
                                }
                            }
                        }
                    } else {
                        builder.append(answer.ifEmpty { prompt })
                    }
                    val candidates = question.optJSONArray("answer_candidates")
                    if (candidates != null && candidates.length() > 1) {
                        builder.append("（备选 ").append(candidates.length()).append(" 份）")
                    }
                }
                builder.append('\n')
            }
            if (sectionIndex < sections.length() - 1) builder.append('\n')
        }
        return builder.toString().trim()
    }
}
