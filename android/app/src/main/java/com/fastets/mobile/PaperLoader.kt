package com.fastets.mobile

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Loads and parses every pack of a homework, including set-style rows. */
object PaperLoader {
    suspend fun load(context: Context, homework: HomeworkItem): LoadedPaper {
        if (homework.isWord) throw EtsException("词汇作业走单词模块")
        val structs = JSONArray()
        val multi = homework.raw.optJSONArray("structs")
        if (multi != null) {
            for (index in 0 until multi.length()) {
                multi.optJSONObject(index)?.let { structs.put(it) }
            }
        }
        homework.raw.optJSONObject("struct")?.let { structs.put(it) }
        if (structs.length() == 0) {
            val contents = homework.contents
            if (contents.length() > 0) {
                return loadContents(context, homework, contents)
            }
            throw EtsException(
                "这条作业是练习集：题目要在官方 App 里选择题组后才会出现在作业里，当前作业行没有题目数据"
            )
        }
        val sections = mutableListOf<PaperSection>()
        for (index in 0 until structs.length()) {
            val struct = structs.optJSONObject(index) ?: continue
            sections.addAll(loadStruct(context, homework, struct))
        }
        if (sections.isEmpty()) {
            throw EtsException("这条作业没有解析出任何题目")
        }
        return LoadedPaper(homework.id, homework.name, sections)
    }

    private suspend fun loadContents(
        context: Context,
        homework: HomeworkItem,
        contents: JSONArray
    ): LoadedPaper {
        val baseUrl = homework.baseUrl.ifEmpty { "https://cdn.subject.ets100.com" }
        val contextBase = JSONObject()
            .put("resource_id", homework.raw.optString("resource_id"))
            .put("set_id", homework.raw.optString("set_id"))
        val sections = mutableListOf<PaperSection>()
        val offsets = mutableMapOf<String, Int>()
        for (index in 0 until contents.length()) {
            val content = contents.optJSONObject(index) ?: continue
            val groupName = content.optString("group_name")
            val rawUrl = content.optString("url")
            if (rawUrl.isEmpty()) continue
            val url = absolute(baseUrl, rawUrl)
            val payload = PackLoader.load(context, url)
            val paperRes = PaperRes.parse(PackLoader.loadRes(context, url))
            val offset = offsets[groupName] ?: 0
            val section = PaperParser.parseContentJson(
                payload,
                homework.id,
                rawUrl,
                groupName,
                contextBase,
                offset,
                paperRes
            )
            sections.add(section)
            offsets[groupName] = offset + section.questions.size
        }
        if (sections.isEmpty()) throw EtsException("该作业没有解析出任何大题")
        return LoadedPaper(homework.id, homework.name, sections)
    }

    private suspend fun loadStruct(
        context: Context,
        homework: HomeworkItem,
        struct: JSONObject
    ): List<PaperSection> {
        val baseUrl = homework.baseUrl.ifEmpty { "https://cdn.subject.ets100.com" }
        val packs = mutableListOf<JSONObject>()
        val packArray = struct.optJSONArray("contents") ?: JSONArray()
        for (index in 0 until packArray.length()) {
            packArray.optJSONObject(index)?.let { packs.add(it) }
        }
        if (packs.isEmpty()) return emptyList()
        val byCode = mutableMapOf<String, JSONObject>()
        for (pack in packs) {
            val code = pack.optString("code_id")
            if (code.isNotEmpty()) byCode[code] = pack
        }
        val contextBase = JSONObject()
            .put("resource_id", homework.raw.optString("resource_id"))
            .put("set_id", struct.optString("set_id").ifEmpty { homework.raw.optString("set_id") })

        val templateUrl = struct.optJSONObject("template")?.optString("url").orEmpty()
        val res = if (templateUrl.isNotEmpty()) {
            runCatching { PackLoader.loadTemplate(context, absolute(baseUrl, templateUrl)) }
                .getOrDefault(JSONObject())
        } else {
            JSONObject()
        }

        val sections = mutableListOf<PaperSection>()
        val examTypes = res.optJSONArray("exam_type_list") ?: JSONArray()
        if (examTypes.length() == 0) {
            // No 卷面: parse every pack under its own group name.
            val groups = LinkedHashMap<String, MutableList<PaperSection>>()
            for (pack in packs) {
                val groupName = pack.optString("group_name").ifEmpty {
                    struct.optString("group_name").ifEmpty { struct.optString("set_name") }
                }
                val rawUrl = pack.optString("url")
                if (rawUrl.isEmpty()) continue
                val url = absolute(baseUrl, rawUrl)
                val payload = PackLoader.load(context, url)
                val paperRes = PaperRes.parse(PackLoader.loadRes(context, url))
                val section = PaperParser.parseContentJson(
                    payload, homework.id, rawUrl, groupName, contextBase, 0, paperRes
                )
                applyPackFallback(section, pack)
                groups.getOrPut(groupName) { mutableListOf() }.add(section)
            }
            for ((_, list) in groups) sections.addAll(list)
            return sections
        }

        for (index in 0 until examTypes.length()) {
            val examType = examTypes.optJSONObject(index) ?: continue
            val typeName = examType.optString("exam_type_name")
            val typeScore = examType.optDouble("exam_type_score", 0.0)
            val exams = examType.optJSONArray("exam_list") ?: JSONArray()
            for (examIndex in 0 until exams.length()) {
                val exam = exams.optJSONObject(examIndex) ?: continue
                val code = exam.optString("exam_id").replace("{", "").replace("}", "")
                val pack = byCode[code] ?: continue
                val rawUrl = pack.optString("url")
                if (rawUrl.isEmpty()) continue
                val url = absolute(baseUrl, rawUrl)
                val payload = PackLoader.load(context, url)
                val paperRes = PaperRes.parse(PackLoader.loadRes(context, url))
                val groupName = typeName.ifEmpty {
                    pack.optString("group_name").ifEmpty { struct.optString("set_name") }
                }
                val section = PaperParser.parseContentJson(
                    payload, homework.id, rawUrl, groupName, contextBase, 0, paperRes
                )
                val examScore = exam.optDouble("exam_score", 0.0)
                val sectionMax = if (examScore > 0) examScore else typeScore
                val official = exam.optJSONArray("question_list") ?: JSONArray()
                val category = official.optJSONObject(0)?.optString("evaluation_type").orEmpty()
                val maxScore = if (sectionMax > 0) sectionMax else section.maxScore
                val patched = section.copy(maxScore = maxScore, category = category)
                for (question in patched.questions) {
                    if (category.isNotEmpty()) {
                        question.paperCategory = category
                    }
                }
                applyPackFallback(patched, pack)
                sections.add(patched)
            }
        }
        return sections
    }

    private fun applyPackFallback(section: PaperSection, pack: JSONObject) {
        val realId = pack.optString("real_id")
        for (question in section.questions) {
            if (question.context.optString("entity_id").isEmpty() && realId.isNotEmpty()) {
                question.context.put("entity_id", realId)
            }
        }
    }

    private fun absolute(baseUrl: String, path: String): String =
        if (path.startsWith("http://") || path.startsWith("https://")) {
            path
        } else {
            baseUrl.trimEnd('/') + "/" + path.trimStart('/')
        }
}
