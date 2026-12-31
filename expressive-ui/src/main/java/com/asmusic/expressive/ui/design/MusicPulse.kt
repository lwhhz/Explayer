package com.asmusic.expressive.ui.design

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import com.asmusic.expressive.ui.port.AudioEnergyFrame
import com.asmusic.expressive.ui.port.AudioReactivePort
import kotlinx.coroutines.isActive
import kotlin.math.exp
import kotlin.math.max

/** One ripple emitted by a detected musical onset. [bornAt] is in [MusicPulseState.clockSeconds]. */
@Immutable
data class RippleBurst(
    val id: Int,
    val bornAt: Float,
    val strength: Float,
    val band: Int,
    val lifetime: Float,
)

/**
 * Audio-reactive visual state driven by real decoded playback audio rather than a fixed clock.
 *
 * The platform audio tap publishes ~86 Hz spectral frames (AGC-normalised band energies plus
 * spectral-flux peak-picked onsets). This state smooths the band energies for display and turns
 * each new [AudioEnergyFrame.onsetSeq] into a [RippleBurst], so ripples follow the actual phrasing
 * of the song (drum hits, vocal entries, section lifts), stay quiet in ambient passages, and never
 * align to a timer. Onset peak-picking happens in the analyzer at its own frame rate, so polling
 * the latest frame every vsync cannot drop an onset.
 */
@Stable
class MusicPulseState {
    var clockSeconds by mutableFloatStateOf(0f)
        private set
    var energy by mutableFloatStateOf(0f)
        private set
    var bass by mutableFloatStateOf(0f)
        private set
    var mid by mutableFloatStateOf(0f)
        private set
    var treble by mutableFloatStateOf(0f)
        private set
    var onset by mutableFloatStateOf(0f)
        private set
    var ripples by mutableStateOf<List<RippleBurst>>(emptyList())
        private set
    var active by mutableStateOf(false)
        private set

    private var lastOnsetSeq = 0
    private var nextRippleId = 0

    /** 激活并把序号对齐到当前帧，避免暂停/歌词页返回后把旧起音补发成波纹。 */
    fun activate(frame: AudioEnergyFrame = AudioEnergyFrame()) {
        active = true
        lastOnsetSeq = frame.onsetSeq
    }

    fun deactivate() {
        active = false
        energy = 0f
        bass = 0f
        mid = 0f
        treble = 0f
        onset = 0f
        ripples = emptyList()
        lastOnsetSeq = 0
    }

    fun reset() {
        clockSeconds = 0f
        nextRippleId = 0
        deactivate()
    }

    fun advance(
        dtSeconds: Float,
        frame: AudioEnergyFrame = AudioEnergyFrame(),
    ) {
        val dt = dtSeconds.coerceIn(0f, 0.05f)
        if (!active) return
        clockSeconds += dt

        val targetLevel = frame.level.coerceIn(0f, 1f)
        val targetBass = frame.bass.coerceIn(0f, 1f)
        val targetMid = frame.mid.coerceIn(0f, 1f)
        val targetTreble = frame.treble.coerceIn(0f, 1f)
        val smooth = 1f - exp(-dt * 16f)
        energy += (targetLevel - energy) * smooth
        bass += (targetBass - bass) * smooth
        mid += (targetMid - mid) * smooth
        treble += (targetTreble - treble) * smooth

        if (frame.onsetSeq != lastOnsetSeq) {
            lastOnsetSeq = frame.onsetSeq
            // 分析器 reset（seek）后序号归零且起音强度为 0，此时只对齐序号、不补发波纹。
            if (frame.onset > 0f) {
                val strength = frame.onset.coerceIn(MIN_ONSET_STRENGTH, 1f)
                val band = frame.onsetBand.coerceIn(0, 2)
                val lifetime = 1.05f + 0.62f * strength + if (band == 0) 0.08f else 0f
                val burst =
                    RippleBurst(
                        id = nextRippleId++,
                        bornAt = clockSeconds,
                        strength = strength,
                        band = band,
                        lifetime = lifetime,
                    )
                ripples = (ripples + burst).takeLast(MAX_RIPPLES)
                onset = max(onset, strength)
            }
        }
        onset *= exp(-dt * 5.2f)
        pruneRipples()
    }

    private fun pruneRipples() {
        if (ripples.isEmpty()) return
        val alive = ripples.filter { clockSeconds - it.bornAt < it.lifetime }
        if (alive.size != ripples.size) ripples = alive
    }

    private companion object {
        const val MAX_RIPPLES = 7
        const val MIN_ONSET_STRENGTH = 0.28f
    }
}

@Composable
fun rememberMusicPulse(
    isPlaying: Boolean,
    reduceMotion: Boolean,
    trackKey: String,
    audio: AudioReactivePort = AudioReactivePort.Silent,
): MusicPulseState? {
    val state = remember(trackKey) { MusicPulseState() }
    LaunchedEffect(isPlaying, reduceMotion, trackKey, audio) {
        if (!isPlaying || reduceMotion) {
            state.deactivate()
            return@LaunchedEffect
        }
        state.activate(audio.sample())
        var last = withFrameNanos { it }
        while (isActive) {
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.05f)
            last = now
            state.advance(dt, audio.sample())
        }
    }
    return if (isPlaying && !reduceMotion) state else null
}
