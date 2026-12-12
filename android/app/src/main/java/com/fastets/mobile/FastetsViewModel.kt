package com.fastets.mobile

import android.app.Application
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.edgetts.EdgeTts
import com.edgetts.SubtitleFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.random.Random

data class HomeworkItem(
    val id: String,
    val name: String,
    val status: String,
    val contents: JSONArray,
    val raw: JSONObject,
    val baseUrl: String
) {
    val isWord: Boolean
        get() = raw.optString("first_column_id") == "127" || raw.optString("set_type") == "6"
}

data class LogEntry(val time: String, val text: String, val level: String)

data class AccountOption(
    val id: String,
    val parentId: String,
    val name: String,
    val grade: String,
    val className: String
)

enum class Skin { Miuix, Material }

class FastetsViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = Prefs(app)
    private var lastToken = prefs.token
    private var pendingToken = ""
    private var pendingAccounts: List<AccountOption> = emptyList()
    private var job: Job? = null
    private var cancelRequested = false

    var loggedIn by mutableStateOf(prefs.isLoggedIn())
        private set
    var account by mutableStateOf(prefs.account)
        private set
    var grade by mutableStateOf(prefs.grade)
        private set
    var settings by mutableStateOf(prefs.settings())
        private set
    var homeworks by mutableStateOf<List<HomeworkItem>>(emptyList())
        private set
    var selected by mutableStateOf<Set<String>>(emptySet())
        private set
    var papers by mutableStateOf<Map<String, JSONObject>>(emptyMap())
        private set
    var filter by mutableStateOf("all")
        private set
    var busy by mutableStateOf("")
        private set
    var running by mutableStateOf(false)
        private set
    var progress by mutableStateOf(0)
        private set
    var jobMessage by mutableStateOf("")
        private set
    var toast by mutableStateOf("")
        private set
    var accountPicker by mutableStateOf<List<AccountOption>?>(null)
        private set
    val logs = mutableStateListOf<LogEntry>()

    val skin: Skin
        get() = if (settings.optString("theme") == "material") Skin.Material else Skin.Miuix

    init {
        if (loggedIn) refresh("all")
    }

    fun onResume() {
        if (prefs.token != lastToken) {
            lastToken = prefs.token
            loggedIn = prefs.isLoggedIn()
            account = prefs.account
            grade = prefs.grade
            if (loggedIn) refresh("all")
        }
    }

    fun clearToast() {
        toast = ""
    }

    fun exportToken(): String = prefs.token

    fun deviceCode(): String = prefs.deviceCode

    fun dismissAccountPicker() {
        accountPicker = null
    }

    fun clearLogs() {
        logs.clear()
    }

    fun chooseFilter(value: String) {
        filter = value
        refresh(value)
    }

    fun toggleSelect(id: String) {
        selected = if (selected.contains(id)) selected - id else selected + id
    }

    private var lastAccountError = ""

    private suspend fun resolveAccount(): Boolean {
        return try {
            val accounts = EtsClient.accounts(prefs.token)
            val usable = accounts.filter { it.usable }.ifEmpty { accounts }
            val picked = usable.firstOrNull()
            if (picked == null) {
                lastAccountError = "这个 Token 没有可用 E 卡"
                false
            } else {
                prefs.parentId = picked.parentId
                prefs.account = picked.name
                prefs.grade = picked.grade
                account = picked.name
                grade = picked.grade
                true
            }
        } catch (error: Exception) {
            lastAccountError = error.message ?: "未知错误"
            false
        }
    }

    fun refresh(value: String = filter) {
        if (prefs.token.isEmpty()) {
            toast = "请先登录"
            return
        }
        filter = value
        viewModelScope.launch {
            busy = "homework"
            if (prefs.parentId.isEmpty() && !resolveAccount()) {
                toast = "读取账号失败：$lastAccountError"
                log("读取账号失败：$lastAccountError", "error")
                busy = ""
                return@launch
            }
            val states = if (value == "all") listOf("1", "2", "3") else listOf(value)
            val merged = LinkedHashMap<String, HomeworkItem>()
            var baseUrl = ""
            var lastError = ""
            for (state in states) {
                try {
                    val (url, list) = EtsClient.homeworkList(prefs.token, prefs.parentId, state)
                    if (url.isNotEmpty()) baseUrl = url
                    for (homework in list) {
                        if (!merged.containsKey(homework.id)) {
                            merged[homework.id] = HomeworkItem(
                                id = homework.id,
                                name = homework.name,
                                status = state,
                                contents = homework.contents,
                                raw = homework.raw,
                                baseUrl = baseUrl
                            )
                        }
                    }
                } catch (error: Exception) {
                    lastError = error.message.orEmpty()
                }
            }
            if (merged.isEmpty() && lastError.isNotEmpty()) {
                toast = "拉取失败：$lastError"
                log("拉取作业失败：$lastError", "error")
            } else {
                homeworks = merged.values.toList()
                selected = emptySet()
                log("拉取到 ${homeworks.size} 个作业")
            }
            busy = ""
        }
    }

    fun parseSelected() {
        val picked = homeworks.filter { selected.contains(it.id) }
        if (picked.isEmpty()) {
            toast = "请先勾选作业"
            return
        }
        viewModelScope.launch {
            busy = "parse"
            val next = papers.toMutableMap()
            for (item in picked) {
                try {
                    val paper = if (item.isWord) {
                        WordPaper.build(
                            Homework(item.raw),
                            EtsClient.wordStruct(prefs.token, prefs.parentId, item.raw)
                        )
                    } else {
                        OralPaper.build(getApplication(), Homework(item.raw), item.baseUrl)
                    }
                    next[item.id] = paper
                    log("已解析：${item.name}")
                } catch (error: Exception) {
                    log("解析失败：${item.name} · ${error.message}", "error")
                    toast = "解析失败：${error.message}"
                }
            }
            papers = next
            busy = ""
        }
    }

    fun injectSelected() {
        val list = homeworks.filter { selected.contains(it.id) }
            .mapNotNull { papers[it.id] }
        if (list.isEmpty()) {
            toast = "请先解析选中作业"
            return
        }
        for (paper in list) inject(paper)
    }

    fun inject(paper: JSONObject) {
        val text = PaperText.render(paper)
        if (text.isBlank()) {
            toast = "这个作业没有解析出答案"
            return
        }
        if (!Settings.canDrawOverlays(getApplication())) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${getApplication<Application>().packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            getApplication<Application>().startActivity(intent)
            toast = "请允许“显示在其他应用上层”，授权后再点一次"
            return
        }
        val intent = Intent(getApplication(), OverlayService::class.java).apply {
            action = OverlayService.ACTION_SHOW
            putExtra(OverlayService.EXTRA_TITLE, paper.optString("name"))
            putExtra(OverlayService.EXTRA_TEXT, text)
        }
        ContextCompat.startForegroundService(getApplication(), intent)
        toast = "悬浮答案已显示"
        log("已显示悬浮答案：${paper.optString("name")}")
    }

    fun importTokenFromEts() {
        if (busy.isNotEmpty()) return
        viewModelScope.launch {
            busy = "login"
            val result = withContext(Dispatchers.IO) { EtsTokenReader.read(getApplication()) }
            busy = ""
            if (result.token.isEmpty()) {
                if (result.needsShizukuPermission) {
                    runCatching { rikka.shizuku.Shizuku.requestPermission(2001) }
                    toast = "请在 Shizuku 弹窗里允许授权，然后再点一次"
                } else {
                    toast = result.message
                }
                log("从 E听说 读取 Token 失败：${result.message}", "warn")
                android.util.Log.w("FastETS-TOKEN", "final: ${result.message}")
                return@launch
            }
            log("从 E听说 读取到 Token（${result.token.length} 字符）")
            importToken(result.token)
        }
    }

    fun importToken(value: String) {
        val token = value.trim()
        if (token.isEmpty()) {
            toast = "请先粘贴 Token"
            return
        }
        viewModelScope.launch {
            busy = "login"
            prefs.token = token
            lastToken = token
            loggedIn = true
            if (resolveAccount()) {
                log("Token 已导入：${prefs.grade} ${prefs.account}".trim())
            } else {
                toast = "Token 已保存，但读取账号失败：$lastAccountError"
                log("Token 已保存，读取账号失败：$lastAccountError", "warn")
            }
            busy = ""
        }
    }

    fun loginPassword(phone: String, password: String, remember: Boolean) {
        if (phone.isBlank() || password.isEmpty()) {
            toast = "请填写手机号和密码"
            return
        }
        viewModelScope.launch {
            busy = "login"
            try {
                val device = prefs.deviceCode
                val token = try {
                    EtsClient.login(phone.trim(), password, device)
                } catch (error: DeviceBindRequired) {
                    EtsClient.bindDevice(phone.trim(), password, device)
                }
                if (remember) prefs.password = password else prefs.password = ""
                prefs.phone = phone.trim()
                finishLogin(token, EtsClient.accounts(token))
            } catch (error: Exception) {
                toast = "登录失败：${error.message}"
                log("账号登录失败：${error.message}", "error")
            }
            busy = ""
        }
    }

    private fun finishLogin(token: String, accounts: List<Account>) {
        val usable = accounts.filter { it.usable }.ifEmpty { accounts }
        if (usable.isEmpty()) {
            toast = "这个账号没有可用的 E 卡"
            return
        }
        if (usable.size > 1) {
            pendingToken = token
            pendingAccounts = usable.map {
                AccountOption(it.id, it.parentId, it.name, it.grade, it.className)
            }
            accountPicker = pendingAccounts
            return
        }
        val only = usable.first()
        activate(
            token,
            AccountOption(only.id, only.parentId, only.name, only.grade, only.className)
        )
    }

    fun chooseAccount(id: String) {
        val option = pendingAccounts.firstOrNull { it.id == id } ?: return
        accountPicker = null
        activate(pendingToken, option)
    }

    private fun activate(token: String, option: AccountOption) {
        prefs.token = token
        prefs.parentId = option.parentId
        prefs.account = option.name
        prefs.grade = option.grade
        lastToken = token
        loggedIn = true
        account = option.name
        grade = option.grade
        log("登录成功：${option.grade} ${option.name}".trim())
        refresh("all")
    }

    fun logout() {
        prefs.clearAuth()
        prefs.password = ""
        lastToken = ""
        loggedIn = false
        account = ""
        grade = ""
        homeworks = emptyList()
        selected = emptySet()
        papers = emptyMap()
        getApplication<Application>().stopService(
            Intent(getApplication(), OverlayService::class.java)
        )
        log("已退出登录")
    }

    fun saveSettings(form: JSONObject) {
        val merged = prefs.settings()
        val keys = form.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            merged.put(key, form.opt(key))
        }
        prefs.saveSettings(merged)
        settings = merged
        toast = "设置已保存"
    }

    fun startComplete(dryRun: Boolean) {
        val picked = homeworks.filter { selected.contains(it.id) }
        if (picked.isEmpty()) {
            toast = "请先勾选作业"
            return
        }
        if (running) return
        cancelRequested = false
        running = true
        progress = 0
        jobMessage = if (dryRun) "演练中…" else "提交中…"
        job = viewModelScope.launch {
            runWordJobs(picked, dryRun)
            running = false
        }
    }

    fun stop() {
        cancelRequested = true
        job?.cancel()
        running = false
        log("已请求停止", "warn")
    }

    private var tts: AndroidTts? = null

    private fun ttsEngine(): AndroidTts {
        val existing = tts
        if (existing != null) return existing
        val created = AndroidTts(getApplication())
        tts = created
        return created
    }

    private suspend fun synthesizeToMp3(text: String, mp3: File, wpm: Int) {
        val audioMode = settings.optString("submit_audio_mode", "tts")
        if (audioMode == "noise" || audioMode == "silent") {
            val words = maxOf(1, text.trim().split(Regex("\\s+")).size)
            val durationMs = maxOf(600, words * 60_000 / maxOf(wpm, 1))
            val placeholder = File(
                getApplication<Application>().cacheDir,
                "placeholder_${System.currentTimeMillis()}.wav"
            )
            try {
                withContext(Dispatchers.IO) {
                    PlaceholderAudio.write(placeholder, audioMode, durationMs)
                    Mp3Encoder.encode(placeholder, mp3)
                }
            } finally {
                placeholder.delete()
            }
            return
        }
        val voice = settings.optString("edge_voice", "en-US-AriaNeural")
            .ifEmpty { "en-US-AriaNeural" }
        var edgeError: Exception? = null
        for (attempt in 1..3) {
            try {
                mp3.delete()
                withContext(Dispatchers.IO) {
                    EdgeTts.default.saveToFile(
                        text = text,
                        audioFile = mp3,
                        subtitleFile = null,
                        subtitleFormat = SubtitleFormat.SRT
                    ) {
                        this.voice = voice
                        this.rate = rateString(wpm)
                    }
                }
                if (mp3.exists() && mp3.length() > 256) return
                throw EtsException("Edge TTS 返回空音频")
            } catch (error: Exception) {
                edgeError = error
                log("Edge TTS 第 $attempt/3 次失败：${error.message}", "warn")
                if (attempt < 3) delay(1200L * attempt)
            }
        }
        val wav = File(getApplication<Application>().cacheDir, "tts_fallback_${System.currentTimeMillis()}.wav")
        try {
            ttsEngine().synthesize(text, wav, wpm)
            withContext(Dispatchers.IO) { Mp3Encoder.encode(wav, mp3) }
        } catch (systemError: Exception) {
            throw EtsException(
                "语音合成失败：Edge TTS（${edgeError?.message}）；系统语音（${systemError.message}）"
            )
        } finally {
            wav.delete()
        }
    }

    private fun rateString(wpm: Int): String {
        val percent = ((wpm.coerceIn(80, 220) / 150.0 - 1.0) * 100).roundToInt()
        return if (percent >= 0) "+$percent%" else "$percent%"
    }

    private fun audioDurationMs(file: File): Long {
        try {
            val retriever = MediaMetadataRetriever()
            retriever.setDataSource(file.absolutePath)
            val value = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            retriever.release()
            if (value > 0) return value
        } catch (ignored: Exception) {
        }
        return try {
            file.length() * 8 * 1000 / 48_000
        } catch (ignored: Exception) {
            0L
        }
    }

    fun testTts() {
        if (busy.isNotEmpty()) return
        viewModelScope.launch {
            busy = "tts"
            val mp3 = File(getApplication<Application>().cacheDir, "tts_test_${System.currentTimeMillis()}.mp3")
            try {
                val wpm = settings.optInt("reading_wpm", 150)
                synthesizeToMp3("Hello, this is FastETS.", mp3, wpm)
                val duration = audioDurationMs(mp3)
                log("语音测试成功：${duration}ms · ${mp3.length()} bytes")
                toast = "语音测试成功"
                withContext(Dispatchers.Main) {
                    MediaPlayer().apply {
                        setDataSource(mp3.absolutePath)
                        prepare()
                        start()
                        setOnCompletionListener {
                            it.release()
                            mp3.delete()
                        }
                    }
                }
            } catch (error: Exception) {
                toast = "语音测试失败：${error.message}"
                log("语音测试失败：${error.message}", "error")
            } finally {
                busy = ""
            }
        }
    }

    fun testOss() {
        if (busy.isNotEmpty()) return
        viewModelScope.launch {
            busy = "oss"
            try {
                val config = OssConfig(EtsClient.ossUploadConfig(prefs.token))
                val result = withContext(Dispatchers.IO) {
                    OssUploader(config).upload(
                        ScoreXml.word("hello", 4.5).toByteArray(Charsets.UTF_8),
                        "xml",
                        ".xml"
                    )
                }
                log("OSS 测试成功：${result.url}")
                toast = "OSS 上传成功"
            } catch (error: Exception) {
                toast = "OSS 测试失败：${error.message}"
                log("OSS 测试失败：${error.message}", "error")
            } finally {
                busy = ""
            }
        }
    }

    override fun onCleared() {
        tts?.close()
        tts = null
        super.onCleared()
    }

    private suspend fun runWordJobs(items: List<HomeworkItem>, dryRun: Boolean) {
        val ratio = settings.optDouble("target_score_ratio", 0.95).coerceIn(0.0, 1.0)
        val skipSetting = settings.optInt("skip_last_n", 0)
        val wrongEvery = maxOf(1, (1.0 / maxOf(1e-6, 1.0 - ratio)).roundToInt())
        val readScore = (ratio * 100).roundToInt().coerceIn(0, 100)
        val readGoal = 5.0 * ratio
        val wpm = settings.optInt("reading_wpm", 150)
        var done = 0
        var failed = 0
        var skipped = 0
        for ((itemIndex, item) in items.withIndex()) {
            if (cancelRequested) break
            jobMessage = "开始处理：${item.name}"
            progress = itemIndex * 100 / maxOf(items.size, 1)
            if (!item.isWord) {
                try {
                    jobMessage = "口语作业：${item.name}"
                    val completer = OralCompleter(
                        context = getApplication(),
                        token = prefs.token,
                        parentId = prefs.parentId,
                        settings = settings,
                        synthesize = { text, mp3, wpm -> synthesizeToMp3(text, mp3, wpm) },
                        durationOf = { file -> audioDurationMs(file) },
                        onEvent = { message -> log(message) },
                        onProgress = { value, message ->
                            if (value >= 0) {
                                progress = ((itemIndex * 100) + value) / maxOf(items.size, 1)
                            }
                            jobMessage = message
                        },
                        cancelled = { cancelRequested }
                    )
                    val report = completer.run(item, dryRun)
                    done += report.optInt("done", 0)
                    failed += report.optInt("failed", 0)
                    skipped += report.optInt("skipped", 0)
                    val official = report.optJSONObject("official")
                    if (official != null && official.has("point")) {
                        log("官方记账：得分 ${official.opt("point")} / 满分 ${official.opt("total_point")}")
                    }
                    log(
                        "口语作业「${item.name}」完成：成功 ${report.optInt("done")}，失败 ${report.optInt("failed")}，跳过 ${report.optInt("skipped")}"
                    )
                } catch (error: Exception) {
                    failed += 1
                    log("${item.name} 失败：${error.message}", "error")
                }
                continue
            }
            try {
                val struct = EtsClient.wordStruct(prefs.token, prefs.parentId, item.raw)
                val questions = struct.optJSONArray("word_question") ?: JSONArray()
                if (questions.length() == 0) throw EtsException("这个作业没有词汇题目")
                val total = questions.length()
                val skip = minOf(maxOf(skipSetting, 0), maxOf(total - 1, 0))
                val keep = total - skip
                skipped += skip
                val resourceId = item.raw.optString("resource_id").ifEmpty { item.id }
                val unitCode = struct.optString("unit_code")
                val detail = JSONArray()
                var useTime = 0
                var oss: OssUploader? = null
                if (!dryRun) {
                    oss = OssUploader(OssConfig(EtsClient.ossUploadConfig(prefs.token)))
                }
                for (index in 0 until keep) {
                    if (cancelRequested) break
                    val question = questions.optJSONObject(index) ?: continue
                    val content = question.optString("content")
                    val type = question.optInt("question_type")
                    jobMessage = "第 ${index + 1}/$keep 题：$content"
                    progress = ((itemIndex * 100) / maxOf(items.size, 1)) +
                        ((index + 1) * 100 / maxOf(keep, 1) / maxOf(items.size, 1))
                    try {
                        if (type == 6) {
                            val answer = question.optString("answer").trim()
                            val letters = optionLetters(question.optString("option"))
                            val correct = (index % wrongEvery) != (wrongEvery - 1)
                            val choose = if (correct) {
                                answer
                            } else {
                                letters.firstOrNull { it != answer } ?: answer
                            }
                            val score = if (correct) 100 else 0
                            useTime += 5
                            detail.put(
                                JSONObject()
                                    .put("word_id", question.opt("word_id") ?: JSONObject.NULL)
                                    .put("question_id", question.opt("id") ?: JSONObject.NULL)
                                    .put("score_rate", score / 100.0)
                                    .put(
                                        "score_detail",
                                        JSONObject()
                                            .put("choose", choose)
                                            .put("score", score)
                                            .toString()
                                    )
                                    .put("client_time", now())
                            )
                        } else if (dryRun) {
                            log("演练跟读：$content")
                        } else {
                            val mp3 = File(
                                getApplication<Application>().cacheDir,
                                "tts_${System.currentTimeMillis()}_$index.mp3"
                            )
                            try {
                                synthesizeToMp3(content, mp3, wpm)
                                val duration = audioDurationMs(mp3)
                                val xmlText = ScoreXml.word(content, readGoal)
                                val uploader = oss ?: throw EtsException("OSS 未初始化")
                                jobMessage = "上传跟读：$content"
                                val audio = withContext(Dispatchers.IO) {
                                    uploader.upload(mp3.readBytes(), "audio", ".mp3")
                                }
                                val xml = withContext(Dispatchers.IO) {
                                    uploader.upload(xmlText.toByteArray(Charsets.UTF_8), "xml", ".xml")
                                }
                                useTime += maxOf(1, (duration / 1000).toInt())
                                detail.put(
                                    JSONObject()
                                        .put("word_id", question.opt("word_id") ?: JSONObject.NULL)
                                        .put("question_id", question.opt("id") ?: JSONObject.NULL)
                                        .put("score_rate", readScore / 100.0)
                                        .put(
                                            "score_detail",
                                            JSONObject()
                                                .put("choose", content)
                                                .put("score", readScore)
                                                .toString()
                                        )
                                        .put("audio_file_id_str", "")
                                        .put("audio_url", audio.url)
                                        .put("xml_file_id_str", "")
                                        .put("xml_url", xml.url)
                                        .put("client_time", now())
                                )
                            } finally {
                                mp3.delete()
                            }
                        }
                        done += 1
                    } catch (error: Exception) {
                        failed += 1
                        log("第 ${index + 1} 题失败：${error.message}", "error")
                    }
                    if (!dryRun) delay(120)
                }
                if (!dryRun && detail.length() > 0) {
                    val official = EtsClient.submitWord(
                        prefs.token,
                        item.id,
                        resourceId,
                        detail,
                        unitCode,
                        useTime,
                        randomHex16(),
                        prefs.parentId
                    )
                    log("已提交：${item.name} · 得分 ${official.optString("point")}", "info")
                } else if (dryRun) {
                    log("演练完成：${item.name}（未提交）")
                }
            } catch (error: Exception) {
                failed += 1
                log("${item.name} 失败：${error.message}", "error")
            }
        }
        progress = 100
        jobMessage = if (failed == 0) "任务完成" else "任务结束，$failed 个失败"
        log(
            "作业完成：成功 $done 题，失败 $failed 题，跳过 $skipped 题",
            if (failed > 0) "warn" else "info"
        )
        if (!dryRun && failed == 0) refresh(filter)
    }

    private fun optionLetters(raw: String): List<String> {
        if (raw.isEmpty()) return emptyList()
        return try {
            val items = JSONArray(raw)
            val result = mutableListOf<String>()
            for (index in 0 until items.length()) {
                val label = items.optJSONObject(index)?.optString("option_name").orEmpty()
                if (label.isNotEmpty()) result.add(label)
            }
            result
        } catch (error: Exception) {
            emptyList()
        }
    }

    private fun log(text: String, level: String = "info") {
        val time = SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(Date())
        logs.add(LogEntry(time, text, level))
        while (logs.size > 300) logs.removeAt(0)
    }

    private fun now(): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date())

    private fun randomHex16(): String {
        val hex = "0123456789ABCDEF"
        return (1..16).map { hex[Random.nextInt(hex.length)] }.joinToString("")
    }
}
