package com.pico.crimescenecleaner.locomotion

import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/** Physical mass & spring-damper tuning profile per grabbable prop category. */
enum class CarryMassProfile(
    val massKg: Float,
    val stiffness: Float,
    val damping: Float,
    val swayTiltDegPerMps: Float,
    val pickupSagMeters: Float,
    val carryHapticLevel: Int,
    val carryHapticFreq: Int,
) {
    LIGHT_WALL(massKg = 4f, stiffness = 142f, damping = 22.8f, swayTiltDegPerMps = 1.4f, pickupSagMeters = 0.012f, carryHapticLevel = 135, carryHapticFreq = 230),
    MEDIUM_FURN(massKg = 10f, stiffness = 116f, damping = 19.8f, swayTiltDegPerMps = 2.8f, pickupSagMeters = 0.026f, carryHapticLevel = 175, carryHapticFreq = 190),
    HEAVY_FURN(massKg = 24f, stiffness = 84f, damping = 16.8f, swayTiltDegPerMps = 4.0f, pickupSagMeters = 0.042f, carryHapticLevel = 212, carryHapticFreq = 152),
    UTILITY(massKg = 13f, stiffness = 112f, damping = 19.6f, swayTiltDegPerMps = 2.5f, pickupSagMeters = 0.028f, carryHapticLevel = 165, carryHapticFreq = 180),
    HEAVY_BODY(massKg = 68f, stiffness = 56f, damping = 14.2f, swayTiltDegPerMps = 4.8f, pickupSagMeters = 0.068f, carryHapticLevel = 240, carryHapticFreq = 116),
}

data class HapticPulseSpec(
    val level: Int,
    val frequency: Int,
    val durationMs: Int,
)

/**
 * Second-order critically/under-damped spring state for weighted VR object carrying.
 * Gives every prop authentic inertia, lift sag, velocity sway, and grounded release feel.
 */
class SpringCarryState(
    initialPos: Vector3,
    val profile: CarryMassProfile,
) {
    var position: Vector3 = initialPos
        private set
    var velocity: Vector3 = Vector3.ZERO
        private set
    private var liftTimer: Float = 0f

    fun reset(pos: Vector3) {
        position = pos
        velocity = Vector3.ZERO
        liftTimer = 0f
    }

    /** Advances spring-damper integration toward [targetPos] with stable sub-stepping. */
    fun step(targetPos: Vector3, dtSeconds: Float): Vector3 {
        val dt = dtSeconds.coerceIn(0.001f, 0.05f)
        liftTimer += dt
        // Brief downward weight sag right after grabbing that smoothly lifts into carry height
        val sag = if (liftTimer < 0.35f) {
            val k = 1f - (liftTimer / 0.35f)
            -profile.pickupSagMeters * k * k
        } else {
            0f
        }
        val goalX = targetPos.x
        val goalY = targetPos.y + sag
        val goalZ = targetPos.z

        // Semi-implicit Euler in 2 sub-steps -> unconditionally stable across 60..120Hz
        val subDt = dt * 0.5f
        var px = position.x
        var py = position.y
        var pz = position.z
        var vx = velocity.x
        var vy = velocity.y
        var vz = velocity.z

        repeat(2) {
            val ax = (goalX - px) * profile.stiffness - vx * profile.damping
            val ay = (goalY - py) * profile.stiffness - vy * profile.damping
            val az = (goalZ - pz) * profile.stiffness - vz * profile.damping
            vx = (vx + ax * subDt).coerceIn(-6.5f, 6.5f)
            vy = (vy + ay * subDt).coerceIn(-6.5f, 6.5f)
            vz = (vz + az * subDt).coerceIn(-6.5f, 6.5f)
            px += vx * subDt
            py += vy * subDt
            pz += vz * subDt
        }

        position = Vector3(px, py, pz)
        velocity = Vector3(vx, vy, vz)
        return position
    }

    /** Velocity-driven pitch/roll inertia tilt (returns zeroed tilt when magnetically locked). */
    fun computeInertiaEuler(baseEuler: EulerAngles, lockedToBlueprint: Boolean, isWallPainting: Boolean): EulerAngles {
        if (lockedToBlueprint) return baseEuler
        if (isWallPainting) {
            val swingRoll = (-velocity.x * profile.swayTiltDegPerMps * 2.2f).coerceIn(-7.5f, 7.5f)
            return EulerAngles(baseEuler.pitch, baseEuler.yaw, (baseEuler.roll + swingRoll).coerceIn(-45f, 45f))
        }
        val pitchTilt = (velocity.z * profile.swayTiltDegPerMps).coerceIn(-7.5f, 7.5f)
        val rollTilt = (-velocity.x * profile.swayTiltDegPerMps).coerceIn(-7.5f, 7.5f)
        return EulerAngles(baseEuler.pitch + pitchTilt, baseEuler.yaw, baseEuler.roll + rollTilt)
    }

    fun horizontalSpeedMps(): Float = sqrt(velocity.x * velocity.x + velocity.z * velocity.z)
}

/**
 * Pure-Kotlin physical drop-settle curve and layered XR controller haptic synthesizer.
 */
object CarryPhysicsSolver {

    fun massProfileForProp(propId: String): CarryMassProfile = when {
        propId == "body" || propId.startsWith("body") -> CarryMassProfile.HEAVY_BODY
        propId == "table" || propId.startsWith("table") || propId.startsWith("cart") -> CarryMassProfile.HEAVY_FURN
        propId == "painting" || propId.startsWith("painting") -> CarryMassProfile.LIGHT_WALL
        propId == "bucket" || propId == "work_light" -> CarryMassProfile.UTILITY
        else -> CarryMassProfile.MEDIUM_FURN
    }

    /**
     * Computes damped landing height offset for a dropped prop settling from [startY] onto [floorY].
     * Reaches exact [floorY] at `tNorm >= 1f` with a subtle physical micro-settle impact around `tNorm = 0.65`.
     */
    fun computeDropSettleY(startY: Float, floorY: Float, tNorm: Float, massKg: Float): Float {
        val t = tNorm.coerceIn(0f, 1f)
        if (t >= 1f) return floorY
        val dropDelta = (startY - floorY).coerceAtLeast(0f)
        // Gravity fall for first 62% of duration, then damped weight settle bounce for last 38%
        if (t < 0.62f) {
            val u = t / 0.62f
            return floorY + dropDelta * (1f - u * u)
        }
        val b = (t - 0.62f) / 0.38f
        val bounceScale = (0.14f / (1f + massKg * 0.04f)).coerceIn(0.02f, 0.12f)
        val dampedWave = sin(b * Math.PI.toFloat()) * exp(-b * 2.2f)
        return floorY + dropDelta * bounceScale * dampedWave
    }

    /** Layered haptic for High-Pressure Washer: ignition punch -> sustained jet (+35% on blood) -> low-tank sputter. */
    fun washerSprayHaptic(
        isInitialTriggerBurst: Boolean,
        pressureNormalized: Float,
        hittingBlood: Boolean,
    ): HapticPulseSpec {
        if (isInitialTriggerBurst) {
            return HapticPulseSpec(level = 215, frequency = 265, durationMs = 42)
        }
        if (pressureNormalized < 0.18f) {
            return HapticPulseSpec(level = 72, frequency = 118, durationMs = 26)
        }
        val base = (92f + pressureNormalized * 46f) * if (hittingBlood) 1.32f else 1.0f
        val freq = if (hittingBlood) 248 else 218
        return HapticPulseSpec(
            level = base.toInt().coerceIn(80, 195),
            frequency = freq,
            durationMs = 24,
        )
    }

    /** Layered haptic for Bio-Foam Sprayer: soft bubbly low-mid froth hum (96..132 Hz), distinct from washer's sharp 240Hz jet. */
    fun foamSprayHaptic(hittingBlood: Boolean, tankNormalized: Float): HapticPulseSpec {
        val base = if (hittingBlood) 114 else 72
        val scaled = (base * (0.68f + 0.32f * tankNormalized.coerceIn(0f, 1f))).toInt()
        return HapticPulseSpec(
            level = scaled.coerceIn(50, 128),
            frequency = if (hittingBlood) 128 else 96,
            durationMs = 24,
        )
    }

    /** Dynamic turbine-pitch haptic for Cyber Vac-X9: frequency ramps 132Hz -> 284Hz as tank fills so players feel canister load! */
    fun vacSuctionHaptic(
        hittingLiquid: Boolean,
        dirtinessNormalized: Float,
        blockedOrFull: Boolean = false,
    ): HapticPulseSpec {
        if (blockedOrFull) {
            return HapticPulseSpec(level = 116, frequency = 112, durationMs = 28)
        }
        val fill = dirtinessNormalized.coerceIn(0f, 1f)
        val freq = (132f + fill * 148f + if (hittingLiquid) 18f else 0f).toInt().coerceIn(130, 290)
        val level = (if (hittingLiquid) 124f + fill * 58f else 54f + fill * 36f).toInt().coerceIn(48, 196)
        return HapticPulseSpec(
            level = level,
            frequency = freq,
            durationMs = if (hittingLiquid) 24 else 18,
        )
    }

    /** Tactile contrast between feather-light evidence/trash pickup and heavy 68kg body tractor pull. */
    fun gravTractorPulseHaptic(profile: CarryMassProfile, lockedToBlueprint: Boolean): HapticPulseSpec {
        if (lockedToBlueprint) {
            return HapticPulseSpec(level = 148, frequency = 235, durationMs = 26)
        }
        val isHeavy = profile.massKg >= 20f
        return HapticPulseSpec(
            level = if (isHeavy) 168 else 98,
            frequency = if (isHeavy) 108 else 212,
            durationMs = if (isHeavy) 30 else 20,
        )
    }

    /** Subtle low-frequency physical strain pulse while walking with heavy Body Bag or Coffee Table. */
    fun heavyCarryStrainHaptic(profile: CarryMassProfile, moveSpeedMps: Float): HapticPulseSpec? {
        if (profile.massKg < 18f || moveSpeedMps < 0.35f) return null
        val intensity = (34f + moveSpeedMps * (if (profile == CarryMassProfile.HEAVY_BODY) 26f else 16f))
            .toInt()
            .coerceIn(34, 96)
        return HapticPulseSpec(
            level = intensity,
            frequency = if (profile == CarryMassProfile.HEAVY_BODY) 96 else 128,
            durationMs = 26,
        )
    }

    /** Weighted ground-impact thud haptic when setting down or snapping a prop. */
    fun dropImpactHaptic(profile: CarryMassProfile, snappedToBlueprint: Boolean): HapticPulseSpec {
        if (snappedToBlueprint) {
            return HapticPulseSpec(
                level = (profile.carryHapticLevel + 18).coerceAtMost(245),
                frequency = 205,
                durationMs = 58,
            )
        }
        return HapticPulseSpec(
            level = (profile.carryHapticLevel - 15).coerceIn(110, 225),
            frequency = (profile.carryHapticFreq - 12).coerceIn(95, 210),
            durationMs = 44,
        )
    }
}
