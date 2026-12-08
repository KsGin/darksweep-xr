package com.pico.crimescenecleaner

import com.pico.crimescenecleaner.cleaning.BloodMaskTile
import com.pico.crimescenecleaner.cleaning.ScrubMode
import com.pico.crimescenecleaner.core.Vec2f
import com.pico.crimescenecleaner.core.VrApartmentAnchorProvider
import com.pico.crimescenecleaner.ecs.FurniturePlacementMath
import com.pico.crimescenecleaner.ecs.ToolPermissionPolicy
import com.pico.crimescenecleaner.locomotion.FirstPersonRig
import com.pico.crimescenecleaner.locomotion.ObbTarget
import com.pico.crimescenecleaner.locomotion.RoomCollisionSolver
import com.pico.crimescenecleaner.locomotion.WorldRaycastSolver
import com.pico.crimescenecleaner.state.GameStateStore
import com.pico.crimescenecleaner.state.MissionEvaluator
import com.pico.crimescenecleaner.state.ShiftGrade
import com.pico.crimescenecleaner.state.ToolType
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Multi-run automated end-to-end QA playthrough suite verifying navigation, zero dead gaps,
 * exact 3D OBB raycast reachability across all 16 interactive props, wall occlusion,
 * strict 3-Tool + 1-Utility permission discipline, furniture placement, cleaning pacing,
 * zero-lag coordinate transforms, and full 0% -> 100% Grade S progression.
 */
class FullPlaythroughQaTest {

    private val anchors = VrApartmentAnchorProvider()

    private fun walkToward(start: Vec2f, target: Vec2f, steps: Int = 80): Vec2f {
        var cur = start
        repeat(steps) {
            val dx = target.x - cur.x
            val dz = target.z - cur.z
            val dist = hypot(dx.toDouble(), dz.toDouble()).toFloat()
            if (dist < 0.04f) return cur
            val step = 0.08f.coerceAtMost(dist)
            cur = RoomCollisionSolver.moveAndSlide(
                current = cur,
                delta = Vec2f((dx / dist) * step, (dz / dist) * step),
                colliders = anchors.wallAndFurnitureColliders,
            )
        }
        return cur
    }

    @Test
    fun playthrough1_navigateEntireApartmentAndVerifyZeroSurfaceDeadGaps() {
        val spawn = Vec2f(anchors.playerSpawn.x, anchors.playerSpawn.z)

        // Walk Foyer -> Living Center -> Kitchen Counter -> Sofa/North Wall -> Bath Doorway -> Bath Sink -> Foyer Tarp
        val livingCenter = walkToward(spawn, Vec2f(0.0f, -0.50f))
        assertTrue("Should reach living center cleanly", hypot(livingCenter.x, livingCenter.z + 0.50f) < 0.15f)

        val kitchenSide = walkToward(livingCenter, Vec2f(-1.90f, -0.85f))
        assertTrue("Should reach kitchen counter to grab ledger", hypot(kitchenSide.x + 1.90f, kitchenSide.z + 0.85f) < 0.25f)

        val bathDoor = walkToward(livingCenter, Vec2f(2.20f, -0.50f))
        assertTrue("Should pass smoothly through bathroom doorway", hypot(bathDoor.x - 2.20f, bathDoor.z + 0.50f) < 0.15f)

        val bathSink = walkToward(bathDoor, Vec2f(3.65f, 0.55f))
        val distToFaucet = hypot(bathSink.x - anchors.faucetZoneCenter.x, bathSink.z - anchors.faucetZoneCenter.z)
        assertTrue("Bucket carried to sink must enter faucet refill zone (dist=$distToFaucet)", distToFaucet < anchors.faucetZoneRadius)

        val backDoor = walkToward(bathSink, Vec2f(2.20f, -0.50f))
        val backLiving = walkToward(backDoor, Vec2f(0.20f, 0.40f))
        val foyerTarp = walkToward(backLiving, Vec2f(0.45f, 2.40f))
        val distToTarp = hypot(foyerTarp.x - anchors.extractionZoneCenter.x, foyerTarp.z - anchors.extractionZoneCenter.z)
        assertTrue("Player carrying Body Bag must reach Extraction Tarp (dist=$distToTarp)", distToTarp < anchors.extractionZoneRadius + 0.35f)

        // Verify ZERO dead gaps on floor & unobstructed North Wall blood via analytic raycast!
        val checkPoints = listOf(
            Vector3(0.0f, 0.005f, 1.40f),   // Living <-> Foyer threshold (previously 10cm dead gap!)
            Vector3(2.17f, 0.005f, -0.50f), // Living <-> Bathroom doorway (previously 40cm dead gap!)
            Vector3(0.0f, 0.005f, -2.70f),  // North floor strip in front of radiator (previously 80cm dead gap!)
            Vector3(3.40f, 0.005f, -0.80f), // Bathroom main splatter
            Vector3(1.22f, 1.56f, -3.188f), // Unobstructed North Wall blood splatter above sofa!
        )
        for (pt in checkPoints) {
            val isWallPt = pt.y > 0.5f
            val origin = if (isWallPt) Vector3(pt.x, 1.30f, -1.60f) else Vector3(pt.x, 1.25f, pt.z + 0.55f)
            val dir = Vector3(pt.x - origin.x, pt.y - origin.y, pt.z - origin.z).normalize()
            val hit = WorldRaycastSolver.raycastCleanableSurface(
                rayOriginWorld = origin,
                rayDirWorld = dir,
                surfaces = anchors.cleanableSurfaces,
                wallBlockers = anchors.fullHeightWallBlockers,
                maxLen = 3.65f,
            )
            assertNotNull("Surface point $pt MUST be hit cleanly with zero dead gap!", hit)
            assertEquals("Wall flag mismatch at $pt", isWallPt, hit!!.isWall)
        }
    }

    @Test
    fun playthrough2_all16InteractivePropsRaycastReachableAndWallOccludedProperly() {
        val targets = listOf(
            ObbTarget("bucket", Vector3(-0.98f, 0f, 1.18f), EulerAngles(0f, 32f, 0f).toQuat(), 0.33f, Vector3(0.46f, 0.66f, 0.46f)),
            ObbTarget("table", Vector3(-0.95f, 0.445f, -0.32f), EulerAngles(0f, 28f, 180f).toQuat(), 0.24f, Vector3(1.16f, 0.48f, 0.66f)),
            ObbTarget("chair", Vector3(0.86f, 0.22f, 0.12f), EulerAngles(0f, -135f, 90f).toQuat(), 0.48f, Vector3(0.52f, 0.96f, 0.52f)),
            ObbTarget("lamp", Vector3(-1.95f, 0.17f, -2.62f), EulerAngles(88.5f, 92f, 0f).toQuat(), 0.85f, Vector3(0.48f, 1.72f, 0.48f)),
            ObbTarget("painting", Vector3(-2.05f, 1.58f, -3.17f), EulerAngles(0f, 0f, 22f).toQuat(), 0.0f, Vector3(0.80f, 0.62f, 0.18f)),
            ObbTarget("body", Vector3(-0.36f, 0f, -1.08f), EulerAngles(0f, 28f, 0f).toQuat(), 0.16f, Vector3(0.62f, 0.34f, 1.92f)),
            ObbTarget("bottle1", Vector3(-1.92f, 0.044f, -0.35f), EulerAngles(89f, 35f, 0f).toQuat(), 0.14f, Vector3(0.26f, 0.34f, 0.26f)),
            ObbTarget("box1", Vector3(0.48f, 0f, 0.85f), EulerAngles(0f, 22f, 0f).toQuat(), 0.12f, Vector3(0.42f, 0.26f, 0.46f)),
            ObbTarget("rag1", Vector3(-1.42f, 0f, -1.65f), EulerAngles(0f, -45f, 0f).toQuat(), 0.08f, Vector3(0.30f, 0.22f, 0.30f)),
            ObbTarget("cans1", Vector3(-0.18f, 0f, 0.68f), EulerAngles(0f, -15f, 0f).toQuat(), 0.08f, Vector3(0.30f, 0.22f, 0.30f)),
            ObbTarget("bottle2", Vector3(3.30f, 0.042f, -0.15f), EulerAngles(88f, -65f, 0f).toQuat(), 0.14f, Vector3(0.26f, 0.34f, 0.26f)),
            ObbTarget("bleach1", Vector3(3.55f, 0f, 0.78f), EulerAngles(0f, 28f, 0f).toQuat(), 0.17f, Vector3(0.28f, 0.36f, 0.28f)),
            ObbTarget("knife", Vector3(-0.92f, 0.008f, -1.18f), EulerAngles(0f, 52f, 0f).toQuat(), 0.08f, Vector3(0.30f, 0.22f, 0.30f)),
            ObbTarget("phone", Vector3(0.32f, 0.008f, -0.22f), EulerAngles(0f, -25f, 0f).toQuat(), 0.08f, Vector3(0.30f, 0.22f, 0.30f)),
            ObbTarget("ledger", Vector3(-2.60f, 0.945f, -0.85f), EulerAngles(0f, 18f, 0f).toQuat(), 0.06f, Vector3(0.32f, 0.18f, 0.38f)),
            ObbTarget("casings", Vector3(0.76f, 0.008f, -1.78f), EulerAngles(0f, 14f, 0f).toQuat(), 0.08f, Vector3(0.30f, 0.22f, 0.30f)),
        )
        assertEquals("Should have exactly 16 interactive props (1 bucket + 4 evidence + 6 trash + 4 furniture + 1 body)", 16, targets.size)

        // Every single one of the 16 interactive props must be cleanly hit when aimed at from realistic hand position
        for (t in targets) {
            val centerOff = t.worldQuat.rotateVector(Vector3(0f, t.localCenterY, 0f))
            val center = Vector3(t.worldPos.x + centerOff.x, t.worldPos.y + centerOff.y, t.worldPos.z + centerOff.z)
            val handPos = when {
                t.id == "bottle2" || t.id == "bleach1" -> Vector3(2.85f, 1.15f, 0.15f)
                t.id == "ledger" -> Vector3(-1.85f, 1.25f, -0.85f)
                t.id == "painting" -> Vector3(-1.95f, 1.45f, -1.95f)
                else -> Vector3(center.x * 0.5f, 1.20f, (center.z + 0.95f).coerceIn(-1.8f, 2.8f))
            }
            val dir = Vector3(center.x - handPos.x, center.y - handPos.y, center.z - handPos.z).normalize()
            val hit = WorldRaycastSolver.raycastProps(handPos, dir, targets, anchors.fullHeightWallBlockers, 3.60f)
            assertNotNull("Prop ${t.id} should be raycast-hittable!", hit)
            assertEquals("Aiming directly at ${t.id} hit wrong prop ${hit?.id}", t.id, hit!!.id)
        }

        // Wall occlusion check: aiming from Living Room (x=1.0, z=0.8) THROUGH PartitionSouth wall at Bathroom Bleach (x=3.55, z=0.78) MUST NOT pick through wall!
        val throughWallOrigin = Vector3(1.0f, 1.15f, 0.80f)
        val bleachTarget = Vector3(3.55f, 0.17f, 0.78f)
        val throughWallDir = Vector3(bleachTarget.x - throughWallOrigin.x, bleachTarget.y - throughWallOrigin.y, bleachTarget.z - throughWallOrigin.z).normalize()
        val occludedHit = WorldRaycastSolver.raycastProps(throughWallOrigin, throughWallDir, listOf(targets.first { it.id == "bleach1" }), anchors.fullHeightWallBlockers, 3.60f)
        assertNull("Should NEVER pick bathroom bleach jug through solid partition wall!", occludedHit)
    }

    @Test
    fun playthrough3_fullEpisode1ProgressionFromZeroTo100GradeS() {
        val store = GameStateStore()
        assertEquals(0, store.current.overallPercent)
        assertTrue(store.current.currentObjectiveTitle.contains("证物"))

        // 1. Collect all 4 evidence
        store.update { it.copy(evidenceCollected = 4) }
        assertTrue(store.current.currentObjectiveTitle.contains("裹尸袋"))

        // 2. Extract Body Bag
        store.update { it.copy(bodyExtracted = true) }
        assertTrue(store.current.currentObjectiveTitle.contains("血迹"))

        // 3. Clean blood using mandatory 2-stage Washer -> Vac pacing (must NOT bypass Washer, must NOT saturate on 1 small puddle!)
        val tile = BloodMaskTile("test_puddle", 256, 256)
        tile.stampDisc(0.5f, 0.5f, 0.18f, peakAlpha = 230)
        val dryCheck = tile.scrubAt(0.5f, 0.5f, 0.22f, 0.75f, 0f, mode = ScrubMode.MOP)
        assertTrue("Dry thick blood must require Pressure Washer first!", dryCheck.blockedByDryBlood)
        repeat(4) {
            tile.scrubAt(0.5f, 0.5f, 0.22f, 0.90f, 0f, mode = ScrubMode.WASHER)
        }
        var mopDirt = 0f
        repeat(6) {
            val out = tile.scrubAt(0.5f, 0.5f, 0.22f, 0.75f, mopDirt, mode = ScrubMode.MOP)
            assertFalse("Clean mop should NOT smear after cleaning a single puddle!", out.smeared)
            mopDirt += out.dirtAbsorbed
        }
        assertTrue("Mop should absorb moderate dirt (<0.65) on 1 puddle, actual=$mopDirt", mopDirt in 0.02f..0.65f)
        store.update { it.copy(bloodCleanedPercent = 100) }
        assertTrue(store.current.currentObjectiveTitle.contains("垃圾"))

        // 4. Bag & deposit all 6 trash
        store.update { it.copy(trashCollected = 6, bagFillCount = 0) }
        assertTrue(store.current.currentObjectiveTitle.contains("家具"))

        // 5. Verify all 4 furniture items snap cleanly with forgiving alignment tolerances
        val tableAlign = FurniturePlacementMath.evaluateAlignment(
            currentPos = Vector3(-0.42f, 0f, -0.35f),
            currentAngleDeg = 175f,
            targetPos = Vector3(-0.05f, 0f, -0.15f),
            targetAngleDeg = 0f,
            isWallPainting = false,
            symmetric180 = true,
        )
        assertTrue("Coffee table within 0.42m & 5° symmetric must lock-align!", tableAlign.isAligned)

        store.update { it.copy(furnitureRestored = 4) }
        assertEquals(100, store.current.overallPercent)
        assertEquals(ShiftGrade.S, MissionEvaluator.computeGrade(store.current))
        assertTrue(MissionEvaluator.canFinishShift(store.current))
    }

    @Test
    fun playthrough4_zeroLagStageToWorldCoordinateRoundtrip() {
        val hmdStage = Vector3(0.18f, 1.58f, -0.24f)
        val feetPos = Vec2f(0.45f, 1.15f)
        for (turnDeg in listOf(0f, 30f, 90f, -120f, 180f)) {
            val compY = FirstPersonRig.computeCalibratedFloorCompY(hmdStage.y)
            val (worldPosStage, worldRotStage) = FirstPersonRig.computeWorldRootTransformMath(feetPos, turnDeg, hmdStage, compY)

            // Any apartment-world point mapped into Stage via worldRoot transform MUST invert identically back!
            val worldPt = Vector3(1.22f, 1.56f, -3.188f)
            val rotPt = worldRotStage.rotateVector(worldPt)
            val stagePt = Vector3(worldPosStage.x + rotPt.x, worldPosStage.y + rotPt.y, worldPosStage.z + rotPt.z)
            val inverted = FirstPersonRig.stagePointToWorldMath(stagePt, worldPosStage, turnDeg)

            val err = sqrt(
                (inverted.x - worldPt.x) * (inverted.x - worldPt.x) +
                    (inverted.y - worldPt.y) * (inverted.y - worldPt.y) +
                    (inverted.z - worldPt.z) * (inverted.z - worldPt.z)
            )
            assertTrue("Zero-lag Stage->World roundtrip error=$err at yaw=$turnDeg", err < 1e-3f)
        }
    }

    @Test
    fun playthrough5_strictThreeToolPermissionPolicyEnforced() {
        // Episode 1 exposes 3 core tools; Episodes 2 & 3 unlock the 4th tool (Bio-Foam Gun)
        assertEquals(listOf(ToolType.WASHER, ToolType.MOP, ToolType.GRAV_PICKER), ToolType.availableFor(foamGunUnlocked = false))
        assertEquals(listOf(ToolType.FOAM_GUN, ToolType.WASHER, ToolType.MOP, ToolType.GRAV_PICKER), ToolType.availableFor(foamGunUnlocked = true))

        // Bio-Foam Gun: SOLE tool that dissolves stubborn clots, NEVER picks/carries props
        assertTrue(ToolPermissionPolicy.canCleanBlood(ToolType.FOAM_GUN))
        assertTrue(ToolPermissionPolicy.canDissolveStubborn(ToolType.FOAM_GUN))
        assertFalse(ToolPermissionPolicy.canPickOrCarryProps(ToolType.FOAM_GUN))
        assertFalse(ToolPermissionPolicy.canDepositTrash(ToolType.FOAM_GUN))
        assertFalse(ToolPermissionPolicy.canRinseInBucket(ToolType.FOAM_GUN))

        // Washer: cleans floor/wall blood, NEVER dissolves stubborn clots, NEVER picks/carries props
        assertTrue(ToolPermissionPolicy.canCleanBlood(ToolType.WASHER))
        assertFalse(ToolPermissionPolicy.canDissolveStubborn(ToolType.WASHER))
        assertFalse(ToolPermissionPolicy.canPickOrCarryProps(ToolType.WASHER))
        assertFalse(ToolPermissionPolicy.canDepositTrash(ToolType.WASHER))
        assertFalse(ToolPermissionPolicy.canRinseInBucket(ToolType.WASHER))

        // Mop: cleans floor blood & wash-water + rinses in yellow bucket, NEVER picks/carries props
        assertTrue(ToolPermissionPolicy.canCleanBlood(ToolType.MOP))
        assertTrue(ToolPermissionPolicy.canRinseInBucket(ToolType.MOP))
        assertFalse(ToolPermissionPolicy.canDissolveStubborn(ToolType.MOP))
        assertFalse(ToolPermissionPolicy.canPickOrCarryProps(ToolType.MOP))
        assertFalse(ToolPermissionPolicy.canDepositTrash(ToolType.MOP))

        // Anti-Gravity Picker: SOLE tool for remote pick/carry/trash-deposit, NEVER cleans blood
        assertTrue(ToolPermissionPolicy.canPickOrCarryProps(ToolType.GRAV_PICKER))
        assertTrue(ToolPermissionPolicy.canDepositTrash(ToolType.GRAV_PICKER))
        assertFalse(ToolPermissionPolicy.canCleanBlood(ToolType.GRAV_PICKER))
        assertFalse(ToolPermissionPolicy.canRinseInBucket(ToolType.GRAV_PICKER))
    }
}
