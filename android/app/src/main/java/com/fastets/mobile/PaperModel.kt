package com.fastets.mobile

import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.util.Locale

data class PaperQuestion(
    val id: String,
    val homeworkId: String,
    val contentUrl: String,
    val order: Int,
    val packOrder: Int,
    val groupName: String,
    val structureType: String,
    val questionText: String,
    val answers: List<String>,
    val context: JSONObject,
    val options: JSONArray = JSONArray(),
    val correctAnswer: String = "",
    val originalText: String = "",
    val maxScore: Double = 5.0,
    val readText: String = "",
    val answerCandidates: List<String> = emptyList(),
    val singleRecording: Boolean = false,
    val sentences: List<String> = emptyList(),
    val recordPerSegment: Boolean = false,
    val segmentMaxScores: List<Double> = emptyList(),
    var paperCategory: String = "",
    val keywords: List<String> = emptyList(),
    val segmentOrders: List<Int> = emptyList()
) {
    val isChoice: Boolean get() = structureType == "collector.choose"
    val isResponse: Boolean
        get() = structureType == "collector.dialogue" ||
            groupName.contains("交际应答") || groupName.contains("快速应答")

    val kind: String
        get() = when {
            structureType == "collector.choose" ->
                if (groupName.contains("听音")) "听音选义" else "听后选择"
            structureType == "collector.fill" -> "听后记录"
            structureType == "collector.picture" -> "信息转述"
            structureType == "collector.read" ->
                if (groupName.contains("朗读")) "短文朗读" else "模仿朗读"
            structureType in setOf("collector.role", "collector.3q5a", "collector.dialogue") -> when {
                groupName.contains("跟读") || groupName.contains("模仿") -> "逐句跟读"
                groupName.contains("朗读") -> "朗读"
                groupName.contains("转述") -> "信息转述"
                groupName.contains("询问") -> "询问信息"
                groupName.contains("角色") -> "角色扮演"
                groupName.contains("提问") || groupName.contains("问答") ||
                    groupName.contains("回答") -> "回答问题"
                else -> "听选信息"
            }
            else -> groupName.ifEmpty { "其他" }
        }

    fun speechSegments(text: String = ""): List<String> {
        if (isChoice) return emptyList()
        val content = text.ifEmpty { readText.ifEmpty { originalText.ifEmpty { questionText } } }
        if (content.isEmpty()) return emptyList()
        if (recordPerSegment) return sentences.ifEmpty { listOf(content) }
        val k = kind
        if (k in setOf("短文朗读", "模仿朗读", "信息转述") || isResponse) return listOf(content)
        if (singleRecording) return listOf(content)
        val parts = PaperParser.splitSentences(content)
        if (k == "逐句跟读" || k == "朗读") return parts
        return if (parts.size > 1) parts else listOf(content)
    }
}

data class PaperSection(
    val groupName: String,
    val structureType: String,
    val questions: List<PaperQuestion>,
    val maxScore: Double? = null,
    val category: String = ""
)

data class LoadedPaper(val homeworkId: String, val name: String, val sections: List<PaperSection>) {
    val totalQuestions: Int get() = sections.sumOf { it.questions.size }
}

object PaperParser {
    private val ITEM_LIST_KEYS = listOf("question", "sublist", "exam_info", "items", "list", "word", "words")
    private val WEAK_ITEM_LIST_KEYS = listOf("std", "xtlist")
    private val ITEM_NUMBER_KEYS = listOf("seq", "xh", "xth", "xt_xh", "num", "no", "index")
    private val ITEM_TEXT_KEYS = listOf("value", "text", "content", "topic", "ask", "question", "word")
    private val ITEM_ANSWER_KEYS = listOf("std", "answer", "answers")

    private val ETS_PREFIX = Regex("ets_th\\d+")
    private val TAG = Regex("<[^>]+>")
    private val BR = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
    private val P_END = Regex("</p>\\s*<p>", RegexOption.IGNORE_CASE)
    private val SPACE_NL = Regex("[ \\t]+\\n")
    private val NL3 = Regex("\\n{3,}")

    fun cleanText(value: Any?): String {
        if (value == null || value == JSONObject.NULL) return ""
        var text = value.toString()
        text = ETS_PREFIX.replace(text, "")
        text = BR.replace(text, "\n")
        text = P_END.replace(text, "\n")
        text = TAG.replace(text, "")
        text = text.replace("\u200b", "")
        text = unescape(text)
        text = SPACE_NL.replace(text, "\n")
        text = NL3.replace(text, "\n\n")
        return text.trim()
    }

    private val ENTITY = Regex("&(#x?[0-9A-Fa-f]+|[A-Za-z]+);")

    private fun unescape(text: String): String =
        ENTITY.replace(text) { match ->
            val body = match.groupValues[1]
            when {
                body.startsWith("#x") || body.startsWith("#X") ->
                    body.drop(2).toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: match.value
                body.startsWith("#") ->
                    body.drop(1).toIntOrNull()?.let { String(Character.toChars(it)) } ?: match.value
                else -> when (body.lowercase(Locale.US)) {
                    "amp" -> "&"
                    "lt" -> "<"
                    "gt" -> ">"
                    "quot" -> "\""
                    "apos" -> "'"
                    "nbsp" -> " "
                    else -> match.value
                }
            }
        }

    fun splitSentences(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val parts = Regex("(?<=[.!?。！？])\\s+").split(text)
        val result = parts.map { it.trim() }.filter { it.isNotEmpty() }
        return result.ifEmpty { listOf(text.trim()) }
    }

    fun partMaxScore(groupName: String): Double = when {
        groupName.contains("听后选择") -> 1.5
        groupName.contains("听后回答") -> 2.0
        groupName.contains("听后转述") -> 10.0
        groupName.contains("短文跟读") || groupName.contains("短文复述") -> 10.0
        groupName.contains("短文朗读") -> 9.0
        else -> 5.0
    }

    fun categoryFor(structureType: String, groupName: String): String {
        if (structureType == "collector.picture" || groupName.contains("转述")) return "topic"
        if (structureType in setOf("collector.repeat_essay", "collector.repeat_dialogue") ||
            groupName.contains("短文跟读") || groupName.contains("短文复述")
        ) return "read_sentence"
        if (structureType == "collector.read" || groupName.contains("朗读")) return "read_chapter"
        if (structureType == "collector.dialogue" || groupName.contains("交际应答") ||
            groupName.contains("快速应答") || groupName.contains("回答问题")
        ) return "simple_expression_ufk"
        if (groupName.contains("听选信息")) return "simple_expression_ufi"
        if (groupName.contains("询问信息") || groupName.contains("提问")) return "simple_expression_ufj"
        return "simple_expression"
    }

    fun findDeep(source: Any?, keys: List<String>): Any? {
        if (source is JSONObject) {
            for (key in keys) {
                val value = source.opt(key)
                if (value != null && value != JSONObject.NULL && value != "" &&
                    !(value is JSONArray && value.length() == 0)
                ) {
                    return value
                }
            }
            val iterator = source.keys()
            while (iterator.hasNext()) {
                val found = findDeep(source.opt(iterator.next()), keys)
                if (found != null) return found
            }
            return null
        }
        if (source is JSONArray) {
            for (index in 0 until source.length()) {
                val found = findDeep(source.opt(index), keys)
                if (found != null) return found
            }
        }
        return null
    }

    private fun asInt(value: Any?, default: Int): Int = when (value) {
        is Number -> value.toInt()
        is String -> value.toIntOrNull() ?: default
        else -> default
    }

    private fun makeContext(
        payload: JSONObject,
        homeworkId: String,
        order: Int,
        contextBase: JSONObject
    ): JSONObject = JSONObject()
        .put("homework_id", homeworkId)
        .put(
            "resource_id",
            contextBase.optString("resource_id").ifEmpty {
                (findDeep(payload, listOf("resource_id", "resourceId"))?.toString()).orEmpty()
                    .ifEmpty { "55" }
            }
        )
        .put(
            "set_id",
            contextBase.optString("set_id").ifEmpty {
                (findDeep(payload, listOf("set_id", "setId"))?.toString()).orEmpty()
            }
        )
        .put(
            "entity_id",
            (findDeep(payload, listOf("entity_id", "entityId", "stid"))?.toString()).orEmpty()
        )
        .put("order", (findDeep(payload, listOf("order"))?.toString()).orEmpty().ifEmpty { order.toString() })
        .put(
            "serial_id",
            (findDeep(payload, listOf("serial_id", "serialId"))?.toString()).orEmpty().ifEmpty { "0" }
        )
        .put("use_time", asInt(findDeep(payload, listOf("use_time", "useTime")), 0))
        .put("score", (findDeep(payload, listOf("score"))?.toString()).orEmpty().ifEmpty { "0.0" })
        .put("correct", asInt(findDeep(payload, listOf("correct")), 1))

    fun questionId(homeworkId: String, contentUrl: String, order: Int, suffix: String = ""): String {
        val raw = "$homeworkId:$contentUrl:$order$suffix"
        return PackLoader.md5Hex(raw.toByteArray(Charsets.UTF_8))
    }

    fun parseContentJson(
        payload: JSONObject,
        homeworkId: String,
        contentUrl: String,
        groupName: String,
        contextBase: JSONObject,
        orderOffset: Int,
        paperRes: PaperRes?
    ): PaperSection {
        val structureType = payload.optString("structure_type")
        val info = payload.optJSONObject("info") ?: JSONObject()
        val maxScore = partMaxScore(groupName)
        val questions = mutableListOf<PaperQuestion>()

        fun localOrder(index: Int, entry: JSONObject): Int {
            for (key in listOf("xh", "xth", "xt_xh")) {
                val number = asInt(entry.opt(key), 0)
                if (number > 0) return number
            }
            return index + 1
        }

        fun make(
            entry: JSONObject,
            index: Int,
            questionText: String,
            answers: List<String>,
            options: JSONArray = JSONArray(),
            correctAnswer: String = "",
            originalText: String = "",
            readText: String = "",
            suffix: String = ""
        ): PaperQuestion {
            val local = localOrder(index, entry)
            val order = orderOffset + local
            return PaperQuestion(
                id = questionId(homeworkId, contentUrl, order, suffix),
                homeworkId = homeworkId,
                contentUrl = contentUrl,
                order = order,
                packOrder = local,
                groupName = groupName,
                structureType = structureType,
                questionText = questionText,
                answers = answers,
                context = makeContext(payload, homeworkId, order, contextBase),
                options = options,
                correctAnswer = correctAnswer,
                originalText = originalText,
                maxScore = maxScore,
                readText = readText
            )
        }

        when (structureType) {
            "collector.choose" -> {
                val entries = info.optJSONArray("xtlist") ?: JSONArray()
                for (index in 0 until entries.length()) {
                    val entry = entries.optJSONObject(index) ?: JSONObject()
                    val options = JSONArray()
                    val optionsRaw = entry.optJSONArray("xxlist") ?: JSONArray()
                    for (o in 0 until optionsRaw.length()) {
                        val option = optionsRaw.optJSONObject(o) ?: continue
                        options.put(
                            JSONObject()
                                .put("label", option.optString("xx_mc"))
                                .put("text", cleanText(option.opt("xx_nr")))
                        )
                    }
                    val answer = cleanText(entry.opt("answer"))
                    val optionText = (0 until options.length()).joinToString("\n") { i ->
                        val option = options.optJSONObject(i)
                        "${option.optString("label")}. ${option.optString("text")}"
                    }
                    questions.add(
                        make(
                            entry, index, cleanText(entry.opt("xt_nr")),
                            if (answer.isEmpty()) emptyList() else listOf(answer),
                            options = options,
                            correctAnswer = answer,
                            originalText = optionText,
                            suffix = ":choose"
                        )
                    )
                }
                return PaperSection(groupName, structureType, questions)
            }
            "collector.fill" -> {
                val entries = info.optJSONArray("std") ?: JSONArray()
                for (index in 0 until entries.length()) {
                    val entry = entries.optJSONObject(index) ?: JSONObject()
                    val local = localOrder(index, entry)
                    val order = orderOffset + local
                    val answer = cleanText(entry.opt("value"))
                    questions.add(
                        PaperQuestion(
                            id = questionId(homeworkId, contentUrl, order, ":fill"),
                            homeworkId = homeworkId,
                            contentUrl = contentUrl,
                            order = order,
                            packOrder = local,
                            groupName = groupName,
                            structureType = structureType,
                            questionText = cleanText(entry.opt("xth")).ifEmpty { "第 $order 题" },
                            answers = if (answer.isEmpty()) emptyList() else listOf(answer),
                            context = makeContext(payload, homeworkId, order, contextBase),
                            maxScore = maxScore,
                            readText = answer
                        )
                    )
                }
                return PaperSection(groupName, structureType, questions)
            }
            "collector.role", "collector.3q5a", "collector.dialogue" -> {
                val entries = info.optJSONArray("question") ?: JSONArray()
                val repeatLike = listOf("跟读", "模仿", "朗读").any { groupName.contains(it) }
                for (index in 0 until entries.length()) {
                    val entry = entries.optJSONObject(index) ?: JSONObject()
                    val local = localOrder(index, entry)
                    val order = local
                    val answers = mutableListOf<String>()
                    val std = entry.optJSONArray("std") ?: JSONArray()
                    for (s in 0 until std.length()) {
                        val value = cleanText(
                            if (std.opt(s) is JSONObject) (std.optJSONObject(s)?.opt("value")) else std.opt(s)
                        )
                        if (value.isNotEmpty() && !answers.contains(value)) answers.add(value)
                    }
                    val questionText = cleanText(
                        entry.opt("ask") ?: entry.opt("question") ?: entry.opt("topic")
                    )
                    val original = cleanText(entry.opt("value"))
                    val speaksAnswer = answers.isNotEmpty() && !repeatLike
                    val readText = if (speaksAnswer) {
                        answers[0]
                    } else {
                        questionText.ifEmpty { answers.firstOrNull().orEmpty().ifEmpty { original } }
                    }
                    questions.add(
                        PaperQuestion(
                            id = questionId(homeworkId, contentUrl, order),
                            homeworkId = homeworkId,
                            contentUrl = contentUrl,
                            order = orderOffset + order,
                            packOrder = local,
                            groupName = groupName,
                            structureType = structureType,
                            questionText = questionText,
                            answers = answers,
                            context = makeContext(payload, homeworkId, order, contextBase),
                            originalText = original,
                            maxScore = maxScore,
                            readText = readText,
                            answerCandidates = if (speaksAnswer) answers else emptyList(),
                            singleRecording = speaksAnswer,
                            keywords = splitKeywords(entry.opt("keywords"))
                        )
                    )
                }
                return PaperSection(groupName, structureType, questions)
            }
            "collector.picture" -> {
                val entries = info.optJSONArray("std") ?: JSONArray()
                val answers = mutableListOf<String>()
                for (index in 0 until entries.length()) {
                    val value = cleanText(
                        if (entries.opt(index) is JSONObject) (entries.optJSONObject(index)?.opt("value"))
                        else entries.opt(index)
                    )
                    if (value.isNotEmpty()) answers.add(value)
                }
                val order = orderOffset + 1
                val readText = cleanText(info.opt("value")).ifEmpty { cleanText(info.opt("topic")) }
                questions.add(
                    PaperQuestion(
                        id = questionId(homeworkId, contentUrl, order, ":picture"),
                        homeworkId = homeworkId,
                        contentUrl = contentUrl,
                        order = order,
                        packOrder = 1,
                        groupName = groupName,
                        structureType = structureType,
                        questionText = cleanText(info.opt("topic")).ifEmpty { groupName },
                        answers = answers,
                        context = makeContext(payload, homeworkId, order, contextBase),
                        originalText = readText,
                        maxScore = maxScore,
                        readText = readText,
                        answerCandidates = answers
                    )
                )
                return PaperSection(groupName, structureType, questions)
            }
            "collector.word" -> {
                val order = orderOffset + 1
                val word = cleanText(info.opt("value"))
                questions.add(
                    PaperQuestion(
                        id = questionId(homeworkId, contentUrl, order, ":word"),
                        homeworkId = homeworkId,
                        contentUrl = contentUrl,
                        order = order,
                        packOrder = 1,
                        groupName = groupName,
                        structureType = structureType,
                        questionText = cleanText(info.opt("translate")).ifEmpty { groupName },
                        answers = if (word.isEmpty()) emptyList() else listOf(word),
                        context = makeContext(payload, homeworkId, order, contextBase),
                        originalText = word,
                        maxScore = maxScore,
                        readText = word,
                        singleRecording = true
                    )
                )
                return PaperSection(groupName, structureType, questions)
            }
            "collector.repeat_essay", "collector.repeat_dialogue" -> {
                val segments = mutableListOf<Pair<Int, String>>()
                val sublist = info.optJSONArray("sublist") ?: JSONArray()
                for (index in 0 until sublist.length()) {
                    val raw = sublist.opt(index)
                    val entry = raw as? JSONObject
                    val text = cleanText(if (entry != null) entry.opt("text") else raw)
                    if (text.isEmpty()) continue
                    var number = if (entry != null) asInt(entry.opt("seq"), 0) else 0
                    if (number <= 0) number = index + 1
                    segments.add(number to text)
                }
                segments.sortBy { it.first }
                val sentences = segments.map { it.second }
                val segmentOrders = segments.map { it.first }
                val passage = cleanText(info.opt("value"))
                    .ifEmpty { sentences.joinToString(" ") }

                val stid = info.optString("stid")
                val sectionInfo = paperRes?.sectionFor(stid)
                val resItems = sectionInfo?.items ?: emptyList()
                val resScores = LinkedHashMap<Int, Double>()
                for (item in resItems) {
                    var number = 0
                    val tail = item.id.substringAfterLast("_", "")
                    if (tail.isNotEmpty() && tail.all { it.isDigit() }) number = tail.toInt()
                    if (number <= 0) number = resScores.size + 1
                    resScores[number] = item.maxScore
                }
                val totalMax = resScores.values.sum().takeIf { it > 0 } ?: partMaxScore(groupName)
                val segmentScores = if (resScores.isNotEmpty() && resScores.size == sentences.size) {
                    segmentOrders.map { resScores[it] ?: 0.0 }
                } else {
                    val share = totalMax / maxOf(sentences.size, 1)
                    List(sentences.size) { share }
                }

                val order = orderOffset + 1
                questions.add(
                    PaperQuestion(
                        id = questionId(homeworkId, contentUrl, order, ":essay"),
                        homeworkId = homeworkId,
                        contentUrl = contentUrl,
                        order = order,
                        packOrder = 1,
                        groupName = groupName,
                        structureType = structureType,
                        questionText = "朗读下列短文。",
                        answers = emptyList(),
                        context = makeContext(payload, homeworkId, order, contextBase),
                        originalText = passage,
                        maxScore = totalMax,
                        readText = passage,
                        sentences = sentences,
                        recordPerSegment = true,
                        segmentMaxScores = segmentScores,
                        paperCategory = sectionInfo?.category.orEmpty(),
                        segmentOrders = segmentOrders
                    )
                )
                return PaperSection(
                    groupName, structureType, questions,
                    maxScore = totalMax,
                    category = sectionInfo?.category.orEmpty()
                )
            }
        }

        // Unknown structure: split item lists when the pack carries them.
        val entries = findItemEntries(info)
        if (entries.length() > 0) {
            for (index in 0 until entries.length()) {
                val entry = entries.optJSONObject(index) ?: JSONObject()
                val number = entryNumber(entry, index)
                val order = orderOffset + number
                val answers = entryAnswers(entry)
                val text = entryText(entry)
                val prompt = cleanText(entry.opt("ask") ?: entry.opt("question") ?: entry.opt("topic"))
                questions.add(
                    PaperQuestion(
                        id = questionId(homeworkId, contentUrl, order, ":item"),
                        homeworkId = homeworkId,
                        contentUrl = contentUrl,
                        order = order,
                        packOrder = number,
                        groupName = groupName,
                        structureType = structureType,
                        questionText = prompt.ifEmpty { text },
                        answers = answers,
                        context = makeContext(payload, homeworkId, order, contextBase),
                        originalText = text,
                        maxScore = maxScore,
                        readText = answers.firstOrNull().orEmpty().ifEmpty { text },
                        answerCandidates = if (answers.size > 1) answers else emptyList(),
                        singleRecording = true
                    )
                )
            }
            return PaperSection(groupName, structureType, questions)
        }

        val readText = cleanText(info.opt("value")).ifEmpty { cleanText(info.opt("std")) }
        val order = orderOffset + 1
        questions.add(
            PaperQuestion(
                id = questionId(homeworkId, contentUrl, order, ":read"),
                homeworkId = homeworkId,
                contentUrl = contentUrl,
                order = order,
                packOrder = 1,
                groupName = groupName,
                structureType = structureType,
                questionText = groupName,
                answers = emptyList(),
                context = makeContext(payload, homeworkId, order, contextBase),
                originalText = readText,
                maxScore = maxScore,
                readText = readText
            )
        )
        return PaperSection(groupName, structureType, questions)
    }

    private fun splitKeywords(value: Any?): List<String> {
        if (value == null || value == JSONObject.NULL) return emptyList()
        if (value is JSONArray) {
            return (0 until value.length()).map { cleanText(value.opt(it)) }.filter { it.isNotEmpty() }
        }
        return value.toString().split("|").map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun findItemEntries(info: JSONObject): JSONArray {
        for (key in ITEM_LIST_KEYS) {
            val raw = info.optJSONArray(key) ?: continue
            if (raw.length() == 0) continue
            if ((0 until raw.length()).any { raw.opt(it) is JSONObject }) return raw
        }
        for (key in WEAK_ITEM_LIST_KEYS) {
            val raw = info.optJSONArray(key) ?: continue
            if (raw.length() == 0) continue
            var hasNumber = false
            for (index in 0 until raw.length()) {
                val entry = raw.optJSONObject(index) ?: continue
                if (ITEM_NUMBER_KEYS.any { entry.has(it) }) {
                    hasNumber = true
                    break
                }
            }
            if (hasNumber) return raw
        }
        return JSONArray()
    }

    private fun entryNumber(entry: JSONObject, index: Int): Int {
        for (key in ITEM_NUMBER_KEYS) {
            val number = asInt(entry.opt(key), 0)
            if (number > 0) return number
        }
        return index + 1
    }

    private fun entryText(entry: JSONObject): String {
        for (key in ITEM_TEXT_KEYS) {
            val text = cleanText(entry.opt(key))
            if (text.isNotEmpty()) return text
        }
        return ""
    }

    private fun entryAnswers(entry: JSONObject): List<String> {
        var raw: Any? = null
        for (key in ITEM_ANSWER_KEYS) {
            val value = entry.opt(key)
            if (value != null && value != JSONObject.NULL &&
                !(value is String && value.isEmpty()) &&
                !(value is JSONArray && value.length() == 0)
            ) {
                raw = value
                break
            }
        }
        when (raw) {
            null -> return emptyList()
            is String -> cleanText(raw).let { return if (it.isEmpty()) emptyList() else listOf(it) }
            is JSONArray -> {
                val answers = mutableListOf<String>()
                for (index in 0 until raw.length()) {
                    val item = raw.opt(index)
                    val value = cleanText(if (item is JSONObject) item.opt("value") else item)
                    if (value.isNotEmpty() && !answers.contains(value)) answers.add(value)
                }
                return answers
            }
        }
        return emptyList()
    }
}

data class PaperResItem(val id: String, val caption: String, val itemCount: Int, val maxScore: Double)
data class PaperResSection(val caption: String, val category: String, val items: List<PaperResItem>)

class PaperRes(private val sections: List<PaperResSection>) {
    fun sectionFor(stid: String): PaperResSection? {
        if (stid.isEmpty()) return null
        val prefix = "${stid}_"
        return sections.firstOrNull { section -> section.items.any { it.id.startsWith(prefix) } }
    }

    companion object {
        fun parse(text: String): PaperRes {
            val sections = mutableListOf<PaperResSection>()
            if (text.isBlank()) return PaperRes(sections)
            val parser = XmlPullParserFactory.newInstance().newPullParser()
            parser.setInput(StringReader(text.trimStart('\uFEFF')))
            var event = parser.eventType
            var caption = ""
            var category = ""
            var items = mutableListOf<PaperResItem>()
            var item: MutableMap<String, String>? = null
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> when (parser.name.lowercase(Locale.US)) {
                        "section" -> {
                            caption = parser.getAttributeValue(null, "caption") ?: ""
                            category = parser.getAttributeValue(null, "category") ?: ""
                            items = mutableListOf()
                        }
                        "item" -> {
                            val max = parser.getAttributeValue(null, "MaxScore")?.toDoubleOrNull() ?: 0.0
                            val count = parser.getAttributeValue(null, "itemcount")?.toIntOrNull() ?: 1
                            item = mutableMapOf(
                                "caption" to (parser.getAttributeValue(null, "caption") ?: ""),
                                "max" to max.toString(),
                                "count" to count.toString()
                            )
                        }
                        "id" -> if (item != null) item["id"] = parser.nextText().trim()
                    }
                    XmlPullParser.END_TAG -> when (parser.name.lowercase(Locale.US)) {
                        "item" -> {
                            item?.let {
                                items.add(
                                    PaperResItem(
                                        id = it["id"].orEmpty(),
                                        caption = it["caption"].orEmpty(),
                                        itemCount = it["count"]?.toIntOrNull() ?: 1,
                                        maxScore = it["max"]?.toDoubleOrNull() ?: 0.0
                                    )
                                )
                            }
                            item = null
                        }
                        "section" -> {
                            if (items.size > 0) sections.add(PaperResSection(caption, category, items))
                        }
                    }
                }
                event = parser.next()
            }
            return PaperRes(sections)
        }
    }
}
