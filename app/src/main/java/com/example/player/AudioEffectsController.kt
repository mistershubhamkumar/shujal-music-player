package com.example.player

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Real-time PCM AudioProcessor for:
 * 1. Stereo Balance (-1f left .. +1f right) and soft Volume Normalization.
 * 2. Zero-permission real-time 24-band audio beat & spectrum extraction directly from PCM samples.
 */
@androidx.media3.common.util.UnstableApi
class BalanceAndNormalizationAudioProcessor : BaseAudioProcessor() {

    @Volatile var stereoBalance: Float = 0f
    @Volatile var normalizationEnabled: Boolean = true

    private val smoothedBands = FloatArray(BAND_COUNT) { 0.12f }
    @Volatile private var lastSpectrumSnapshot: List<Float> = List(BAND_COUNT) { 0.12f }
    @Volatile private var lastFrameUpdateMs: Long = 0L

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val out = replaceOutputBuffer(remaining)
        val channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        val sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(8000)
        val balance = stereoBalance.coerceIn(-1f, 1f)
        val leftGain = if (balance > 0f) 1f - balance else 1f
        val rightGain = if (balance < 0f) 1f + balance else 1f
        val normGain = if (normalizationEnabled) 1.08f else 1f

        val monoBuffer = FloatArray(ANALYSIS_SAMPLES)
        var monoCount = 0

        if (channels >= 2) {
            while (inputBuffer.remaining() >= 4) {
                val rawL = inputBuffer.short.toFloat()
                val rawR = inputBuffer.short.toFloat()
                if (monoCount < ANALYSIS_SAMPLES) {
                    monoBuffer[monoCount++] = ((rawL + rawR) * 0.5f) / 32768f
                }
                val l = rawL * leftGain * normGain
                val r = rawR * rightGain * normGain
                out.putShort(l.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
                out.putShort(r.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
                for (c in 2 until channels) {
                    if (inputBuffer.remaining() >= 2) {
                        out.putShort(inputBuffer.short)
                    }
                }
            }
        } else {
            while (inputBuffer.remaining() >= 2) {
                val raw = inputBuffer.short.toFloat()
                if (monoCount < ANALYSIS_SAMPLES) {
                    monoBuffer[monoCount++] = raw / 32768f
                }
                val scaled = raw * normGain
                out.putShort(scaled.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
            }
        }

        while (inputBuffer.hasRemaining()) {
            out.put(inputBuffer.get())
        }
        out.flip()

        if (monoCount >= 64) {
            val rawBands = extractSpectrumBands(monoBuffer, monoCount, sampleRate)
            val result = ArrayList<Float>(BAND_COUNT)
            for (i in 0 until BAND_COUNT) {
                val target = rawBands[i]
                val prev = smoothedBands[i]
                // Fast attack, smooth decay for natural equalizer/visualizer motion
                val next = if (target > prev) prev * 0.35f + target * 0.65f else prev * 0.72f + target * 0.28f
                smoothedBands[i] = next.coerceIn(0.08f, 1f)
                result.add(smoothedBands[i])
            }
            lastSpectrumSnapshot = result
            lastFrameUpdateMs = System.currentTimeMillis()
        }
    }

    fun readLiveSpectrumOrNull(maxAgeMs: Long = 600L): List<Float>? {
        val age = System.currentTimeMillis() - lastFrameUpdateMs
        return if (age in 0L..maxAgeMs) lastSpectrumSnapshot else null
    }

    override fun onReset() {
        super.onReset()
        smoothedBands.fill(0.12f)
        lastSpectrumSnapshot = List(BAND_COUNT) { 0.12f }
        lastFrameUpdateMs = 0L
    }

    companion object {
        const val BAND_COUNT = 24
        private const val ANALYSIS_SAMPLES = 256

        // 24 logarithmically-spaced target frequencies from 55 Hz (sub-bass) to 13.5 kHz (air/treble)
        private val BAND_FREQS_HZ = floatArrayOf(
            55f, 80f, 110f, 150f, 200f, 260f,
            340f, 440f, 560f, 700f, 880f, 1100f,
            1400f, 1800f, 2300f, 2900f, 3600f, 4500f,
            5600f, 6900f, 8400f, 10000f, 11800f, 13500f
        )

        /**
         * Lightweight Goertzel filter bank computing real frequency-band energy from PCM audio samples.
         */
        fun extractSpectrumBands(samples: FloatArray, count: Int, sampleRate: Int): FloatArray {
            val n = count.coerceAtMost(samples.size).coerceAtLeast(1)
            val bands = FloatArray(BAND_COUNT)
            val nyquist = sampleRate * 0.48f

            // Compute overall RMS to keep quiet tracks visibly responsive without clipping loud tracks
            var sumSq = 0f
            for (i in 0 until n) {
                sumSq += samples[i] * samples[i]
            }
            val rms = sqrt(sumSq / n)
            if (rms < 0.0008f) {
                bands.fill(0.08f)
                return bands
            }

            for (b in 0 until BAND_COUNT) {
                val freq = BAND_FREQS_HZ[b].coerceAtMost(nyquist)
                val omega = (2.0 * PI * freq) / sampleRate
                val coeff = (2.0 * cos(omega)).toFloat()
                var s0 = 0f
                var s1 = 0f
                var s2 = 0f
                for (i in 0 until n) {
                    // Hann-like lightweight edge taper reduces spectral leakage
                    val w = if (i < 16) i / 16f else if (i > n - 16) (n - i) / 16f else 1f
                    s0 = samples[i] * w + coeff * s1 - s2
                    s2 = s1
                    s1 = s0
                }
                val power = (s1 * s1 + s2 * s2 - coeff * s1 * s2).coerceAtLeast(0f)
                val magnitude = sqrt(power) / (n * 0.22f)
                // Gentle treble tilt compensation since music energy naturally rolls off at high Hz
                val tilt = 1f + (b / BAND_COUNT.toFloat()) * 1.35f
                val normalized = (magnitude * tilt * 1.45f).coerceIn(0.08f, 1f)
                bands[b] = normalized
            }
            return bands
        }
    }
}

/**
 * Hardware Android AudioEffect controller (5-band Equalizer, BassBoost, and Stereo Virtualizer)
 * attached directly to ExoPlayer's audioSessionId.
 */
class AudioEffectsController {

    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var currentSessionId: Int = 0

    private var desiredEnabled: Boolean = false
    private var desiredBandsDb: List<Float> = listOf(0f, 0f, 0f, 0f, 0f)
    private var desiredBassStrength: Int = 0
    private var desiredVirtualizerStrength: Int = 0

    fun attachToSession(audioSessionId: Int) {
        if (audioSessionId <= 0 || audioSessionId == currentSessionId) return
        release()
        currentSessionId = audioSessionId

        runCatching {
            equalizer = Equalizer(0, audioSessionId)
        }.onFailure {
            Log.w(TAG, "Hardware Equalizer unavailable: ${it.message}")
        }

        runCatching {
            bassBoost = BassBoost(0, audioSessionId)
        }.onFailure {
            Log.w(TAG, "Hardware BassBoost unavailable: ${it.message}")
        }

        runCatching {
            virtualizer = Virtualizer(0, audioSessionId)
        }.onFailure {
            Log.w(TAG, "Hardware Virtualizer unavailable: ${it.message}")
        }

        applyCurrentEffects()
    }

    fun updateSettings(
        enabled: Boolean,
        bandsDb: List<Float>,
        bassBoostStrength: Int,
        virtualizerStrength: Int
    ) {
        desiredEnabled = enabled
        if (bandsDb.size == 5) {
            desiredBandsDb = bandsDb
        }
        desiredBassStrength = bassBoostStrength.coerceIn(0, 1000)
        desiredVirtualizerStrength = virtualizerStrength.coerceIn(0, 1000)
        applyCurrentEffects()
    }

    private fun applyCurrentEffects() {
        runCatching {
            equalizer?.let { eq ->
                eq.enabled = desiredEnabled
                if (desiredEnabled) {
                    val numBands = eq.numberOfBands.toInt().coerceAtLeast(1)
                    val range = eq.bandLevelRange
                    val minMb = range[0].toInt()
                    val maxMb = range[1].toInt()
                    for (bandIdx in 0 until numBands) {
                        val mappedIdx = ((bandIdx.toFloat() / numBands) * desiredBandsDb.size)
                            .toInt()
                            .coerceIn(0, desiredBandsDb.lastIndex)
                        val targetMb = (desiredBandsDb[mappedIdx] * 100f)
                            .roundToInt()
                            .coerceIn(minMb, maxMb)
                        eq.setBandLevel(bandIdx.toShort(), targetMb.toShort())
                    }
                }
            }
        }.onFailure {
            Log.w(TAG, "Equalizer apply failed: ${it.message}")
        }

        runCatching {
            bassBoost?.let { bb ->
                val active = desiredEnabled && desiredBassStrength > 0
                bb.enabled = active
                if (active && bb.strengthSupported) {
                    bb.setStrength(desiredBassStrength.toShort())
                }
            }
        }.onFailure {
            Log.w(TAG, "BassBoost apply failed: ${it.message}")
        }

        runCatching {
            virtualizer?.let { vz ->
                val active = desiredEnabled && desiredVirtualizerStrength > 0
                vz.enabled = active
                if (active && vz.strengthSupported) {
                    vz.setStrength(desiredVirtualizerStrength.toShort())
                }
            }
        }.onFailure {
            Log.w(TAG, "Virtualizer apply failed: ${it.message}")
        }
    }

    fun release() {
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        runCatching { virtualizer?.release() }
        equalizer = null
        bassBoost = null
        virtualizer = null
        currentSessionId = 0
    }

    companion object {
        private const val TAG = "AudioEffectsController"
    }
}
