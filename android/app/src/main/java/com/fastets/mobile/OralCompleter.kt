package com.fastets.mobile

import android.content.Context
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import kotlin.random.Random

/** Completes an oral homework: TTS, score XML, OSS upload and sync-v2. */
class OralCompleter(
    private val context: Context,
    private val token: String,
    private val parentId: String,
    private val settings: JSONObject,
    private val synthesize: suspend (text: String, mp3: File, wpm: Int) -> Unit,
    private val durationOf: (File) -> Long,
    private val onEvent: (String) -> Unit,
    private val onProgress: (Int, String) -> Unit,
    private val cancelled: () -> Boolean
) {
    private val wpm = settings.optInt("reading_wpm", 150).coerceIn(80, 220)
    private val ratio = settings.optDouble("target_score_ratio", 0.95).coerceIn(0.5, 1.0)
    private val paceEnabled = settings.optBoolean("pace_enabled", true)
    private val requestDelay = settings.optInt("request_delay_ms", 400).coerceAtLeast(0)
    private val jitter = settings.optDouble("request_jitter_ratio", 0.4).coerceIn(0.0, 2.0)
    private val sectionPause = settings.optInt("section_pause_ms", 1500).coerceAtLeast(0)
    private val minReading = settings.optInt("min_reading_delay_ms", 800).coerceAtLeast(0)
    private val maxReading = settings.optInt("max_reading_delay_ms", 9000).coerceAtLeast(minReading)

    suspend fun run(homework: HomeworkItem, dryRun: Boolean): JSONObject {
        val paper = loadPaper(homework)
        val flat = mutableListOf<Triple<Int, PaperSection, Pair<PaperQuestion, Double>>>()
        var paperTotal = 0.0
        for ((sectionIndex, section) in paper.sections.withIndex()) {
            val sectionMax = section.maxScore ?: PaperParser.partMaxScore(section.groupName)
            paperTotal += sectionMax
            val perQuestion = sectionMax / maxOf(section.questions.size, 1)
            for (question in section.questions) {
                flat.add(Triple(sectionIndex, section, question to perQuestion))
            }
        }
        if (flat.isEmpty()) throw EtsException("该作业没有解析出任何题目")

        val total = flat.size
        val skip = settings.optInt("skip_last_n", 0).coerceIn(0, maxOf(total - 1, 0))
        val keep = total - skip

        val report = JSONObject()
            .put("homework_id", homework.id)
            .put("homework_name", homework.name)
            .put("dry_run", dryRun)
            .put("total", total)
            .put("skipped", skip)

        var oss: OssUploader? = null
        if (!dryRun) {
            oss = OssUploader(OssConfig(EtsClient.ossUploadConfig(token)))
        }

        var done = 0
        var failed = 0
        var totalSeconds = 0
        var booked = 0.0
        var lastSection = -1

        for (index in 0 until keep) {
            if (cancelled()) throw EtsException("已停止")
            val (sectionIndex, section, pair) = flat[index]
            val (question, perQuestionMax) = pair
            if (sectionIndex != lastSection) {
                if (lastSection >= 0) pauseSection()
                lastSection = sectionIndex
            }
            val percent = (index * 100 / maxOf(total, 1)).coerceIn(0, 99)
            val label = "${section.groupName} 第 ${question.order} 题"
            onProgress(percent, "处理中：$label")
            try {
                if (question.isChoice) {
                    val points = handleChoice(question, perQuestionMax, dryRun)
                    booked += points
                    totalSeconds += 5
                } else {
                    val segments = buildSegments(question)
                    if (segments.isEmpty()) {
                        onEvent("$label 没有可朗读的文本，跳过")
                        continue
                    }
                    val maxes = segmentMaxes(question, segments, perQuestionMax)
                    val orders = segmentOrders(question, segments)
                    for (segmentIndex in segments.indices) {
                        if (cancelled()) throw EtsException("已停止")
                        val text = segments[segmentIndex]
                        val result = submitSegment(
                            question,
                            text,
                            maxes[segmentIndex],
                            orders[segmentIndex],
                            label,
                            dryRun,
                            oss
                        )
                        totalSeconds += result.first
                        booked += result.second
                    }
                }
                done += 1
            } catch (error: Exception) {
                if (cancelled()) throw error
                failed += 1
                onEvent("$label 失败：${error.message}")
            }
        }

        for (index in keep until total) {
            val (_, section, pair) = flat[index]
            onEvent("跳过 ${section.groupName} 第 ${pair.first.order} 题（skip_last_n=$skip）")
        }

        var official: JSONObject? = null
        if (!dryRun && done > 0) {
            official = finalize(homework, totalSeconds, booked, paperTotal, done, total)
        }

        report.put("done", done)
            .put("failed", failed)
            .put("status", if (failed == 0) "completed" else "partial")
        if (official != null) report.put("official", official)
        return report
    }

    // -- paper -------------------------------------------------------------

    private suspend fun loadPaper(homework: HomeworkItem): LoadedPaper {
        val contents = homework.contents
        if (contents.length() == 0) throw EtsException("作业「${homework.name}」没有可下载的内容")
        val baseUrl = homework.baseUrl.ifEmpty { "https://cdn.subject.ets100.com" }
        val resourceId = homework.raw.optString("resource_id")
        val setId = homework.raw.optString("set_id")
        val contextBase = JSONObject()
            .put("resource_id", resourceId)
            .put("set_id", setId)
        val sections = mutableListOf<PaperSection>()
        val offsets = mutableMapOf<String, Int>()
        for (index in 0 until contents.length()) {
            if (cancelled()) throw EtsException("已停止")
            val content = contents.optJSONObject(index) ?: continue
            val groupName = content.optString("group_name")
            val rawUrl = content.optString("url")
            if (rawUrl.isEmpty()) continue
            val url = if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) {
                rawUrl
            } else {
                baseUrl.trimEnd('/') + "/" + rawUrl.trimStart('/')
            }
            onProgress(index * 100 / maxOf(contents.length(), 1), "下载资源包 ${index + 1}/${contents.length()}：$groupName")
            pauseRequest()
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
            onEvent("大题 ${groupName.ifEmpty { "未命名" }}：${section.questions.size} 题")
        }
        if (sections.isEmpty()) throw EtsException("该作业没有解析出任何大题")
        return LoadedPaper(homework.id, homework.name, sections)
    }

    private fun buildSegments(question: PaperQuestion): List<String> {
        val override = pickAnswer(question)
        return question.speechSegments(override)
    }

    private fun pickAnswer(question: PaperQuestion): String {
        val candidates = question.answerCandidates
        if (candidates.isEmpty()) return ""
        if (candidates.size == 1) return candidates[0]
        return when (settings.optString("answer_pick_mode", "first")) {
            "random" -> candidates[Random.nextInt(candidates.size)]
            else -> candidates[0]
        }
    }

    private fun segmentMaxes(
        question: PaperQuestion,
        segments: List<String>,
        perQuestionMax: Double
    ): List<Double> {
        val official = question.segmentMaxScores
        if (official.isNotEmpty() && official.size == segments.size) return official
        val share = perQuestionMax / maxOf(segments.size, 1)
        return List(segments.size) { share }
    }

    private fun segmentOrders(question: PaperQuestion, segments: List<String>): List<Int> {
        val official = question.segmentOrders
        if (official.isNotEmpty() && official.size == segments.size) return official
        return segments.indices.map { question.packOrder + it }
    }

    // -- submissions -------------------------------------------------------

    private suspend fun handleChoice(
        question: PaperQuestion,
        perQuestionMax: Double,
        dryRun: Boolean
    ): Double {
        val answer = question.correctAnswer.trim()
        if (answer.isEmpty()) throw EtsException("未解析到标准答案")
        val ise = ScoreXml.ISE_FULL * ratio
        val points = ise / ScoreXml.ISE_FULL * perQuestionMax
        if (dryRun) return points
        pauseReading(question.questionText.ifEmpty { answer })
        val context = JSONObject(question.context.toString())
        context.put("order", question.packOrder.toString())
        context.put("correct", 1)
        val category = PaperParser.categoryFor(question.structureType, question.groupName)
        pauseRequest()
        EtsClient.submitChoice(
            token,
            context,
            format2(ise),
            ScoreXml.scoreDetail(category, ise, answer),
            1,
            answer
        )
        return points
    }

    private suspend fun submitSegment(
        question: PaperQuestion,
        text: String,
        segmentMax: Double,
        order: Int,
        label: String,
        dryRun: Boolean,
        oss: OssUploader?
    ): Pair<Int, Double> {
        pauseReading(text)
        onProgress(-1, "合成语音：$label")
        val mp3 = File(context.cacheDir, "oral_${System.currentTimeMillis()}_${Random.nextInt(9999)}.mp3")
        try {
            synthesize(text, mp3, wpm)
            val duration = durationOf(mp3)
            val ise = scoreMode(question, text, duration)
            val points = ise / ScoreXml.ISE_FULL * segmentMax
            if (dryRun) {
                onEvent("演练：$label ${text.take(20)}${if (text.length > 20) "…" else ""} (${duration}ms)")
                return maxOf(1, (duration / 1000).toInt()) to points
            }
            val category = question.paperCategory.ifEmpty {
                PaperParser.categoryFor(question.structureType, question.groupName)
            }
            val sentences = if (question.recordPerSegment) listOf(text) else question.sentences
            val hits = if (question.keywords.isEmpty()) emptyList() else ScoreXml.keywordHits(text, question.keywords)
            val xml = ScoreXml.build(text, category, ise, sentences, question.keywords, hits)
            val uploader = oss ?: throw EtsException("OSS 未初始化")
            pauseUpload()
            val audio = uploader.upload(mp3.readBytes(), "audio", ".mp3")
            pauseUpload()
            val xmlUpload = uploader.upload(xml.toByteArray(Charsets.UTF_8), "xml", ".xml")
            val context = JSONObject(question.context.toString())
            context.put("order", order.toString())
            context.put("serial_id", "0")
            context.put("use_time", maxOf(1, (duration / 1000).toInt()))
            context.put("correct", 1)
            pauseRequest()
            EtsClient.submitAudio(
                token,
                context,
                format2(ise),
                ScoreXml.scoreDetail(category, ise),
                audio.url,
                "",
                xmlUpload.url
            )
            onEvent("已提交 $label：ISE=${format2(ise)} 分值=${format3(points)}")
            return maxOf(1, (duration / 1000).toInt()) to points
        } finally {
            mp3.delete()
        }
    }

    private fun scoreMode(question: PaperQuestion, text: String, durationMs: Long): Double {
        val mode = settings.optString("score_mode", "target")
        if (mode == "estimate") return estimateScore(text, durationMs, ScoreXml.ISE_FULL)
        return ScoreXml.ISE_FULL * ratio
    }

    private fun estimateScore(text: String, audioDurationMs: Long, maximum: Double): Double {
        val words = maxOf(text.split(Regex("\\s+")).count { it.isNotBlank() }, 1)
        val seconds = maxOf(audioDurationMs, 1) / 1000.0
        val expected = words / 2.6
        if (expected <= 0) return maximum
        val value = seconds / expected
        val factor = when {
            value < 0.55 -> 0.35 + value * 0.9
            value > 1.8 -> 1.0 - minOf((value - 1.8) * 0.25, 0.35)
            else -> 1.0
        }
        return (maximum * factor).coerceIn(0.0, maximum)
    }

    private suspend fun finalize(
        homework: HomeworkItem,
        totalSeconds: Int,
        booked: Double,
        paperTotal: Double,
        answered: Int,
        total: Int
    ): JSONObject {
        val resourceId = homework.raw.optString("resource_id")
        val result = JSONObject()
        var point = 0.0
        var totalPoint = 0.0
        try {
            pauseRequest()
            val info = EtsClient.homeworkInfo(token, homework.id, resourceId, parentId)
            point = info.optDouble("point", 0.0)
            totalPoint = info.optDouble("total_point", 0.0)
            onEvent("官方记账：得分 $point / 满分 $totalPoint")
        } catch (error: Exception) {
            onEvent("读取官方记账失败：${error.message}")
        }
        try {
            pauseRequest()
            EtsClient.setUseTime(token, homework.id, resourceId, totalSeconds)
        } catch (error: Exception) {
            onEvent("同步用时失败：${error.message}")
        }
        val achieved = if (point > 0) point else booked
        val denominator = if (totalPoint > 0) totalPoint else paperTotal
        val rate = if (denominator > 0) {
            (minOf(achieved, denominator) / denominator * 1_000_000).toInt()
        } else {
            0
        }
        val completeRate = if (total > 0) (answered * 1_000_000 / total) else 1_000_000
        try {
            pauseRequest()
            EtsClient.reportScore(token, homework.id, rate, completeRate, totalSeconds, resourceId, parentId)
            result.put("reported", true).put("score_rate", rate).put("complete_rate", completeRate)
            onEvent("已上报成绩：$achieved / $denominator（${rate / 10000.0}%）")
        } catch (error: Exception) {
            onEvent("上报成绩失败：${error.message}")
        }
        var submitted = false
        try {
            pauseRequest()
            EtsClient.submitHomework(token, homework.id, resourceId, totalSeconds)
            submitted = true
            onEvent("已提交作业")
        } catch (error: Exception) {
            onEvent("提交作业失败：${error.message}")
        }
        try {
            pauseRequest()
            val info = EtsClient.homeworkInfo(token, homework.id, resourceId, parentId)
            val bookedPoint = info.optDouble("point", 0.0)
            val bookedTotal = info.optDouble("total_point", 0.0)
            result.put("point", bookedPoint).put("total_point", bookedTotal)
            val submitTime = info.optString("submit_time")
            if (submitTime.isNotEmpty()) submitted = true
            onEvent("官方回读：得分 $bookedPoint / 满分 $bookedTotal")
        } catch (error: Exception) {
            onEvent("回读官方记账失败：${error.message}")
        }
        result.put("submitted", submitted)
        return result
    }

    // -- pacing ------------------------------------------------------------

    private suspend fun pauseRequest() {
        if (!paceEnabled) return
        val base = requestDelay.toDouble()
        val spread = base * jitter
        val value = (base + Random.nextDouble(-spread, spread)).coerceAtLeast(0.0)
        delay(value.toLong())
        if (cancelled()) throw EtsException("已停止")
    }

    private suspend fun pauseUpload() {
        if (!paceEnabled) return
        pauseRequest()
    }

    private suspend fun pauseReading(text: String) {
        if (!paceEnabled) return
        val words = maxOf(text.split(Regex("\\s+")).count { it.isNotBlank() }, 1)
        val seconds = words / (wpm / 60.0)
        var delayMs = (seconds * 1000).toInt() + Random.nextInt(250, 900)
        delayMs = delayMs.coerceIn(minReading, maxReading)
        delay(delayMs.toLong())
        if (cancelled()) throw EtsException("已停止")
    }

    private suspend fun pauseSection() {
        if (!paceEnabled) return
        val base = sectionPause.toDouble()
        val spread = base * jitter
        val value = (base + Random.nextDouble(-spread, spread)).coerceAtLeast(0.0)
        delay(value.toLong())
        if (cancelled()) throw EtsException("已停止")
    }

    private fun format2(value: Double): String = String.format(Locale.US, "%.2f", value)
    private fun format3(value: Double): String = String.format(Locale.US, "%.3f", value)
}
