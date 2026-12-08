package com.pico.crimescenecleaner.locomotion

import com.pico.crimescenecleaner.core.Aabb2D
import com.pico.crimescenecleaner.core.CleanableSurfaceSpec
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class ObbTarget(
    val id: String,
    val worldPos: Vector3,
    val worldQuat: Quat,
    val localCenterY: Float,
    val boxSize: Vector3,
)

data class AnalyticPropHit(
    val id: String,
    val worldPos: Vector3,
    val distance: Float,
    val fromDirectRay: Boolean,
)

data class AnalyticSurfaceHit(
    val surfaceId: String,
    val worldPos: Vector3,
    val distance: Float,
    val isWall: Boolean,
)

/**
 * Pure-Kotlin, zero-frame-lag analytic Ray-vs-OBB & Ray-vs-Cleanable-Surface solver
 * in Apartment World coordinates. Immune to ECS moving-root physics broadphase latency
 * and thin-plane raycast misses, and 100% deterministic in JVM playthrough tests.
 */
object WorldRaycastSolver {
    private const val EPS = 1e-5f

    /** Rotates vector [v] by the conjugate (inverse) of unit quaternion [q]. */
    fun rotateByInverseQuat(q: Quat, v: Vector3): Vector3 {
        val inv = Quat(-q.x, -q.y, -q.z, q.w)
        return inv.rotateVector(v)
    }

    /**
     * Exact slab ray-vs-AABB intersection in local box space centered at `(0, localCenterY, 0)`.
     * Returns hit distance `t >= 0` along normalized ray direction, or null if no hit in `[0..maxLen]`.
     */
    fun intersectRayObb(
        rayOriginWorld: Vector3,
        rayDirWorld: Vector3,
        target: ObbTarget,
        maxLen: Float,
    ): Float? {
        val relOrigin = Vector3(
            rayOriginWorld.x - target.worldPos.x,
            rayOriginWorld.y - target.worldPos.y,
            rayOriginWorld.z - target.worldPos.z,
        )
        val localOrigin = rotateByInverseQuat(target.worldQuat, relOrigin)
        val localDir = rotateByInverseQuat(target.worldQuat, rayDirWorld)

        val hx = target.boxSize.x * 0.5f
        val hy = target.boxSize.y * 0.5f
        val hz = target.boxSize.z * 0.5f
        val minX = -hx
        val maxX = hx
        val minY = target.localCenterY - hy
        val maxY = target.localCenterY + hy
        val minZ = -hz
        val maxZ = hz

        var tMin = 0f
        var tMax = maxLen

        // X slab
        if (abs(localDir.x) < EPS) {
            if (localOrigin.x < minX || localOrigin.x > maxX) return null
        } else {
            val invD = 1f / localDir.x
            var t1 = (minX - localOrigin.x) * invD
            var t2 = (maxX - localOrigin.x) * invD
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            tMin = max(tMin, t1)
            tMax = min(tMax, t2)
            if (tMin > tMax) return null
        }

        // Y slab
        if (abs(localDir.y) < EPS) {
            if (localOrigin.y < minY || localOrigin.y > maxY) return null
        } else {
            val invD = 1f / localDir.y
            var t1 = (minY - localOrigin.y) * invD
            var t2 = (maxY - localOrigin.y) * invD
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            tMin = max(tMin, t1)
            tMax = min(tMax, t2)
            if (tMin > tMax) return null
        }

        // Z slab
        if (abs(localDir.z) < EPS) {
            if (localOrigin.z < minZ || localOrigin.z > maxZ) return null
        } else {
            val invD = 1f / localDir.z
            var t1 = (minZ - localOrigin.z) * invD
            var t2 = (maxZ - localOrigin.z) * invD
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            tMin = max(tMin, t1)
            tMax = min(tMax, t2)
            if (tMin > tMax) return null
        }

        return if (tMin in 0f..maxLen) tMin else null
    }

    /**
     * Checks whether a 2D segment in XZ from [a] to [b] crosses any full-height architectural wall/fridge blocker
     * so players cannot pick props through solid partition walls.
     */
    fun isOccludedByFullHeightWall(
        a: Vector3,
        b: Vector3,
        wallBlockers: List<Aabb2D>,
    ): Boolean {
        val dx = b.x - a.x
        val dz = b.z - a.z
        val segLen = sqrt(dx * dx + dz * dz)
        if (segLen < 0.05f) return false
        for (box in wallBlockers) {
            var tMin = 0.02f
            var tMax = 0.96f
            if (abs(dx) < EPS) {
                if (a.x < box.minX || a.x > box.maxX) continue
            } else {
                var t1 = (box.minX - a.x) / dx
                var t2 = (box.maxX - a.x) / dx
                if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
                tMin = max(tMin, t1)
                tMax = min(tMax, t2)
                if (tMin > tMax) continue
            }
            if (abs(dz) < EPS) {
                if (a.z < box.minZ || a.z > box.maxZ) continue
            } else {
                var t1 = (box.minZ - a.z) / dz
                var t2 = (box.maxZ - a.z) / dz
                if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
                tMin = max(tMin, t1)
                tMax = min(tMax, t2)
                if (tMin > tMax) continue
            }
            return true
        }
        return false
    }

    /**
     * Finds the nearest visible prop hit along `(rayOriginWorld, rayDirWorld)` using exact OBBs first,
     * followed by direct hand reach (<0.42m) and tight cone assist (<9.5°) for micro floor items.
     */
    fun raycastProps(
        rayOriginWorld: Vector3,
        rayDirWorld: Vector3,
        targets: List<ObbTarget>,
        wallBlockers: List<Aabb2D>,
        maxLen: Float = 3.60f,
    ): AnalyticPropHit? {
        val dir = rayDirWorld.normalize()
        var bestDirect: AnalyticPropHit? = null
        for (t in targets) {
            val hitT = intersectRayObb(rayOriginWorld, dir, t, maxLen) ?: continue
            val hitPos = Vector3(
                rayOriginWorld.x + dir.x * hitT,
                rayOriginWorld.y + dir.y * hitT,
                rayOriginWorld.z + dir.z * hitT,
            )
            if (isOccludedByFullHeightWall(rayOriginWorld, hitPos, wallBlockers)) continue
            if (bestDirect == null || hitT < bestDirect.distance) {
                bestDirect = AnalyticPropHit(t.id, hitPos, hitT, fromDirectRay = true)
            }
        }
        if (bestDirect != null) return bestDirect

        // Fallback: tight touch (<0.22m) OR narrow cone assist (<4.8 deg) strictly for tiny micro items (casings/knife/phone/trash).
        // Large furniture/body/bucket MUST be hit directly by the ray (no off-axis hijacking!).
        var bestAssist: AnalyticPropHit? = null
        var bestScore = Float.MAX_VALUE
        for (t in targets) {
            val maxDim = max(t.boxSize.x, max(t.boxSize.y, t.boxSize.z))
            val isMicroProp = maxDim <= 0.48f
            val centerOff = t.worldQuat.rotateVector(Vector3(0f, t.localCenterY, 0f))
            val center = Vector3(
                t.worldPos.x + centerOff.x,
                t.worldPos.y + centerOff.y,
                t.worldPos.z + centerOff.z,
            )
            val dx = center.x - rayOriginWorld.x
            val dy = center.y - rayOriginWorld.y
            val dz = center.z - rayOriginWorld.z
            val d = sqrt(dx * dx + dy * dy + dz * dz)
            if (d > maxLen) continue
            if (isOccludedByFullHeightWall(rayOriginWorld, center, wallBlockers)) continue

            if (d < 0.22f) {
                if (d < bestScore) {
                    bestScore = d
                    bestAssist = AnalyticPropHit(t.id, center, d, fromDirectRay = false)
                }
                continue
            }
            if (!isMicroProp || d > 2.60f) continue
            val dot = (dx * dir.x + dy * dir.y + dz * dir.z) / d.coerceAtLeast(0.01f)
            if (dot > 0.9965f) {
                val score = d * (1.01f - dot)
                if (score < bestScore) {
                    bestScore = score
                    bestAssist = AnalyticPropHit(t.id, center, d, fromDirectRay = true)
                }
            }
        }
        return bestAssist
    }

    /**
     * Exact zero-lag analytic ray intersection against all cleanable floor & wall surfaces.
     * Respects partition-wall occlusion so players cannot spray through the bathroom wall.
     */
    fun raycastCleanableSurface(
        rayOriginWorld: Vector3,
        rayDirWorld: Vector3,
        surfaces: List<CleanableSurfaceSpec>,
        wallBlockers: List<Aabb2D>,
        maxLen: Float,
    ): AnalyticSurfaceHit? {
        val dir = rayDirWorld.normalize()
        var best: AnalyticSurfaceHit? = null

        for (spec in surfaces) {
            if (spec.isFloor) {
                if (dir.y >= -0.02f) continue
                val t = (spec.yBottom - rayOriginWorld.y) / dir.y
                if (t < 0.08f || t > maxLen) continue
                val hx = rayOriginWorld.x + dir.x * t
                val hz = rayOriginWorld.z + dir.z * t
                if (hx < spec.minX || hx > spec.maxX || hz < spec.minZ || hz > spec.maxZ) continue
                val hitPos = Vector3(hx, spec.yBottom, hz)
                if (isOccludedByFullHeightWall(rayOriginWorld, hitPos, wallBlockers)) continue
                if (best == null || t < best.distance) {
                    best = AnalyticSurfaceHit(spec.id, hitPos, t, isWall = false)
                }
            } else {
                // Vertical North Wall facing +Z (ray must travel toward -Z)
                if (dir.z >= -0.02f) continue
                val t = (spec.minZ - rayOriginWorld.z) / dir.z
                if (t < 0.08f || t > maxLen) continue
                val hx = rayOriginWorld.x + dir.x * t
                val hy = rayOriginWorld.y + dir.y * t
                if (hx < spec.minX || hx > spec.maxX || hy < spec.yBottom || hy > spec.yTop) continue
                val hitPos = Vector3(hx, hy, spec.minZ)
                if (isOccludedByFullHeightWall(rayOriginWorld, hitPos, wallBlockers)) continue
                if (best == null || t < best.distance) {
                    best = AnalyticSurfaceHit(spec.id, hitPos, t, isWall = true)
                }
            }
        }
        return best
    }
}
