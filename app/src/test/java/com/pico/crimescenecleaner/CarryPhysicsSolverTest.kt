package com.pico.crimescenecleaner

import com.pico.crimescenecleaner.locomotion.CarryMassProfile
import com.pico.crimescenecleaner.locomotion.CarryPhysicsSolver
import com.pico.crimescenecleaner.locomotion.SpringCarryState
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarryPhysicsSolverTest {

    @Test
    fun heavyBodyRespondsMoreSlowlyThanLightChairAndConvergesSmoothly() {
        val bodySpring = SpringCarryState(Vector3(0f, 0f, 0f), CarryMassProfile.HEAVY_BODY)
        val chairSpring = SpringCarryState(Vector3(0f, 0f, 0f), CarryMassProfile.MEDIUM_FURN)
        val target = Vector3(1.0f, 0.40f, -1.0f)

        // After 5 frames (~55ms at 90Hz), lighter chair moves significantly closer to target than 68kg body bag
        repeat(5) {
            bodySpring.step(target, 1f / 90f)
            chairSpring.step(target, 1f / 90f)
        }
        assertTrue(
            "Chair should track faster than 68kg body bag (chairX=${chairSpring.position.x}, bodyX=${bodySpring.position.x})",
            chairSpring.position.x > bodySpring.position.x + 0.04f,
        )

        // After ~1.5s, both converge cleanly onto target with zero overshoot instability
        repeat(140) {
            bodySpring.step(target, 1f / 90f)
            chairSpring.step(target, 1f / 90f)
        }
        assertEquals(target.x, bodySpring.position.x, 0.02f)
        assertEquals(target.y, bodySpring.position.y, 0.02f)
        assertEquals(target.z, bodySpring.position.z, 0.02f)
        assertEquals(target.x, chairSpring.position.x, 0.01f)
    }

    @Test
    fun inertiaEulerTiltsDuringMotionAndZeroesWhenLocked() {
        val spring = SpringCarryState(Vector3(0f, 0f, 0f), CarryMassProfile.HEAVY_FURN)
        spring.step(Vector3(1.5f, 0f, 0f), 0.03f)
        val movingEuler = spring.computeInertiaEuler(EulerAngles(0f, 20f, 0f), lockedToBlueprint = false, isWallPainting = false)
        assertTrue("Moving heavy furniture should bank subtly along velocity", kotlin.math.abs(movingEuler.roll) > 0.4f)

        val lockedEuler = spring.computeInertiaEuler(EulerAngles(0f, 20f, 0f), lockedToBlueprint = true, isWallPainting = false)
        assertEquals(0f, lockedEuler.roll, 1e-4f)
        assertEquals(0f, lockedEuler.pitch, 1e-4f)
    }

    @Test
    fun dropSettleLandsFlushOnFloorWithSubtleWeightDamping() {
        val yStart = CarryPhysicsSolver.computeDropSettleY(0.45f, 0f, 0f, 24f)
        assertEquals(0.45f, yStart, 1e-4f)

        val yMid = CarryPhysicsSolver.computeDropSettleY(0.45f, 0f, 0.78f, 24f)
        assertTrue("Should show tiny damped floor settle micro-rebound (yMid=$yMid)", yMid in 0.001f..0.045f)

        val yEnd = CarryPhysicsSolver.computeDropSettleY(0.45f, 0f, 1.0f, 24f)
        assertEquals(0f, yEnd, 1e-5f)
    }

    @Test
    fun layeredHapticsDifferentiateWasherImpactAndHeavyCarryStrain() {
        val kick = CarryPhysicsSolver.washerSprayHaptic(isInitialTriggerBurst = true, pressureNormalized = 1f, hittingBlood = false)
        val bloodHit = CarryPhysicsSolver.washerSprayHaptic(isInitialTriggerBurst = false, pressureNormalized = 0.9f, hittingBlood = true)
        val emptyFloor = CarryPhysicsSolver.washerSprayHaptic(isInitialTriggerBurst = false, pressureNormalized = 0.9f, hittingBlood = false)
        val sputter = CarryPhysicsSolver.washerSprayHaptic(isInitialTriggerBurst = false, pressureNormalized = 0.10f, hittingBlood = false)

        assertTrue("Ignition kick must be punchiest", kick.level > bloodHit.level)
        assertTrue("Hitting blood must rumble noticeably stronger than empty floor", bloodHit.level > emptyFloor.level + 20)
        assertTrue("Low tank must sputter at lower frequency", sputter.frequency < emptyFloor.frequency)

        assertNull("Light wall painting should not trigger heavy carry strain", CarryPhysicsSolver.heavyCarryStrainHaptic(CarryMassProfile.LIGHT_WALL, 1.5f))
        assertNotNull("68kg body bag walking fast should emit low strain hum", CarryPhysicsSolver.heavyCarryStrainHaptic(CarryMassProfile.HEAVY_BODY, 1.2f))
    }

    @Test
    fun signaturePerToolHapticsRampVacFrequencyAndDifferentiateFoamVsWasher() {
        val vacEmpty = CarryPhysicsSolver.vacSuctionHaptic(hittingLiquid = true, dirtinessNormalized = 0.05f)
        val vacNearlyFull = CarryPhysicsSolver.vacSuctionHaptic(hittingLiquid = true, dirtinessNormalized = 0.90f)
        val vacBlocked = CarryPhysicsSolver.vacSuctionHaptic(hittingLiquid = false, dirtinessNormalized = 1.0f, blockedOrFull = true)
        assertTrue("Vac frequency must ramp upward as canister fills", vacNearlyFull.frequency > vacEmpty.frequency + 90)
        assertTrue("Vac blocked pulse must drop to low stall frequency", vacBlocked.frequency < vacEmpty.frequency)

        val foam = CarryPhysicsSolver.foamSprayHaptic(hittingBlood = true, tankNormalized = 0.8f)
        val washer = CarryPhysicsSolver.washerSprayHaptic(isInitialTriggerBurst = false, pressureNormalized = 0.8f, hittingBlood = true)
        assertTrue("Foam must stay airy low-mid while washer stays crisp high-freq", washer.frequency > foam.frequency + 80)

        val bodyGrav = CarryPhysicsSolver.gravTractorPulseHaptic(CarryMassProfile.HEAVY_BODY, lockedToBlueprint = false)
        val lightGrav = CarryPhysicsSolver.gravTractorPulseHaptic(CarryMassProfile.LIGHT_WALL, lockedToBlueprint = false)
        assertTrue("Heavy body tractor must rumble lower and stronger than light prop", bodyGrav.frequency < lightGrav.frequency && bodyGrav.level > lightGrav.level)
    }
}
