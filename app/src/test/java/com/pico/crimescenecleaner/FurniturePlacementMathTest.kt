package com.pico.crimescenecleaner

import com.pico.crimescenecleaner.ecs.FurniturePlacementMath
import com.pico.spatial.core.math.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FurniturePlacementMathTest {

    @Test
    fun symmetric180TreatsOppositeFacingCoffeeTableAsAligned() {
        val status = FurniturePlacementMath.evaluateAlignment(
            currentPos = Vector3(-0.10f, 0f, -0.20f),
            currentAngleDeg = 186f,
            targetPos = Vector3(-0.05f, 0f, -0.15f),
            targetAngleDeg = 0f,
            isWallPainting = false,
            symmetric180 = true,
        )
        assertTrue(status.isAligned)
        assertEquals(6f, status.angleErrorDeg, 0.5f)
    }

    @Test
    fun nonSymmetricChairRequiresProperFacingYaw() {
        val backwards = FurniturePlacementMath.evaluateAlignment(
            currentPos = Vector3(1.05f, 0f, -0.55f),
            currentAngleDeg = 155f,
            targetPos = Vector3(1.05f, 0f, -0.55f),
            targetAngleDeg = -25f,
            isWallPainting = false,
            symmetric180 = false,
        )
        assertFalse(backwards.isAligned)
        assertEquals(180f, backwards.angleErrorDeg, 0.5f)

        val aligned = FurniturePlacementMath.evaluateAlignment(
            currentPos = Vector3(1.12f, 0f, -0.45f),
            currentAngleDeg = 345f,
            targetPos = Vector3(1.05f, 0f, -0.55f),
            targetAngleDeg = -25f,
            isWallPainting = false,
            symmetric180 = false,
        )
        assertTrue(aligned.isAligned)
        assertEquals(10f, aligned.angleErrorDeg, 0.5f)
    }

    @Test
    fun carriedPoseClampsFloorFurnitureInsideRoomAndSlidesPaintingOnNorthWall() {
        val floorPose = FurniturePlacementMath.computeCarriedPose(
            handPosWorld = Vector3(-2.5f, 1.1f, -2.5f),
            aimDirWorld = Vector3(-1f, -0.2f, -1f),
            carryDistance = 2.0f,
            userAngleDeg = 42f,
            isWallPainting = false,
        )
        assertEquals(0f, floorPose.position.y, 1e-4f)
        assertTrue(floorPose.position.x >= -2.65f)
        assertTrue(floorPose.position.z >= -2.85f)

        val wallPose = FurniturePlacementMath.computeCarriedPose(
            handPosWorld = Vector3(-2.0f, 1.55f, -1.8f),
            aimDirWorld = Vector3(0f, 0f, -1f),
            carryDistance = 1.4f,
            userAngleDeg = 5f,
            isWallPainting = true,
        )
        assertEquals(-3.17f, wallPose.position.z, 1e-4f)
        assertEquals(5f, wallPose.euler.roll, 1e-4f)
    }
}
