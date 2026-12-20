package com.chiyin.carmusic.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink

/**
 * 把梦音 DSP 插件挂进 Media3 的 AudioSink 管线。
 *
 * 这里只替换 AudioSink，不替换 ExoPlayer 的队列、MediaSession、音焦点与 Sonic 倍速处理器；
 * 因此切换内核/音效不会破坏现有播放控制。默认关闭浮点输出，强制 16-bit PCM，照顾老车机 DAC。
 */
@OptIn(UnstableApi::class)
class MengYinRenderersFactory(
    context: Context,
    private val dspProcessor: MengYinDspProcessor,
) : DefaultRenderersFactory(context) {

    init {
        setEnableAudioFloatOutput(false)
        setEnableDecoderFallback(true)
    }

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink {
        return DefaultAudioSink.Builder(context)
            .setAudioProcessors(arrayOf(dspProcessor))
            .setEnableFloatOutput(false)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .build()
    }
}