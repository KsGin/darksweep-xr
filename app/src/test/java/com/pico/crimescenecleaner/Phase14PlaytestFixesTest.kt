package com.pico.crimescenecleaner

import com.pico.crimescenecleaner.core.Vec2f
import com.pico.crimescenecleaner.core.VrApartmentAnchorProvider
import com.pico.crimescenecleaner.ecs.FurniturePlacementMath
import com.pico.crimescenecleaner.effects.DroneBeamColor
import com.pico.crimescenecleaner.effects.PoliceDroneDirector
import com.pico.crimescenecleaner.locomotion.ComfortVignetteController
import com.pico.crimescenecleaner.locomotion.FirstPersonRig
import com.pico.crimescenecleaner.locomotion.LocomotionMode
import com.pico.crimescenecleaner.locomotion.ObbTarget
import com.pico.crimescenecleaner.locomotion.TeleportArcSolver
import com.pico.crimescenecleaner.locomotion.WorldRaycastSolver
import com.pico.crimescenecleaner.state.EpisodeCatalog
import com.pico.crimescenecleaner.state.GameStateSnapshot
import com.pico.crimescenecleaner.state.InspectionEngine
import com.pico.crimescenecleaner.state.MissionPhase
import com.pico.crimescenecleaner.state.NarrativeDirector
import com.pico.crimescenecleaner.state.ShiftGrade
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 14 JVM test suite verifying all 4 playtest feedback fixes:
 * 1. VR Comfort (0-head-drag 6DOF anchoring, vignette ramp, blink fade peak execution, parabolic teleport).
 * 2. Opening Dossier & Ending Verdict (INTRO_BRIEFING paused state, payday/surgery-fund calc, drone hover verdict).
 * 3. Precision Controller Ray (no off-axis hijacking of large props, narrow micro-item cone only).
 * 4. Furniture Auto-Align (automatic smooth rotation toward blueprint within auto-align radius, zero manual spin needed).
 */
class Phase14PlaytestFixesTest {

    private val anchors = VrApartmentAnchorProvider()
    private val ep1 = EpisodeCatalog.EPISODE_1_BAD_CALL

    @Test
    fun fixedWorldRootPreventsHeadDragDuringPhysicalLean() {
        val rootXZ = Vec2f(0.25f, -1.95f)
        // Leaning 0.25m right and 0.15m forward physically changes worldFeetPos 1:1 while rootXZ stays invariant!
        val f0 = FirstPersonRig.computeWorldFeetFromRootMath(rootXZ, 0f, Vector3(0.25f, 1.60f, 0.00f))
        val f1 = FirstPersonRig.computeWorldFeetFromRootMath(rootXZ, 0f, Vector3(0.50f, 1.60f, -0.15f))
        assertEquals(0.0f, f0.x, 1e-4f)
        assertEquals(1.95f, f0.z, 1e-4f)
        assertEquals(0.25f, f1.x, 1e-4f)
        assertEquals(1.80f, f1.z, 1e-4f)
    }

    @Test
    fun comfortVignetteRampsWithSpeedAndBlinkFiresActionAtMidpoint() {
        val ctrl = ComfortVignetteController()
        // Standing still -> strictly 0 vignette (0 GPU overlay cost)
        val idle = ctrl.step(0.016f, moveIntensity = 0f, vignetteEnabled = true)
        assertEquals(0f, idle.vignetteOpacity, 1e-4f)
        assertEquals(0f, idle.blinkOpacity, 1e-4f)

        // Walking smoothly -> vignette ramps up cleanly
        var vig = 0f
        repeat(20) {
            vig = ctrl.step(0.016f, moveIntensity = 1.0f, vignetteEnabled = true).vignetteOpacity
        }
        assertTrue("Expected noticeable comfort vignette while walking, got $vig", vig in 0.60f..0.92f)

        // Blink fade must execute callback right around midpoint and return to 0
        var peakExecuted = false
        ctrl.triggerBlink(durationSec = 0.12f, peakAlpha = 0.94f) { peakExecuted = true }
        val early = ctrl.step(0.03f, 0f, vignetteEnabled = false)
        assertFalse("Blink action should not fire before midpoint", peakExecuted)
        assertTrue(early.blinkOpacity > 0.2f)

        val mid = ctrl.step(0.04f, 0f, vignetteEnabled = false)
        assertTrue("Blink action must fire cleanly at midpoint", peakExecuted)
        assertTrue(mid.blinkOpacity > 0.5f)

        var endAlpha = 1f
        repeat(10) {
            endAlpha = ctrl.step(0.02f, 0f, vignetteEnabled = false).blinkOpacity
        }
        assertEquals(0f, endAlpha, 1e-4f)
    }

    @Test
    fun teleportArcLandsInsideRoomAndRejectsThroughWallTargets() {
        // Aiming forward from Foyer doorway into Living Room floor -> valid landing spot!
        val okArc = TeleportArcSolver.traceArc(
            originWorld = Vector3(0.0f, 1.15f, 1.85f),
            aimDirWorld = Vector3(0.0f, -0.15f, -0.98f),
            colliders = anchors.wallAndFurnitureColliders,
            wallBlockers = anchors.fullHeightWallBlockers,
        )
        assertEquals(TeleportArcSolver.ARC_SAMPLE_COUNT, okArc.points.size)
        assertTrue("Expected valid living-room landing spot", okArc.isValid)
        assertNotNull(okArc.landingPos)

        // Aiming straight through solid PartitionNorth wall (X=2.2, Z=-2.0) into bathroom -> blocked!
        val blockedArc = TeleportArcSolver.traceArc(
            originWorld = Vector3(0.8f, 1.15f, -2.0f),
            aimDirWorld = Vector3(0.98f, -0.15f, 0.0f),
            colliders = anchors.wallAndFurnitureColliders,
            wallBlockers = anchors.fullHeightWallBlockers,
        )
        assertFalse("Must NOT teleport through full-height partition wall", blockedArc.isValid)
    }

    @Test
    fun precisionRaycastNeverHijacksLargeFurnitureOffAxis() {
        val chair = ObbTarget(
            id = "chair",
            worldPos = Vector3(1.0f, 0f, -1.0f),
            worldQuat = Quat.identity(),
            localCenterY = 0.48f,
            boxSize = Vector3(0.52f, 0.96f, 0.52f),
        )
        // Pointing ~8 degrees clear beside the chair's edge (x≈0.50 vs chair [0.74..1.26]) must NOT falsely snap onto it!
        val missDir = Vector3(0.24f, -0.22f, -0.945f).normalize()
        val miss = WorldRaycastSolver.raycastProps(
            rayOriginWorld = Vector3(0.0f, 1.1f, 1.0f),
            rayDirWorld = missDir,
            targets = listOf(chair),
            wallBlockers = emptyList(),
        )
        assertNull("Large furniture should require direct ray intersection, not off-axis cone snap", miss)

        // Pointing directly at the chair center hits immediately with exact direct ray
        val directDir = Vector3(1.0f, 0.48f - 1.1f, -2.0f).normalize()
        val hit = WorldRaycastSolver.raycastProps(
            rayOriginWorld = Vector3(0.0f, 1.1f, 1.0f),
            rayDirWorld = directDir,
            targets = listOf(chair),
            wallBlockers = emptyList(),
        )
        assertNotNull(hit)
        assertEquals("chair", hit!!.id)
        assertTrue(hit.fromDirectRay)
    }

    @Test
    fun furnitureAutoAlignConvergesSmoothlyWithoutManualRotation() {
        // Chair starts 180 deg backwards, brought within 1.10m of its blueprint (-25 deg)
        var angle = 155f
        repeat(40) {
            angle = FurniturePlacementMath.computeAutoAlignedAngleDeg(
                currentAngleDeg = angle,
                targetAngleDeg = -25f,
                distanceMeters = 0.85f,
                isWallPainting = false,
                symmetric180 = false,
                dtSeconds = 0.02f,
            )
        }
        val err = FurniturePlacementMath.shortestAngleDiffDeg(angle, -25f, symmetric180 = false)
        assertTrue("Expected auto-align to converge within 5 deg, got err=$err (angle=$angle)", err < 5f)

        // Far away (> 1.45m) -> leaves angle untouched until player approaches blueprint
        val untouched = FurniturePlacementMath.computeAutoAlignedAngleDeg(
            currentAngleDeg = 120f,
            targetAngleDeg = 0f,
            distanceMeters = 2.20f,
            isWallPainting = false,
            symmetric180 = true,
            dtSeconds = 0.02f,
        )
        assertEquals(120f, untouched, 1e-4f)
    }

    @Test
    fun introBriefingPausesNarrativeAndEndingComputesPaydayAndDronePersistence() {
        val intro = GameStateSnapshot.forEpisodeIntro(ep1)
        assertEquals(MissionPhase.INTRO_BRIEFING, intro.missionPhase)
        assertFalse(intro.shiftStarted)
        assertTrue(intro.tabletVisible)
        assertEquals(LocomotionMode.COMFORT_SMOOTH, intro.locomotionMode)
        assertTrue(intro.comfortVignetteEnabled)

        // NarrativeDirector must stay quiet while player reads Intro Briefing
        val nd = NarrativeDirector()
        assertNull(nd.update(3.0f, intro, canDisplayNow = true))

        // Victory payout computes base + grade + speed bonuses & updates surgery fund progress
        val winState = GameStateSnapshot(
            missionPhase = MissionPhase.COMPLETED_PASS,
            missionCompleted = true,
            shiftGrade = ShiftGrade.S,
            timedModeEnabled = true,
            remainingSeconds = 120,
        )
        val pay = InspectionEngine.computePayoutBreakdown(winState, ep1)
        assertEquals(ep1.basePayUsd, pay.basePayUsd)
        assertEquals(2000, pay.gradeBonusUsd)
        assertEquals(600, pay.speedBonusUsd)
        assertEquals(ep1.basePayUsd + 2600, pay.totalEarnedUsd)
        assertTrue(pay.surgeryProgressPercent > 60)

        // Failed drone inspection finishes with keepVisibleOnFinish=true so drone guards the room!
        val dirFail = PoliceDroneDirector()
        val vFail = InspectionEngine.evaluateInspection(GameStateSnapshot(bodyExtracted = false), ep1)
        dirFail.startInspection(ep1, vFail)
        var finalKeepVisible = false
        for (step in 0 until 900) {
            val f = dirFail.step(0.033f)
            if (f.finished) {
                finalKeepVisible = f.keepVisibleOnFinish
                break
            }
        }
        assertTrue("Failed drone inspection should keep drone visible on guard behind arrest dossier", finalKeepVisible)

        // Pass inspection departs smoothly and hides drone at the end
        val dirPass = PoliceDroneDirector()
        val vPass = InspectionEngine.evaluateInspection(
            GameStateSnapshot(bloodCleanedPercent = 100, bodyExtracted = true, evidenceCollected = 4, trashCollected = 6, furnitureRestored = 4),
            ep1,
        )
        dirPass.startInspection(ep1, vPass)
        var sawGreen = false
        var passKeepVisible = true
        for (step in 0 until 900) {
            val f = dirPass.step(0.033f)
            if (f.beamColor == DroneBeamColor.CLEAR_GREEN) sawGreen = true
            if (f.finished) {
                passKeepVisible = f.keepVisibleOnFinish
                break
            }
        }
        assertTrue(sawGreen)
        assertFalse("Passed drone should depart cleanly after verdict hover", passKeepVisible)
    }
}
