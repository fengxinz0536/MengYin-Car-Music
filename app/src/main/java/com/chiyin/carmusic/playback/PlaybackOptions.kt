package com.chiyin.carmusic.playback

import java.util.Locale

/** 设置页与播放服务共用的播放选项；集中定义避免界面与服务端取值漂移。 */
object PlaybackOptions {
    const val MIN_SPEED = 0.75f
    const val MAX_SPEED = 2.0f
    val SPEED_OPTIONS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
    val SLEEP_MINUTE_OPTIONS = listOf(0, 15, 30, 60)
    const val SLEEP_FADE_MS = 8_000L

    fun normalizeSpeed(speed: Float): Float =
        speed.takeIf { it in MIN_SPEED..MAX_SPEED && !it.isNaN() } ?: 1.0f

    fun formatSpeed(speed: Float): String {
        val value = normalizeSpeed(speed)
        val text = if (value % 1f == 0f) {
            String.format(Locale.US, "%.1f", value)
        } else {
            String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
        }
        return "${text}×"
    }

    /** 将睡眠定时剩余毫秒格式化为 mm:ss；已结束返回 00:00。 */
    fun formatRemaining(remainingMs: Long): String {
        val totalSeconds = (remainingMs.coerceAtLeast(0L) + 999L) / 1000L
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }

    fun sleepTimerEnd(minutes: Int, nowMs: Long): Long =
        if (minutes <= 0) 0L else nowMs + minutes * 60_000L

    fun isSleepMinuteOption(minutes: Int): Boolean = minutes in SLEEP_MINUTE_OPTIONS
}
