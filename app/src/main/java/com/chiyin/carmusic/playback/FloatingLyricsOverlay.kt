package com.chiyin.carmusic.playback

import com.chiyin.carmusic.R
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

/**
 * 桌面悬浮歌词：完全透明背景、单行描边文字、可自由拖动。
 *
 * - 只有文字本身占用窗口区域，其余区域触摸会直接穿透到下方导航地图；
 * - 没有背景色块，描边保证在浅色/深色地图上都可读，同时不遮挡地图内容；
 * - 位置存入 SharedPreferences，下次启动沿用用户拖到的位置。
 */
class FloatingLyricsOverlay(context: Context) {

    private val appContext = context.applicationContext
    private val windowManager = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val touchSlop = ViewConfiguration.get(appContext).scaledTouchSlop
    private val lyricView = LyricTextView(appContext)

    private var params: WindowManager.LayoutParams? = null
    private var attached = false
    private var dragStartX = 0
    private var dragStartY = 0
    private var downRawX = 0f
    private var downRawY = 0f
    private var dragging = false

    init {
        lyricView.setOnTouchListener { view, event ->
            val current = params ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragStartX = current.x
                    dragStartY = current.y
                    downRawX = event.rawX
                    downRawY = event.rawY
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) dragging = true
                    if (dragging) {
                        val bounds = screenBounds()
                        val maxX = max(0, bounds.width() - view.width)
                        val maxY = max(0, bounds.height() - view.height)
                        current.x = (dragStartX + dx.toInt()).coerceIn(0, maxX)
                        current.y = (dragStartY + dy.toInt()).coerceIn(0, maxY)
                        runCatching { windowManager.updateViewLayout(view, current) }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) persistPosition()
                    dragging = false
                    true
                }
                else -> false
            }
        }
    }

    fun showText(text: String) {
        if (text.isBlank()) {
            hide()
            return
        }
        if (!canDrawOverlays(appContext)) {
            hide()
            return
        }
        if (!attached) {
            attach()
            if (attached) {
                lyricView.setLyric(text)
                lyricView.post { keepInBounds() }
            }
            return
        }
        val changed = lyricView.setLyric(text)
        if (changed) lyricView.post { keepInBounds() }
    }

    fun hide() {
        if (!attached) return
        attached = false
        runCatching { windowManager.removeViewImmediate(lyricView) }
    }

    fun keepInBounds() {
        if (!attached) return
        val current = params ?: return
        val bounds = screenBounds()
        val maxX = max(0, bounds.width() - lyricView.width)
        val maxY = max(0, bounds.height() - lyricView.height)
        val newX = current.x.coerceIn(0, maxX)
        val newY = current.y.coerceIn(0, maxY)
        if (newX != current.x || newY != current.y) {
            current.x = newX
            current.y = newY
            runCatching { windowManager.updateViewLayout(lyricView, current) }
        }
    }

    fun destroy() {
        hide()
        params = null
    }

    private fun attach() {
        val bounds = screenBounds()
        val savedX = prefs.getInt(KEY_X, -1)
        val savedY = prefs.getInt(KEY_Y, -1)
        val defaultX = (bounds.width() * 0.09f).toInt()
        val defaultY = (bounds.height() * 0.72f).toInt()
        val layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (savedX >= 0) savedX else defaultX
            y = if (savedY >= 0) savedY else defaultY
            title = "MengYinFloatingLyrics"
        }
        val ok = runCatching {
            windowManager.addView(lyricView, layoutParams)
            true
        }.getOrDefault(false)
        if (ok) {
            attached = true
            params = layoutParams
        }
    }

    private fun persistPosition() {
        val current = params ?: return
        prefs.edit().putInt(KEY_X, current.x).putInt(KEY_Y, current.y).apply()
    }

    private fun screenBounds(): Rect {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { windowManager.currentWindowMetrics.bounds }.getOrNull()
                ?: defaultBounds()
        } else {
            defaultBounds()
        }
    }

    @Suppress("DEPRECATION")
    private fun defaultBounds(): Rect {
        val metrics = appContext.resources.displayMetrics
        return Rect(0, 0, metrics.widthPixels, metrics.heightPixels)
    }

    private class LyricTextView(context: Context) : View(context) {
        private val density = resources.displayMetrics.density
        private val screenWidth: Int
            get() = resources.displayMetrics.widthPixels
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.LEFT
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xCC000000.toInt()
            textAlign = Paint.Align.LEFT
            typeface = typeface
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        private val padH = dp(18f)
        private val padV = dp(10f)
        private var rawText = ""
        private var displayText = ""

        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
            isClickable = false
            isLongClickable = false
        }

        fun setLyric(text: String): Boolean {
            if (text == rawText) return false
            rawText = text
            val size = (screenWidth * 0.055f).coerceIn(dp(20f), dp(32f))
            if (fillPaint.textSize != size) {
                fillPaint.textSize = size
                strokePaint.textSize = size
                strokePaint.strokeWidth = dp(3.6f)
            }
            displayText = ellipsize(text)
            contentDescription = text
            requestLayout()
            invalidate()
            return true
        }

        private fun ellipsize(text: String): String {
            val maxTextWidth = screenWidth * 0.84f - padH * 2f
            if (maxTextWidth <= 1f) return text
            if (fillPaint.measureText(text) <= maxTextWidth) return text
            val ellipsis = "…"
            val available = maxTextWidth - fillPaint.measureText(ellipsis)
            if (available <= 1f) return ellipsis
            val count = fillPaint.breakText(text, true, available, null).coerceIn(0, text.length)
            return text.substring(0, count).trimEnd() + ellipsis
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val metrics = fillPaint.fontMetrics
            val textHeight = metrics.bottom - metrics.top
            val contentWidth = fillPaint.measureText(displayText.ifBlank { context.getString(R.string.brand_name) })
            val desiredWidth = max(contentWidth + padH * 2f, dp(84f))
            val desiredHeight = max(textHeight + padV * 2f, dp(44f))
            setMeasuredDimension(ceil(desiredWidth).toInt(), ceil(desiredHeight).toInt())
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (displayText.isBlank()) return
            val metrics = fillPaint.fontMetrics
            val baseline = (height - (metrics.bottom - metrics.top)) / 2f - metrics.top
            canvas.drawText(displayText, padH, baseline, strokePaint)
            canvas.drawText(displayText, padH, baseline, fillPaint)
        }

        private fun dp(value: Float): Float = value * density
    }

    companion object {
        const val PREFS_NAME = "mengyin_floating_lyrics"
        private const val KEY_X = "x"
        private const val KEY_Y = "y"

        fun canDrawOverlays(context: Context): Boolean =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
    }
}
