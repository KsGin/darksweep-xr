package com.pico.crimescenecleaner

import com.pico.crimescenecleaner.locomotion.FirstPersonRig
import com.pico.crimescenecleaner.locomotion.HandPoseMath
import com.pico.spatial.core.math.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HandPoseMathTest {

    @Test
    fun computeGripRotationAlignsForwardNegativeZAndRadialUpPositiveY() {
        val rot = HandPoseMath.computeGripRotation(
            wrist = Vector3(0f, 0f, 0.12f),
            middleProximal = Vector3(0f, 0f, 0.02f),
            indexProximal = Vector3(0f, 0.03f, 0.02f),
            littleProximal = Vector3(0f, -0.03f, 0.02f),
        )
        assertNotNull(rot)
        val q = rot!!
        assertTrue(q.isFinite())

        val fwd = q.rotateVector(Vector3(0f, 0f, -1f))
        assertEquals(0f, fwd.x, 0.01f)
        assertEquals(0f, fwd.y, 0.01f)
        assertEquals(-1f, fwd.z, 0.01f)

        val up = q.rotateVector(Vector3(0f, 1f, 0f))
        assertEquals(0f, up.x, 0.01f)
        assertEquals(1f, up.y, 0.01f)
        assertEquals(0f, up.z, 0.01f)

        val right = q.rotateVector(Vector3(1f, 0f, 0f))
        assertEquals(1f, right.x, 0.01f)
        assertEquals(0f, right.y, 0.01f)
        assertEquals(0f, right.z, 0.01f)
    }

    @Test
    fun computeGripRotationHandlesRotatedHandCleanly() {
        // User points hand straight toward -X (yaw +90 deg), thumb pointing +Y
        val rot = HandPoseMath.computeGripRotation(
            wrist = Vector3(0.10f, 0f, 0f),
            middleProximal = Vector3(0.0f, 0f, 0f),
            indexProximal = Vector3(0f, 0.04f, 0f),
            littleProximal = Vector3(0f, -0.04f, 0f),
        )
        assertNotNull(rot)
        val fwd = rot!!.rotateVector(Vector3(0f, 0f, -1f))
        assertEquals(-1f, fwd.x, 0.02f)
        assertEquals(0f, fwd.y, 0.02f)
        assertEquals(0f, fwd.z, 0.02f)
    }

    @Test
    fun degenerateJointsReturnNullSafely() {
        val collapsed = HandPoseMath.computeGripRotation(
            wrist = Vector3.ZERO,
            middleProximal = Vector3.ZERO,
            indexProximal = Vector3(0f, 0.03f, 0f),
            littleProximal = Vector3(0f, -0.03f, 0f),
        )
        assertNull(collapsed)

        val collinear = HandPoseMath.computeGripRotation(
            wrist = Vector3(0f, 0f, 0.1f),
            middleProximal = Vector3(0f, 0f, 0f),
            indexProximal = Vector3(0f, 0f, 0.05f),
            littleProximal = Vector3(0f, 0f, -0.05f),
        )
        assertNull(collinear)
    }

    @Test
    fun floorCalibrationKeepsStandingAtZeroAndDeskAtEyeHeight() {
        assertEquals(0f, FirstPersonRig.computeCalibratedFloorCompY(1.62f), 1e-4f)
        assertEquals(0f, FirstPersonRig.computeCalibratedFloorCompY(1.15f), 1e-4f)
        // Headset resting on desk (y = -0.80m or 0.10m) places apartment floor 1.55m below eyes
        val compDeskNeg = FirstPersonRig.computeCalibratedFloorCompY(-0.80f)
        assertEquals(1.55f, -0.80f - compDeskNeg, 1e-4f)
        val compDeskLow = FirstPersonRig.computeCalibratedFloorCompY(0.10f)
        assertEquals(1.55f, 0.10f - compDeskLow, 1e-4f)
    }
}
