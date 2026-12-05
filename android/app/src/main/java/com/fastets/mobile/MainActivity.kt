package com.fastets.mobile

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    private val mp = ViewGroup.LayoutParams.MATCH_PARENT
    private val wc = ViewGroup.LayoutParams.WRAP_CONTENT
    private val textMain = 0xFFEAF0FF.toInt()
    private val textMuted = 0xFF8A93B2.toInt()
    private val accent = 0xFF5B6CFF.toInt()
    private val cardColor = 0xD0121930.toInt()

    private lateinit var prefs: Prefs
    private var baseUrl = ""
    private var homeworks: List<Homework> = emptyList()
    private var answers = ""
    private var answersTitle = ""

    private lateinit var tokenInput: EditText
    private lateinit var accountView: TextView
    private lateinit var statusView: TextView
    private lateinit var listView: LinearLayout
    private lateinit var answersView: TextView
    private lateinit var overlayButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        requestNotificationPermission()
        setContentView(buildUi())
        tokenInput.setText(prefs.token)
        accountView.text = if (prefs.account.isNotEmpty()) {
            "已登录：${prefs.account}"
        } else {
            "未登录"
        }
        if (prefs.token.isNotEmpty() && prefs.parentId.isNotEmpty()) {
            refreshHomeworks()
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radius: Int): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = dp(radius).toFloat()
            setColor(color)
        }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(cardColor, 20)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        layoutParams = LinearLayout.LayoutParams(mp, wc).apply { topMargin = dp(14) }
    }

    private fun sectionTitle(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 16f
        setTextColor(textMain)
        setTypeface(typeface, Typeface.BOLD)
    }

    private fun button(text: String, primary: Boolean = false): Button =
        Button(this).apply {
            this.text = text
            isAllCaps = false
            textSize = 13f
            setTextColor(if (primary) Color.WHITE else textMain)
            background = rounded(if (primary) accent else 0x2AFFFFFF, 14)
            minimumHeight = 0
            minHeight = 0
            setPadding(dp(14), dp(8), dp(14), dp(8))
            layoutParams = LinearLayout.LayoutParams(wc, wc).apply {
                rightMargin = dp(8)
            }
        }

    private fun buildUi(): View {
        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(40))
        }
        scroll.addView(root)

        root.addView(
            TextView(this).apply {
                text = "FastETS Mobile"
                textSize = 26f
                setTextColor(textMain)
                setTypeface(typeface, Typeface.BOLD)
            }
        )
        root.addView(
            TextView(this).apply {
                text = "手机端只展示答案，不提交成绩 · 悬浮窗配合官方 App 使用"
                textSize = 12f
                setTextColor(textMuted)
                setPadding(0, dp(4), 0, 0)
            }
        )

        val loginCard = card()
        loginCard.addView(sectionTitle("账号"))
        tokenInput = EditText(this).apply {
            hint = "粘贴官方客户端 Token"
            setHintTextColor(textMuted)
            setTextColor(textMain)
            textSize = 13f
            setSingleLine()
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = rounded(0x22FFFFFF, 12)
        }
        loginCard.addView(
            tokenInput,
            LinearLayout.LayoutParams(mp, wc).apply { topMargin = dp(8) }
        )
        val loginRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        val pasteButton = button("读剪贴板")
        pasteButton.setOnClickListener {
            val text = readClipboard()
            if (text == null) {
                showToast("剪贴板没有文本")
            } else {
                tokenInput.setText(text)
                showToast("已从剪贴板读取 Token")
            }
        }
        val loginButton = button("登录", primary = true)
        loginButton.setOnClickListener { doLogin() }
        val logoutButton = button("退出")
        logoutButton.setOnClickListener { doLogout() }
        loginRow.addView(pasteButton)
        loginRow.addView(loginButton)
        loginRow.addView(logoutButton)
        loginCard.addView(loginRow)
        accountView = TextView(this).apply {
            text = "未登录"
            textSize = 12f
            setTextColor(textMuted)
            setPadding(0, dp(8), 0, 0)
        }
        loginCard.addView(accountView)
        root.addView(loginCard)

        val homeworkCard = card()
        val homeworkHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        homeworkHeader.addView(
            sectionTitle("作业"),
            LinearLayout.LayoutParams(0, wc, 1f)
        )
        val refreshButton = button("刷新")
        refreshButton.setOnClickListener { refreshHomeworks() }
        homeworkHeader.addView(refreshButton)
        homeworkCard.addView(homeworkHeader)
        listView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), 0, 0)
        }
        homeworkCard.addView(listView)
        root.addView(homeworkCard)

        val answerCard = card()
        val answerHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        answerHeader.addView(
            sectionTitle("答案"),
            LinearLayout.LayoutParams(0, wc, 1f)
        )
        overlayButton = button("悬浮显示", primary = true).apply {
            isEnabled = false
        }
        overlayButton.setOnClickListener { showOverlay() }
        val hideButton = button("关闭悬浮")
        hideButton.setOnClickListener { hideOverlay() }
        answerHeader.addView(overlayButton)
        answerHeader.addView(hideButton)
        answerCard.addView(answerHeader)
        answersView = TextView(this).apply {
            text = "解析作业后在这里显示答案"
            textSize = 13f
            setTextColor(textMain)
            setTextIsSelectable(true)
            setLineSpacing(dp(2).toFloat(), 1f)
            setPadding(0, dp(10), 0, 0)
        }
        answerCard.addView(answersView)
        root.addView(answerCard)

        statusView = TextView(this).apply {
            text = "就绪"
            textSize = 11f
            setTextColor(textMuted)
            setPadding(dp(4), dp(16), dp(4), 0)
        }
        root.addView(statusView)
        return scroll
    }

    private fun readClipboard(): String? {
        val manager = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = manager.primaryClip ?: return null
        if (clip.itemCount == 0) return null
        return clip.getItemAt(0).coerceToText(this).toString().trim().ifEmpty { null }
    }

    private fun doLogin() {
        val token = tokenInput.text.toString().trim()
        if (token.isEmpty()) {
            showToast("请粘贴 Token")
            return
        }
        status("正在验证 Token…")
        lifecycleScope.launch {
            try {
                val accounts = EtsClient.accounts(token)
                if (accounts.isEmpty()) {
                    throw EtsException("这个 Token 没有可用账号")
                }
                val account = accounts.firstOrNull { it.usable } ?: accounts.first()
                prefs.token = token
                prefs.parentId = account.parentId
                prefs.account = listOf(account.grade, account.name)
                    .filter { it.isNotEmpty() }
                    .joinToString(" ")
                accountView.text = "已登录：${prefs.account}"
                status("登录成功")
                refreshHomeworks()
            } catch (error: Exception) {
                status("登录失败：${error.message}")
            }
        }
    }

    private fun doLogout() {
        prefs.clear()
        tokenInput.setText("")
        accountView.text = "未登录"
        homeworks = emptyList()
        answers = ""
        answersTitle = ""
        listView.removeAllViews()
        answersView.text = "解析作业后在这里显示答案"
        overlayButton.isEnabled = false
        hideOverlay()
        status("已退出登录")
    }

    private fun refreshHomeworks() {
        val token = prefs.token
        val parent = prefs.parentId
        if (token.isEmpty() || parent.isEmpty()) {
            showToast("请先登录")
            return
        }
        status("正在拉取作业…")
        lifecycleScope.launch {
            try {
                val merged = LinkedHashMap<String, Homework>()
                var base = baseUrl
                var lastError = ""
                for (state in listOf("1", "2", "3")) {
                    try {
                        val (url, list) = EtsClient.homeworkList(token, parent, state)
                        if (url.isNotEmpty()) base = url
                        for (homework in list) {
                            if (!merged.containsKey(homework.id)) {
                                merged[homework.id] = homework
                            }
                        }
                    } catch (error: Exception) {
                        lastError = error.message.orEmpty()
                    }
                }
                if (merged.isEmpty() && lastError.isNotEmpty()) {
                    throw EtsException(lastError)
                }
                baseUrl = base
                homeworks = merged.values.toList()
                renderHomeworks()
                status("共 ${homeworks.size} 个作业")
            } catch (error: Exception) {
                status("拉取失败：${error.message}")
            }
        }
    }

    private fun renderHomeworks() {
        listView.removeAllViews()
        if (homeworks.isEmpty()) {
            listView.addView(
                TextView(this).apply {
                    text = "没有作业"
                    textSize = 13f
                    setTextColor(textMuted)
                    setPadding(0, dp(8), 0, dp(8))
                }
            )
            return
        }
        for (homework in homeworks) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(6), 0, dp(6))
            }
            val tag = when {
                homework.isWord -> "词汇训练"
                homework.contents.length() > 0 -> "${homework.contents.length()} 个大题"
                else -> "其他"
            }
            row.addView(
                TextView(this).apply {
                    text = "${homework.name}\n$tag"
                    textSize = 13f
                    setTextColor(textMain)
                    setLineSpacing(dp(2).toFloat(), 1f)
                    layoutParams = LinearLayout.LayoutParams(0, wc, 1f)
                }
            )
            val inspect = button("查看答案")
            inspect.setOnClickListener { loadAnswers(homework) }
            row.addView(inspect)
            listView.addView(row)
            listView.addView(
                View(this).apply {
                    setBackgroundColor(0x1AFFFFFF)
                    layoutParams = LinearLayout.LayoutParams(mp, dp(1))
                }
            )
        }
    }

    private fun loadAnswers(homework: Homework) {
        if (prefs.token.isEmpty()) {
            showToast("请先登录")
            return
        }
        status("正在解析：${homework.name}")
        lifecycleScope.launch {
            try {
                val text = if (homework.isWord) {
                    WordAnswers.build(
                        EtsClient.wordStruct(
                            prefs.token,
                            prefs.parentId,
                            homework.raw
                        )
                    )
                } else {
                    OralAnswers.build(this@MainActivity, homework, baseUrl)
                }
                answers = text.ifEmpty { "没有解析出答案" }
                answersTitle = homework.name
                answersView.text = answers
                overlayButton.isEnabled = true
                status("已解析：${homework.name}")
            } catch (error: Exception) {
                status("解析失败：${error.message}")
            }
        }
    }

    private fun showOverlay() {
        if (answers.isEmpty()) {
            showToast("请先解析作业")
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            showToast("请允许“显示在其他应用上层”，授权后再点悬浮显示")
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
            return
        }
        val intent = Intent(this, OverlayService::class.java).apply {
            action = OverlayService.ACTION_SHOW
            putExtra(OverlayService.EXTRA_TITLE, answersTitle)
            putExtra(OverlayService.EXTRA_TEXT, answers)
        }
        ContextCompat.startForegroundService(this, intent)
        showToast("悬浮窗已显示，切换到 E听说 使用")
    }

    private fun hideOverlay() {
        try {
            stopService(Intent(this, OverlayService::class.java))
        } catch (ignored: Exception) {
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 3)
            }
        }
    }

    private fun status(text: String) {
        if (::statusView.isInitialized) statusView.text = text
    }

    private fun showToast(text: String) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    }
}
