package com.chiyin.carmusic.playback

import androidx.compose.runtime.Immutable
import java.util.Locale
import kotlin.math.abs

/**
 * 播放内核（音频解码与输出管线）。
 *
 * 梦音全部内核都基于 Media3 ExoPlayer 队列与 MediaSession，只切换底层解码/输出策略，
 * 因此切歌、断点续播、悬浮歌词、媒体键、倍速与睡眠定时保持一致。
 */
enum class PlaybackCore(val id: String, val label: String, val summary: String) {
    /** 硬件解码优先；APE 与 Android 5.x 的老 FLAC 自动走 JMAC 转 WAV。 */
    AUTO("auto", "智能内核", "硬件解码优先；APE / 老系统 FLAC 自动 JMAC 兼容"),

    /** 强制 16-bit PCM；FLAC 与 APE 均优先 JMAC 软件解码，适合老车机与外置 DAC。 */
    COMPAT("compat", "兼容内核", "FLAC / APE 强制软件解码，16-bit PCM 输出，老车机更稳");

    companion object {
        fun fromId(id: String?): PlaybackCore =
            entries.firstOrNull { it.id == id } ?: AUTO
    }
}

/** 10 段图形均衡器预设；CUSTOM 表示用户手动拖动过频段。 */
enum class EqPreset(val id: String, val label: String, val gainsDb: List<Float>) {
    FLAT("flat", "原声", listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)),
    POP("pop", "流行", listOf(-1f, 1f, 3f, 4f, 2f, 0f, -1f, -1f, 1f, 2f)),
    VOCAL("vocal", "人声", listOf(-2f, -1f, 0f, 2f, 4f, 4f, 3f, 2f, 1f, 0f)),
    ROCK("rock", "摇滚", listOf(4f, 3f, 1f, 0f, -1f, -1f, 1f, 2f, 3f, 4f)),
    CLASSICAL("classical", "古典", listOf(2f, 2f, 1f, 0f, 0f, 0f, -1f, 1f, 2f, 3f)),
    BASS("bass", "低音增强", listOf(6f, 5f, 4f, 2f, 1f, 0f, 0f, 0f, 0f, 0f)),
    CUSTOM("custom", "自定义", listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f));

    companion object {
        fun fromId(id: String?): EqPreset =
            entries.firstOrNull { it.id == id } ?: FLAT
    }
}

/** 音效与播放内核的持久化状态；界面、ViewModel、SettingsRepository 与播放服务共用。 */
@Immutable
data class AudioSettings(
    val core: PlaybackCore = PlaybackCore.AUTO,
    /** 梦音软件 DSP 插件链总开关；关闭时音频管线直通。 */
    val dspEnabled: Boolean = false,
    val eqEnabled: Boolean = true,
    val eqPreset: EqPreset = EqPreset.FLAT,
    val bandGainsDb: List<Float> = EqPreset.FLAT.gainsDb,
    val bassBoost: Int = 0,
    val surround: Int = 0,
    val preampDb: Float = 0f,
    val limiterEnabled: Boolean = true,
) {
    /** 规整为 10 段、每段限制在 -12..+12 dB，避免旧设置或异常值破坏 DSP 系数。 */
    fun normalized(): AudioSettings {
        val raw = bandGainsDb
        val bands = List(EQ_BAND_COUNT) { index ->
            (raw.getOrNull(index) ?: 0f).let { if (it.isFinite()) it else 0f }.coerceIn(MIN_BAND_DB, MAX_BAND_DB)
        }
        val preset = eqPreset
        return copy(
            eqPreset = preset,
            bandGainsDb = bands,
            bassBoost = bassBoost.coerceIn(0, 100),
            surround = surround.coerceIn(0, 100),
            preampDb = preampDb.let { if (it.isFinite()) it else 0f }.coerceIn(MIN_PREAMP_DB, MAX_PREAMP_DB),
        )
    }

    companion object {
        const val EQ_BAND_COUNT = 10
        val BAND_FREQUENCIES_HZ = floatArrayOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
        val BAND_LABELS = listOf("31", "62", "125", "250", "500", "1K", "2K", "4K", "8K", "16K")
        const val MIN_BAND_DB = -12f
        const val MAX_BAND_DB = 12f
        const val MIN_PREAMP_DB = -6f
        const val MAX_PREAMP_DB = 6f

        fun encodeBands(bands: List<Float>): String =
            bands.joinToString(",") { String.format(Locale.US, "%.1f", it.coerceIn(MIN_BAND_DB, MAX_BAND_DB)) }

        fun decodeBands(text: String?, fallback: List<Float>): List<Float> {
            val parsed = text?.split(',')?.mapNotNull { it.trim().toFloatOrNull() }
            if (parsed == null || parsed.size != EQ_BAND_COUNT) {
                return fallback.let { source ->
                    List(EQ_BAND_COUNT) { index -> source.getOrElse(index) { 0f } }
                }
            }
            return parsed.map { it.coerceIn(MIN_BAND_DB, MAX_BAND_DB) }
        }

        fun formatDb(value: Float): String {
            val rounded = (value * 10f).toInt() / 10f
            val sign = if (rounded > 0f) "+" else ""
            return String.format(Locale.US, "%s%.1f dB", sign, rounded)
        }

        fun bandsEqual(a: List<Float>, b: List<Float>): Boolean =
            a.size == b.size && a.indices.all { abs(a[it] - b[it]) < 0.05f }
    }
}

/** 传给 Media3 AudioProcessor 的不可变音效快照，播放线程无锁读取。 */
data class DspConfig(
    val version: Long = 0L,
    val enabled: Boolean = false,
    val eqEnabled: Boolean = true,
    val bandGainsDb: List<Float> = List(AudioSettings.EQ_BAND_COUNT) { 0f },
    val bassBoost: Int = 0,
    val surround: Int = 0,
    val preampDb: Float = 0f,
    val limiterEnabled: Boolean = true,
    /** 兼容内核使用 16-bit PCM 输出；随音效快照传给 DSP 便于日志核验。 */
    val compatPcm: Boolean = false,
) {
    companion object {
        fun from(settings: AudioSettings): DspConfig {
            val safe = settings.normalized()
            return DspConfig(
                version = System.nanoTime(),
                enabled = safe.dspEnabled,
                eqEnabled = safe.eqEnabled,
                bandGainsDb = safe.bandGainsDb,
                bassBoost = safe.bassBoost,
                surround = safe.surround,
                preampDb = safe.preampDb,
                limiterEnabled = safe.limiterEnabled,
                compatPcm = safe.core == PlaybackCore.COMPAT,
            )
        }
    }
}