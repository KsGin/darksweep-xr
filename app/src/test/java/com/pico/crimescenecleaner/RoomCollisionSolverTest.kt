package com.pico.crimescenecleaner

import com.pico.crimescenecleaner.core.Vec2f
import com.pico.crimescenecleaner.core.VrApartmentAnchorProvider
import com.pico.crimescenecleaner.locomotion.RoomCollisionSolver
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomCollisionSolverTest {

    private val anchors = VrApartmentAnchorProvider()

    @Test
    fun playerStopsAtNorthWallAndSlidesAlongX() {
        val start = Vec2f(-0.5f, -2.90f)
        // Push diagonally north-east (-Z, +X) into north exterior wall at z=-3.20
        var pos = start
        repeat(25) {
            pos = RoomCollisionSolver.moveAndSlide(
                current = pos,
                delta = Vec2f(0.08f, -0.08f),
                colliders = anchors.wallAndFurnitureColliders,
            )
        }
        assertTrue("Player must not cross north wall z=-3.20 (was ${pos.z})", pos.z >= -3.20f + 0.279f)
        assertTrue("Player should slide smoothly +X along wall toward sofa (was ${pos.x})", pos.x > start.x + 1.0f)
        assertTrue("Player should stop outside LivingSofa at X<=0.95 (was ${pos.x})", pos.x <= 0.95f)
    }

    @Test
    fun playerWalksThroughBathroomDoorwayCleanly() {
        // Doorway sits at X=2.2, Z in [-1.10, +0.10]
        var pos = Vec2f(1.5f, -0.50f)
        repeat(30) {
            pos = RoomCollisionSolver.moveAndSlide(
                current = pos,
                delta = Vec2f(0.06f, 0.0f),
                colliders = anchors.wallAndFurnitureColliders,
            )
        }
        assertTrue("Player should enter bathroom past X=2.5 (was ${pos.x})", pos.x > 2.5f)

        // Trying to walk through solid partition north of doorway at Z=-2.0 should be blocked before X=2.14
        var blocked = Vec2f(1.6f, -2.0f)
        repeat(25) {
            blocked = RoomCollisionSolver.moveAndSlide(
                current = blocked,
                delta = Vec2f(0.08f, 0f),
                colliders = anchors.wallAndFurnitureColliders,
            )
        }
        assertTrue("Solid partition wall must block at X<=1.87 (was ${blocked.x})", blocked.x <= 1.87f)
    }
}
