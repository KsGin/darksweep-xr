package com.pico.crimescenecleaner

import com.pico.crimescenecleaner.cleaning.BloodMaskTile
import com.pico.crimescenecleaner.cleaning.ScrubMode
import com.pico.crimescenecleaner.core.EpisodeAnchorFactory
import com.pico.crimescenecleaner.core.Vec2f
import com.pico.crimescenecleaner.core.Vec3f
import com.pico.crimescenecleaner.ecs.FurniturePlacementMath
import com.pico.crimescenecleaner.ecs.ToolPermissionPolicy
import com.pico.crimescenecleaner.effects.DroneBeamColor
import com.pico.crimescenecleaner.effects.PoliceDroneDirector
import com.pico.crimescenecleaner.locomotion.CarryMassProfile
import com.pico.crimescenecleaner.locomotion.CarryPhysicsSolver
import com.pico.crimescenecleaner.locomotion.FirstPersonRig
import com.pico.crimescenecleaner.locomotion.RoomCollisionSolver
import com.pico.crimescenecleaner.locomotion.TeleportArcSolver
import com.pico.crimescenecleaner.state.EpisodeCatalog
import com.pico.crimescenecleaner.state.GameStateSnapshot
import com.pico.crimescenecleaner.state.GameStateStore
import com.pico.crimescenecleaner.state.InspectionEngine
import com.pico.crimescenecleaner.state.InspectionFailReason
import com.pico.crimescenecleaner.state.MissionPhase
import com.pico.crimescenecleaner.state.ToolType
import com.pico.spatial.core.math.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase15CampaignAndCleaningTest {

    @Test
    fun threeStageFloorCleaning_washerLeavesWashWaterAndMopFinishesTo100() {
        val floorTile = BloodMaskTile("floor_synergy", 128, 128, isFloor = true)
        floorTile.stampDisc(0.5f, 0.5f, 0.25f)
        val initialCombined = floorTile.totalCombinedDirtWeight
        assertTrue("Initial combined blood weight must be positive", initialCombined > 1000L)

        // Stage 1: Pressure Washer blasts thick floor blood rapidly -> leaves persistent diluted pink wash-water puddles!
        repeat(6) {
            floorTile.scrubAt(0.5f, 0.5f, 0.35f, 1.0f, 0f, mode = ScrubMode.WASHER)
        }
        assertEquals("Thick floor blood should be completely blasted by washer", 0L, floorTile.totalAlphaWeight)
        assertTrue("Floor washer must leave persistent diluted wash-water puddles for the mop", floorTile.totalWashWaterWeight > 500L)
        val cleanedAfterWasher = (initialCombined - floorTile.totalCombinedDirtWeight).toDouble() / initialCombined.toDouble()
        assertTrue(
            "Washer alone on floor should clean ~45-80% (strictly below 85% police redline!), got ${cleanedAfterWasher * 100}%",
            cleanedAfterWasher in 0.45..0.82,
        )

        // Stage 2: Cyber Vac-X9 (Pulse Extractor) drinks wash-water rapidly to 100% clean + leaves brief emerald UV-dry shimmer!
        assertEquals("脉冲吸污仪", ToolType.MOP.displayName)
        var totalMoppedWater = 0
        repeat(6) {
            val out = floorTile.scrubAt(0.5f, 0.5f, 0.35f, 0.90f, 0.10f, mode = ScrubMode.MOP)
            totalMoppedWater += out.moppedWashWaterUnits
        }
        assertTrue("Cyber Vac-X9 must soak up wash-water puddles", totalMoppedWater > 500)
        assertEquals("Wash-water should be completely dry after Cyber Vac-X9", 0L, floorTile.totalWashWaterWeight)
        assertEquals("Combined dirt weight must reach 0 after Washer -> Cyber Vac-X9", 0L, floorTile.totalCombinedDirtWeight)
        assertTrue("Cyber Vac-X9 should leave brief emerald UV-dry sterile shimmer right after suction", floorTile.residueActiveCount > 0)
        val centerDisp = floorTile.displayPixels[64 * 128 + 64]
        val uvGreen = (centerDisp ushr 8) and 0xFF
        val uvAlpha = (centerDisp ushr 24) and 0xFF
        assertTrue("UV-dry shimmer should glow emerald-cyan (G >= 220, A > 20), got G=$uvGreen A=$uvAlpha", uvGreen >= 220 && uvAlpha > 20)
        repeat(30) { floorTile.tickResidueDecay(0.10f) }
        assertEquals("UV-dry sterile trail should decay rapidly to 0 GPU draw calls", 0, floorTile.residueActiveCount)
    }

    @Test
    fun wallCleaning_washerCleansStraightToZeroWithoutWashWaterPuddle() {
        val wallTile = BloodMaskTile("wall_clean", 128, 128, isFloor = false)
        wallTile.stampDisc(0.5f, 0.5f, 0.22f)
        repeat(6) {
            wallTile.scrubAt(0.5f, 0.5f, 0.35f, 1.0f, 0f, mode = ScrubMode.WASHER)
        }
        assertEquals("Wall wash drains cleanly with zero floor puddle", 0L, wallTile.totalWashWaterWeight)
        assertEquals("Wall blood should be 0 after washer", 0L, wallTile.totalCombinedDirtWeight)
    }

    @Test
    fun stubbornClots_blockWasherAndMopUntilDissolvedByBioFoamGun() {
        val tile = BloodMaskTile("dock_clot", 128, 128, isFloor = true)
        tile.stampStubbornClot(0.5f, 0.5f, 0.22f)
        assertTrue("Stubborn clot must populate stubborn layer", tile.totalStubbornWeight > 500L)
        assertTrue("Stubborn clot also has underlying thick blood", tile.totalAlphaWeight > 500L)

        // Washer and Mop must BOTH be blocked by stubborn crust!
        val washerAttempt = tile.scrubAt(0.5f, 0.5f, 0.32f, 1.0f, 0f, mode = ScrubMode.WASHER)
        assertTrue("Washer must report blockedByStubborn on untreated clot", washerAttempt.blockedByStubborn)
        assertEquals("Washer cannot remove stubborn crust", 0, washerAttempt.dissolvedStubbornUnits)

        val mopAttempt = tile.scrubAt(0.5f, 0.5f, 0.32f, 0.9f, 0f, mode = ScrubMode.MOP)
        assertTrue("Mop must report blockedByStubborn on untreated clot", mopAttempt.blockedByStubborn)

        // Bio-Foam Gun dissolves the stubborn crust cleanly!
        var dissolved = 0
        repeat(8) {
            val out = tile.scrubAt(0.5f, 0.5f, 0.36f, 1.0f, 0f, mode = ScrubMode.FOAM)
            dissolved += out.dissolvedStubbornUnits
        }
        assertTrue("Bio-Foam must dissolve stubborn crust", dissolved > 500)
        assertEquals("Stubborn layer must be 0 after Bio-Foam Gun", 0L, tile.totalStubbornWeight)
        assertTrue("Underlying unlocked thick blood still needs Washer + Mop", tile.totalAlphaWeight > 200L)

        // Now Washer -> Mop completes the stain cleanly to 0!
        repeat(6) { tile.scrubAt(0.5f, 0.5f, 0.36f, 1.0f, 0f, mode = ScrubMode.WASHER) }
        repeat(8) { tile.scrubAt(0.5f, 0.5f, 0.36f, 0.9f, 0f, mode = ScrubMode.MOP) }
        assertEquals("3-stage FOAM -> WASHER -> MOP must reach 0 dirt", 0L, tile.totalCombinedDirtWeight)
    }

    @Test
    fun allThreeEpisodes_haveEscalatingSpecsValidSpawnsAndDistinctDroneRoutes() {
        assertEquals(4, EpisodeCatalog.allEpisodes.size)
        val ep1 = EpisodeCatalog.EPISODE_1_BAD_CALL
        val ep2 = EpisodeCatalog.EPISODE_2_DOCK_COLD_STORAGE
        val ep3 = EpisodeCatalog.EPISODE_3_PENTHOUSE_CLUB
        val ep4 = EpisodeCatalog.EPISODE_4_MIDNIGHT_SUBWAY
        assertTrue(ep4.foamGunUnlocked && ep4.hasStubbornClots)

        // Escalating scale & complexity
        assertEquals(1, ep1.bodyCount)
        assertEquals(2, ep2.bodyCount)
        assertEquals(3, ep3.bodyCount)
        assertTrue(ep1.evidenceCount < ep2.evidenceCount && ep2.evidenceCount < ep3.evidenceCount)
        assertTrue(ep1.trashCount < ep2.trashCount && ep2.trashCount < ep3.trashCount)
        assertTrue(ep1.furnitureCount < ep2.furnitureCount && ep2.furnitureCount < ep3.furnitureCount)
        assertFalse(ep1.foamGunUnlocked)
        assertTrue(ep2.foamGunUnlocked && ep2.hasStubbornClots)
        assertTrue(ep3.foamGunUnlocked && ep3.hasStubbornClots)

        // Tool availability gates
        assertEquals(3, ToolType.availableFor(ep1.foamGunUnlocked).size)
        assertEquals(4, ToolType.availableFor(ep2.foamGunUnlocked).size)
        assertEquals(4, ToolType.availableFor(ep3.foamGunUnlocked).size)
        assertTrue(ToolPermissionPolicy.canDissolveStubborn(ToolType.FOAM_GUN))
        assertFalse(ToolPermissionPolicy.canDissolveStubborn(ToolType.WASHER))
        assertFalse(ToolPermissionPolicy.canPickOrCarryProps(ToolType.FOAM_GUN))

        // Every episode's player spawn, observer vantage, and teleport zones are collision-free!
        for (ep in EpisodeCatalog.allEpisodes) {
            val anchors = EpisodeAnchorFactory.forEpisode(ep.id)
            assertTrue("${ep.id} needs >=5 drone waypoints", ep.dronePatrolWaypoints.size >= 5)
            val spawnPos = Vec2f(anchors.playerSpawn.x, anchors.playerSpawn.z)
            val resolved = RoomCollisionSolver.moveAndSlide(spawnPos, Vec2f(0f, 0f), anchors.wallAndFurnitureColliders)
            assertEquals("${ep.id} playerSpawn X must not clip collider", spawnPos.x, resolved.x, 0.01f)
            assertEquals("${ep.id} playerSpawn Z must not clip collider", spawnPos.z, resolved.z, 0.01f)

            val tp = TeleportArcSolver.traceArc(
                originWorld = Vector3(anchors.playerSpawn.x, 1.15f, anchors.playerSpawn.z),
                aimDirWorld = Vector3(0f, -0.35f, -0.93f),
                colliders = anchors.wallAndFurnitureColliders,
                wallBlockers = anchors.fullHeightWallBlockers,
                walkableZones = anchors.walkableFloorZones,
            )
            assertTrue("${ep.id} forward teleport from spawn must land validly", tp.isValid && tp.landingPos != null)
        }
    }

    @Test
    fun multiBodyInspectionRedline_andCampaignSurgeryFundGoalReachedByEpisode3() {
        val ep2 = EpisodeCatalog.EPISODE_2_DOCK_COLD_STORAGE
        val store2 = GameStateStore(GameStateSnapshot.forEpisodeIntro(ep2))
        // Extracting only 1 of 2 bodies in Ep 2 MUST fail police drone inspection!
        store2.update {
            it.copy(
                missionPhase = MissionPhase.ACTIVE,
                bodiesExtracted = 1,
                evidenceCollected = ep2.evidenceCount,
                bloodCleanedPercent = 95,
            )
        }
        assertFalse("1/2 bodies must NOT satisfy allBodiesExtracted", store2.current.allBodiesExtracted)
        assertFalse("1/2 bodies must NOT be readyForSafeExtraction", store2.current.readyForSafeExtraction)
        val failVerdict = InspectionEngine.evaluateInspection(store2.current, ep2, unextractedBodyPos = Vec3f(4.45f, 0f, -0.95f))
        assertFalse(failVerdict.passed)
        assertEquals(InspectionFailReason.BODY_FOUND, failVerdict.failReason)

        // Extracting 2 of 2 bodies passes!
        store2.update { it.copy(bodiesExtracted = 2) }
        assertTrue(store2.current.allBodiesExtracted)
        assertTrue(store2.current.readyForSafeExtraction)
        val passVerdict2 = InspectionEngine.evaluateInspection(store2.current, ep2)
        assertTrue(passVerdict2.passed)

        // Campaign progression through Ep 3 reaches daughter's full $18,000 surgery fund!
        val ep3 = EpisodeCatalog.EPISODE_3_PENTHOUSE_CLUB
        val ep3PassState = GameStateSnapshot.forEpisodeIntro(ep3).copy(
            missionPhase = MissionPhase.COMPLETED_PASS,
            bodiesExtracted = 3,
            bodyExtracted = true,
            evidenceCollected = ep3.evidenceCount,
            bloodCleanedPercent = 100,
            trashCollected = ep3.trashCount,
            furnitureRestored = ep3.furnitureCount,
            remainingSeconds = 260,
        )
        val payout3 = InspectionEngine.computePayoutBreakdown(ep3PassState, ep3)
        assertTrue("Ep 3 completion must reach >= $18,000 surgery fund, got ${payout3.newSavingsUsd}", payout3.newSavingsUsd >= ep3.surgeryGoalUsd)
        assertEquals(100, payout3.surgeryProgressPercent)
        assertNotNull(CarryPhysicsSolver.massProfileForProp("cart1"))
        assertEquals(CarryMassProfile.HEAVY_BODY, CarryPhysicsSolver.massProfileForProp("body3"))
        assertEquals(CarryMassProfile.HEAVY_FURN, CarryPhysicsSolver.massProfileForProp("cart2"))

        // Episode 3 wall painting pose clamps around target X=0.15, Z=-5.12 without teleporting to Ep 1 bounds!
        val pPose = FurniturePlacementMath.computeCarriedPose(
            handPosWorld = Vector3(0.20f, 1.45f, -3.50f),
            aimDirWorld = Vector3(0f, 0.15f, -0.98f),
            carryDistance = 1.6f,
            userAngleDeg = 8f,
            isWallPainting = true,
            wallZ = -5.12f,
            wallXMin = -1.10f,
            wallXMax = 1.40f,
        )
        assertEquals(-5.12f, pPose.position.z, 0.01f)
        assertTrue("Ep 3 painting X must stay near 0.20m, got ${pPose.position.x}", pPose.position.x in -0.2f..0.6f)
    }

    @Test
    fun cctvSecurityCameraTransform_andFastForwardTimeLapseBeforeDroneArrival() {
        val hmdAnchor = Vector3(0.12f, 1.62f, -0.08f)
        for (ep in EpisodeCatalog.allEpisodes) {
            val (worldPos, _) = FirstPersonRig.computeCctvWorldRootTransformMath(
                cameraWorldPos = ep.cctvCameraPos,
                worldYawOffsetDeg = ep.cctvLookYawDeg,
                hmdAnchorStage = hmdAnchor,
            )
            val eyeInWorld = FirstPersonRig.stagePointToWorldMath(hmdAnchor, worldPos, ep.cctvLookYawDeg)
            assertEquals("${ep.id} CCTV X mismatch", ep.cctvCameraPos.x, eyeInWorld.x, 1e-3f)
            assertEquals("${ep.id} CCTV Y mismatch", ep.cctvCameraPos.y, eyeInWorld.y, 1e-3f)
            assertEquals("${ep.id} CCTV Z mismatch", ep.cctvCameraPos.z, eyeInWorld.z, 1e-3f)
            assertTrue("${ep.id} CCTV must be elevated above player eye height", ep.cctvCameraPos.y >= 1.98f)
            assertTrue("${ep.id} secondary CCTV must also be elevated", ep.secondaryCctvPos.y >= 1.98f)
            assertTrue("${ep.id} secondary CCTV should provide a distinct camera angle", ep.secondaryCctvLabel != ep.cctvCameraLabel)
        }

        // Verify post-exit inspection starts with empty-room fast-forward time-lapse (+15 min), snaps cleanly, THEN runs 1x live drone!
        val ep1 = EpisodeCatalog.EPISODE_1_BAD_CALL
        val passVerdict = InspectionEngine.evaluateInspection(
            GameStateSnapshot(bloodCleanedPercent = 100, bodyExtracted = true, evidenceCollected = 4, trashCollected = 6, furnitureRestored = 4),
            ep1,
        )
        val director = PoliceDroneDirector()
        director.startInspection(ep1, passVerdict)
        var sawEmptyTimeLapse = false
        var sawSnapPulse = false
        var maxFastForwardSec = 0
        var sawLiveDroneAfterLapse = false
        for (i in 0 until 900) {
            val f = director.step(0.033f)
            if (f.isTimeLapse) {
                sawEmptyTimeLapse = true
                if (f.justSnappedToLive) sawSnapPulse = true
                assertFalse("Drone must NOT appear during empty-room CCTV time-lapse", f.visible)
                assertTrue("Time-lapse must run > 1x speed", f.timeSpeedMultiplier > 5f)
                if (f.simulatedExtraSeconds > maxFastForwardSec) maxFastForwardSec = f.simulatedExtraSeconds
            } else if (f.visible && f.beamColor == DroneBeamColor.SCAN_RED) {
                sawLiveDroneAfterLapse = true
                assertTrue("Live drone arrives after +15 min elapsed", f.simulatedExtraSeconds >= 890)
                break
            }
        }
        assertTrue("Post-exit inspection must run CCTV time-lapse first", sawEmptyTimeLapse)
        assertTrue("Time-lapse must emit justSnappedToLive pulse on 18x -> 1x handoff", sawSnapPulse)
        assertTrue("Time-lapse should fast-forward >= 14 minutes, got ${maxFastForwardSec}s", maxFastForwardSec >= 840)
        assertTrue("Drone must enter in 1x live view after time-lapse", sawLiveDroneAfterLapse)

        // Verify 24h security camera clock formatting
        assertEquals("02:17:00", InspectionEngine.formatWorldClockHHMMSS(ep1.caseStartMinuteOfDay, 0))
        assertEquals("02:32:05", InspectionEngine.formatWorldClockHHMMSS(ep1.caseStartMinuteOfDay, 15 * 60 + 5))
    }

    @Test
    fun policeDroneActivelyTiltsLaserConeOntoNorthWallInAllThreeEpisodes() {
        for (ep in EpisodeCatalog.allEpisodes) {
            val passVerdict = InspectionEngine.evaluateInspection(
                GameStateSnapshot(
                    episodeId = ep.id,
                    bloodCleanedPercent = 100,
                    bodiesExtracted = ep.bodyCount,
                    bodiesTotal = ep.bodyCount,
                    bodyExtracted = true,
                    evidenceCollected = ep.evidenceCount,
                    evidenceTotal = ep.evidenceCount,
                    trashCollected = ep.trashCount,
                    trashTotal = ep.trashCount,
                    furnitureRestored = ep.furnitureCount,
                    furnitureTotal = ep.furnitureCount,
                ),
                ep,
            )
            val director = PoliceDroneDirector()
            director.startInspection(ep, passVerdict)
            var maxWallPitchDeg = 0f
            var sawWallScanTarget = false
            for (i in 0 until 1200) {
                val f = director.step(0.033f)
                if (f.visible && f.scanTargetIsWall) {
                    sawWallScanTarget = true
                    if (f.beamSweepPitchDeg > maxWallPitchDeg) maxWallPitchDeg = f.beamSweepPitchDeg
                }
                if (f.finished) break
            }
            assertTrue("${ep.id} drone must actively scan vertical north wall", sawWallScanTarget)
            assertTrue(
                "${ep.id} drone beam must tilt strongly forward (>55 deg) onto wall, got $maxWallPitchDeg",
                maxWallPitchDeg > 55f,
            )
        }
    }
}
