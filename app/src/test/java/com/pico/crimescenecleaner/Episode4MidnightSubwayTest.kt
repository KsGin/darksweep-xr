package com.pico.crimescenecleaner

import com.pico.crimescenecleaner.cleaning.BloodSurfaceMath
import com.pico.crimescenecleaner.core.EpisodeAnchorFactory
import com.pico.crimescenecleaner.core.Vec2f
import com.pico.crimescenecleaner.effects.PoliceDroneDirector
import com.pico.crimescenecleaner.locomotion.RoomCollisionSolver
import com.pico.crimescenecleaner.state.EpisodeCatalog
import com.pico.crimescenecleaner.state.GameStateSnapshot
import com.pico.crimescenecleaner.state.InspectionEngine
import com.pico.crimescenecleaner.state.MissionPhase
import com.pico.crimescenecleaner.state.ShiftGrade
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Episode4MidnightSubwayTest {

    @Test
    fun playerCanWalkSeamlesslyFromConcourseThroughPlatformIntoCarAGangwayAndCarB() {
        val ep4 = EpisodeCatalog.EPISODE_4_MIDNIGHT_SUBWAY
        val anchors = EpisodeAnchorFactory.forEpisode(ep4.id)

        // Start at Concourse spawn (0.0, 4.45) and walk North through open turnstile -> Platform -> Car A East Door -> Gangway -> Car B!
        val waypoints = listOf(
            Vec2f(0.0f, 3.20f),    // Turnstile open center
            Vec2f(0.0f, 0.40f),    // Central Platform
            Vec2f(-1.90f, 0.20f),  // In front of Car A East Door
            Vec2f(-1.90f, -2.35f), // Inside Car A East!
            Vec2f(-5.20f, -2.35f), // Car A West Ambush Zone
            Vec2f(-1.90f, -2.55f), // Approach Accordion Gangway
            Vec2f(0.0f, -2.55f),   // Inside Accordion Inter-Car Gangway!
            Vec2f(4.80f, -2.35f),  // Inside Car B East Cabin!
            Vec2f(8.10f, -2.55f),  // Near Car B Driver Cab & Black Box Terminal!
            Vec2f(6.70f, 0.20f),   // Exit Car B East Door onto East Platform!
        )

        var pos = Vec2f(anchors.playerSpawn.x, anchors.playerSpawn.z)
        for (target in waypoints) {
            repeat(90) {
                val dx = (target.x - pos.x).coerceIn(-0.14f, 0.14f)
                val dz = (target.z - pos.z).coerceIn(-0.14f, 0.14f)
                pos = RoomCollisionSolver.moveAndSlide(pos, Vec2f(dx, dz), anchors.wallAndFurnitureColliders)
            }
            val dist = kotlin.math.hypot((target.x - pos.x).toDouble(), (target.z - pos.z).toDouble())
            assertTrue("Player blocked before reaching Ep4 waypoint $target (stuck at $pos, dist=$dist)", dist < 0.25)
        }
    }

    @Test
    fun solidPlatformScreenWallBlocksWalkingThroughClosedGlassBetweenDoors() {
        val anchors = EpisodeAnchorFactory.forEpisode(EpisodeCatalog.EPISODE_4_MIDNIGHT_SUBWAY.id)

        // Attempt to walk straight North at X = -4.30 (closed PSD screen section between [-5.80..-2.80])
        var pos = Vec2f(-4.30f, -0.45f)
        repeat(25) {
            pos = RoomCollisionSolver.moveAndSlide(pos, Vec2f(0f, -0.12f), anchors.wallAndFurnitureColliders)
        }
        assertTrue("Closed PSD glass wall at Z=-1.12 must stop player on platform side (z=${pos.z})", pos.z > -1.08f)
    }

    @Test
    fun ep4CleanableSurfacesCoverCarACarBPlatformAndWallAndPassDroneInspection() {
        val ep4 = EpisodeCatalog.EPISODE_4_MIDNIGHT_SUBWAY
        val anchors = EpisodeAnchorFactory.forEpisode(ep4.id)

        // Verify key blood spots map cleanly onto cleanable floor & wall surfaces
        val sampleSpots = listOf(
            Triple(-5.25f, 0.012f, -2.35f), // Car A pool
            Triple(4.75f, 0.012f, -2.35f),  // Car B pool
            Triple(-5.35f, 0.012f, 0.35f),  // Platform West
            Triple(0.0f, 0.012f, 3.40f),    // Concourse
            Triple(4.75f, 1.48f, -4.00f),   // Car B North wall splatter
        )
        for ((x, y, z) in sampleSpots) {
            val hit = anchors.cleanableSurfaces.firstNotNullOfOrNull { spec ->
                BloodSurfaceMath.mapWorldPointToTile(spec, x, y, z)
            }
            assertNotNull("Expected Ep4 blood spot ($x,$y,$z) to hit a cleanable surface", hit)
        }

        // Verify S-rank drone inspection + black-box mechanism bonus
        val snap = GameStateSnapshot.forEpisodeIntro(ep4).copy(
            missionPhase = MissionPhase.ACTIVE,
            bloodCleanedPercent = 99,
            bodiesExtracted = ep4.bodyCount,
            bodyExtracted = true,
            evidenceCollected = ep4.evidenceCount,
            trashCollected = ep4.trashCount,
            furnitureRestored = ep4.furnitureCount,
            mechanismCompleted = true,
            remainingSeconds = 180,
        )
        val verdict = InspectionEngine.evaluateInspection(snap, ep4)
        assertTrue(verdict.passed)
        assertEquals(ShiftGrade.S, verdict.grade)

        val payout = InspectionEngine.computePayoutBreakdown(
            snap.copy(
                missionPhase = MissionPhase.COMPLETED_PASS,
                missionCompleted = true,
                shiftGrade = verdict.grade,
            ),
            ep4,
        )
        assertTrue(payout.totalEarnedUsd > ep4.basePayUsd + ep4.mechanismBonusUsd)

        val director = PoliceDroneDirector()
        director.startInspection(ep4, verdict)
        var finished = false
        repeat(1000) {
            val f = director.step(0.05f)
            if (f.finished) finished = true
        }
        assertTrue("Ep4 PoliceDroneDirector must complete all 8 subway patrol waypoints cleanly", finished)
    }
}
