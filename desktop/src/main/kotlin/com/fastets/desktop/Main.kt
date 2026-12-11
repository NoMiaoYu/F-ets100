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

private val STATUS_LABELS = listOf("未完成", "已提交", "已完成", "全部")
private val STATUS_VALUES = listOf("1", "2", "3", "all")
private val DISPLAY_LABELS = listOf("跟随系统", "浅色", "深色")
private val DISPLAY_VALUES = listOf("system", "light", "dark")
private val KEY_COLORS = listOf(
    0xFF3478F6, 0xFF4F6BED, 0xFF9C27B0, 0xFFF44336, 0xFFFF9800,
    0xFF4FAF50, 0xFF009688, 0xFF607D8F, 0xFFFF9CA8
).map { it.toInt() }
private val TABS = listOf("作业", "账号", "设置", "日志")

data class Homework(
    val id: String,
    val name: String,
    val status: String,
    val groups: List<String>,
    val packCount: Int,
    val isWord: Boolean,
    val raw: JSONObject
)

fun main() = application {
    Window(
        onCloseRequest = ::exitApplication,
        title = "FastETS",
        state = rememberWindowState(width = 1180.dp, height = 820.dp)
    ) {
        App()
    }
}

@Composable
private fun App() {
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
    var progress by remember { mutableStateOf(0) }
    var jobMessage by remember { mutableStateOf("") }
    var toast by remember { mutableStateOf("") }
    var tab by remember { mutableIntStateOf(0) }
    var seq by remember { mutableIntStateOf(0) }
    val logs = remember { mutableStateListOf<String>() }

    fun log(text: String) {
        logs.add(text)
        while (logs.size > 300) logs.removeAt(0)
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
            val items = mutableListOf<Homework>()
            if (list != null) {
                for (index in 0 until list.length()) {
                    val item = list.optJSONObject(index) ?: continue
                    val raw = item.optJSONObject("raw") ?: JSONObject()
                    val contents = item.optJSONArray("contents")
                    val groups = mutableListOf<String>()
                    if (contents != null) {
                        for (i in 0 until contents.length()) {
                            val group = contents.optJSONObject(i)?.optString("group_name").orEmpty()
                            if (group.isNotEmpty() && !groups.contains(group)) groups.add(group)
                        }
                    }
                    items.add(
                        Homework(
                            id = item.optString("id"),
                            name = item.optString("name"),
                            status = item.optString("status"),
                            groups = groups,
                            packCount = contents?.length() ?: 0,
                            isWord = raw.optString("first_column_id") == "127" ||
                                raw.optString("set_type") == "6",
                            raw = raw
                        )
                    )
                }
            }
            homeworks = items
            selected = emptySet()
            log("拉取到 ${items.size} 个作业")
        }
    }

    LaunchedEffect(Unit) {
        val boot = api.call("boot")
        if (boot.optBoolean("ok")) {
            settings = boot.optJSONObject("settings") ?: JSONObject()
            logged = boot.optBoolean("logged_in")
            account = boot.optString("account")
            grade = boot.optString("grade")
            deviceCode = boot.optString("device_code")
            log("FastETS 已就绪")
            if (logged) refresh("all")
        } else {
            toast = boot.optString("message").ifEmpty { "本地服务未启动，请先运行 python app/run_api.py" }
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
                            jobMessage = event.optString("message")
                            progress = event.optInt("percent", progress)
                            if (jobMessage.isNotEmpty()) log(jobMessage)
                        }
                        "log" -> log(event.optString("message"))
                        "job" -> {
                            val job = event.optJSONObject("job") ?: JSONObject()
                            running = false
                            log("任务结束：${job.optString("status")}")
                            refresh(filter)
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
        Row(Modifier.fillMaxSize().background(appBackground())) {
            Column(
                Modifier
                    .width(200.dp)
                    .fillMaxHeight()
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
                if (toast.isNotEmpty()) {
                    AppText(toast, fontSize = 11.sp, color = appMuted())
                }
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
                                    val result = api.call("load_paper", item.raw)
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
                                for (item in homeworks.filter { selected.contains(it.id) }) {
                                    val paper = papers[item.id] ?: continue
                                    val result = api.call("inject_answers", paper, item.name)
                                    log(
                                        if (result.optBoolean("ok")) "已显示答案：${item.name}"
                                        else "显示失败：${result.optString("message")}"
                                    )
                                }
                            }
                        },
                        onStart = { dry ->
                            scope.launch {
                                val list = homeworks.filter { selected.contains(it.id) }.map { it.raw }
                                val result = api.call("start_complete", list, dry, false)
                                if (result.optBoolean("ok")) {
                                    running = true
                                    progress = 0
                                    jobMessage = if (dry) "演练中…" else "提交中…"
                                } else {
                                    toast = result.optString("message")
                                }
                            }
                        },
                        onStop = { scope.launch { api.call("stop_job") } }
                    )

                    1 -> AccountScreen(
                        logged = logged,
                        account = account,
                        grade = grade,
                        deviceCode = deviceCode,
                        onImport = { token ->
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
                        }
                    )

                    2 -> SettingsScreen(
                        settings = settings,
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
                        }
                    )

                    else -> LogsScreen(logs)
                }
            }
        }
    }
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
    onStop: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            AppLargeTitle(
                "作业",
                if (homeworks.isEmpty()) "登录后刷新" else "${homeworks.size} 个作业 · ${if (dryRun) "演练模式" else "真实提交"}"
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
                    AppButton("解析", onParse, primary = false, enabled = selected.isNotEmpty() && busy.isEmpty())
                    AppButton("显示答案", onInject, primary = false, enabled = selected.isNotEmpty())
                    AppButton(
                        if (dryRun) "开始演练" else "完成作业",
                        { onStart(dryRun) },
                        enabled = selected.isNotEmpty() && !running
                    )
                    AppButton("停止", onStop, primary = false, enabled = running)
                    AppButton("刷新", onRefresh, primary = false, enabled = busy.isEmpty())
                }
                if (running) {
                    Spacer(Modifier.height(10.dp))
                    AppProgress(progress)
                    Spacer(Modifier.height(6.dp))
                    AppText(jobMessage, fontSize = 12.sp, color = appMuted())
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
                    if (papers.containsKey(item.id)) AppTag("已解析", accent = true)
                }
            }
        }
    }
}

@Composable
private fun AccountScreen(
    logged: Boolean,
    account: String,
    grade: String,
    deviceCode: String,
    onImport: (String) -> Unit,
    onLogout: () -> Unit
) {
    var token by remember { mutableStateOf("") }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item { AppLargeTitle("账号", "Token 或手机号密码登录") }
        item {
            AppNotice(
                tone = if (logged) NoticeTone.Success else NoticeTone.Warning,
                title = if (logged) listOf(grade, account).filter { it.isNotEmpty() }.joinToString(" ")
                else "未登录",
                subtitle = if (logged) "已复用官方登录态" else "粘贴电脑端复制的 Token"
            )
        }
        if (logged) {
            item {
                AppCard {
                    AppButton("退出登录", onLogout, primary = false)
                }
            }
        }
        item {
            AppCard {
                AppText("Token 登录", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(10.dp))
                AppTextField(token, { token = it }, "Token", password = true)
                Spacer(Modifier.height(10.dp))
                AppButton("导入 Token", { onImport(token) })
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

@Composable
private fun SettingsScreen(settings: JSONObject, onSave: (JSONObject) -> Unit) {
    var theme by remember(settings) { mutableStateOf(settings.optString("theme", "miuix")) }
    var darkMode by remember(settings) { mutableStateOf(settings.optString("dark_mode", "system")) }
    var keyColor by remember(settings) { mutableStateOf(settings.optLong("key_color", 0xFF3478F6L).toInt()) }
    var dryRun by remember(settings) { mutableStateOf(settings.optBoolean("dry_run", true)) }
    var ratio by remember(settings) { mutableStateOf(settings.optDouble("target_score_ratio", 0.95).toFloat()) }
    var skip by remember(settings) { mutableStateOf(settings.optInt("skip_last_n", 0)) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item { AppLargeTitle("设置", "外观与提交行为") }
        item {
            AppCard {
                AppText("外观主题", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = appMuted())
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ThemeTile("Miuix", "白色大卡片", theme == "miuix", true, Modifier.weight(1f)) {
                        theme = "miuix"
                        onSave(JSONObject().put("theme", "miuix"))
                    }
                    ThemeTile("Material", "Material You", theme == "material", false, Modifier.weight(1f)) {
                        theme = "material"
                        onSave(JSONObject().put("theme", "material"))
                    }
                }
            }
        }
        item {
            AppCard {
                AppText("显示模式", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = appMuted())
                Spacer(Modifier.height(8.dp))
                AppTabRow(DISPLAY_LABELS, DISPLAY_VALUES.indexOf(darkMode).coerceAtLeast(0)) { index ->
                    darkMode = DISPLAY_VALUES[index]
                    onSave(JSONObject().put("dark_mode", darkMode))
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
                                    keyColor = color
                                    onSave(JSONObject().put("key_color", color.toLong()))
                                }
                        )
                    }
                }
            }
        }
        item {
            AppCard {
                AppSettingRow("演练模式", "只演练，不上传不提交") {
                    AppSwitch(dryRun) { dryRun = it }
                }
                AppDivider()
                AppText("目标得分比例 ${(ratio * 100).toInt()}%", fontSize = 13.sp)
                AppSlider(ratio, { ratio = it }, 0.5f..1f)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppText("跳过最后几题", fontSize = 14.sp, modifier = Modifier.weight(1f))
                    AppButton("-", { skip = (skip - 1).coerceAtLeast(0) }, primary = false)
                    AppText("$skip", modifier = Modifier.padding(horizontal = 12.dp))
                    AppButton("+", { skip = (skip + 1).coerceAtMost(5) }, primary = false)
                }
            }
        }
        item {
            AppCard {
                AppButton(
                    "保存设置",
                    {
                        onSave(
                            JSONObject()
                                .put("theme", theme)
                                .put("dark_mode", darkMode)
                                .put("key_color", keyColor.toLong())
                                .put("dry_run", dryRun)
                                .put("target_score_ratio", ratio.toDouble())
                                .put("skip_last_n", skip)
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                )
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
private fun LogsScreen(logs: List<String>) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        item { AppLargeTitle("运行日志", "最近的解析 / 登录 / 提交记录") }
        if (logs.isEmpty()) {
            item { AppText("暂无日志", color = appMuted()) }
        }
        items(logs) { line ->
            AppText(line, fontSize = 12.sp)
        }
    }
}
