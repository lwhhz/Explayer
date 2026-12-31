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

/** One short ripple emitted by a tracked beat. [bornAt] is in [MusicPulseState.clockSeconds]. */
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
 * spectral-flux peak-picked onsets and the causal beat clock's beats). Band energies follow a
 * fast-attack / slow-release envelope so hits pop immediately and settle visibly. Each new
 * [AudioEnergyFrame.beatSeq] resets [beatPulse] to 1 (decaying with τ≈200 ms) and spawns one
 * short-lived [RippleBurst] (300–500 ms, stronger beats slightly larger and brighter), so the
 * cover "nods" and a crisp ring follows every tracked beat instead of drifting with arbitrary
 * onsets. [AudioEnergyFrame.onsetSeq] only drives the smaller [onset] accent envelope. Ripples
 * stay quiet in ambient passages because the beat clock stops emitting when confidence is low.
 * Onset and beat peak-picking happen in the analyzer at its own frame rate, so polling the latest
 * frame every vsync cannot drop an event.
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
    var beatPulse by mutableFloatStateOf(0f)
        private set
    var bpm by mutableFloatStateOf(0f)
        private set
    var beatConfidence by mutableFloatStateOf(0f)
        private set
    var ripples by mutableStateOf<List<RippleBurst>>(emptyList())
        private set
    var active by mutableStateOf(false)
        private set

    private var lastOnsetSeq = 0
    private var lastBeatSeq = 0
    private var nextRippleId = 0

    /** 激活并把序号对齐到当前帧，避免暂停/歌词页返回后把旧起音、旧拍点补发成波纹或脉冲。 */
    fun activate(frame: AudioEnergyFrame = AudioEnergyFrame()) {
        active = true
        lastOnsetSeq = frame.onsetSeq
        lastBeatSeq = frame.beatSeq
        bpm = frame.bpm
        beatConfidence = frame.beatConfidence
        beatPulse = 0f
    }

    fun deactivate() {
        active = false
        energy = 0f
        bass = 0f
        mid = 0f
        treble = 0f
        onset = 0f
        beatPulse = 0f
        bpm = 0f
        beatConfidence = 0f
        ripples = emptyList()
        lastOnsetSeq = 0
        lastBeatSeq = 0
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
        val attack = 1f - exp(-dt / ATTACK_TAU_SECONDS)
        val release = 1f - exp(-dt / RELEASE_TAU_SECONDS)
        energy = follow(energy, targetLevel, attack, release)
        bass = follow(bass, targetBass, attack, release)
        mid = follow(mid, targetMid, attack, release)
        treble = follow(treble, targetTreble, attack, release)

        onset *= exp(-dt / ONSET_TAU_SECONDS)
        if (frame.onsetSeq != lastOnsetSeq) {
            lastOnsetSeq = frame.onsetSeq
            // 分析器 reset（seek）后序号归零且起音强度为 0，此时只对齐序号、不补发点缀。
            if (frame.onset > 0f) {
                onset = max(onset, frame.onset.coerceIn(MIN_ONSET_STRENGTH, 1f))
            }
        }
        beatPulse *= exp(-dt / BEAT_PULSE_TAU_SECONDS)
        bpm = frame.bpm
        beatConfidence = frame.beatConfidence
        if (frame.beatSeq != lastBeatSeq) {
            lastBeatSeq = frame.beatSeq
            // 分析器 reset（seek）后序号归零且强度为 0：只对齐序号、不补发脉冲或短环。
            val strength = frame.beatStrength.coerceIn(0f, 1f)
            if (strength > 0f) {
                beatPulse = 1f
                val burst =
                    RippleBurst(
                        id = nextRippleId++,
                        bornAt = clockSeconds,
                        strength = strength,
                        band = frame.onsetBand.coerceIn(0, 2),
                        lifetime = RIPPLE_MIN_LIFETIME_SECONDS + RIPPLE_LIFETIME_SPAN_SECONDS * strength,
                    )
                ripples = (ripples + burst).takeLast(MAX_RIPPLES)
            }
        }
        pruneRipples()
    }

    private fun follow(
        current: Float,
        target: Float,
        attack: Float,
        release: Float,
    ): Float {
        val coefficient = if (target > current) attack else release
        return current + (target - current) * coefficient
    }

    private fun pruneRipples() {
        if (ripples.isEmpty()) return
        val alive = ripples.filter { clockSeconds - it.bornAt < it.lifetime }
        if (alive.size != ripples.size) ripples = alive
    }

    private companion object {
        const val MAX_RIPPLES = 4
        const val MIN_ONSET_STRENGTH = 0.28f
        const val ATTACK_TAU_SECONDS = 0.02f
        const val RELEASE_TAU_SECONDS = 0.22f
        const val ONSET_TAU_SECONDS = 0.12f
        const val BEAT_PULSE_TAU_SECONDS = 0.2f
        const val RIPPLE_MIN_LIFETIME_SECONDS = 0.3f
        const val RIPPLE_LIFETIME_SPAN_SECONDS = 0.18f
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
