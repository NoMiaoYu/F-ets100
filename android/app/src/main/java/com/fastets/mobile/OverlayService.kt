package com.fastets.mobile

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.app.NotificationCompat

class OverlayService : Service() {
    companion object {
        const val ACTION_SHOW = "com.fastets.mobile.SHOW"
        const val ACTION_HIDE = "com.fastets.mobile.HIDE"
        const val EXTRA_TITLE = "title"
        const val EXTRA_TEXT = "text"
        private const val CHANNEL_ID = "fastets_overlay"
        private const val NOTIFICATION_ID = 11
    }

    private var windowManager: WindowManager? = null
    private var overlay: View? = null
    private var params: WindowManager.LayoutParams? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_HIDE -> {
                removeOverlay()
                stopSelf()
            }
            else -> {
                val title = intent?.getStringExtra(EXTRA_TITLE) ?: "FastETS"
                val text = intent?.getStringExtra(EXTRA_TEXT) ?: ""
                showOverlay(title, text)
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        removeOverlay()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radius: Int): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = dp(radius).toFloat()
            setColor(color)
            setStroke(dp(1), 0x33FFFFFF)
        }

    private fun showOverlay(title: String, text: String) {
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        removeOverlay()
        try {
            val manager = getSystemService(WINDOW_SERVICE) as WindowManager
            val root = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(0xF0121930.toInt(), 18)
                setPadding(dp(14), dp(10), dp(14), dp(12))
            }
            val titleView = TextView(this).apply {
                this.text = title.ifEmpty { "FastETS" }
                setTextColor(0xFFEAF0FF.toInt())
                textSize = 15f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding(0, dp(4), 0, dp(8))
            }
            val closeView = TextView(this).apply {
                this.text = "✕"
                setTextColor(0xFF9AA6C8.toInt())
                textSize = 18f
                setPadding(dp(10), dp(2), dp(6), dp(8))
                setOnClickListener {
                    removeOverlay()
                    stopSelf()
                }
            }
            val header = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            header.addView(
                titleView,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
            header.addView(closeView)

            val body = TextView(this).apply {
                this.text = text
                setTextColor(0xFFE3E9FF.toInt())
                textSize = 13f
                setLineSpacing(dp(2).toFloat(), 1f)
                setTextIsSelectable(true)
                setPadding(dp(2), dp(6), dp(2), dp(6))
            }
            val scroll = ScrollView(this).apply {
                addView(body)
            }
            root.addView(header)
            root.addView(
                scroll,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f
                )
            )
            root.addView(
                TextView(this).apply {
                    this.text = "拖动标题移动 · ✕ 关闭"
                    setTextColor(0xFF7F8BB0.toInt())
                    textSize = 10f
                    setPadding(0, dp(6), 0, 0)
                }
            )

            val screenWidth = resources.displayMetrics.widthPixels
            val screenHeight = resources.displayMetrics.heightPixels
            val layoutParams = WindowManager.LayoutParams(
                (screenWidth * 0.9).toInt(),
                (screenHeight * 0.55).toInt(),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    WindowManager.LayoutParams.TYPE_PHONE
                },
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = (screenWidth * 0.05).toInt()
                y = dp(90)
            }

            var startX = 0
            var startY = 0
            var startParamsX = 0
            var startParamsY = 0
            titleView.setOnTouchListener { _, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = event.rawX.toInt()
                        startY = event.rawY.toInt()
                        startParamsX = layoutParams.x
                        startParamsY = layoutParams.y
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        layoutParams.x = startParamsX + (event.rawX - startX).toInt()
                        layoutParams.y = startParamsY + (event.rawY - startY).toInt()
                        manager.updateViewLayout(root, layoutParams)
                        true
                    }
                    else -> false
                }
            }

            manager.addView(root, layoutParams)
            windowManager = manager
            overlay = root
            params = layoutParams
        } catch (error: Exception) {
            stopSelf()
        }
    }

    private fun removeOverlay() {
        val manager = windowManager ?: return
        val view = overlay
        if (view != null) {
            try {
                manager.removeView(view)
            } catch (ignored: Exception) {
            }
        }
        overlay = null
        windowManager = null
        params = null
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "FastETS 悬浮答案",
            NotificationManager.IMPORTANCE_LOW
        )
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): android.app.Notification {
        val intent = Intent(this, MainActivity::class.java)
        val pending = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle("FastETS 悬浮答案")
            .setContentText("点此返回应用")
            .setOngoing(true)
            .setContentIntent(pending)
            .build()
    }
}
