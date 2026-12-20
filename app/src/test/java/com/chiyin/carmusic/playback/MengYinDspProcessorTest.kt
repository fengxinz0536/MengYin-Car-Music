package com.chiyin.carmusic.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

@OptIn(UnstableApi::class)
class MengYinDspProcessorTest {

    private val stereoFormat = AudioProcessor.AudioFormat(44100, 2, C.ENCODING_PCM_16BIT)

    @Test
    fun bypassKeepsPcmBitExactWhenDspDisabled() {
        val processor = configuredProcessor(AudioSettings())
        val input = ShortArray(200) { index ->
            when (index % 4) {
                0 -> 1200
                1 -> -800
                2 -> 32767
                else -> -32768
            }
        }
        assertArrayEquals(input, process(processor, input))
    }

    @Test
    fun preampAppliesExpectedGainWithoutDistortion() {
        val processor = configuredProcessor(
            AudioSettings(
                dspEnabled = true,
                eqEnabled = false,
                preampDb = 6f,
                limiterEnabled = false,
            )
        )
        val input = ShortArray(4096) { index -> (12000.0 * sin(2.0 * PI * 1000.0 * index / 44100.0)).roundToInt().toShort() }
        val output = process(processor, input)
        val ratio = rms(output) / rms(input)
        val expected = 10.0.pow(6.0 / 20.0)
        assertEquals(expected, ratio, expected * 0.03)
    }

    @Test
    fun eqBandBoostRaisesMatchingFrequency() {
        val processor = configuredProcessor(
            AudioSettings(
                dspEnabled = true,
                eqEnabled = true,
                eqPreset = EqPreset.CUSTOM,
                bandGainsDb = listOf(0f, 0f, 0f, 0f, 0f, 12f, 0f, 0f, 0f, 0f),
                limiterEnabled = false,
            )
        )
        val input = sine(1000.0, 4000.0, 16000)
        val output = process(processor, input)
        // 先丢弃滤波器建立期的前 4000 帧，再比较稳定段 RMS。
        val inRms = rms(input.copyOfRange(4000, input.size))
        val outRms = rms(output.copyOfRange(4000, output.size))
        val ratio = outRms / inRms
        val expected = 10.0.pow(12.0 / 20.0)
        assertEquals(expected, ratio, expected * 0.18)
    }

    @Test
    fun bassBoostRaisesLowFrequencyEnergy() {
        val processor = configuredProcessor(
            AudioSettings(
                dspEnabled = true,
                eqEnabled = false,
                bassBoost = 100,
                limiterEnabled = false,
            )
        )
        val input = sine(60.0, 9000.0, 20000)
        val output = process(processor, input)
        val inRms = rms(input.copyOfRange(5000, input.size))
        val outRms = rms(output.copyOfRange(5000, output.size))
        assertTrue("低音增强后低频能量应明显提升，实际比=${outRms / inRms}", outRms / inRms > 1.8)
    }

    @Test
    fun surroundWidensSideSignalAndKeepsMonoCenter() {
        val processor = configuredProcessor(
            AudioSettings(
                dspEnabled = true,
                eqEnabled = false,
                surround = 100,
                limiterEnabled = false,
            )
        )
        val sideInput = ShortArray(2000) { index ->
            if (index % 2 == 0) 3000 else -3000
        }
        val sideOutput = process(processor, sideInput)
        // 纯 side 信号会被 M/S 扩展放大到约 2.1 倍。
        val peak = sideOutput.maxOf { abs(it.toInt()) }
        assertTrue("side 声道应被扩展，实测峰值=$peak", peak > 5500)

        val monoProcessor = configuredProcessor(
            AudioSettings(dspEnabled = true, eqEnabled = false, surround = 100, limiterEnabled = false)
        )
        val centerInput = ShortArray(2000) { 2500 }
        assertArrayEquals(centerInput, process(monoProcessor, centerInput))
    }

    @Test
    fun limiterPreventsOverflowWhenPreampBoostsHotSignal() {
        val processor = configuredProcessor(
            AudioSettings(
                dspEnabled = true,
                eqEnabled = false,
                preampDb = 6f,
                limiterEnabled = true,
            )
        )
        val input = ShortArray(1024) { 26000 }
        val output = process(processor, input)
        assertTrue(output.all { it >= 0 })
        assertTrue("限幅输出必须保持在有效 PCM 范围内", output.maxOf { it.toInt() } <= 32767)
        assertTrue("预放大后应被压到接近满幅而非原样溢出", output.maxOf { it.toInt() } > 30000)
    }

    @Test
    fun multichannelBeyondStereoIsPassedThroughUntouched() {
        val format = AudioProcessor.AudioFormat(48000, 6, C.ENCODING_PCM_16BIT)
        val processor = MengYinDspProcessor()
        processor.configure(format)
        processor.update(
            DspConfig.from(
                AudioSettings(
                    dspEnabled = true,
                    eqEnabled = true,
                    bandGainsDb = List(10) { 6f },
                    bassBoost = 80,
                    preampDb = 6f,
                    surround = 100,
                )
            )
        )
        val input = ShortArray(600) { index -> ((index * 37) % 20000 - 10000).toShort() }
        assertArrayEquals(input, process(processor, input))
    }

    @Test
    fun flushResetsFilterStateSoNextTrackStartsClean() {
        val processor = configuredProcessor(
            AudioSettings(dspEnabled = true, eqEnabled = false, bassBoost = 100, limiterEnabled = false)
        )
        val hot = ShortArray(4000) { 28000 }
        process(processor, hot)
        processor.flush()
        processor.update(
            DspConfig.from(
                AudioSettings(dspEnabled = true, eqEnabled = false, limiterEnabled = false)
            )
        )
        // flush 后再配置直通参数，第一帧输出不应残留上一段低音滤波的拖尾。
        val tail = ShortArray(64) { 0 }
        val out = process(processor, tail, flush = false)
        assertEquals(0, out.maxOf { abs(it.toInt()) })
    }

    private fun configuredProcessor(settings: AudioSettings): MengYinDspProcessor {
        val processor = MengYinDspProcessor()
        processor.configure(stereoFormat)
        processor.update(DspConfig.from(settings))
        return processor
    }

    private fun process(
        processor: MengYinDspProcessor,
        samples: ShortArray,
        flush: Boolean = true,
    ): ShortArray {
        if (flush) processor.flush()
        val input = ByteBuffer.allocateDirect(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (sample in samples) input.putShort(sample)
        input.flip()
        processor.queueInput(input)
        val output = processor.output
        output.order(ByteOrder.LITTLE_ENDIAN)
        val result = ShortArray(output.remaining() / 2)
        for (i in result.indices) result[i] = output.short
        return result
    }

    private fun sine(freq: Double, amplitude: Double, frames: Int): ShortArray =
        ShortArray(frames * 2) { index ->
            val sampleIndex = index / 2
            val value = amplitude * sin(2.0 * PI * freq * sampleIndex / 44100.0)
            value.roundToInt().coerceIn(-32768, 32767).toShort()
        }

    private fun rms(samples: ShortArray): Double {
        if (samples.isEmpty()) return 0.0
        var sum = 0.0
        for (sample in samples) sum += sample.toDouble() * sample.toDouble()
        return sqrt(sum / samples.size)
    }
}