package com.pico.crimescenecleaner.locomotion

import com.pico.crimescenecleaner.core.Aabb2D
import com.pico.crimescenecleaner.core.Vec2f
import kotlin.math.sqrt

/**
 * Resolves 2D circle-vs-AABB wall & fixture collisions with smooth wall sliding
 * so first-person VR locomotion never clips outside apartment walls or through kitchen/tub.
 */
object RoomCollisionSolver {

    fun moveAndSlide(
        current: Vec2f,
        delta: Vec2f,
        colliders: List<Aabb2D>,
        playerRadius: Float = 0.28f,
    ): Vec2f {
        var px = current.x + delta.x
        var pz = current.z + delta.z

        // 3 iterative projection passes cleanly handle corners (bathroom doorway & foyer walls)
        repeat(3) {
            for (box in colliders) {
                val closestX = px.coerceIn(box.minX, box.maxX)
                val closestZ = pz.coerceIn(box.minZ, box.maxZ)
                val dx = px - closestX
                val dz = pz - closestZ
                val distSq = dx * dx + dz * dz

                if (distSq < playerRadius * playerRadius) {
                    if (distSq > 1e-6f) {
                        val dist = sqrt(distSq)
                        val push = playerRadius - dist
                        px += (dx / dist) * push
                        pz += (dz / dist) * push
                    } else {
                        // Inside AABB fallback: push out along shallowest penetration axis
                        val leftPen = px - box.minX
                        val rightPen = box.maxX - px
                        val topPen = pz - box.minZ
                        val botPen = box.maxZ - pz
                        val minPen = minOf(leftPen, rightPen, topPen, botPen)
                        when (minPen) {
                            leftPen -> px = box.minX - playerRadius
                            rightPen -> px = box.maxX + playerRadius
                            topPen -> pz = box.minZ - playerRadius
                            else -> pz = box.maxZ + playerRadius
                        }
                    }
                }
            }
        }
        return Vec2f(px, pz)
    }
}
