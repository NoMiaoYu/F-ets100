package com.fastets.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File
import java.util.Base64
import javax.swing.JFileChooser
import javax.swing.SwingUtilities

private val STATUS_LABELS = listOf("未完成", "已提交", "已完成", "全部")
private val STATUS_VALUES = listOf("1", "2", "3", "all")
private val DISPLAY_LABELS = listOf("跟随系统", "浅色", "深色")
private val DISPLAY_VALUES = listOf("system", "light", "dark")
private val PROVIDER_LABELS = listOf("Edge TTS", "MiniMax", "OpenAI 兼容", "本地 XTTS")
private val PROVIDER_VALUES = listOf("edge", "minimax", "openai_compat", "local_xtts")
private val AUDIO_LABELS = listOf("正常 TTS", "噪音", "静音")
private val AUDIO_VALUES = listOf("tts", "noise", "silent")
private val SCORE_LABELS = listOf("目标比例", "估算")
private val SCORE_VALUES = listOf("target", "estimate")
private val PICK_LABELS = listOf("默认第一个", "随机", "手动选择")
private val PICK_VALUES = listOf("first", "random", "manual")
private val KEY_COLORS = listOf(
    0xFF3478F6, 0xFF4F6BED, 0xFF9C27B0, 0xFFF44336, 0xFFFF9800,
    0xFF4FAF50, 0xFF009688, 0xFF607D8F, 0xFFFF9CA8
).map { it.toInt() }
private val TABS = listOf("作业", "账号", "声音", "设置", "日志")

private data class ConfirmRequest(val title: String, val text: String, val onConfirm: () -> Unit)

fun main() = application {
    Window(
        onCloseRequest = ::exitApplication,
        title = "FastETS",
        state = rememberWindowState(width = 1240.dp, height = 860.dp)
    ) {
        App(onExit = { exitApplication() })
    }
}

private fun copyToClipboard(text: String) {
    runCatching {
        Toolkit.getDefaultToolkit().systemClipboard
            .setContents(StringSelection(text), null)
    }
}

private fun playAudio(base64: String, mime: String) {
    runCatching {
        val ext = if (mime.contains("wav")) "wav" else "mp3"
        val file = File.createTempFile("fastets-audio-", ".$ext")
        file.writeBytes(Base64.getDecoder().decode(base64))
        file.deleteOnExit()
        Desktop.getDesktop().open(file)
    }
}

private fun pickAudioFile(): File? {
    var chosen: File? = null
    SwingUtilities.invokeAndWait {
        val chooser = JFileChooser()
        if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
            chosen = chooser.selectedFile
        }
    }
    return chosen
}

private fun fileToBase64(file: File): String =
    Base64.getEncoder().encodeToString(file.readBytes())

@Composable
private fun App(onExit: () -> Unit) {
    val api = remember { Api() }
    val scope = rememberCoroutineScope()

    var settings by remember { mutableStateOf(JSONObject()) }
    var logged by remember { mutableStateOf(false) }
    var account by remember { mutableStateOf("") }
    var grade by remember { mutableStateOf("") }
    var deviceCode by remember { mutableStateOf("") }
    var homeworks by remember { mutableStateOf<List<Homework>>(emptyList()) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var papers by remember { mutableStateOf<Map<String, JSONObject>>(emptyMap()) }
    var filter by remember { mutableStateOf("all") }
    var busy by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }
    var jobMessage by remember { mutableStateOf("") }
    var toast by remember { mutableStateOf("") }
    var tab by remember { mutableIntStateOf(0) }
    var seq by remember { mutableIntStateOf(0) }
    var disclaimer by remember { mutableStateOf<Pair<String, String>?>(null) }
    var accountPicker by remember { mutableStateOf<List<AccountOption>?>(null) }
    var chooseRequest by remember { mutableStateOf<ChooseRequest?>(null) }
    var confirm by remember { mutableStateOf<ConfirmRequest?>(null) }
    var voices by remember { mutableStateOf<List<String>>(emptyList()) }
    var voiceStatus by remember { mutableStateOf("") }
    var environment by remember { mutableStateOf("") }
    var xtts by remember { mutableStateOf(JSONObject()) }
    val logs = remember { mutableStateListOf<String>() }

    fun log(text: String) {
        logs.add(text)
        while (logs.size > 400) logs.removeAt(0)
    }

    fun xttsAction(method: String) {
        scope.launch {
            val result = api.call(method)
            val message = result.optString("message")
            if (message.isNotEmpty()) {
                log("XTTS：" + message)
                if (!result.optBoolean("ok")) toast = message
            }
            xtts = api.call("xtts_status")
        }
    }

    fun refresh(value: String = filter) {
        if (!logged) {
            toast = "请先登录"
            return
        }
        filter = value
        scope.launch {
            busy = "homework"
            val result = api.call("list_homework", value)
            busy = ""
            if (!result.optBoolean("ok")) {
                toast = result.optString("message")
                log("拉取失败：${result.optString("message")}")
                return@launch
            }
            val list = result.optJSONObject("result")?.optJSONArray("homeworks")
            homeworks = parseHomeworks(list)
            selected = emptySet()
            log("拉取到 ${homeworks.size} 个作业")
        }
    }

    fun start(items: List<Homework>, dry: Boolean, redo: Boolean) {
        scope.launch {
            val payload = items.map { it.item }
            val result = api.call("start_complete", payload, dry, redo)
            if (result.optBoolean("ok")) {
                running = true
                progress = 0
                jobMessage = if (dry) "演练中…" else if (redo) "重做中…" else "提交中…"
                log("已开始 ${items.size} 个作业")
            } else {
                toast = result.optString("message")
            }
        }
    }

    LaunchedEffect(Unit) {
        val backendError = Backend.ensureRunning()
        if (backendError.isNotEmpty()) {
            toast = backendError
            log(backendError)
            return@LaunchedEffect
        }
        val boot = api.call("boot")
        if (!boot.optBoolean("ok")) {
            toast = boot.optString("message").ifEmpty { "本地服务未启动，请先运行 python app/run_api.py" }
            return@LaunchedEffect
        }
        settings = boot.optJSONObject("settings") ?: JSONObject()
        logged = boot.optBoolean("logged_in")
        account = boot.optString("account")
        grade = boot.optString("grade")
        deviceCode = boot.optString("device_code")
        if (boot.optBoolean("disclaimer_required")) {
            disclaimer = boot.optString("disclaimer_title") to boot.optString("disclaimer_text")
        }
        log("FastETS 已就绪")
        if (logged) refresh("all")
    }

    LaunchedEffect(tab) {
        if (tab != 2) return@LaunchedEffect
        while (true) {
            xtts = api.call("xtts_status")
            delay(1500)
        }
    }

    LaunchedEffect(running) {
        while (running) {
            val events = api.call("poll_events", seq)
            val list = events.optJSONArray("events")
            if (list != null) {
                for (index in 0 until list.length()) {
                    val event = list.optJSONObject(index) ?: continue
                    seq = maxOf(seq, event.optInt("seq"))
                    when (event.optString("type")) {
                        "progress" -> {
                            val message = event.optString("message")
                            if (message.isNotEmpty()) {
                                jobMessage = message
                                log(message)
                            }
                            if (event.has("percent")) progress = event.optInt("percent", progress)
                            if (event.optString("stage") == "choose") {
                                chooseRequest = parseChoose(event.optJSONObject("choose"))
                            }
                        }
                        "log" -> log(event.optString("message"))
                        "job" -> {
                            val job = event.optJSONObject("job") ?: JSONObject()
                            running = false
                            when (job.optString("status")) {
                                "succeeded" -> {
                                    progress = 100
                                    jobMessage = "任务完成"
                                    log("任务完成：${job.optString("title")}")
                                    val reports = job.optJSONObject("result")?.optJSONArray("reports")
                                    if (reports != null) {
                                        var done = 0
                                        var failed = 0
                                        for (i in 0 until reports.length()) {
                                            val report = reports.optJSONObject(i) ?: continue
                                            done += report.optInt("done")
                                            failed += report.optInt("failed")
                                            val official = report.optJSONObject("official")
                                            if (official != null && official.has("point")) {
                                                log(
                                                    "官方记账：得分 ${official.opt("point")} / 满分 ${official.opt("total_point")}"
                                                )
                                            }
                                            val error = report.optString("error")
                                            if (error.isNotEmpty()) log("失败：$error")
                                        }
                                        log("作业完成：成功 $done 题，失败 $failed 题")
                                    }
                                    refresh(filter)
                                }
                                "failed" -> {
                                    log("任务失败：${job.optString("error")}", )
                                    toast = job.optString("error")
                                }
                                else -> log("任务已取消")
                            }
                        }
                    }
                }
            }
            delay(700)
        }
    }

    val systemDark = isSystemInDarkTheme()
    val dark = when (settings.optString("dark_mode", "system")) {
        "dark" -> true
        "light" -> false
        else -> systemDark
    }
    val skin = if (settings.optString("theme") == "material") Skin.Material else Skin.Miuix
    val keyColor = settings.optLong("key_color", 0xFF3478F6L).toInt()

    FastetsTheme(skin, dark, keyColor) {
        Box(Modifier.fillMaxSize().background(appBackground())) {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.radialGradient(
                        colors = listOf(appPrimary().copy(alpha = 0.14f), Color.Transparent),
                        center = Offset(160f, 40f),
                        radius = 1400f
                    )
                )
            )
            Row(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .width(216.dp)
                    .fillMaxHeight()
                    .padding(16.dp)
                    .background(appSurface().copy(alpha = 0.72f), RoundedCornerShape(24.dp))
                    .border(1.dp, appMuted().copy(alpha = 0.14f), RoundedCornerShape(24.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AppText("FastETS", fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                AppText(
                    if (logged) listOf(grade, account).filter { it.isNotEmpty() }.joinToString(" ")
                    else "未登录",
                    fontSize = 12.sp,
                    color = appMuted()
                )
                Spacer(Modifier.height(8.dp))
                TABS.forEachIndexed { index, label ->
                    AppCard(
                        onClick = { tab = index },
                        selected = tab == index,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        AppText(label, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                }
                Spacer(Modifier.weight(1f))
                if (toast.isNotEmpty()) AppText(toast, fontSize = 11.sp, color = appMuted())
            }

            Box(Modifier.weight(1f).fillMaxHeight()) {
                when (tab) {
                    0 -> HomeworkScreen(
                        homeworks = homeworks,
                        selected = selected,
                        papers = papers,
                        filter = filter,
                        busy = busy,
                        running = running,
                        progress = progress,
                        jobMessage = jobMessage,
                        dryRun = settings.optBoolean("dry_run", true),
                        onFilter = { refresh(it) },
                        onToggle = { id ->
                            selected = if (selected.contains(id)) selected - id else selected + id
                        },
                        onRefresh = { refresh(filter) },
                        onParse = {
                            scope.launch {
                                busy = "parse"
                                val next = papers.toMutableMap()
                                for (item in homeworks.filter { selected.contains(it.id) }) {
                                    val result = api.call("load_paper", item.item)
                                    if (result.optBoolean("ok")) {
                                        result.optJSONObject("paper")?.let { next[item.id] = it }
                                        log("已解析：${item.name}")
                                    } else {
                                        log("解析失败：${result.optString("message")}")
                                    }
                                }
                                papers = next
                                busy = ""
                            }
                        },
                        onInject = {
                            scope.launch {
                                if (busy.isNotEmpty()) return@launch
                                busy = "inject"
                                val next = papers.toMutableMap()
                                var shown = 0
                                val failures = mutableListOf<String>()
                                for (item in homeworks.filter { selected.contains(it.id) }) {
                                    var paper = next[item.id]
                                    if (paper == null) {
                                        val loaded = api.call("load_paper", item.item)
                                        if (loaded.optBoolean("ok")) {
                                            paper = loaded.optJSONObject("paper")
                                            if (paper != null) {
                                                next[item.id] = paper
                                                log("已解析：${item.name}")
                                            }
                                        } else {
                                            val message = loaded.optString("message").ifEmpty { "解析失败" }
                                            log("显示失败：${item.name}：$message")
                                            failures.add("${item.name}：$message")
                                            continue
                                        }
                                    }
                                    if (paper == null) continue
                                    val result = api.call("inject_answers", paper, item.name)
                                    if (result.optBoolean("ok")) {
                                        shown += 1
                                        log("已注入答案到 E听说：${item.name}")
                                    } else {
                                        val message = result.optString("message").ifEmpty { "未检测到答题页面" }
                                        log("显示失败：${item.name}：$message")
                                        failures.add("${item.name}：$message")
                                    }
                                }
                                papers = next
                                busy = ""
                                toast = when {
                                    failures.isNotEmpty() -> failures.first()
                                    shown > 0 -> "已注入 $shown 个作业的答案"
                                    else -> "请先勾选作业"
                                }
                            }
                        },
                        onStart = { dry ->
                            val picked = homeworks.filter { selected.contains(it.id) }
                            if (picked.isEmpty()) {
                                toast = "请先勾选作业"
                            } else if (dry) {
                                start(picked, true, false)
                            } else {
                                confirm = ConfirmRequest(
                                    "确认真实提交？",
                                    "即将向 E听说 真实提交 ${picked.size} 个作业的成绩。建议先用演练模式验证流程。"
                                ) { start(picked, false, false) }
                            }
                        },
                        onRedo = { item ->
                            val dry = settings.optBoolean("dry_run", true)
                            if (dry) {
                                start(listOf(item), true, true)
                            } else {
                                confirm = ConfirmRequest(
                                    "确认重做并提交？",
                                    "即将重做「${item.name}」并真实提交成绩。"
                                ) { start(listOf(item), false, true) }
                            }
                        },
                        onStop = { scope.launch { api.call("stop_job") } },
                        onPlay = { text ->
                            scope.launch {
                                val result = api.call("test_tts", text)
                                if (result.optBoolean("ok")) {
                                    playAudio(result.optString("audio"), result.optString("mime", "audio/mpeg"))
                                } else {
                                    toast = result.optString("message")
                                }
                            }
                        }
                    )

                    1 -> AccountScreen(
                        logged = logged,
                        account = account,
                        grade = grade,
                        deviceCode = deviceCode,
                        settings = settings,
                        onLaunchClient = { path ->
                            scope.launch {
                                val result = api.call("launch_ets_client", path)
                                log(result.optString("message"))
                            }
                        },
                        onImportClient = { path ->
                            scope.launch {
                                val result = api.call("import_token_from_client", path)
                                if (result.optBoolean("ok")) {
                                    logged = true
                                    account = result.optString("account")
                                    grade = result.optString("grade")
                                    log("已读取客户端 Token")
                                    refresh("all")
                                } else {
                                    toast = result.optString("message")
                                }
                            }
                        },
                        onImportToken = { token ->
                            scope.launch {
                                val result = api.call("import_token", token)
                                if (result.optBoolean("ok")) {
                                    logged = true
                                    account = result.optString("account")
                                    grade = result.optString("grade")
                                    log("Token 已导入")
                                    refresh("all")
                                } else {
                                    toast = result.optString("message")
                                }
                            }
                        },
                        onLogin = { phone, password, remember ->
                            scope.launch {
                                val result = api.call("login", phone, password, remember)
                                if (!result.optBoolean("ok")) {
                                    toast = result.optString("message")
                                    return@launch
                                }
                                if (result.optBoolean("need_account")) {
                                    accountPicker = parseAccounts(result.optJSONArray("accounts"))
                                } else {
                                    logged = true
                                    account = result.optString("account")
                                    grade = result.optString("grade")
                                    log("登录成功")
                                    refresh("all")
                                }
                            }
                        },
                        onExport = {
                            scope.launch {
                                val result = api.call("export_token")
                                if (result.optBoolean("ok")) {
                                    copyToClipboard(result.optString("token"))
                                    toast = "Token 已复制"
                                } else {
                                    toast = result.optString("message")
                                }
                            }
                        },
                        onLogout = {
                            scope.launch {
                                api.call("logout")
                                logged = false
                                account = ""
                                grade = ""
                                homeworks = emptyList()
                                papers = emptyMap()
                                selected = emptySet()
                            }
                        },
                        onCredentialStatus = {
                            scope.launch {
                                val result = api.call("credential_status")
                                if (result.optBoolean("ok")) {
                                    val stored = result.optBoolean("stored")
                                    val backend = result.optString("backend")
                                    val note = result.optString("note")
                                    toast = if (stored) {
                                        "账号与密码保存在$backend"
                                    } else if (note.isNotEmpty()) {
                                        "账号与密码保存在$backend，但需要重新登录：$note"
                                    } else {
                                        "账号与密码保存在$backend（尚未保存密码）"
                                    }
                                }
                            }
                        }
                    )

                    2 -> VoiceScreen(
                        settings = settings,
                        voices = voices,
                        status = voiceStatus,
                        xtts = xtts,
                        onXttsAction = { method -> xttsAction(method) },
                        onSave = { next ->
                            scope.launch {
                                val result = api.call("save_settings", next)
                                if (result.optBoolean("ok")) {
                                    settings = result.optJSONObject("settings") ?: next
                                    voiceStatus = "声音设置已保存"
                                } else {
                                    toast = result.optString("message")
                                }
                            }
                        },
                        onImportSample = { kind ->
                            val file = pickAudioFile()
                            if (file == null) {
                                toast = "未选择文件"
                            } else if (file.length() < 1024) {
                                toast = "音频文件太小"
                            } else {
                                scope.launch {
                                    val result = api.call("save_recording", fileToBase64(file), kind)
                                    if (result.optBoolean("ok")) {
                                        val info = result.optJSONObject("info")
                                        voiceStatus = "已导入样本：${file.name} · ${info?.optString("format") ?: ""}"
                                        log(voiceStatus)
                                    } else {
                                        toast = result.optString("message")
                                    }
                                }
                            }
                        },
                        onClone = {
                            scope.launch {
                                val result = api.call("clone_voice")
                                if (result.optBoolean("ok")) {
                                    voiceStatus = "克隆任务已开始"
                                    log("克隆任务已开始")
                                } else {
                                    toast = result.optString("message")
                                }
                            }
                        },
                        onListVoices = {
                            scope.launch {
                                val result = api.call("list_voices")
                                if (result.optBoolean("ok")) {
                                    val array = result.optJSONArray("voices")
                                    val list = mutableListOf<String>()
                                    if (array != null) {
                                        for (i in 0 until array.length()) {
                                            val item = array.optJSONObject(i)
                                            list.add(
                                                item?.optString("name")
                                                    ?: array.optString(i)
                                            )
                                        }
                                    }
                                    voices = list
                                    log("已获取 ${list.size} 个音色")
                                } else {
                                    toast = result.optString("message")
                                }
                            }
                        },
                        onTest = {
                            scope.launch {
                                val result = api.call("test_tts", "")
                                if (result.optBoolean("ok")) {
                                    playAudio(result.optString("audio"), result.optString("mime", "audio/mpeg"))
                                    voiceStatus = "试听已播放"
                                } else {
                                    toast = result.optString("message")
                                }
                            }
                        }
                    )

                    3 -> SettingsScreen(
                        settings = settings,
                        environment = environment,
                        onSave = { next ->
                            scope.launch {
                                val result = api.call("save_settings", next)
                                if (result.optBoolean("ok")) {
                                    settings = result.optJSONObject("settings") ?: next
                                    log("设置已保存")
                                } else {
                                    toast = result.optString("message")
                                }
                            }
                        },
                        onCheckEnvironment = {
                            scope.launch {
                                val result = api.call("check_environment")
                                if (result.optBoolean("ok")) {
                                    environment = buildString {
                                        append("ffmpeg: ${result.optString("ffmpeg").ifEmpty { "未找到" }}\n")
                                        val speex = result.optJSONObject("speex")
                                        append("Speex: ${speex?.optString("message") ?: speex?.optString("method") ?: "未知"}\n")
                                        append("语音服务: ${result.optJSONObject("provider")?.optString("message") ?: "未知"}")
                                    }
                                } else {
                                    toast = result.optString("message")
                                }
                            }
                        }
                    )

                    else -> LogsScreen(logs) { logs.clear() }
                }
            }
        }

        disclaimer?.let { (title, text) ->
            AlertDialog(
                onDismissRequest = {},
                title = { Text(title.ifEmpty { "使用前必读 · 免责声明" }) },
                text = { Text(text) },
                confirmButton = {
                    TextButton(onClick = {
                        disclaimer = null
                        scope.launch { api.call("accept_disclaimer") }
                    }) { Text("同意并继续") }
                },
                dismissButton = {
                    TextButton(onClick = onExit) { Text("拒绝并退出") }
                }
            )
        }

        accountPicker?.let { accounts ->
            AccountPickerDialog(
                accounts = accounts,
                onChoose = { id ->
                    accountPicker = null
                    scope.launch {
                        val result = api.call("select_account", id)
                        if (result.optBoolean("ok")) {
                            logged = true
                            account = result.optString("account")
                            grade = result.optString("grade")
                            log("已选择账号")
                            refresh("all")
                        } else {
                            toast = result.optString("message")
                        }
                    }
                },
                onDismiss = { accountPicker = null }
            )
        }

        chooseRequest?.let { request ->
            AnswerPickerDialog(
                request = request,
                onChoose = { index ->
                    chooseRequest = null
                    scope.launch { api.call("choose_answer", request.key, index) }
                }
            )
        }

        confirm?.let { request ->
            AlertDialog(
                onDismissRequest = { confirm = null },
                title = { Text(request.title) },
                text = { Text(request.text) },
                confirmButton = {
                    TextButton(onClick = {
                        confirm = null
                        request.onConfirm()
                    }) { Text("确认") }
                },
                dismissButton = {
                    TextButton(onClick = { confirm = null }) { Text("取消") }
                }
            )
        }
        }
    }
}

@Composable
private fun AccountPickerDialog(
    accounts: List<AccountOption>,
    onChoose: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var selected by remember(accounts) { mutableStateOf(accounts.firstOrNull()?.id.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择要使用的账号") },
        text = {
            Column {
                accounts.forEach { account ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = selected == account.id, onClick = { selected = account.id })
                        Column {
                            Text(listOf(account.grade, account.name).filter { it.isNotEmpty() }.joinToString(" "))
                            Text(account.className, fontSize = 12.sp, color = appMuted())
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { if (selected.isNotEmpty()) onChoose(selected) }) { Text("使用这个账号") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun AnswerPickerDialog(request: ChooseRequest, onChoose: (Int) -> Unit) {
    var selected by remember(request) { mutableIntStateOf(0) }
    AlertDialog(
        onDismissRequest = { onChoose(0) },
        title = { Text("选择要朗读的示例答案") },
        text = {
            Column {
                AppText(request.label, fontSize = 12.sp, color = appMuted())
                request.options.forEachIndexed { index, option ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = selected == index, onClick = { selected = index })
                        Text("示例 ${index + 1}：$option", fontSize = 12.sp)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onChoose(selected) }) { Text("朗读这个") } },
        dismissButton = { TextButton(onClick = { onChoose(0) }) { Text("用第一个") } }
    )
}

@Composable
private fun HomeworkScreen(
    homeworks: List<Homework>,
    selected: Set<String>,
    papers: Map<String, JSONObject>,
    filter: String,
    busy: String,
    running: Boolean,
    progress: Int,
    jobMessage: String,
    dryRun: Boolean,
    onFilter: (String) -> Unit,
    onToggle: (String) -> Unit,
    onRefresh: () -> Unit,
    onParse: () -> Unit,
    onInject: () -> Unit,
    onStart: (Boolean) -> Unit,
    onRedo: (Homework) -> Unit,
    onStop: () -> Unit,
    onPlay: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            AppLargeTitle(
                "作业",
                if (homeworks.isEmpty()) "登录后刷新"
                else "${homeworks.size} 个作业 · ${if (dryRun) "演练模式" else "真实提交"}"
            )
        }
        item {
            AppCard(contentPadding = PaddingValues(12.dp)) {
                AppTabRow(STATUS_LABELS, STATUS_VALUES.indexOf(filter).coerceAtLeast(0)) {
                    onFilter(STATUS_VALUES[it])
                }
            }
        }
        item {
            AppCard {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppButton("解析选中作业", onParse, primary = false, enabled = selected.isNotEmpty() && busy.isEmpty())
                    AppButton("显示到 E听说", onInject, primary = false, enabled = selected.isNotEmpty() && busy.isEmpty() && !running)
                    AppButton(
                        if (dryRun) "开始演练" else "完成作业",
                        { onStart(dryRun) },
                        enabled = selected.isNotEmpty() && !running
                    )
                    AppButton("停止", onStop, primary = false, enabled = running)
                    AppButton("刷新", onRefresh, primary = false, enabled = busy.isEmpty())
                }
                Spacer(Modifier.height(8.dp))
                AppText("已选 ${selected.size} 个", fontSize = 12.sp, color = appMuted())
                if (running) {
                    Spacer(Modifier.height(10.dp))
                    AppProgress(progress)
                    Spacer(Modifier.height(6.dp))
                    AppText(jobMessage, fontSize = 12.sp, color = appMuted())
                }
            }
        }
        val parsed = homeworks.filter { papers.containsKey(it.id) }
        if (parsed.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    parsed.forEach { item ->
                        PaperCard(parsePaper(papers.getValue(item.id)), onPlay)
                    }
                }
            }
        }
        if (homeworks.isEmpty()) {
            item {
                AppCard {
                    AppText("当前筛选下没有作业。", fontWeight = FontWeight.Medium)
                    AppText("可以刷新，或切换到“全部”。", fontSize = 12.sp, color = appMuted())
                }
            }
        }
        items(homeworks, key = { it.id }) { item ->
            val active = selected.contains(item.id)
            AppCard(onClick = { onToggle(item.id) }, selected = active) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AppText(item.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.width(8.dp))
                            AppTag(
                                when (item.status) {
                                    "2" -> "已提交"
                                    "3" -> "已完成"
                                    else -> "未完成"
                                }
                            )
                            if (item.isWord) {
                                Spacer(Modifier.width(6.dp))
                                AppTag("同步词汇", accent = true)
                            }
                        }
                        AppText(
                            if (item.isWord) "同步词汇" else "${item.packCount} 个资源包",
                            fontSize = 12.sp,
                            color = appMuted()
                        )
                        if (item.groups.isNotEmpty()) {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                item.groups.take(5).forEach { AppTag(it) }
                            }
                        }
                    }
                    AppButton("重做", { onRedo(item) }, primary = false)
                }
            }
        }
    }
}

@Composable
private fun PaperCard(paper: Paper, onPlay: (String) -> Unit) {
    var expanded by remember(paper.id) { mutableStateOf(true) }
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                AppText(paper.name.ifEmpty { "作业预览" }, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                AppText("${paper.sections.size} 个大题", fontSize = 12.sp, color = appMuted())
            }
            AppButton(if (expanded) "收起" else "展开", { expanded = !expanded }, primary = false)
        }
        if (expanded) {
            paper.sections.forEach { section ->
                Spacer(Modifier.height(12.dp))
                AppDivider()
                Spacer(Modifier.height(10.dp))
                AppText(section.groupName, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                AppText(
                    "${section.structureType} · ${section.questions.size} 题",
                    fontSize = 11.sp,
                    color = appMuted()
                )
                section.questions.forEach { question ->
                    QuestionView(question, onPlay)
                }
            }
        }
    }
}

@Composable
private fun QuestionView(question: PaperQuestion, onPlay: (String) -> Unit) {
    Spacer(Modifier.height(10.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        AppText(
            "第 ${question.order} 题 · ${question.kind}",
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium
        )
        Spacer(Modifier.weight(1f))
        if (question.maxScore > 0) {
            AppText("满分 ${question.maxScore}", fontSize = 11.sp, color = appMuted())
        }
    }
    if (question.options.isNotEmpty()) {
        question.options.forEach { (label, text) ->
            val correct = label == question.correct
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .background(
                        if (correct) appPrimary().copy(alpha = 0.10f)
                        else appMuted().copy(alpha = 0.07f),
                        RoundedCornerShape(14.dp)
                    )
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppText(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(8.dp))
                AppText(text, fontSize = 13.sp, modifier = Modifier.weight(1f))
                if (correct) AppTag("正确答案", accent = true)
            }
        }
    } else if (question.recordPerSegment && question.sentences.isNotEmpty()) {
        question.sentences.forEachIndexed { index, sentence ->
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppText("${index + 1}. $sentence", fontSize = 13.sp, modifier = Modifier.weight(1f))
                AppButton("试听", { onPlay(sentence) }, primary = false)
            }
        }
    } else {
        val answer = question.answers.firstOrNull().orEmpty().ifEmpty { question.readText }
        if (question.candidates.size > 1) {
            AppText(
                "共 ${question.candidates.size} 份备选答案，默认读第 1 份。",
                fontSize = 11.sp,
                color = appMuted(),
                modifier = Modifier.padding(top = 4.dp)
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AppText(answer, fontSize = 14.sp, modifier = Modifier.weight(1f))
            if (answer.isNotEmpty()) AppButton("试听", { onPlay(answer) }, primary = false)
        }
    }
}

@Composable
private fun AccountScreen(
    logged: Boolean,
    account: String,
    grade: String,
    deviceCode: String,
    settings: JSONObject,
    onLaunchClient: (String) -> Unit,
    onImportClient: (String) -> Unit,
    onImportToken: (String) -> Unit,
    onLogin: (String, String, Boolean) -> Unit,
    onExport: () -> Unit,
    onLogout: () -> Unit,
    onCredentialStatus: () -> Unit
) {
    var etsPath by remember(settings) { mutableStateOf(settings.optString("ets_client_path")) }
    var token by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var rememberPassword by remember { mutableStateOf(true) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item { AppLargeTitle("账号", "客户端 Token、Token 导入或手机号密码") }
        item {
            AppNotice(
                tone = if (logged) NoticeTone.Success else NoticeTone.Warning,
                title = if (logged) listOf(grade, account).filter { it.isNotEmpty() }.joinToString(" ")
                else "未登录",
                subtitle = if (logged) "已复用官方登录态，Token 只保存在本机" else "推荐从官方客户端读取 Token，不需要密码"
            )
        }
        if (logged) {
            item {
                AppCard {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppButton("退出登录", onLogout, primary = false)
                        AppButton("复制 Token（手机用）", onExport)
                    }
                }
            }
        }
        item {
            AppCard {
                AppText("从官方客户端读取登录态（推荐）", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                AppText(
                    "在 E听说 里正常登录并进入首页，然后点“读取客户端 Token”。不会读取密码。",
                    fontSize = 12.sp,
                    color = appMuted()
                )
                Spacer(Modifier.height(10.dp))
                AppTextField(etsPath, { etsPath = it }, "ETSShell.exe 路径（留空自动查找）")
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppButton("启动 E听说", { onLaunchClient(etsPath) }, primary = false)
                    AppButton("读取客户端 Token", { onImportClient(etsPath) })
                }
            }
        }
        item {
            AppCard {
                AppText("Token 登录", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                AppText("从浏览器或官方客户端调试工具里复制的 Token。", fontSize = 12.sp, color = appMuted())
                Spacer(Modifier.height(10.dp))
                AppTextField(token, { token = it }, "Token", password = true)
                Spacer(Modifier.height(10.dp))
                AppButton("导入 Token", { onImportToken(token) })
            }
        }
        item {
            AppCard {
                AppText("手机号与密码", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                AppText("可能触发设备绑定，优先使用上面的 Token 方式。", fontSize = 12.sp, color = appMuted())
                Spacer(Modifier.height(10.dp))
                AppTextField(phone, { phone = it }, "手机号", keyboardType = KeyboardType.Phone)
                Spacer(Modifier.height(8.dp))
                AppTextField(password, { password = it }, "密码", password = true)
                Spacer(Modifier.height(8.dp))
                AppSettingRow("记住密码（系统凭据库）") {
                    AppSwitch(rememberPassword) { rememberPassword = it }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppButton("登录", { onLogin(phone, password, rememberPassword) })
                    AppButton("凭据状态", onCredentialStatus, primary = false)
                }
            }
        }
        item {
            AppCard {
                AppText("机器码", fontSize = 13.sp, color = appMuted())
                AppText(deviceCode.ifEmpty { "（登录后生成）" }, fontSize = 12.sp)
            }
        }
    }
}

private fun xttsSummary(xtts: JSONObject): String {
    if (xtts.length() == 0) return "正在读取状态…"
    val dependency = xtts.optJSONObject("dependency") ?: JSONObject()
    val torch = xtts.optJSONObject("torch") ?: JSONObject()
    val bytes = xtts.optLong("model_bytes")
    val lines = mutableListOf<String>()
    val present = xtts.optBoolean("dependency_present")
    lines += if (dependency.optBoolean("installed")) {
        "依赖：已安装 " + dependency.optString("version")
    } else if (present) {
        "依赖：已安装但导入失败（点「重新安装依赖」）"
    } else {
        "依赖：未安装（点「安装依赖」，需要系统 Python 3.9–3.13）"
    }
    if (!dependency.optBoolean("installed") && present) {
        val reason = dependency.optString("message")
        if (reason.isNotEmpty()) lines += "原因：" + reason.take(140)
    }
    lines += if (xtts.optBoolean("model_present")) {
        "模型：已下载 " + "%.2f".format(bytes / 1073741824.0) + " GB"
    } else {
        "模型：未下载" + if (bytes > 0) "（已下载 " + (bytes / 1048576) + " MB）" else ""
    }
    lines += if (torch.optBoolean("cuda")) {
        "设备：GPU（" + torch.optString("gpu") + "）"
    } else {
        "设备：CPU"
    }
    lines += when {
        xtts.optString("busy") == "downloading" ->
            "状态：下载中 " + (xtts.optDouble("progress") * 100).toInt() + "%"
        xtts.optString("busy") == "installing" -> "状态：正在安装依赖（下载量较大，请等待）"
        xtts.optString("busy") == "loading" -> "状态：正在加载模型…"
        xtts.optBoolean("loaded") -> "状态：运行中（" + xtts.optString("device") + "）"
        else -> "状态：未加载"
    }
    val error = xtts.optString("error")
    if (error.isNotEmpty()) lines += "错误：" + error
    val message = xtts.optString("message")
    if (message.isNotEmpty()) lines += message
    return lines.joinToString("\n")
}

@Composable
private fun VoiceScreen(
    settings: JSONObject,
    voices: List<String>,
    status: String,
    xtts: JSONObject,
    onXttsAction: (String) -> Unit,
    onSave: (JSONObject) -> Unit,
    onImportSample: (String) -> Unit,
    onClone: () -> Unit,
    onListVoices: () -> Unit,
    onTest: () -> Unit
) {
    var form by remember(settings) { mutableStateOf(JSONObject(settings.toString())) }
    var confirmDelete by remember { mutableStateOf(false) }
    val provider = form.optString("tts_provider", "edge")

    fun update(key: String, value: Any) {
        form = JSONObject(form.toString()).put(key, value)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item { AppLargeTitle("声音", "语音服务、音色与克隆") }
        item {
            AppCard {
                AppText("语音服务", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                AppTabRow(PROVIDER_LABELS, PROVIDER_VALUES.indexOf(provider).coerceAtLeast(0)) {
                    update("tts_provider", PROVIDER_VALUES[it])
                }
                Spacer(Modifier.height(12.dp))
                if (provider == "edge") {
                    AppTextField(form.optString("edge_voice"), { update("edge_voice", it) }, "Edge 音色")
                } else if (provider == "minimax") {
                    AppTextField(form.optString("minimax_api_key"), { update("minimax_api_key", it) }, "MiniMax API Key", password = true)
                    Spacer(Modifier.height(8.dp))
                    AppTextField(form.optString("minimax_model"), { update("minimax_model", it) }, "MiniMax 模型")
                    Spacer(Modifier.height(8.dp))
                    AppTextField(form.optString("minimax_base_url"), { update("minimax_base_url", it) }, "MiniMax 地址")
                    Spacer(Modifier.height(8.dp))
                    AppTextField(form.optString("minimax_voice_id"), { update("minimax_voice_id", it) }, "MiniMax 音色 ID")
                } else if (provider == "local_xtts") {
                    AppText(
                        "免费本地克隆：先在下面导入中/英文样本，再到「本地 XTTS 模型」安装依赖并下载模型。",
                        fontSize = 12.sp,
                        color = appMuted()
                    )
                } else {
                    AppTextField(form.optString("openai_base_url"), { update("openai_base_url", it) }, "OpenAI 兼容地址")
                    Spacer(Modifier.height(8.dp))
                    AppTextField(form.optString("openai_api_key"), { update("openai_api_key", it) }, "API Key", password = true)
                    Spacer(Modifier.height(8.dp))
                    AppTextField(form.optString("openai_model"), { update("openai_model", it) }, "模型")
                    Spacer(Modifier.height(8.dp))
                    AppTextField(form.optString("openai_voice"), { update("openai_voice", it) }, "音色")
                }
                Spacer(Modifier.height(12.dp))
                AppText("语速 ${"%.2f".format(form.optDouble("tts_speed", 1.0))}×", fontSize = 13.sp)
                AppSlider(form.optDouble("tts_speed", 1.0).toFloat(), { update("tts_speed", it.toDouble()) }, 0.5f..2f)
                AppText("音调 ${form.optInt("tts_pitch", 0)}", fontSize = 13.sp)
                AppSlider(form.optInt("tts_pitch", 0).toFloat(), { update("tts_pitch", it.toInt()) }, -20f..20f)
                Spacer(Modifier.height(8.dp))
                AppTextField(form.optString("default_voice"), { update("default_voice", it) }, "默认音色")
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppButton("保存", { onSave(form) })
                    AppButton("试听", onTest, primary = false)
                }
                if (status.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    AppText(status, fontSize = 12.sp, color = appMuted())
                }
            }
        }
        item {
            AppCard {
                AppText("音色列表", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                AppButton("获取音色", onListVoices, primary = false)
                if (voices.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    voices.take(20).forEach { voice ->
                        AppText(voice, fontSize = 12.sp, color = appMuted())
                    }
                }
            }
        }
        item {
            AppCard {
                AppText("声音克隆", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                AppText("克隆会调用云端服务；请只克隆本人或已获授权的声音。", fontSize = 12.sp, color = appMuted())
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppButton("导入中文样本", { onImportSample("zh") }, primary = false)
                    AppButton("导入英文样本", { onImportSample("en") }, primary = false)
                    AppButton("开始克隆", onClone, enabled = provider == "minimax")
                }
            }
        }
        item {
            AppCard {
                AppText("本地 XTTS 模型（免费克隆）", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                AppText(
                    "模型不随安装包分发（约 1.8 GB）。默认用 GPU 推理，GPU 不可用或失败时自动回退 CPU。",
                    fontSize = 12.sp,
                    color = appMuted()
                )
                Spacer(Modifier.height(10.dp))
                AppText(xttsSummary(xtts), fontSize = 12.sp)
                val busyKind = xtts.optString("busy")
                val busy = busyKind.isNotEmpty()
                val dependencyReady = xtts.optJSONObject("dependency")?.optBoolean("installed") == true
                val dependencyPresent = xtts.optBoolean("dependency_present")
                val modelReady = xtts.optBoolean("model_present")
                val loaded = xtts.optBoolean("loaded")
                if (busy) {
                    Spacer(Modifier.height(10.dp))
                    if (busyKind == "downloading") {
                        val progress = xtts.optDouble("progress", 0.0).toFloat().coerceIn(0f, 1f)
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    val tail = xtts.optJSONArray("install_tail")
                    if (tail != null && tail.length() > 0) {
                        Spacer(Modifier.height(4.dp))
                        AppText(tail.optString(tail.length() - 1), fontSize = 11.sp, color = appMuted(), maxLines = 1)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppButton(
                        if (dependencyPresent && !dependencyReady) "重新安装依赖" else "安装依赖",
                        { onXttsAction("xtts_install") },
                        primary = false,
                        enabled = !dependencyReady && !busy
                    )
                    AppButton(
                        "下载模型",
                        { onXttsAction("xtts_download") },
                        primary = false,
                        enabled = dependencyReady && !modelReady && !busy
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppButton(
                        "启动",
                        { onXttsAction("xtts_start") },
                        primary = false,
                        enabled = modelReady && !loaded && !busy
                    )
                    AppButton("停止", { onXttsAction("xtts_stop") }, primary = false, enabled = loaded)
                    AppButton(
                        if (confirmDelete) "再点一次确认删除" else "删除模型",
                        {
                            if (confirmDelete) {
                                confirmDelete = false
                                onXttsAction("xtts_delete")
                            } else {
                                confirmDelete = true
                            }
                        },
                        primary = false,
                        enabled = modelReady && !busy
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsScreen(
    settings: JSONObject,
    environment: String,
    onSave: (JSONObject) -> Unit,
    onCheckEnvironment: () -> Unit
) {
    var form by remember(settings) { mutableStateOf(JSONObject(settings.toString())) }
    val theme = form.optString("theme", "miuix")
    val darkMode = form.optString("dark_mode", "system")
    val keyColor = form.optLong("key_color", 0xFF3478F6L).toInt()

    fun update(key: String, value: Any) {
        form = JSONObject(form.toString()).put(key, value)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item { AppLargeTitle("设置", "外观、提交与运行") }
        item {
            AppCard {
                AppText("外观主题", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = appMuted())
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ThemeTile("Miuix", "白色大卡片", theme == "miuix", true, Modifier.weight(1f)) {
                        update("theme", "miuix")
                        onSave(JSONObject(form.toString()).put("theme", "miuix"))
                    }
                    ThemeTile("Material", "Material You", theme == "material", false, Modifier.weight(1f)) {
                        update("theme", "material")
                        onSave(JSONObject(form.toString()).put("theme", "material"))
                    }
                }
                Spacer(Modifier.height(16.dp))
                AppText("显示模式", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = appMuted())
                Spacer(Modifier.height(8.dp))
                AppTabRow(DISPLAY_LABELS, DISPLAY_VALUES.indexOf(darkMode).coerceAtLeast(0)) { index ->
                    update("dark_mode", DISPLAY_VALUES[index])
                    onSave(JSONObject(form.toString()).put("dark_mode", DISPLAY_VALUES[index]))
                }
                Spacer(Modifier.height(16.dp))
                AppText("主题色", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = appMuted())
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    KEY_COLORS.forEach { color ->
                        Box(
                            Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color(color))
                                .border(
                                    width = if (keyColor == color) 3.dp else 1.dp,
                                    color = if (keyColor == color) appOnSurface()
                                    else appMuted().copy(alpha = 0.35f),
                                    shape = CircleShape
                                )
                                .clickable {
                                    update("key_color", color.toLong())
                                    onSave(JSONObject(form.toString()).put("key_color", color.toLong()))
                                }
                        )
                    }
                }
            }
        }
        item {
            AppCard {
                AppText("提交与控分", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = appMuted())
                AppSettingRow("演练模式", "只生成音频，不上传不提交") {
                    AppSwitch(form.optBoolean("dry_run", true)) { update("dry_run", it) }
                }
                AppDivider()
                AppText("提交音频", fontSize = 13.sp)
                AppTabRow(
                    AUDIO_LABELS,
                    AUDIO_VALUES.indexOf(form.optString("submit_audio_mode", "tts"))
                        .coerceAtLeast(0)
                ) {
                    update("submit_audio_mode", AUDIO_VALUES[it])
                }
                Spacer(Modifier.height(8.dp))
                AppText("评分模式", fontSize = 13.sp)
                AppTabRow(SCORE_LABELS, SCORE_VALUES.indexOf(form.optString("score_mode", "target")).coerceAtLeast(0)) {
                    update("score_mode", SCORE_VALUES[it])
                }
                Spacer(Modifier.height(8.dp))
                AppText("答案选择", fontSize = 13.sp)
                AppTabRow(PICK_LABELS, PICK_VALUES.indexOf(form.optString("answer_pick_mode", "first")).coerceAtLeast(0)) {
                    update("answer_pick_mode", PICK_VALUES[it])
                }
                Spacer(Modifier.height(8.dp))
                AppText("目标得分比例 ${(form.optDouble("target_score_ratio", 0.95) * 100).toInt()}%", fontSize = 13.sp)
                AppSlider(
                    form.optDouble("target_score_ratio", 0.95).toFloat(),
                    { update("target_score_ratio", it.toDouble()) },
                    0.5f..1f
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppText("跳过最后几题", fontSize = 14.sp, modifier = Modifier.weight(1f))
                    AppButton("-", { update("skip_last_n", (form.optInt("skip_last_n") - 1).coerceAtLeast(0)) }, primary = false)
                    AppText("${form.optInt("skip_last_n")}", modifier = Modifier.padding(horizontal = 12.dp))
                    AppButton("+", { update("skip_last_n", (form.optInt("skip_last_n") + 1).coerceAtMost(5)) }, primary = false)
                }
                AppSettingRow("自动开始第一个未完成作业") {
                    AppSwitch(form.optBoolean("auto_start", false)) { update("auto_start", it) }
                }
            }
        }
        item {
            AppCard {
                AppText("节奏与防风控", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = appMuted())
                AppSettingRow("启用拟人节奏") {
                    AppSwitch(form.optBoolean("pace_enabled", true)) { update("pace_enabled", it) }
                }
                AppText("请求间隔 ${form.optInt("request_delay_ms", 400)} ms", fontSize = 13.sp)
                AppSlider(form.optInt("request_delay_ms", 400).toFloat(), { update("request_delay_ms", it.toInt()) }, 0f..2000f)
                AppText("间隔抖动 ${(form.optDouble("request_jitter_ratio", 0.4) * 100).toInt()}%", fontSize = 13.sp)
                AppSlider(
                    form.optDouble("request_jitter_ratio", 0.4).toFloat(),
                    { update("request_jitter_ratio", it.toDouble()) },
                    0f..1f
                )
                AppText("朗读速度 ${form.optInt("reading_wpm", 150)} wpm", fontSize = 13.sp)
                AppSlider(form.optInt("reading_wpm", 150).toFloat(), { update("reading_wpm", it.toInt()) }, 80f..220f)
                AppText("大题间停顿 ${form.optInt("section_pause_ms", 1500)} ms", fontSize = 13.sp)
                AppSlider(
                    form.optInt("section_pause_ms", 1500).toFloat(),
                    { update("section_pause_ms", it.toInt()) },
                    0f..5000f
                )
            }
        }
        item {
            AppCard {
                AppText("运行时", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = appMuted())
                Spacer(Modifier.height(8.dp))
                AppTextField(form.optString("ffmpeg_path"), { update("ffmpeg_path", it) }, "ffmpeg 路径（留空自动查找）")
                Spacer(Modifier.height(8.dp))
                AppTextField(form.optString("ets_client_path"), { update("ets_client_path", it) }, "ETSShell.exe 路径（留空自动查找）")
                AppSettingRow("保留音频缓存") {
                    AppSwitch(form.optBoolean("keep_audio_cache", false)) { update("keep_audio_cache", it) }
                }
                AppSettingRow("跳过 SSL 校验", "仅在证书异常时开启") {
                    AppSwitch(form.optBoolean("skip_ssl_verify", false)) { update("skip_ssl_verify", it) }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppButton("保存设置", { onSave(form) })
                    AppButton("检查环境", onCheckEnvironment, primary = false)
                }
                if (environment.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    AppText(environment, fontSize = 12.sp, color = appMuted())
                }
            }
        }
    }
}

@Composable
private fun ThemeTile(
    title: String,
    desc: String,
    selected: Boolean,
    miuix: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    AppCard(modifier = modifier, onClick = onClick, selected = selected, contentPadding = PaddingValues(12.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(56.dp)
                .background(if (miuix) Color(0xFFF2F2F7) else Color(0xFFF2F0FA), RoundedCornerShape(14.dp))
                .padding(10.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.fillMaxWidth().height(12.dp).background(Color.White, RoundedCornerShape(6.dp)))
                Box(
                    Modifier
                        .fillMaxWidth(0.6f)
                        .height(12.dp)
                        .background(
                            if (miuix) Color(0xFF3478F6) else Color(0xFF4F6BED),
                            RoundedCornerShape(6.dp)
                        )
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        AppText(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        AppText(desc, fontSize = 11.sp, color = appMuted())
    }
}

@Composable
private fun LogsScreen(logs: List<String>, onClear: () -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppLargeTitle("运行日志", "最近的解析 / 登录 / 提交记录", modifier = Modifier.weight(1f))
                AppButton("清空", onClear, primary = false)
            }
        }
        if (logs.isEmpty()) {
            item { AppText("暂无日志", color = appMuted()) }
        }
        items(logs) { line -> AppText(line, fontSize = 12.sp) }
    }
}
