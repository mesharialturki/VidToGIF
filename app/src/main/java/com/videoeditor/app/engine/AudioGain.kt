package com.videoeditor.app.engine

import androidx.media3.common.C
import androidx.media3.common.audio.GainProcessor
import androidx.media3.common.util.UnstableApi

/**
 * Volume with optional fade-in and fade-out, for clips, overlays, music and voiceovers.
 * Gains stay within 0 … 1 (louder than the original would clip).
 */
@UnstableApi
class VolumeEnvelope(
    volume: Float,
    private val fadeInUs: Long = 0,
    private val fadeOutUs: Long = 0,
    private val durationUs: Long = C.TIME_UNSET,
) : GainProcessor.GainProvider {
    private val volume = volume.coerceIn(0f, 1f)

    override fun getGainFactorAtSamplePosition(samplePosition: Long, sampleRate: Int): Float {
        val timeUs = samplePosition * 1_000_000L / sampleRate
        var gain = volume
        if (fadeInUs > 0 && timeUs < fadeInUs) gain *= timeUs.toFloat() / fadeInUs
        if (fadeOutUs > 0 && durationUs != C.TIME_UNSET && timeUs > durationUs - fadeOutUs) {
            gain *= ((durationUs - timeUs).toFloat() / fadeOutUs).coerceIn(0f, 1f)
        }
        return gain.coerceIn(0f, 1f)
    }

    override fun isUnityUntil(samplePosition: Long, sampleRate: Int): Long {
        if (getGainFactorAtSamplePosition(samplePosition, sampleRate) != 1f) return C.TIME_UNSET
        if (fadeOutUs > 0 && durationUs != C.TIME_UNSET) {
            val fadeStartSample = (durationUs - fadeOutUs) * sampleRate / 1_000_000L
            // At least one sample: the processor requires a non-empty unity range when gain is 1.
            return maxOf(fadeStartSample, samplePosition + 1)
        }
        return C.TIME_END_OF_SOURCE
    }

    companion object {
        fun isNeeded(volume: Float, fadeInUs: Long = 0, fadeOutUs: Long = 0) = volume < 1f || fadeInUs > 0 || fadeOutUs > 0
    }
}
