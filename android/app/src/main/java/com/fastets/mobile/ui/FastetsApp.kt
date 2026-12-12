package com.fastets.mobile.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.List
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.fastets.mobile.AccountOption
import com.fastets.mobile.FastetsViewModel
import com.fastets.mobile.HomeworkItem
import com.fastets.mobile.LogEntry
import com.fastets.mobile.Skin
import org.json.JSONArray
import org.json.JSONObject

private val NAV_ITEMS = listOf(
    NavItem("作业", Icons.Rounded.MenuBook),
    NavItem("账号", Icons.Rounded.Person),
    NavItem("设置", Icons.Rounded.Palette),
    NavItem("日志", Icons.Rounded.List)
)
private val STATUS_LABELS = listOf("未完成", "已提交", "已完成", "全部")
private val STATUS_VALUES = listOf("1", "2", "3", "all")
private val DISPLAY_LABELS = listOf("跟随系统", "浅色", "深色")
private val AUDIO_LABELS = listOf("正常 TTS", "噪音", "静音")
private val AUDIO_VALUES = listOf("tts", "noise", "silent")
private val DISPLAY_VALUES = listOf("system", "light", "dark")
private val KEY_COLORS = listOf(
    0xFF3478F6, 0xFF4F6BED, 0xFF9C27B0, 0xFFF44336, 0xFFFF9800,
    0xFF4FAF50, 0xFF009688, 0xFF607D8F, 0xFFFF9CA8
).map { it.toInt() }

@Composable
fun FastetsApp(vm: FastetsViewModel) {
    val settings = vm.settings
    val systemDark = isSystemInDarkTheme()
    val dark = when (settings.optString("dark_mode", "system")) {
        "dark" -> true
        "light" -> false
        else -> systemDark
    }
    val keyColor = settings.optLong("key_color", 0xFF3478F6L).toInt()
    val view = LocalView.current
    val context = LocalContext.current

    LaunchedEffect(dark) {
        val activity = context.findActivity() ?: return@LaunchedEffect
        WindowCompat.getInsetsController(activity.window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }

    FastetsTheme(vm.skin, dark, keyColor) {
        var tab by rememberSaveable { mutableIntStateOf(0) }
        val snackbar = remember { SnackbarHostState() }

        LaunchedEffect(vm.toast) {
            val message = vm.toast
            if (message.isNotEmpty()) {
                snackbar.showSnackbar(message)
                vm.clearToast()
            }
        }

        Box(Modifier.fillMaxSize().background(appBackground())) {
            AppScaffold(
                bottomBar = { AppNavigationBar(NAV_ITEMS, tab) { tab = it } }
            ) { padding ->
                Box(Modifier.fillMaxSize().padding(padding)) {
                    when (tab) {
                        0 -> HomeworkScreen(vm, onOpenAccount = { tab = 1 })
                        1 -> AccountScreen(vm)
                        2 -> SettingsScreen(vm)
                        else -> LogsScreen(vm)
                    }
                    SnackbarHost(
                        snackbar,
                        Modifier.align(Alignment.BottomCenter).padding(16.dp)
                    )
                }
            }
        }

        vm.accountPicker?.let { accounts ->
            AccountPickerDialog(accounts, vm::chooseAccount, vm::dismissAccountPicker)
        }
    }
}

/* --------------------------------------------------------------- homework */

@Composable
private fun HomeworkScreen(vm: FastetsViewModel, onOpenAccount: () -> Unit) {
    var confirmStart by remember { mutableStateOf(false) }
    val dryRun = vm.settings.optBoolean("dry_run", true)
    val previews = vm.homeworks
        .filter { vm.selected.contains(it.id) }
        .mapNotNull { vm.papers[it.id] }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            AppLargeTitle(
                "作业",
                if (vm.loggedIn) {
                    "${listOf(vm.grade, vm.account).filter { it.isNotEmpty() }.joinToString(" ")} · ${if (dryRun) "演练模式" else "真实提交"}"
                } else {
                    "连接 E 听说 后开始"
                }
            )
        }
        item {
            val tone = when {
                !vm.loggedIn -> NoticeTone.Warning
                vm.homeworks.isEmpty() -> NoticeTone.Info
                else -> NoticeTone.Success
            }
            AppNotice(
                tone = tone,
                title = when {
                    !vm.loggedIn -> "未登录"
                    vm.homeworks.isEmpty() -> "已登录，等待作业"
                    else -> "已连接 · ${vm.homeworks.size} 个作业"
                },
                subtitle = when {
                    !vm.loggedIn -> "去账号页用 Token 或手机号登录"
                    dryRun -> "当前为演练模式，不会真实提交"
                    else -> "真实提交模式，提交前会再次确认"
                },
                icon = if (vm.loggedIn) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                onClick = if (vm.loggedIn) null else onOpenAccount
            )
        }
        item {
            AppCard(contentPadding = PaddingValues(12.dp)) {
                AppTabRow(
                    STATUS_LABELS,
                    STATUS_VALUES.indexOf(vm.filter).coerceAtLeast(0)
                ) { vm.chooseFilter(STATUS_VALUES[it]) }
            }
        }
        item {
            ActionCard(vm, dryRun = dryRun, onNeedConfirm = { confirmStart = true })
        }
        if (previews.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    previews.forEach { paper -> PaperCard(paper) }
                }
            }
        }
        if (vm.homeworks.isEmpty()) {
            item {
                AppCard {
                    AppText("当前筛选下没有作业。", fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(4.dp))
                    AppText("可以刷新，或切换到“全部”。", fontSize = 12.sp, color = appMuted())
                }
            }
        }
        items(vm.homeworks, key = { it.id }) { item ->
            HomeworkCard(vm, item)
        }
    }

    if (confirmStart) {
        AlertDialog(
            onDismissRequest = { confirmStart = false },
            title = { Text("确认真实提交？") },
            text = { Text("即将向 E 听说 真实提交所选作业的成绩。建议先开启演练模式验证流程。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmStart = false
                    vm.startComplete(false)
                }) { Text("确认提交") }
            },
            dismissButton = {
                TextButton(onClick = { confirmStart = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun ActionCard(vm: FastetsViewModel, dryRun: Boolean, onNeedConfirm: () -> Unit) {
    AppCard {
        AppText("快捷操作", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            AppButton(
                "解析",
                { vm.parseSelected() },
                primary = false,
                enabled = vm.busy.isEmpty() && !vm.running,
                icon = Icons.Rounded.Visibility,
                modifier = Modifier.weight(1f)
            )
            AppButton(
                "显示答案",
                { vm.injectSelected() },
                primary = false,
                enabled = vm.busy.isEmpty() && !vm.running,
                icon = Icons.Rounded.MenuBook,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(9.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            AppButton(
                if (dryRun) "开始演练" else "完成作业",
                {
                    if (dryRun) vm.startComplete(true) else onNeedConfirm()
                },
                enabled = !vm.running && vm.selected.isNotEmpty(),
                icon = Icons.Rounded.PlayArrow,
                modifier = Modifier.weight(1.3f)
            )
            AppButton(
                "停止",
                { vm.stop() },
                primary = false,
                enabled = vm.running,
                icon = Icons.Rounded.Stop,
                modifier = Modifier.weight(1f)
            )
            AppButton(
                "刷新",
                { vm.refresh() },
                primary = false,
                enabled = vm.busy.isEmpty(),
                icon = Icons.Rounded.Refresh,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(10.dp))
        AppText(
            "已选 ${vm.selected.size} 个 · ${if (dryRun) "演练" else "真实提交"}",
            fontSize = 12.sp,
            color = appMuted()
        )
        if (vm.running) {
            Spacer(Modifier.height(10.dp))
            AppProgress(vm.progress)
            Spacer(Modifier.height(6.dp))
            AppText(vm.jobMessage, fontSize = 12.sp, color = appMuted())
        }
        Spacer(Modifier.height(6.dp))
        AppText(
            "手机端与电脑端功能一致：词汇、口语全题型都可解析与提交（本地 XTTS 部署除外）。",
            fontSize = 11.sp,
            color = appMuted()
        )
    }
}

@Composable
private fun HomeworkCard(vm: FastetsViewModel, item: HomeworkItem) {
    val active = vm.selected.contains(item.id)
    val groups = remember(item.id) {
        val array = item.contents
        val result = mutableListOf<String>()
        for (index in 0 until array.length()) {
            val name = array.optJSONObject(index)?.optString("group_name").orEmpty()
            if (name.isNotEmpty() && !result.contains(name)) result.add(name)
        }
        result
    }
    val status = when (item.status) {
        "2" -> "已提交"
        "3" -> "已完成"
        else -> "未完成"
    }
    AppCard(
        onClick = { vm.toggleSelect(item.id) },
        selected = active,
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AppIconBadge(Icons.Rounded.MenuBook, appPrimary())
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppText(
                        item.name,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(Modifier.width(8.dp))
                    AppTag(status)
                }
                AppText(
                    if (item.isWord) "同步词汇" else "${item.contents.length()} 个资源包",
                    fontSize = 12.sp,
                    color = appMuted()
                )
                if (groups.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        groups.take(4).forEach { AppTag(it) }
                    }
                }
            }
            Spacer(Modifier.width(10.dp))
            Icon(
                if (active) Icons.Rounded.CheckCircle else Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = if (active) appPrimary() else appMuted(),
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun PaperCard(paper: JSONObject) {
    var expanded by remember(paper.optString("id")) { mutableStateOf(true) }
    val sections = paper.optJSONArray("sections") ?: JSONArray()
    AppCard {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            AppIconBadge(Icons.Rounded.MenuBook, appPrimary(), 38.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                AppText(
                    paper.optString("name").ifEmpty { "作业预览" },
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                AppText("${sections.length()} 个大题", fontSize = 12.sp, color = appMuted())
            }
            AppButton(
                if (expanded) "收起" else "展开",
                { expanded = !expanded },
                primary = false
            )
        }
        if (expanded) {
            for (sectionIndex in 0 until sections.length()) {
                val section = sections.optJSONObject(sectionIndex) ?: continue
                Spacer(Modifier.height(12.dp))
                AppDivider()
                Spacer(Modifier.height(10.dp))
                AppText(
                    section.optString("group_name").ifEmpty { "大题 ${sectionIndex + 1}" },
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                AppText(
                    "${section.optString("structure_type")} · ${section.optJSONArray("questions")?.length() ?: 0} 题",
                    fontSize = 11.sp,
                    color = appMuted()
                )
                val questions = section.optJSONArray("questions") ?: continue
                for (questionIndex in 0 until questions.length()) {
                    val question = questions.optJSONObject(questionIndex) ?: continue
                    QuestionView(question)
                }
            }
        }
    }
}

@Composable
private fun QuestionView(question: JSONObject) {
    val options = question.optJSONArray("options")
    val correct = question.optString("correct_answer")
    Spacer(Modifier.height(10.dp))
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        AppText(
            "第 ${question.optInt("order")} 题 · ${question.optString("kind")}",
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium
        )
        Spacer(Modifier.weight(1f))
        val score = question.optInt("max_score", 0)
        if (score > 0) {
            AppText("满分 $score", fontSize = 11.sp, color = appMuted())
        }
    }
    if (options != null && options.length() > 0) {
        for (index in 0 until options.length()) {
            val option = options.optJSONObject(index) ?: continue
            val label = option.optString("label")
            val isCorrect = label == correct
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .background(
                        if (isCorrect) appPrimary().copy(alpha = 0.10f)
                        else appMuted().copy(alpha = 0.07f),
                        RoundedCornerShape(14.dp)
                    )
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppText(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(8.dp))
                AppText(option.optString("text"), fontSize = 13.sp, modifier = Modifier.weight(1f))
                if (isCorrect) AppTag("正确答案", accent = true)
            }
        }
    } else if (question.optBoolean("record_per_segment")) {
        val sentences = question.optJSONArray("sentences") ?: JSONArray()
        for (index in 0 until sentences.length()) {
            AppText(
                "${index + 1}. ${sentences.optString(index)}",
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    } else {
        val answers = question.optJSONArray("answers")
        val answer = answers?.optString(0).orEmpty()
            .ifEmpty { question.optString("read_text") }
        val candidates = question.optJSONArray("answer_candidates")
        if (candidates != null && candidates.length() > 1) {
            AppText(
                "共 ${candidates.length()} 份备选答案，默认读第 1 份。",
                fontSize = 11.sp,
                color = appMuted(),
                modifier = Modifier.padding(top = 4.dp)
            )
        }
        AppText(answer, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
    }
}

/* ----------------------------------------------------------------- account */

@Composable
private fun AccountScreen(vm: FastetsViewModel) {
    var token by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var rememberPassword by remember { mutableStateOf(true) }
    var tokenHelp by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            AppLargeTitle(
                "账号",
                if (vm.loggedIn) "已连接 E 听说，Token 只保存在本机" else " Token、手机号登录"
            )
        }
        item {
            AppNotice(
                tone = if (vm.loggedIn) NoticeTone.Success else NoticeTone.Warning,
                title = if (vm.loggedIn) {
                    listOf(vm.grade, vm.account).filter { it.isNotEmpty() }.joinToString(" ")
                } else {
                    "未登录"
                },
                subtitle = if (vm.loggedIn) "登录态有效" else "请选择下面的任意方式登录",
                icon = if (vm.loggedIn) Icons.Rounded.CheckCircle else Icons.Rounded.Person
            )
        }
        if (vm.loggedIn) {
            item {
                AppCard {
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        AppButton(
                            "退出登录",
                            { vm.logout() },
                            primary = false,
                            icon = Icons.Rounded.Logout,
                            modifier = Modifier.weight(1f)
                        )
                        AppButton(
                            "复制 Token",
                            { clipboard.setText(AnnotatedString(vm.exportToken())) },
                            icon = Icons.Rounded.ContentCopy,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
        item {
            AppCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIconBadge(Icons.Rounded.Key, appPrimary())
                    Spacer(Modifier.width(12.dp))
                    Column {
                        AppText("Token 登录", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        AppText("从电脑版复制，或在手机上用 root 一键读取", fontSize = 11.sp, color = appMuted())
                    }
                }
                Spacer(Modifier.height(12.dp))
                AppTextField(token, { token = it }, "Token", password = true)
                Spacer(Modifier.height(10.dp))
                AppButton(
                    "导入 Token",
                    { vm.importToken(token) },
                    enabled = vm.busy.isEmpty(),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                AppButton(
                    "从 E听说 读取 Token（root）",
                    { vm.importTokenFromEts() },
                    primary = false,
                    enabled = vm.busy.isEmpty(),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                AppButton(
                    "怎么获取 Token？",
                    { tokenHelp = true },
                    primary = false,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        item {
            AppCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIconBadge(Icons.Rounded.Person, appPrimary())
                    Spacer(Modifier.width(12.dp))
                    Column {
                        AppText("手机号与密码", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        AppText("可能触发设备绑定，优先使用 Token", fontSize = 11.sp, color = appMuted())
                    }
                }
                Spacer(Modifier.height(12.dp))
                AppTextField(phone, { phone = it }, "手机号", keyboardType = KeyboardType.Phone)
                Spacer(Modifier.height(8.dp))
                AppTextField(password, { password = it }, "密码", password = true)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppText("记住密码", fontSize = 13.sp, modifier = Modifier.weight(1f))
                    AppSwitch(rememberPassword) { rememberPassword = it }
                }
                Spacer(Modifier.height(10.dp))
                AppButton(
                    "登录",
                    { vm.loginPassword(phone, password, rememberPassword) },
                    enabled = vm.busy.isEmpty(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        item {
            AppCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIconBadge(Icons.Rounded.Smartphone, appMuted())
                    Spacer(Modifier.width(12.dp))
                    Column {
                        AppText("机器码", fontSize = 13.sp, color = appMuted())
                        AppText(vm.deviceCode(), fontSize = 12.sp)
                    }
                }
            }
        }
    }
    if (tokenHelp) {
        AlertDialog(
            onDismissRequest = { tokenHelp = false },
            title = { Text("如何获取 Token") },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(TOKEN_HELP)
                }
            },
            confirmButton = {
                TextButton(onClick = { tokenHelp = false }) { Text("知道了") }
            }
        )
    }
}

/* ---------------------------------------------------------------- settings */

@Composable
private fun SettingsScreen(vm: FastetsViewModel) {
    val settings = vm.settings
    var theme by remember { mutableStateOf(vm.skin) }
    var dryRun by remember(settings) { mutableStateOf(settings.optBoolean("dry_run", true)) }
    var ratio by remember(settings) {
        mutableStateOf(settings.optDouble("target_score_ratio", 0.95).toFloat())
    }
    var skip by remember(settings) { mutableStateOf(settings.optInt("skip_last_n", 0)) }
    var pace by remember(settings) { mutableStateOf(settings.optBoolean("pace_enabled", true)) }
    var speed by remember(settings) { mutableStateOf(settings.optInt("reading_wpm", 150)) }
    var darkMode by remember(settings) {
        mutableStateOf(settings.optString("dark_mode", "system"))
    }
    var audioMode by remember(settings) {
        mutableStateOf(settings.optString("submit_audio_mode", "tts"))
    }
    var keyColor by remember(settings) {
        mutableStateOf(settings.optLong("key_color", 0xFF3478F6L).toInt())
    }

    LaunchedEffect(vm.skin) { theme = vm.skin }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            AppLargeTitle("设置", "外观与提交行为")
        }
        item {
            Column {
                AppText(
                    "外观主题",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = appMuted(),
                    modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ThemeTile(
                        title = "Miuix",
                        desc = "白色大卡片",
                        miuix = true,
                        selected = theme == Skin.Miuix,
                        modifier = Modifier.weight(1f)
                    ) {
                        theme = Skin.Miuix
                        vm.saveSettings(JSONObject().put("theme", "miuix"))
                    }
                    ThemeTile(
                        title = "Material",
                        desc = "Material You",
                        miuix = false,
                        selected = theme == Skin.Material,
                        modifier = Modifier.weight(1f)
                    ) {
                        theme = Skin.Material
                        vm.saveSettings(JSONObject().put("theme", "material"))
                    }
                }
            }
        }
        item {
            AppCard {
                AppText(
                    "显示模式",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = appMuted()
                )
                Spacer(Modifier.height(8.dp))
                AppTabRow(
                    DISPLAY_LABELS,
                    DISPLAY_VALUES.indexOf(darkMode).coerceAtLeast(0)
                ) { index ->
                    darkMode = DISPLAY_VALUES[index]
                    vm.saveSettings(JSONObject().put("dark_mode", darkMode))
                }
                Spacer(Modifier.height(16.dp))
                AppText(
                    "主题色",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = appMuted()
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    KEY_COLORS.forEach { color ->
                        val selected = keyColor == color
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color(color))
                                .border(
                                    width = if (selected) 3.dp else 1.dp,
                                    color = if (selected) appOnSurface()
                                    else appMuted().copy(alpha = 0.35f),
                                    shape = CircleShape
                                )
                                .clickable {
                                    keyColor = color
                                    vm.saveSettings(
                                        JSONObject().put("key_color", color.toLong())
                                    )
                                }
                        )
                    }
                }
            }
        }
        item {
            AppCard {
                AppText(
                    "提交与控分",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = appMuted()
                )
                Spacer(Modifier.height(4.dp))
                AppSettingRow(
                    icon = Icons.Rounded.Tune,
                    title = "演练模式",
                    summary = "只演练，不上传不提交"
                ) {
                    AppSwitch(dryRun) { dryRun = it }
                }
                AppDivider()
                AppSettingRow(
                    icon = Icons.Rounded.Speed,
                    title = "拟人节奏",
                    summary = "请求之间加入间隔"
                ) {
                    AppSwitch(pace) { pace = it }
                }
                AppDivider()
                AppText(
                    "提交音频",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = appMuted()
                )
                Spacer(Modifier.height(8.dp))
                AppTabRow(
                    AUDIO_LABELS,
                    AUDIO_VALUES.indexOf(audioMode).coerceAtLeast(0)
                ) { index ->
                    audioMode = AUDIO_VALUES[index]
                    vm.saveSettings(JSONObject().put("submit_audio_mode", audioMode))
                }
            }
        }
        item {
            AppCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppText("目标得分比例", fontSize = 14.sp, modifier = Modifier.weight(1f))
                    AppText(
                        "${(ratio * 100).toInt()}%",
                        fontSize = 13.sp,
                        color = appPrimary(),
                        fontWeight = FontWeight.SemiBold
                    )
                }
                AppSlider(ratio, { ratio = it }, 0.5f..1f)
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppText("跳过最后几题", fontSize = 14.sp, modifier = Modifier.weight(1f))
                    AppButton("-", { skip = (skip - 1).coerceAtLeast(0) }, primary = false)
                    AppText("$skip", fontSize = 14.sp, modifier = Modifier.padding(horizontal = 12.dp))
                    AppButton("+", { skip = (skip + 1).coerceAtMost(5) }, primary = false)
                }
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppText("朗读速度", fontSize = 14.sp, modifier = Modifier.weight(1f))
                    AppText(
                        "$speed wpm",
                        fontSize = 13.sp,
                        color = appMuted()
                    )
                }
                AppSlider(speed.toFloat(), { speed = it.toInt() }, 80f..220f)
            }
        }
        item {
            AppCard {
                AppText("语音", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = appMuted())
                Spacer(Modifier.height(4.dp))
                AppSettingRow(
                    icon = Icons.Rounded.Speed,
                    title = "测试语音合成",
                    summary = "Edge 神经语音生成并播放一小段 MP3"
                ) {
                    AppButton(
                        if (vm.busy == "tts") "合成中…" else "测试",
                        { vm.testTts() },
                        primary = false,
                        enabled = vm.busy.isEmpty()
                    )
                }
                AppDivider()
                AppSettingRow(
                    icon = Icons.Rounded.CloudUpload,
                    title = "测试 OSS 上传",
                    summary = "上传一份评分 XML，验证签名与网络"
                ) {
                    AppButton(
                        if (vm.busy == "oss") "上传中…" else "测试",
                        { vm.testOss() },
                        primary = false,
                        enabled = vm.busy.isEmpty()
                    )
                }
            }
        }
        item {
            AppCard {
                AppButton(
                    "保存设置",
                    {
                        vm.saveSettings(
                            JSONObject()
                                .put("theme", if (theme == Skin.Miuix) "miuix" else "material")
                                .put("dark_mode", darkMode)
                                .put("key_color", keyColor.toLong())
                                .put("dry_run", dryRun)
                                .put("target_score_ratio", ratio.toDouble())
                                .put("skip_last_n", skip)
                                .put("pace_enabled", pace)
                                .put("reading_wpm", speed)
                                .put("submit_audio_mode", audioMode)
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
    miuix: Boolean,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    AppCard(
        modifier = modifier,
        onClick = onClick,
        selected = selected,
        contentPadding = PaddingValues(12.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(64.dp)
                .background(
                    if (miuix) Color(0xFFF2F2F7) else Color(0xFFF2F0FA),
                    RoundedCornerShape(16.dp)
                )
                .padding(10.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(14.dp)
                        .background(Color.White, RoundedCornerShape(7.dp))
                )
                Box(
                    Modifier
                        .fillMaxWidth(0.6f)
                        .height(14.dp)
                        .background(
                            if (miuix) Color(0xFF3478F6) else Color(0xFF4F6BED),
                            RoundedCornerShape(7.dp)
                        )
                )
            }
            if (selected) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .size(20.dp)
                        .background(appPrimary(), RoundedCornerShape(50)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        AppText(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        AppText(desc, fontSize = 11.sp, color = appMuted())
    }
}

/* ------------------------------------------------------------------- logs */

@Composable
private fun LogsScreen(vm: FastetsViewModel) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            AppLargeTitle("运行日志", "最近的解析 / 登录 / 提交记录")
        }
        item {
            AppCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppText(
                        "${vm.logs.size} 条日志",
                        fontSize = 13.sp,
                        color = appMuted(),
                        modifier = Modifier.weight(1f)
                    )
                    AppButton("清空", { vm.clearLogs() }, primary = false)
                }
            }
        }
        if (vm.logs.isEmpty()) {
            item { AppText("暂无日志", color = appMuted(), modifier = Modifier.padding(8.dp)) }
        }
        items(vm.logs) { line ->
            LogRow(line)
        }
    }
}

@Composable
private fun LogRow(line: LogEntry) {
    val color = when (line.level) {
        "error" -> Color(0xFFC62828)
        "warn" -> Color(0xFF9A6200)
        else -> appOnSurface()
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        AppText(line.time, fontSize = 11.sp, color = appMuted())
        Spacer(Modifier.width(8.dp))
        AppText(line.text, fontSize = 13.sp, color = color)
    }
}

/* --------------------------------------------------------------- account picker */

private fun Context.findActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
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
        title = { Text("选择要使用的 E 卡") },
        text = {
            Column {
                accounts.forEach { account ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selected == account.id,
                            onClick = { selected = account.id }
                        )
                        Column {
                            Text(
                                listOf(account.grade, account.name).filter { it.isNotEmpty() }
                                    .joinToString(" ")
                            )
                            Text(account.className, fontSize = 12.sp, color = appMuted())
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { if (selected.isNotEmpty()) onChoose(selected) }) {
                Text("使用这个账号")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

private val TOKEN_HELP = """
不需要电脑：
1. 手机号 + 密码（推荐，非 root 可用）
   在「手机号与密码」卡片里直接登录。
2. root 一键读取（仅 root）
   先在 KernelSU 管理器 → 超级用户 里给 FastETS 授权，
   再确认官方 E听说 已登录，回到本页点
   「从 E听说 读取 Token（root）」。
   KernelSU 不会在 App 里弹授权窗。
   也可以用 Shizuku（需以 root 启动）：安装 Shizuku 并授权本应用后，
   点同一个按钮会自动走 Shizuku；ADB 启动的 Shizuku 读不到其他 App 数据。

没有 root：
3. 从电脑复制（推荐）
   电脑端 FastETS → 账号 → 复制 Token，粘贴到上方输入框。

手动提取（root）：
用 MT管理器 打开
/data/data/com.ets100.secondary/shared_prefs/sys_common_setup_key.xml
复制 login_user_token 的值（eyJ 开头）。
不要复制 deepseek_token.xml 里的 token 或
resource_platform_token，它们都不是登录 Token。

抓包（进阶）：
Reqable / PCAPdroid 抓 api.ets100.com 的 POST，
表单 body= 是 base64，解码后取 params.token。
非 root 时官方 App 通常不信任用户证书，成功率低。
""".trimIndent()
