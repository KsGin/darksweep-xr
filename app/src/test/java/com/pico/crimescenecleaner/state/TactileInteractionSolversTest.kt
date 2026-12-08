package com.pico.crimescenecleaner.state

import com.pico.crimescenecleaner.core.Vec3f
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TactileInteractionSolversTest {

    @Test
    fun sewageDumpLatchesAndCompletesEvenForLowDirtinessBucket() {
        // Regression test for V3 low-dirtiness abort bug (bucketDirtiness = 0.08 dropping below 0.04 mid-pour!)
        var st = SewageBucketSolver.DumpState()
        var currentDirt = 0.08f
        var finishedCount = 0
        repeat(15) { // 15 * 0.10s = 1.50s > 1.20s
            val res = SewageBucketSolver.stepDump(
                state = st,
                overDrainZone = true,
                triggerHeld = true,
                currentBucketDirtiness = currentDirt,
                dt = 0.10f,
            )
            st = res.next
            currentDirt = res.visualDirtiness
            if (finishedCount == 0) {
                assertTrue("Low-dirtiness dump MUST stay latched and pouring until complete!", res.pouringNow)
            }
            if (res.justFinished) {
                finishedCount++
                assertEquals(0f, res.visualDirtiness, 0.001f)
            }
        }
        assertEquals("Dump must complete cleanly exactly once!", 1, finishedCount)
        assertFalse(st.isLatched)
    }

    @Test
    fun bioPodLidHoldsOpenDuringBodyDropBeforeHydraulicSeal() {
        var st = BioPodLidSolver.LidState()
        // Open lid fully while body approaches
        repeat(10) { st = BioPodLidSolver.step(st, bodyNearPod = true, dt = 0.10f).next }
        assertEquals(BioPodLidSolver.OPEN_ANGLE_DEG, st.openDeg, 0.2f)

        // Release body into open cavity -> lid MUST stay wide open during 0.35s body drop (ZERO clipping!)
        st = BioPodLidSolver.onBodyReleasedInside(st)
        repeat(4) { // 0.40s < 0.44s hold delay
            val r = BioPodLidSolver.step(st, bodyNearPod = false, dt = 0.10f)
            st = r.next
            assertFalse("Lid must not seal before body lands!", r.justSealedShut)
            assertEquals("Lid must remain fully open while body falls into tray!", BioPodLidSolver.OPEN_ANGLE_DEG, st.openDeg, 0.2f)
        }

        // After delay elapses, lid smoothly swings shut and fires single hydraulic seal event!
        var sealedEvents = 0
        repeat(12) {
            val r = BioPodLidSolver.step(st, bodyNearPod = false, dt = 0.10f)
            st = r.next
            if (r.justSealedShut) sealedEvents++
        }
        assertEquals(0f, st.openDeg, 0.2f)
        assertEquals("Lid should emit exactly one hydraulic seal clunk!", 1, sealedEvents)
    }

    @Test
    fun terminalHackRequiresPerNodeAimOrderAndSupportsShardBoost() {
        var st = TerminalHackSolver.HackState()
        assertEquals(0, st.activePhysicalNodeIndex)

        // Aiming at wrong physical button (center=1 or right=2) while Left(0) is active MUST fail & flag wrongNodeAttempted!
        val wrongRes = TerminalHackSolver.step(st, aimedPhysicalNode = 1, triggerHeld = true, hasShardBoost = false, dt = 0.25f)
        assertTrue(wrongRes.wrongNodeAttempted)
        assertEquals(0, wrongRes.next.nodesCompleted)
        assertEquals(0f, wrongRes.next.activeNodeProgress, 0.001f)

        // Step 1: Breach Left (0) with Data-Shard 2x boost (~0.58s -> finishes in 6 * 0.10s)
        var breached1 = false
        repeat(6) {
            val r = TerminalHackSolver.step(st, aimedPhysicalNode = 0, triggerHeld = true, hasShardBoost = true, dt = 0.10f)
            st = r.next
            if (r.nodeJustBreached) breached1 = true
        }
        assertTrue(breached1)
        assertEquals(1, st.nodesCompleted)
        assertEquals("Next active node must jump across panel to Right (2)!", 2, st.activePhysicalNodeIndex)
        assertTrue(st.isPhysicalNodeBreached(0))

        // Step 2: Breach Right (2)
        repeat(6) {
            st = TerminalHackSolver.step(st, aimedPhysicalNode = 2, triggerHeld = true, hasShardBoost = true, dt = 0.10f).next
        }
        assertEquals(2, st.nodesCompleted)
        assertEquals("Final active node must be Center (1)!", 1, st.activePhysicalNodeIndex)

        // Step 3: Breach Center (1) -> full completion!
        var allDone = false
        repeat(6) {
            val r = TerminalHackSolver.step(st, aimedPhysicalNode = 1, triggerHeld = true, hasShardBoost = true, dt = 0.10f)
            st = r.next
            if (r.allJustCompleted) allDone = true
        }
        assertTrue(allDone)
        assertTrue(st.isComplete)
        assertEquals(3, st.nodesCompleted)
    }

    @Test
    fun terminalNodeWorldPositionsMatchWallYaw90() {
        val termPos = Vec3f(-1.358f, 1.32f, 2.85f)
        val n0 = TerminalHackSolver.nodeWorldPos(termPos, 90f, 0)
        val n1 = TerminalHackSolver.nodeWorldPos(termPos, 90f, 1)
        val n2 = TerminalHackSolver.nodeWorldPos(termPos, 90f, 2)
        // With yaw=90 (facing +X into foyer), local +Z shifts along +X (+0.034m proud of terminal center)
        assertEquals(-1.324f, n1.x, 0.002f)
        assertEquals(1.252f, n1.y, 0.002f)
        // Local -X/+X space buttons cleanly along Z by +/-0.084m!
        assertEquals(2.934f, n0.z, 0.002f)
        assertEquals(2.850f, n1.z, 0.002f)
        assertEquals(2.766f, n2.z, 0.002f)
    }

    @Test
    fun spatialPopupStaysSteadyInDeadzoneAndSmoothlyFollowsHeadTurn() {
        val head = Vec3f(0f, 1.60f, 0f)
        var res = SpatialPopupFollowSolver.snapToHead(head, headFwdX = 0f, headFwdZ = -1f)
        assertEquals(0f, res.next.pos.x, 0.01f)
        assertEquals(-SpatialPopupFollowSolver.IDEAL_DIST_M, res.next.pos.z, 0.01f)
        assertTrue("Pop-in starts below full scale", res.renderScale < SpatialPopupFollowSolver.BASE_PANEL_SCALE)

        // Small 12 deg glance stays rock-steady inside deadzone (zero pointer jitter!)
        val rad12 = Math.toRadians(12.0)
        res = SpatialPopupFollowSolver.step(res.next, head, Math.sin(rad12).toFloat(), (-Math.cos(rad12)).toFloat(), dt = 0.05f)
        assertFalse("Panel must stay steady inside 24 deg deadzone", res.next.isFollowing)
        assertEquals(0f, res.next.pos.x, 0.01f)

        // Turning 75 deg to the right triggers smooth lazy follow back into comfort cone!
        val rad75 = Math.toRadians(75.0)
        val fx = Math.sin(rad75).toFloat()
        val fz = (-Math.cos(rad75)).toFloat()
        res = SpatialPopupFollowSolver.step(res.next, head, fx, fz, dt = 0.05f)
        assertTrue("Turning 75 deg away must engage lazy head follow", res.next.isFollowing)

        // Over ~1.2s of smooth gliding, panel arrives directly in front of player's new gaze at 1.18m & full scale!
        repeat(30) {
            res = SpatialPopupFollowSolver.step(res.next, head, fx, fz, dt = 0.04f)
        }
        assertEquals(fx * SpatialPopupFollowSolver.IDEAL_DIST_M, res.renderPos.x, 0.04f)
        assertEquals(fz * SpatialPopupFollowSolver.IDEAL_DIST_M, res.renderPos.z, 0.04f)
        assertEquals(SpatialPopupFollowSolver.BASE_PANEL_SCALE, res.renderScale, 0.005f)
    }

    @Test
    fun spatialPopupFollowsPlayerWhenWalkingAcrossRoom() {
        var st = SpatialPopupFollowSolver.snapToHead(Vec3f(0f, 1.60f, 0f), 0f, -1f).next
        // Player walks 2.0m sideways/forward while Intro UI is open
        val newHead = Vec3f(1.6f, 1.60f, -1.2f)
        var res = SpatialPopupFollowSolver.step(st, newHead, 0f, -1f, dt = 0.04f)
        assertTrue("Walking far from popup must trigger follow", res.next.isFollowing)
        repeat(35) {
            res = SpatialPopupFollowSolver.step(res.next, newHead, 0f, -1f, dt = 0.04f)
        }
        assertEquals(1.6f, res.renderPos.x, 0.05f)
        assertEquals(-1.2f - SpatialPopupFollowSolver.IDEAL_DIST_M, res.renderPos.z, 0.05f)
    }

    @Test
    fun extractionSequenceOpensDoorHolstersToolsWalksOutAndFadesBeforeCctv() {
        val f0 = ExtractionSequenceSolver.evaluateFrame(0f)
        assertFalse("Must not cut to CCTV at t=0", f0.readyForCctv)
        assertEquals(0f, f0.fadeAlpha, 1e-4f)
        assertEquals(0f, f0.doorOpenFrac, 1e-4f)
        assertEquals(0f, f0.walkOutProgress, 1e-4f)
        assertEquals(1f, f0.toolScale, 1e-4f)

        // At t=1.60s: tools holstered, exit door WIDE OPEN (1.0), zero premature blackout!
        val fOpen = ExtractionSequenceSolver.evaluateFrame(1.60f)
        assertFalse("Must still be animating open-door gear exit at t=1.60s", fOpen.readyForCctv)
        assertTrue("Handheld tool must be holstered by t=1.60s", fOpen.toolHolsterDropM >= 0.27f && fOpen.toolScale <= 0.06f)
        assertEquals("Exit door/shutter/elevator must be fully open during gear evacuation", 1.0f, fOpen.doorOpenFrac, 0.02f)
        assertEquals(0f, fOpen.walkOutProgress, 1e-4f)
        assertEquals(0f, fOpen.fadeAlpha, 1e-4f)

        // At t=3.20s: 1st-person player actively walking forward across open exit threshold with comfort vignette!
        val fWalk = ExtractionSequenceSolver.evaluateFrame(3.20f)
        assertTrue("Player must glide forward across open exit doorway", fWalk.walkOutProgress in 0.30f..0.70f)
        assertTrue("Comfort vignette must engage gently during walk-out", fWalk.comfortVignetteAlpha > 0.25f)
        assertEquals(0f, fWalk.fadeAlpha, 1e-4f)

        // At t=3.85s: fade ramping smoothly while door begins closing behind player
        val fFade = ExtractionSequenceSolver.evaluateFrame(3.85f)
        assertFalse("Must fade before CCTV cut at t=3.85s", fFade.readyForCctv)
        assertTrue("Fade alpha must ramp smoothly between 3.45s and 4.27s", fFade.fadeAlpha in 0.35f..0.85f)

        val fEnd = ExtractionSequenceSolver.evaluateFrame(ExtractionSequenceSolver.TOTAL_DURATION_SEC)
        assertTrue("Must transition cleanly to CCTV at end of sequence", fEnd.readyForCctv)
        assertTrue("Must reach full blackout before CCTV cut", fEnd.fadeAlpha >= 0.96f)
    }

    @Test
    fun extractionGearLevitatesGlidesThroughOpenDoorAndVanishes() {
        val start = Vec3f(2.22f, 0.012f, 6.45f)
        val doorBeyond = Vec3f(0f, 0.36f, 10.15f)
        val before = ExtractionSequenceSolver.evaluateGear(1.20f, 1.52f, 2.68f, start, doorBeyond, 0.28f)
        assertTrue(before.visible)
        assertFalse(before.activeLift)
        assertEquals(start.x, before.pos.x, 1e-4f)

        val lifting = ExtractionSequenceSolver.evaluateGear(1.95f, 1.52f, 2.68f, start, doorBeyond, 0.28f)
        assertTrue(lifting.visible)
        assertTrue(lifting.activeLift)
        assertTrue("Gear must lift above floor while gliding toward open exit portal", lifting.pos.y > start.y + 0.20f)
        assertTrue("Gear must bank toward center exit lane X=0", lifting.pos.x < start.x)
        assertTrue("Gear must stay full size until well past doorway threshold", lifting.scale > 0.95f)

        val exited = ExtractionSequenceSolver.evaluateGear(2.75f, 1.52f, 2.68f, start, doorBeyond, 0.28f)
        assertFalse("Gear must vanish cleanly once inside exterior van/elevator", exited.visible)
    }

    @Test
    fun allEpisodesPlaceExitSwitchOutsideDoorwayClearance() {
        // Ep1 door X=[-0.55..0.55], Ep2 shutter X=[-2.26..2.26], Ep3 elevator X=[-1.58..1.58], Ep4 shutter X=[-1.90..1.90]
        val doorHalfWidths = mapOf(
            EpisodeCatalog.EPISODE_1_NEON_LOFT.id to 0.55f,
            EpisodeCatalog.EPISODE_2_DOCK_COLD_STORAGE.id to 2.26f,
            EpisodeCatalog.EPISODE_3_PENTHOUSE_CLUB.id to 1.58f,
            EpisodeCatalog.EPISODE_4_MIDNIGHT_SUBWAY.id to 1.90f,
        )
        for (ep in EpisodeCatalog.allEpisodes) {
            val halfW = doorHalfWidths.getValue(ep.id)
            assertTrue(
                "${ep.id} exitSwitchPos.x=${ep.exitSwitchPos.x} must sit on solid wall OUTSIDE doorway [-$halfW..+$halfW]",
                kotlin.math.abs(ep.exitSwitchPos.x) > halfW + 0.15f,
            )
            // Any CCTV camera mounted along the South exit wall must ALSO sit outside doorway/shutter clearance!
            if (kotlin.math.abs(ep.cctvPropPos.z - ep.exitSwitchPos.z) < 0.35f) {
                assertTrue(
                    "${ep.id} cctvPropPos.x=${ep.cctvPropPos.x} must NOT mount on rolling shutter/door [-$halfW..+$halfW]",
                    kotlin.math.abs(ep.cctvPropPos.x) > halfW + 0.15f,
                )
            }
        }
    }
}
