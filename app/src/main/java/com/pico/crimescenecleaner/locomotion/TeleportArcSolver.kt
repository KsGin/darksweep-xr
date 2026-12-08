package com.pico.crimescenecleaner.locomotion

import com.pico.crimescenecleaner.core.Aabb2D
import com.pico.crimescenecleaner.core.Vec2f
import com.pico.spatial.core.math.Vector3
import kotlin.math.abs
import kotlin.math.sqrt

/** User-selectable VR locomotion style (comfort smooth walk is default; teleport toggleable anytime). */
enum class LocomotionMode(val label: String) {
    COMFORT_SMOOTH("防晕慢走"),
    TELEPORT("弧线瞬移"),
}

data class TeleportArcResult(
    val points: List<Vector3>,
    val landingPos: Vec2f?,
    val isValid: Boolean,
)

/**
 * Pure-Kotlin ballistic parabolic teleport arc solver in Apartment World space.
 * Respects interior apartment perimeter, wall blockers (cannot teleport through walls),
 * and furniture colliders via [RoomCollisionSolver].
 */
object TeleportArcSolver {
    const val ARC_SAMPLE_COUNT = 12
    private const val LAUNCH_SPEED_MPS = 5.2f
    private const val GRAVITY_MPS2 = 9.8f
    private const val MAX_FLIGHT_SEC = 1.15f
    private const val STEP_DT = 0.045f
    private const val MAX_HORIZ_RANGE_M = 4.35f
    private const val TELEPORT_PLAYER_RADIUS = 0.30f

    private val defaultApartmentZones = listOf(
        Aabb2D(-3.12f, 4.68f, -3.12f, 1.46f, "DefaultMain"),
        Aabb2D(-1.32f, 1.32f, 1.30f, 3.48f, "DefaultFoyer"),
    )

    private fun isInsideWalkableZones(x: Float, z: Float, zones: List<Aabb2D>): Boolean =
        zones.any { b -> x in b.minX..b.maxX && z in b.minZ..b.maxZ }

    fun traceArc(
        originWorld: Vector3,
        aimDirWorld: Vector3,
        colliders: List<Aabb2D>,
        wallBlockers: List<Aabb2D>,
        walkableZones: List<Aabb2D> = defaultApartmentZones,
    ): TeleportArcResult {
        val dir = aimDirWorld.normalize()
        // Clamp extreme upward/downward pitch slightly so arc feels effortless from natural wrist angles
        val clampedY = dir.y.coerceIn(-0.85f, 0.58f)
        val horizScale = sqrt((1f - clampedY * clampedY).coerceAtLeast(0.04f))
        val rawHoriz = sqrt(dir.x * dir.x + dir.z * dir.z).coerceAtLeast(1e-4f)
        val vx = (dir.x / rawHoriz) * horizScale * LAUNCH_SPEED_MPS
        val vy = clampedY * LAUNCH_SPEED_MPS
        val vz = (dir.z / rawHoriz) * horizScale * LAUNCH_SPEED_MPS

        val rawPoints = ArrayList<Vector3>(28)
        var prev = Vector3(originWorld.x, originWorld.y.coerceAtLeast(0.15f), originWorld.z)
        rawPoints.add(prev)

        var hitFloorPos: Vector3? = null
        var blockedByWall = false
        var t = 0f
        while (t < MAX_FLIGHT_SEC) {
            val nextT = t + STEP_DT
            val nx = originWorld.x + vx * nextT
            val ny = originWorld.y.coerceAtLeast(0.15f) + vy * nextT - 0.5f * GRAVITY_MPS2 * nextT * nextT
            val nz = originWorld.z + vz * nextT
            val candidate = Vector3(nx, ny, nz)

            if (WorldRaycastSolver.isOccludedByFullHeightWall(prev, candidate, wallBlockers)) {
                blockedByWall = true
                rawPoints.add(Vector3((prev.x + nx) * 0.5f, ((prev.y + ny) * 0.5f).coerceAtLeast(0.05f), (prev.z + nz) * 0.5f))
                break
            }

            if (ny <= 0.01f && prev.y > 0.01f) {
                val frac = ((prev.y - 0.01f) / (prev.y - ny).coerceAtLeast(1e-4f)).coerceIn(0f, 1f)
                val hx = prev.x + (nx - prev.x) * frac
                val hz = prev.z + (nz - prev.z) * frac
                val floorHit = Vector3(hx, 0.02f, hz)
                if (WorldRaycastSolver.isOccludedByFullHeightWall(prev, floorHit, wallBlockers)) {
                    blockedByWall = true
                } else {
                    hitFloorPos = floorHit
                    rawPoints.add(floorHit)
                }
                break
            }

            rawPoints.add(candidate)
            prev = candidate
            t = nextT

            val horizDist = sqrt((nx - originWorld.x) * (nx - originWorld.x) + (nz - originWorld.z) * (nz - originWorld.z))
            if (horizDist > MAX_HORIZ_RANGE_M) break
        }

        val sampled = resamplePolyline(rawPoints, ARC_SAMPLE_COUNT)
        val floorPt = hitFloorPos ?: return TeleportArcResult(sampled, landingPos = null, isValid = false)
        if (blockedByWall) return TeleportArcResult(sampled, landingPos = Vec2f(floorPt.x, floorPt.z), isValid = false)

        val horizRange = sqrt((floorPt.x - originWorld.x) * (floorPt.x - originWorld.x) + (floorPt.z - originWorld.z) * (floorPt.z - originWorld.z))
        if (horizRange < 0.35f || horizRange > MAX_HORIZ_RANGE_M) {
            return TeleportArcResult(sampled, landingPos = Vec2f(floorPt.x, floorPt.z), isValid = false)
        }

        // Slide landing candidate gently clear of furniture/wall margins, then verify it didn't get ejected far away
        val resolved = RoomCollisionSolver.moveAndSlide(
            current = Vec2f(floorPt.x, floorPt.z),
            delta = Vec2f(0f, 0f),
            colliders = colliders,
            playerRadius = TELEPORT_PLAYER_RADIUS,
        )
        val pushDist = sqrt((resolved.x - floorPt.x) * (resolved.x - floorPt.x) + (resolved.z - floorPt.z) * (resolved.z - floorPt.z))
        val valid = isInsideWalkableZones(resolved.x, resolved.z, walkableZones) &&
            pushDist <= 0.42f &&
            !WorldRaycastSolver.isOccludedByFullHeightWall(
                Vector3(originWorld.x, 0.5f, originWorld.z),
                Vector3(resolved.x, 0.5f, resolved.z),
                wallBlockers,
            )

        return TeleportArcResult(
            points = sampled,
            landingPos = resolved,
            isValid = valid,
        )
    }

    private fun resamplePolyline(pts: List<Vector3>, count: Int): List<Vector3> {
        if (pts.isEmpty()) return emptyList()
        if (pts.size == 1 || count <= 1) return List(count) { pts.first() }
        val result = ArrayList<Vector3>(count)
        val lastIdx = pts.lastIndex
        for (i in 0 until count) {
            val u = (i.toFloat() / (count - 1).coerceAtLeast(1)) * lastIdx
            val idx0 = u.toInt().coerceIn(0, lastIdx)
            val idx1 = (idx0 + 1).coerceIn(0, lastIdx)
            val frac = u - idx0
            val a = pts[idx0]
            val b = pts[idx1]
            result.add(
                Vector3(
                    a.x + (b.x - a.x) * frac,
                    a.y + (b.y - a.y) * frac,
                    a.z + (b.z - a.z) * frac,
                )
            )
        }
        return result
    }
}

data class ComfortOverlayFrame(
    val vignetteOpacity: Float,
    val blinkOpacity: Float,
)

/**
 * Pure-Kotlin VR comfort vignette & blink-fade transition controller.
 * - Smoothly ramps peripheral vignette opacity proportional to virtual locomotion speed (0 when standing still).
 * - Runs crisp 110ms–240ms black blink fades for snap turns, teleports, and camera vantage transitions,
 *   executing the discrete pose jump cleanly at the darkest midpoint of the blink.
 */
class ComfortVignetteController {
    var currentVignetteAlpha: Float = 0f
        private set
    var currentBlinkAlpha: Float = 0f
        private set

    private var blinkActive: Boolean = false
    private var blinkElapsed: Float = 0f
    private var blinkDuration: Float = 0.14f
    private var blinkPeakAlpha: Float = 0.94f
    private var blinkActionFired: Boolean = false
    private var onBlinkPeakAction: (() -> Unit)? = null

    val isBlinking: Boolean
        get() = blinkActive

    fun reset() {
        currentVignetteAlpha = 0f
        currentBlinkAlpha = 0f
        blinkActive = false
        blinkElapsed = 0f
        blinkActionFired = false
        onBlinkPeakAction = null
    }

    /** Triggers a smooth fade-to-black blink and invokes [onPeak] right at peak darkness. */
    fun triggerBlink(
        durationSec: Float = 0.13f,
        peakAlpha: Float = 0.94f,
        onPeak: () -> Unit,
    ) {
        // If another blink had an unfired peak action, flush it cleanly before starting the new blink
        if (blinkActive && !blinkActionFired) {
            blinkActionFired = true
            onBlinkPeakAction?.invoke()
        }
        blinkActive = true
        blinkElapsed = 0f
        blinkDuration = durationSec.coerceIn(0.08f, 0.40f)
        blinkPeakAlpha = peakAlpha.coerceIn(0.35f, 1.0f)
        blinkActionFired = false
        onBlinkPeakAction = onPeak
    }

    fun step(
        dtSeconds: Float,
        moveIntensity: Float,
        vignetteEnabled: Boolean,
    ): ComfortOverlayFrame {
        val dt = dtSeconds.coerceIn(0f, 0.08f)

        // 1. Peripheral comfort vignette: fast ramp-in when walking starts, gentle smooth release when stopping
        val targetVig = if (vignetteEnabled && moveIntensity > 0.04f) {
            (0.24f + moveIntensity.coerceIn(0f, 1f) * 0.66f).coerceIn(0f, 0.90f)
        } else {
            0f
        }
        val vigRate = if (targetVig > currentVignetteAlpha) 10.5f else 5.5f
        val vigStep = (dt * vigRate).coerceIn(0f, 1f)
        currentVignetteAlpha += (targetVig - currentVignetteAlpha) * vigStep
        if (abs(currentVignetteAlpha) < 0.004f && targetVig == 0f) {
            currentVignetteAlpha = 0f
        }

        // 2. Blink fade curve (symmetric smooth triangle/sine peak; executes pose jump at t >= 0.5)
        if (blinkActive) {
            blinkElapsed += dt
            val half = blinkDuration * 0.5f
            if (!blinkActionFired && blinkElapsed >= half) {
                blinkActionFired = true
                val action = onBlinkPeakAction
                onBlinkPeakAction = null
                action?.invoke()
            }
            if (blinkElapsed >= blinkDuration) {
                blinkActive = false
                currentBlinkAlpha = 0f
            } else {
                val norm = if (blinkElapsed <= half) {
                    (blinkElapsed / half).coerceIn(0f, 1f)
                } else {
                    (1f - (blinkElapsed - half) / half).coerceIn(0f, 1f)
                }
                // Smoothstep ease so blink feels natural rather than harsh
                val smooth = norm * norm * (3f - 2f * norm)
                currentBlinkAlpha = smooth * blinkPeakAlpha
            }
        } else {
            currentBlinkAlpha = 0f
        }

        return ComfortOverlayFrame(
            vignetteOpacity = currentVignetteAlpha,
            blinkOpacity = currentBlinkAlpha,
        )
    }
}
