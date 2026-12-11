package com.fastets.desktop

import org.json.JSONArray
import org.json.JSONObject

data class Homework(
    val id: String,
    val name: String,
    val status: String,
    val groups: List<String>,
    val packCount: Int,
    val isWord: Boolean,
    val item: JSONObject
)

data class PaperQuestion(
    val order: Int,
    val kind: String,
    val structureType: String,
    val readText: String,
    val answers: List<String>,
    val candidates: List<String>,
    val sentences: List<String>,
    val recordPerSegment: Boolean,
    val options: List<Pair<String, String>>,
    val correct: String,
    val maxScore: Int
)

data class PaperSection(
    val groupName: String,
    val structureType: String,
    val questions: List<PaperQuestion>
)

data class Paper(
    val id: String,
    val name: String,
    val sections: List<PaperSection>
)

data class AccountOption(
    val id: String,
    val name: String,
    val grade: String,
    val className: String
)

data class ChooseRequest(
    val key: String,
    val label: String,
    val options: List<String>
)

fun parseHomeworks(array: JSONArray?): List<Homework> {
    if (array == null) return emptyList()
    val result = mutableListOf<Homework>()
    for (index in 0 until array.length()) {
        val item = array.optJSONObject(index) ?: continue
        val raw = item.optJSONObject("raw") ?: JSONObject()
        val contents = item.optJSONArray("contents")
        val groups = mutableListOf<String>()
        if (contents != null) {
            for (i in 0 until contents.length()) {
                val group = contents.optJSONObject(i)?.optString("group_name").orEmpty()
                if (group.isNotEmpty() && !groups.contains(group)) groups.add(group)
            }
        }
        result.add(
            Homework(
                id = item.optString("id"),
                name = item.optString("name"),
                status = item.optString("status"),
                groups = groups,
                packCount = contents?.length() ?: 0,
                isWord = raw.optString("first_column_id") == "127" ||
                    raw.optString("set_type") == "6",
                item = item
            )
        )
    }
    return result
}

fun parsePaper(json: JSONObject): Paper {
    val sectionsJson = json.optJSONArray("sections")
    val sections = mutableListOf<PaperSection>()
    if (sectionsJson != null) {
        for (index in 0 until sectionsJson.length()) {
            val section = sectionsJson.optJSONObject(index) ?: continue
            val questionsJson = section.optJSONArray("questions")
            val questions = mutableListOf<PaperQuestion>()
            if (questionsJson != null) {
                for (i in 0 until questionsJson.length()) {
                    val question = questionsJson.optJSONObject(i) ?: continue
                    questions.add(parseQuestion(question, i))
                }
            }
            sections.add(
                PaperSection(
                    groupName = section.optString("group_name").ifEmpty { "大题 ${index + 1}" },
                    structureType = section.optString("structure_type"),
                    questions = questions
                )
            )
        }
    }
    return Paper(
        id = json.optString("id"),
        name = json.optString("name"),
        sections = sections
    )
}

private fun parseQuestion(json: JSONObject, index: Int): PaperQuestion {
    val answers = mutableListOf<String>()
    json.optJSONArray("answers")?.let { array ->
        for (i in 0 until array.length()) answers.add(array.optString(i))
    }
    val candidates = mutableListOf<String>()
    json.optJSONArray("answer_candidates")?.let { array ->
        for (i in 0 until array.length()) candidates.add(array.optString(i))
    }
    val sentences = mutableListOf<String>()
    json.optJSONArray("sentences")?.let { array ->
        for (i in 0 until array.length()) sentences.add(array.optString(i))
    }
    val options = mutableListOf<Pair<String, String>>()
    json.optJSONArray("options")?.let { array ->
        for (i in 0 until array.length()) {
            val option = array.optJSONObject(i) ?: continue
            options.add(option.optString("label") to option.optString("text"))
        }
    }
    return PaperQuestion(
        order = json.optInt("order", index + 1),
        kind = json.optString("kind"),
        structureType = json.optString("structure_type"),
        readText = json.optString("read_text"),
        answers = answers,
        candidates = candidates,
        sentences = sentences,
        recordPerSegment = json.optBoolean("record_per_segment"),
        options = options,
        correct = json.optString("correct_answer"),
        maxScore = json.optInt("max_score", 0)
    )
}

fun parseAccounts(array: JSONArray?): List<AccountOption> {
    if (array == null) return emptyList()
    val result = mutableListOf<AccountOption>()
    for (index in 0 until array.length()) {
        val item = array.optJSONObject(index) ?: continue
        result.add(
            AccountOption(
                id = item.optString("id"),
                name = item.optString("name"),
                grade = item.optString("grade"),
                className = item.optString("class_name")
            )
        )
    }
    return result
}

fun parseChoose(json: JSONObject?): ChooseRequest? {
    if (json == null) return null
    val options = mutableListOf<String>()
    val array = json.optJSONArray("options")
    if (array != null) {
        for (index in 0 until array.length()) options.add(array.optString(index))
    }
    if (options.isEmpty()) return null
    return ChooseRequest(
        key = json.optString("key"),
        label = json.optString("label"),
        options = options
    )
}
