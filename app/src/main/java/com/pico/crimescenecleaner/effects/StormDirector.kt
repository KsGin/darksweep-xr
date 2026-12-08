package com.pico.crimescenecleaner.effects

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

data class StormTickOutput(
    /** Vertical scroll offset in meters for the translucent window rain streak curtain (seamless wrap). */
    val rainOffsetY: Float,
    /** Normalized lightning flash intensity [0..1] for briefly brightening window rain & skyline mood. */
    val lightningFlash: Float,
    /** True on the exact frame distant rolling thunder audio should play (~0.85s after flash). */
    val triggerThunderAudio: Boolean,
)

/**
 * Pure-Kotlin living noir storm pacing controller (rain curtain drift + periodic double-flash
 * distant lightning + realistic speed-of-sound delayed thunder rumble). Deterministic & JVM-testable.
 */
class StormDirector {
    private var rainPhaseSec = 0f
    private var stormCycleSec = 0f
    private var nextFlashAtSec = 14.0f
    private var flashTimerSec = -1f
    private var thunderDelaySec = -1f
    private var flashCount = 0

    fun reset() {
        rainPhaseSec = 0f
        stormCycleSec = 0f
        nextFlashAtSec = 14.0f
        flashTimerSec = -1f
        thunderDelaySec = -1f
        flashCount = 0
    }

    fun step(dtSeconds: Float): StormTickOutput {
        val dt = dtSeconds.coerceIn(0f, 0.1f)
        rainPhaseSec = (rainPhaseSec + dt) % RAIN_LOOP_PERIOD_SEC
        // Gentle downward fall behind window opening (-0.08m .. +0.16m -> completely hidden behind interior wall frame!)
        val rainY = 0.16f - (rainPhaseSec / RAIN_LOOP_PERIOD_SEC) * 0.24f

        stormCycleSec += dt
        if (flashTimerSec < 0f && stormCycleSec >= nextFlashAtSec) {
            flashTimerSec = 0f
            thunderDelaySec = THUNDER_LAG_SEC
            flashCount++
            // Vary storm cadence naturally between 22s and 34s without randomness flake
            val interval = when (flashCount % 3) {
                1 -> 26.0f
                2 -> 32.0f
                else -> 23.0f
            }
            nextFlashAtSec = stormCycleSec + interval
        }

        var flashIntensity = 0f
        if (flashTimerSec >= 0f) {
            flashTimerSec += dt
            flashIntensity = when {
                flashTimerSec < 0.09f -> sin((flashTimerSec / 0.09f) * PI.toFloat())
                flashTimerSec < 0.15f -> 0.14f
                flashTimerSec < 0.28f -> sin(((flashTimerSec - 0.15f) / 0.13f) * PI.toFloat()) * 0.72f
                else -> {
                    flashTimerSec = -1f
                    0f
                }
            }
        }

        var playThunder = false
        if (thunderDelaySec >= 0f) {
            thunderDelaySec -= dt
            if (thunderDelaySec <= 0f) {
                thunderDelaySec = -1f
                playThunder = true
            }
        }

        return StormTickOutput(
            rainOffsetY = rainY,
            lightningFlash = flashIntensity.coerceIn(0f, 1f),
            triggerThunderAudio = playThunder,
        )
    }

    companion object {
        const val RAIN_LOOP_PERIOD_SEC = 0.58f
        const val THUNDER_LAG_SEC = 0.82f
    }
}

data class ToolEquipOffset(
    val offsetY: Float,
    val offsetZ: Float,
    val pitchDeg: Float,
)

/**
 * Pure-Kotlin damped overshoot equip spring when switching first-person tools (A/B buttons).
 * Gives each tool draw crisp mechanical weight instead of a 1-frame instant mesh pop!
 */
class ToolEquipSpring {
    private var elapsedSec: Float = DURATION_SEC
    val isAnimating: Boolean
        get() = elapsedSec < DURATION_SEC

    fun triggerDraw() {
        elapsedSec = 0f
    }

    fun resetSettled() {
        elapsedSec = DURATION_SEC
    }

    fun step(dtSeconds: Float): ToolEquipOffset {
        if (elapsedSec >= DURATION_SEC) return ToolEquipOffset(0f, 0f, 0f)
        elapsedSec = (elapsedSec + dtSeconds.coerceIn(0f, 0.1f)).coerceAtMost(DURATION_SEC)
        val u = (elapsedSec / DURATION_SEC).coerceIn(0f, 1f)
        if (u >= 1f) return ToolEquipOffset(0f, 0f, 0f)
        // Underdamped spring envelope: rises from -0.075m hip offset with subtle +12% upward snap overshoot
        val decay = exp((-5.6f * u).toDouble()).toFloat()
        val wave = decay * kotlin.math.cos((u * 1.45f * PI).toDouble()).toFloat()
        return ToolEquipOffset(
            offsetY = -0.078f * wave,
            offsetZ = 0.052f * wave,
            pitchDeg = -22f * wave,
        )
    }

    companion object {
        const val DURATION_SEC = 0.22f
    }
}
