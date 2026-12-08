package com.pico.crimescenecleaner.ecs

import android.os.SystemClock
import android.util.Log
import com.pico.crimescenecleaner.cleaning.BloodMaskTile
import com.pico.crimescenecleaner.cleaning.ScrubMode
import com.pico.crimescenecleaner.core.Aabb2D
import com.pico.crimescenecleaner.core.SurfaceAnchorProvider
import com.pico.crimescenecleaner.core.Vec2f
import com.pico.crimescenecleaner.core.Vec3f
import com.pico.crimescenecleaner.effects.DroneBeamColor
import com.pico.crimescenecleaner.effects.PoliceDroneDirector
import com.pico.crimescenecleaner.effects.StormDirector
import com.pico.crimescenecleaner.effects.ToolEquipSpring
import com.pico.crimescenecleaner.locomotion.CarryMassProfile
import com.pico.crimescenecleaner.locomotion.CarryPhysicsSolver
import com.pico.crimescenecleaner.locomotion.ComfortVignetteController
import com.pico.crimescenecleaner.locomotion.FirstPersonRig
import com.pico.crimescenecleaner.locomotion.HapticPulseSpec
import com.pico.crimescenecleaner.locomotion.LocomotionMode
import com.pico.crimescenecleaner.locomotion.ObbTarget
import com.pico.crimescenecleaner.locomotion.SpringCarryState
import com.pico.crimescenecleaner.locomotion.TeleportArcResult
import com.pico.crimescenecleaner.locomotion.TeleportArcSolver
import com.pico.crimescenecleaner.locomotion.WorldRaycastSolver
import com.pico.crimescenecleaner.scene.BuiltCrimeScene
import com.pico.crimescenecleaner.scene.PropEntityEntry
import com.pico.crimescenecleaner.scene.PropKind
import com.pico.crimescenecleaner.state.BioPodLidSolver
import com.pico.crimescenecleaner.state.ExtractionSequenceSolver
import com.pico.crimescenecleaner.state.SpatialPopupFollowSolver
import com.pico.crimescenecleaner.state.CareerProfile
import com.pico.crimescenecleaner.state.CyberUpgrade
import com.pico.crimescenecleaner.state.EpisodeCatalog
import com.pico.crimescenecleaner.state.EpisodeSpec
import com.pico.crimescenecleaner.state.GameStateSnapshot
import com.pico.crimescenecleaner.state.GameStateStore
import com.pico.crimescenecleaner.state.InspectionEngine
import com.pico.crimescenecleaner.state.InspectionFailReason
import com.pico.crimescenecleaner.state.InspectionVerdict
import com.pico.crimescenecleaner.state.MissionEvaluator
import com.pico.crimescenecleaner.state.MissionPhase
import com.pico.crimescenecleaner.state.NarrativeAudioCue
import com.pico.crimescenecleaner.state.NarrativeDirector
import com.pico.crimescenecleaner.state.OnboardingGuide
import com.pico.crimescenecleaner.state.OnboardingStep
import com.pico.crimescenecleaner.state.PressureTier
import com.pico.crimescenecleaner.state.SewageBucketSolver
import com.pico.crimescenecleaner.state.ShiftGrade
import com.pico.crimescenecleaner.state.ShiftPayoutBreakdown
import com.pico.crimescenecleaner.state.ShiftRecordUpdate
import com.pico.crimescenecleaner.state.TerminalHackSolver
import com.pico.crimescenecleaner.state.ToolType
import com.pico.crimescenecleaner.state.ToolUpgradeModifiers
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.Scene
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.SpotLightComponent
import com.pico.spatial.core.ecs.System
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.simulation.CollisionCastHitMode
import com.pico.spatial.core.ecs.simulation.CollisionGroup
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.platform.HandController
import com.pico.spatial.ui.platform.HandControllerHapticType
import com.pico.spatial.ui.platform.SpatialHandControllerHaptic
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class CarriedFurniturePose(
    val position: Vector3,
    val euler: EulerAngles,
)

data class FurnitureAlignmentStatus(
    val distanceMeters: Float,
    val angleErrorDeg: Float,
    val isAligned: Boolean,
)

/**
 * Pure-Kotlin strict tool permission policy for the 4-Tool XR architecture:
 * - FOAM_GUN dissolves stubborn coagulated blood clots (Ep 2 & Ep 3).
 * - WASHER blasts unlocked thick blood into diluted floor wash-water (cleans walls directly).
 * - MOP dries wash-water puddles & wipes light stains to 100% (rinses in yellow bucket).
 * - GRAV_PICKER is the sole remote XR tool for picking evidence/trash and carrying furniture/bodies/bucket.
 */
object ToolPermissionPolicy {
    fun canPickOrCarryProps(tool: ToolType): Boolean = tool == ToolType.GRAV_PICKER
    fun canCleanBlood(tool: ToolType): Boolean =
        tool == ToolType.FOAM_GUN || tool == ToolType.WASHER || tool == ToolType.MOP
    fun canDissolveStubborn(tool: ToolType): Boolean = tool == ToolType.FOAM_GUN
    fun canRinseInBucket(tool: ToolType): Boolean = tool == ToolType.MOP
    fun canDepositTrash(tool: ToolType): Boolean = tool == ToolType.GRAV_PICKER
}

/**
 * Pure-Kotlin interactive VR furniture placement & alignment solver (fully JVM unit-testable).
 */
object FurniturePlacementMath {
    const val FLOOR_SNAP_DISTANCE_M = 0.75f
    const val FLOOR_SNAP_ANGLE_DEG = 48f
    const val WALL_SNAP_DISTANCE_M = 0.52f
    const val WALL_SNAP_ANGLE_DEG = 26f
    const val AUTO_ALIGN_FLOOR_RADIUS_M = 1.45f
    const val AUTO_ALIGN_WALL_RADIUS_M = 1.05f

    /** Signed shortest angular step from [fromDeg] to [toDeg] in [-180..180] (or [-90..90] if 180°-symmetric). */
    fun shortestSignedAngleDeltaDeg(fromDeg: Float, toDeg: Float, symmetric180: Boolean = false): Float {
        val period = if (symmetric180) 180f else 360f
        var diff = (toDeg - fromDeg) % period
        if (diff > period * 0.5f) diff -= period
        if (diff < -period * 0.5f) diff += period
        return diff
    }

    /** Shortest angular distance in degrees [0..180], or [0..90] for 180°-symmetric furniture. */
    fun shortestAngleDiffDeg(aDeg: Float, bDeg: Float, symmetric180: Boolean = false): Float =
        abs(shortestSignedAngleDeltaDeg(aDeg, bDeg, symmetric180))

    /**
     * Automatically rotates carried furniture smoothly toward its original blueprint orientation
     * once the player brings it within [AUTO_ALIGN_FLOOR_RADIUS_M] / [AUTO_ALIGN_WALL_RADIUS_M],
     * removing any need for fiddly manual stick rotation.
     */
    fun computeAutoAlignedAngleDeg(
        currentAngleDeg: Float,
        targetAngleDeg: Float,
        distanceMeters: Float,
        isWallPainting: Boolean,
        symmetric180: Boolean,
        dtSeconds: Float,
    ): Float {
        val radius = if (isWallPainting) AUTO_ALIGN_WALL_RADIUS_M else AUTO_ALIGN_FLOOR_RADIUS_M
        if (distanceMeters > radius) return currentAngleDeg
        val delta = shortestSignedAngleDeltaDeg(currentAngleDeg, targetAngleDeg, symmetric180)
        if (abs(delta) <= 0.75f) return currentAngleDeg + delta
        // Faster pull as furniture gets closer to the blueprint silhouette
        val proximityBoost = (1.6f - (distanceMeters / radius)).coerceIn(0.85f, 1.55f)
        val blend = (dtSeconds * 10.5f * proximityBoost).coerceIn(0f, 1f)
        val next = currentAngleDeg + delta * blend
        return if (isWallPainting) next.coerceIn(-45f, 45f) else next
    }

    /**
     * Projects the carried furniture cleanly into World space along the user's right hand/ray:
     * - Floor furniture stays grounded on Y=0 within interior [clampBounds] and rotates around Y.
     * - Wall painting slides along the North wall at [wallZ] within `[wallXMin..wallXMax]` and rotates roll around Z.
     */
    fun computeCarriedPose(
        handPosWorld: Vector3,
        aimDirWorld: Vector3,
        carryDistance: Float,
        userAngleDeg: Float,
        isWallPainting: Boolean,
        clampBounds: Aabb2D = Aabb2D(-2.65f, 4.35f, -2.85f, 3.25f),
        wallZ: Float = -3.17f,
        wallXMin: Float = -2.85f,
        wallXMax: Float = -1.10f,
    ): CarriedFurniturePose {
        val dist = carryDistance.coerceIn(0.85f, 2.20f)
        if (isWallPainting) {
            val denom = if (abs(aimDirWorld.z) > 0.12f) aimDirWorld.z else -0.5f
            val tWall = ((wallZ - handPosWorld.z) / denom).coerceIn(0.4f, 2.8f)
            val wx = (handPosWorld.x + aimDirWorld.x * tWall).coerceIn(wallXMin, wallXMax)
            val wy = (handPosWorld.y + aimDirWorld.y * tWall).coerceIn(0.95f, 2.25f)
            val roll = userAngleDeg.coerceIn(-45f, 45f)
            return CarriedFurniturePose(
                position = Vector3(wx, wy, wallZ),
                euler = EulerAngles(0f, 0f, roll),
            )
        }
        val flatLen = sqrt(aimDirWorld.x * aimDirWorld.x + aimDirWorld.z * aimDirWorld.z).coerceAtLeast(0.05f)
        val dirX = aimDirWorld.x / flatLen
        val dirZ = aimDirWorld.z / flatLen
        val tx = (handPosWorld.x + dirX * dist).coerceIn(clampBounds.minX, clampBounds.maxX)
        val tz = (handPosWorld.z + dirZ * dist).coerceIn(clampBounds.minZ, clampBounds.maxZ)
        return CarriedFurniturePose(
            position = Vector3(tx, 0f, tz),
            euler = EulerAngles(0f, userAngleDeg, 0f),
        )
    }

    /** Evaluates whether the carried furniture is close enough & rotated within snap tolerance of its blueprint. */
    fun evaluateAlignment(
        currentPos: Vector3,
        currentAngleDeg: Float,
        targetPos: Vector3,
        targetAngleDeg: Float,
        isWallPainting: Boolean,
        symmetric180: Boolean,
    ): FurnitureAlignmentStatus {
        val dist = if (isWallPainting) {
            val dx = currentPos.x - targetPos.x
            val dy = currentPos.y - targetPos.y
            sqrt(dx * dx + dy * dy)
        } else {
            val dx = currentPos.x - targetPos.x
            val dz = currentPos.z - targetPos.z
            sqrt(dx * dx + dz * dz)
        }
        val angleErr = shortestAngleDiffDeg(currentAngleDeg, targetAngleDeg, symmetric180 = symmetric180)
        val aligned = if (isWallPainting) {
            dist <= WALL_SNAP_DISTANCE_M && angleErr <= WALL_SNAP_ANGLE_DEG
        } else {
            dist <= FLOOR_SNAP_DISTANCE_M && angleErr <= FLOOR_SNAP_ANGLE_DEG
        }
        return FurnitureAlignmentStatus(dist, angleErr, aligned)
    }
}

private data class FurnitureRestoreAnim(
    val prop: PropEntityEntry,
    val startPos: Vector3,
    val startEuler: EulerAngles,
    val targetPos: Vector3,
    val targetEuler: EulerAngles,
    var elapsed: Float = 0f,
    val duration: Float = 0.24f,
)

private data class CollectFlyAnim(
    val prop: PropEntityEntry,
    val startPos: Vector3,
    val startQuat: Quat,
    var elapsed: Float = 0f,
    val duration: Float = 0.24f,
)

private data class DropSettleAnim(
    val entity: Entity,
    val x: Float,
    val z: Float,
    val startY: Float,
    val floorY: Float,
    val massKg: Float,
    val targetEuler: EulerAngles,
    var elapsed: Float = 0f,
    val duration: Float = 0.24f,
)

private data class PropPickHit(
    val prop: PropEntityEntry,
    val hitWorldPos: Vector3,
    val hitDistance: Float,
    val fromRay: Boolean,
)

private data class CleanSurfaceHit(
    val worldPos: Vector3,
    val isWall: Boolean,
)

/**
 * Shared coordinator bound for the active Stage lifecycle, bridging Compose UI,
 * tracking/haptics, spatial audio, particles, and [CrimeSceneGameSystem].
 */
class CrimeSceneCoordinator(
    val store: GameStateStore,
    val anchors: SurfaceAnchorProvider,
    val episodeSpec: EpisodeSpec = EpisodeCatalog.defaultEpisode,
) {
    var sceneAssets: BuiltCrimeScene? = null
    var rig: FirstPersonRig = FirstPersonRig(anchors)
    var haptic: SpatialHandControllerHaptic? = null

    var wristHudEntity: Entity? = null
    var tabletEntity: Entity? = null
    var worldPromptEntity: Entity? = null
    var onPromptTextChange: ((String?) -> Unit)? = null
    var onWristVisibleChange: ((Boolean) -> Unit)? = null
    var onTabletVisibleChange: ((Boolean) -> Unit)? = null
    var onTrackingModeChanged: ((Boolean) -> Unit)? = null
    var onCampaignSavingsUpdated: ((Int) -> Unit)? = null
    var onShiftPassedRecorded: ((ShiftGrade, Int, Int, ShiftPayoutBreakdown) -> ShiftRecordUpdate?)? = null
    var onOnboardingCompleted: (() -> Unit)? = null
    var upgradeModifiers: ToolUpgradeModifiers = ToolUpgradeModifiers()

    private var lastMechLedBucket = -1
    private var onboardingUsedUv = false
    private var onboardingWashedBlood = false
    private var onboardingVackedBlood = false
    private var onboardingDoneReported = false
    private var voPolice60sPlayed = false
    private var voPolice15sPlayed = false
    private var voDroneScanPlayed = false

    fun setOnboardingEnabled(enabled: Boolean) {
        store.update {
            it.copy(
                onboardingEnabled = enabled,
                onboardingStep = if (enabled && it.episodeId == EpisodeCatalog.EPISODE_1_BAD_CALL.id) {
                    OnboardingStep.USE_UV_SCAN
                } else {
                    OnboardingStep.COMPLETED
                },
            )
        }
    }

    fun syncCareerProfile(profile: CareerProfile) {
        upgradeModifiers = profile.computeModifiers()
        store.update {
            it.copy(
                campaignSavingsUsd = maxOf(it.campaignSavingsUsd, profile.surgerySavingsUsd),
                blackMarketCreditsUsd = profile.blackMarketCreditsUsd,
                ownedUpgrades = profile.ownedUpgrades,
                episodeBestBadge = profile.formatEpisodeBadge(episodeSpec.id),
                rushContractsCleared = profile.rushClears,
            )
        }
    }

    private var elapsedAccum = 0f
    private var lastHapticMs = 0L
    private var prevFeetPos: Vec2f = Vec2f(anchors.playerSpawn.x, anchors.playerSpawn.z)
    private var stepDistAccum = 0f
    private var nextFootLeft = true
    private var sprayVfxPhase = 0f
    private var lastReportedUsingHands: Boolean? = null
    private var lastPromptSentToPanel: String? = null
    private var loggedInitialTransform = false
    private var latestHmdRotStage: Quat = Quat.identity()

    private var holdingBucket = false
    private var carryingBodyProp: PropEntityEntry? = null
    private val carryingBody: Boolean
        get() = carryingBodyProp != null
    private var carryBodyHoldSec = 0f
    private var carryingFurniture: PropEntityEntry? = null
    private var furnSpring: SpringCarryState? = null
    private var bodySpring: SpringCarryState? = null
    private var bucketSpring: SpringCarryState? = null
    private var carryBucketDistance = 0.92f
    private var forceExitHoldSec = 0f
    private var carryFurnDistance = 1.25f
    private var carryFurnAngleDeg = 0f
    private var carryFurnHoldSec = 0f
    private var prevHandYawForCarry: Float? = null
    private var wasFurnAlignedLastFrame = false
    private var lastCarryStrainHapticMs = 0L
    private var washerTriggerWasActive = false
    private var lastHoveredPropId: String? = null
    private var lastWallTargetKey: String? = null
    private var hoveredPropRef: PropEntityEntry? = null
    private var hoverPulsePhase = 0f
    private var tabletNeedsAnchor = true
    private var tabletAnchoredWithValidHmd = false
    private var tabletPopupState = SpatialPopupFollowSolver.PopupState()
    private var smoothedPromptPos: Vector3? = null
    private var transientBannerText: String? = null
    private var transientBannerTimerSec = 0f
    private val narrativeDirector = NarrativeDirector()
    private val stormDirector = StormDirector()
    private val toolEquipSpring = ToolEquipSpring()
    private val droneDirector = PoliceDroneDirector()
    private val comfortController = ComfortVignetteController()
    private var lastVignetteOpacitySent = -1f
    private var lastBlinkOpacitySent = -1f
    private var teleportAiming = false
    private var lastTeleportResult: TeleportArcResult? = null
    private var lastTeleportValidTint: Boolean? = null
    private var ghostPulsePhase = 0f
    private var ghostAlignedLastFrame: Boolean? = null
    private var activeVerdict: InspectionVerdict? = null
    private var prevStormFlash = 0f
    private var cctvTimeSpeedMultiplier = 1f
    private var lastCctvHudSyncMs = 0L
    private var useSecondaryCctvFeed = false
    private var lastCctvLedOn: Boolean? = null
    private var extractAnimElapsedSec = 0f
    private var extractFadeAlpha = 0f
    private var extractVignetteAlpha = 0f
    private var extractStartVantageZ = 0f
    private var extractTrailTimerSec = 0f
    private var extractBucketStartPos = Vector3.ZERO
    private var extractTriggeredEvents = 0
    private var exitReadyCelebrated = false
    private var droneGroundRingSpinDeg = 0f
    private var policeStrobePhase = 0f
    private var lastPoliceStrobeBucket = -1
    private var lastExitLedBucket = -1
    private var lastDroneBeamColor: DroneBeamColor? = null
    private var lastDroneRedStrobe: Boolean? = null
    private var lastDroneBlueStrobe: Boolean? = null
    private var fullCleanCelebrated = false
    private var lastWasherLedBucket = -1
    private var lastFoamLedBucket = -1
    private var lastVacVortexMode = -1
    private var vacTurbineSpinDeg = 0f
    private var lastGravCoreMode = -1
    private var lastSplashBloody: Boolean? = null
    private var bloodCompleteCelebrated = false
    private var stubbornDissolvedCelebrated = false
    private var thickBloodClearedCelebrated = false
    private var beaconPhase = 0f
    // DarkSweep XR Cyberpunk Mechanics state
    private var opticPingWaveSec = -1f
    private var opticPingOrigin = Vector3.ZERO
    private var overchargeWaveSec = -1f
    private var overchargeOrigin = Vector3.ZERO
    private var overchargeReadyCelebrated = false
    private var dataShardSpinPhase = 0f
    private var opticPingUiSyncAccum = 0f
    // Tactile V3+ Interaction Progress & Articulated Hardware States (driven by pure unit-tested solvers!)
    private var vacPurgeProgress = 0f
    private var bucketDumpState = SewageBucketSolver.DumpState()
    private var bucketRefillProgress = 0f
    private var wasteDepositProgress = 0f
    private var bioPodLidState = BioPodLidSolver.LidState()
    private var wasteLidOpenDeg = 0f
    private var lastBioPodLedMode = -1
    private var lastWasteLedMode = -1
    private var terminalHackState = TerminalHackSolver.HackState()
    private var lastHackVisualKey = -1
    private var cctvDroopPitchDeg = 0f
    private var lastContinuousVfxMs = 0L
    private var lastContinuousAudioMs = 0L
    @Volatile
    private var qaAutoPlayRequested = false
    @Volatile
    private var qaDroneShowcaseRequested = false
    @Volatile
    private var qaActiveOpsRequested = false
    @Volatile
    private var qaVerdictPreviewMode: Boolean? = null
    @Volatile
    private var qaToolShowcaseTag: String? = null
    @Volatile
    private var qaWalkPoseSpec: String? = null
    @Volatile
    private var qaRealExtractRequested = false
    @Volatile
    private var qaRealExtractHoldTargetSec = 0f
    private var qaRealExtractActiveHoldSec = 0f
    private var qaToolFireTimerSec = 0f
    private var qaAutoPlayStage = -1
    private var qaAutoPlayTimer = 0f
    private val activeFurnitureAnims = mutableListOf<FurnitureRestoreAnim>()
    private val activeCollectAnims = mutableListOf<CollectFlyAnim>()
    private val activeDropSettleAnims = mutableListOf<DropSettleAnim>()

    /** Queues a live end-to-end automated playthrough on the real ECS scene (invoked only by QA broadcast). */
    fun requestLiveAutoPlaytest() {
        qaAutoPlayRequested = true
    }

    /** Queues a live 3D Police Drone visual inspection showcase on the ECS frame thread (invoked only by QA broadcast). */
    fun requestQaDroneShowcase() {
        qaDroneShowcaseRequested = true
    }

    /** Queues opening ActiveOps mid-shift smartphone view (invoked only by QA broadcast). */
    fun requestQaActiveOps() {
        qaActiveOpsRequested = true
    }

    /** Queues opening the Pass/Fail Verdict Dossier directly on the frame thread (invoked only by QA broadcast). */
    fun requestQaVerdictPreview(passed: Boolean) {
        qaVerdictPreviewMode = passed
    }

    /** Queues equipping & firing a specific tool's live 3D VFX + particles (invoked only by QA broadcast). */
    fun requestQaToolShowcase(toolTag: String) {
        qaToolShowcaseTag = toolTag
    }

    /** Queues snapping player rig to world (x,z,yawDeg) in live ACTIVE gameplay for on-device VR-POV QA capture. */
    fun requestQaWalkPose(spec: String) {
        qaWalkPoseSpec = spec
    }

    /** Queues live 2.95s 1st-person EXTRACTING_GEAR animation (unskipped!) facing the exit door on real Swan GPU. */
    fun requestQaRealExtract(holdAtSec: Float = 0f) {
        qaRealExtractHoldTargetSec = holdAtSec
        qaRealExtractRequested = true
    }

    private fun runQaWalkPoseOnFrame(spec: String) {
        val parts = spec.split(",")
        val tx = parts.getOrNull(0)?.trim()?.toFloatOrNull() ?: anchors.playerSpawn.x
        val tz = parts.getOrNull(1)?.trim()?.toFloatOrNull() ?: anchors.playerSpawn.z
        val yaw = parts.getOrNull(2)?.trim()?.toFloatOrNull() ?: 0f
        if (store.current.missionPhase != MissionPhase.ACTIVE || store.current.tabletVisible || rig.isInCctvMode) {
            resetShift(showIntro = false)
        }
        rig.snapToObserverVantage(Vec2f(tx, tz), yaw, latestHmdRotStage)
        Log.i(TAG, "[QA_WALK_POSE] ep=${episodeSpec.id} pos=($tx,$tz) yaw=$yaw phase=${store.current.missionPhase}")
    }

    private fun runQaRealExtractOnFrame(assets: BuiltCrimeScene) {
        val holdSec = qaRealExtractHoldTargetSec
        resetShift(showIntro = false)
        qaRealExtractActiveHoldSec = holdSec
        assets.props.filter { it.kind == PropKind.BODY || it.kind == PropKind.EVIDENCE }.forEach {
            it.completed = true
            it.colliderEntity?.enabled = false
        }
        store.update {
            it.copy(
                evidenceCollected = it.evidenceTotal,
                bodiesExtracted = it.bodiesTotal,
                bodyExtracted = true,
                bloodCleanedPercent = 100,
            )
        }
        // Stand facing the exit doorway + BioPod/Compactor so the full 4.35s open-door evacuation movie plays right in front of HMD!
        val standZ = if (episodeSpec.id == EpisodeCatalog.EPISODE_1_BAD_CALL.id) {
            episodeSpec.exitSwitchPos.z - 2.35f
        } else {
            episodeSpec.exitSwitchPos.z - 3.65f
        }
        rig.snapToObserverVantage(Vec2f(0f, standZ), 180f, latestHmdRotStage)
        triggerExitAndDroneInspection(skipExtractionAnim = false)
        Log.i(TAG, "[QA_REAL_EXTRACT] Started UNSKIPPED 4.35s open-door EXTRACTING_GEAR on ${episodeSpec.id} from (0,$standZ) yaw=180 holdSec=$holdSec")
    }

    private fun runQaVerdictPreviewOnFrame(passed: Boolean, assets: BuiltCrimeScene) {
        resetShift(showIntro = false)
        setScaleVisible(assets.droneScanConeEntity, false)
        setScaleVisible(assets.droneGroundRingEntity, false)
        setScaleVisible(assets.policeDroneEntity, false)
        store.update { old ->
            if (passed) {
                old.copy(
                    missionPhase = MissionPhase.COMPLETED_PASS,
                    missionCompleted = true,
                    tabletVisible = true,
                    elapsedSeconds = 118,
                    bloodCleanedPercent = 96,
                    evidenceCollected = old.evidenceTotal,
                    bodiesExtracted = old.bodiesTotal,
                    bodyExtracted = true,
                    trashCollected = old.trashTotal,
                    furnitureRestored = old.furnitureTotal,
                    dataShardsCollected = old.dataShardsTotal,
                    mechanismCompleted = true,
                    shiftGrade = ShiftGrade.S,
                    failReason = InspectionFailReason.NONE,
                    failSummary = null,
                    overallPercent = 98,
                )
            } else {
                old.copy(
                    missionPhase = MissionPhase.COMPLETED_FAIL,
                    missionCompleted = true,
                    tabletVisible = true,
                    elapsedSeconds = 3,
                    bloodCleanedPercent = 0,
                    evidenceCollected = 0,
                    bodiesExtracted = 0,
                    bodyExtracted = false,
                    trashCollected = 0,
                    furnitureRestored = 0,
                    dataShardsCollected = 0,
                    mechanismCompleted = false,
                    shiftGrade = ShiftGrade.F,
                    failReason = InspectionFailReason.BODY_FOUND,
                    failSummary = "警用无人机在室内扫描到未转移的裹尸袋！",
                    overallPercent = 0,
                )
            }
        }
        tabletNeedsAnchor = true
        updateTabletVisibility(true)
        applyToolVisibility(store.current.activeTool)
        Log.i(TAG, "[QA_VERDICT_PREVIEW] Opened verdict dossier passed=$passed on ${episodeSpec.id}")
    }

    private fun runQaActiveOpsOnFrame(assets: BuiltCrimeScene) {
        resetShift(showIntro = false)
        qaToolFireTimerSec = 0f
        store.update {
            it.copy(
                tabletVisible = true,
                bloodCleanedPercent = 64,
                evidenceCollected = (it.evidenceTotal - 1).coerceAtLeast(1),
                bodiesExtracted = 1.coerceAtMost(it.bodiesTotal),
                trashCollected = 2.coerceAtMost(it.trashTotal),
                furnitureRestored = 1.coerceAtMost(it.furnitureTotal),
            )
        }
        tabletNeedsAnchor = true
        updateTabletVisibility(true)
        applyToolVisibility(store.current.activeTool)
        Log.i(TAG, "[QA_ACTIVE_OPS] Opened ActiveOps smartphone on ${episodeSpec.id}")
    }

    private fun runQaToolShowcaseOnFrame(toolTag: String, assets: BuiltCrimeScene) {
        resetShift(showIntro = false)
        val targetTool = when (toolTag.lowercase()) {
            "foam", "foam_gun" -> ToolType.FOAM_GUN
            "mop", "vac" -> ToolType.MOP
            "grav", "picker", "grav_picker" -> ToolType.GRAV_PICKER
            else -> ToolType.WASHER
        }
        store.update { it.copy(foamGunUnlocked = true, activeTool = targetTool, tabletVisible = false) }
        updateTabletVisibility(false)
        applyToolVisibility(targetTool)
        qaToolFireTimerSec = 3.8f
        Log.i(TAG, "[QA_TOOL_SHOWCASE] Firing live VFX for $targetTool on ${episodeSpec.id}")
    }

    private fun runQaDroneShowcaseOnFrame(assets: BuiltCrimeScene) {
        resetShift(showIntro = false)
        assets.props.filter { it.kind == PropKind.BODY || it.kind == PropKind.EVIDENCE }.forEach {
            it.completed = true
            it.colliderEntity?.enabled = false
        }
        store.update {
            it.copy(
                evidenceCollected = it.evidenceTotal,
                bodiesExtracted = it.bodiesTotal,
                bodyExtracted = true,
                bloodCleanedPercent = 96,
            )
        }
        triggerExitAndDroneInspection(skipExtractionAnim = true)
        Log.i(TAG, "[QA_DRONE_SHOWCASE] Triggered live 3D Police Drone inspection on ${episodeSpec.id} (children=${assets.policeDroneEntity.getChildren().size})")
    }

    private fun showTransientBanner(text: String, durationSec: Float = 2.2f) {
        transientBannerText = text
        transientBannerTimerSec = durationSec
    }

    private fun celebrateMilestone(banner: String) {
        showTransientBanner(banner, 2.8f)
        store.update { it.copy(statusToast = banner) }
        sceneAssets?.audioEngine?.playEvidence()
        pulseHaptic(HandController.Right, HandControllerHapticType(level = 225, frequency = 230, duration = 65))
        pulseHaptic(HandController.Left, HandControllerHapticType(level = 190, frequency = 210, duration = 55))
    }

    fun stepForwardFromHud() {
        rig.stepVirtualForward(0.55f, latestHmdRotStage)
        pulseHaptic(HandController.Left, HandControllerHapticType.Step)
    }

    fun turnYawFromHud(deltaDeg: Float) {
        rig.turnYawDegrees(deltaDeg)
        pulseHaptic(HandController.Left, HandControllerHapticType.Step)
    }

    fun attachScene(built: BuiltCrimeScene) {
        sceneAssets = built
        rig.start()
        prevFeetPos = rig.worldFeetPos
        val snapNow = store.current
        applyToolVisibility(snapNow.activeTool)
        applyTorchVisuals(snapNow.uvLightOn, snapNow.cleanerSenseActive)
        refreshMaterialsAndBucket()
        refreshDepositedBags()
        refreshTargetRingsAndGhosts()
        val initialBlood = built.bloodSurface.totalBloodWeight().toInt()
        val hasStubborn = built.bloodSurface.totalStubbornWeight() > 0L
        val hasWashWater = built.bloodSurface.totalWashWaterWeight() > 0L
        store.update {
            it.copy(
                bloodTotalWeight = initialBlood,
                bloodRemainingWeight = initialBlood,
                bloodCleanedPercent = built.bloodSurface.cleanedPercent(),
                stubbornBloodRemaining = hasStubborn,
                washWaterRemaining = hasWashWater,
            )
        }
        updateTabletVisibility(store.current.tabletVisible)
        if (store.current.missionPhase == MissionPhase.INTRO_BRIEFING) {
            tabletNeedsAnchor = true
            built.audioEngine.playPhoneRing()
        }
        ActiveSessionHolder.current = this
        if (store.current.missionPhase == MissionPhase.INTRO_BRIEFING) {
            built.audioEngine.playPhoneRing()
        }
        Log.i(TAG, "CrimeSceneCoordinator attached ${episodeSpec.id} scene. Initial blood weight=$initialBlood stubborn=$hasStubborn props=${built.props.size} phase=${store.current.missionPhase}")
    }

    fun startShift() {
        val wasIntro = store.current.missionPhase == MissionPhase.INTRO_BRIEFING
        if (wasIntro) {
            elapsedAccum = 0f
            narrativeDirector.reset()
        }
        // If returning to free-roam inspection after viewing the post-exit CCTV surveillance feed, blink back to 1st-person!
        if (rig.isInCctvMode) {
            useSecondaryCctvFeed = false
            comfortController.triggerBlink(durationSec = 0.20f, peakAlpha = 0.96f) {
                rig.exitCctvView(episodeSpec.observerVantageFeet, episodeSpec.observerLookYawDeg, latestHmdRotStage)
                sceneAssets?.let {
                    setScaleVisible(it.flashlightToolEntity, true)
                    setScaleVisible(it.cctvCameraEntity, true)
                }
            }
        }
        store.update {
            it.copy(
                shiftStarted = true,
                missionPhase = if (wasIntro) MissionPhase.ACTIVE else it.missionPhase,
                tabletVisible = false,
                statusToast = if (wasIntro) {
                    if (it.timedModeEnabled) {
                        val toolHint = if (episodeSpec.foamGunUnlocked) "先用泡沫枪溶顽固血→水枪冲→脉冲吸污仪吸干！" else "水枪冲散厚血→脉冲吸污仪吸干血水！"
                        "已接单！${episodeSpec.title}开始 · 倒计时 ${InspectionEngine.formatCountdown(it.remainingSeconds)}，$toolHint"
                    } else {
                        "已接单（自由练习模式）· ${episodeSpec.title} 清理开始！"
                    }
                } else {
                    "行动进行中 · 跟随光标收集证物、清理血迹、搬运遗体与复原家具"
                },
            )
        }
        updateTabletVisibility(false)
        applyToolVisibility(store.current.activeTool)
        if (wasIntro) {
            toolEquipSpring.triggerDraw()
            sceneAssets?.audioEngine?.playRadioDispatch()
            sceneAssets?.audioEngine?.playEpisodeBriefingVo(episodeSpec.id)
            pulseHaptic(HandController.Right, HandControllerHapticType(level = 165, frequency = 210, duration = 45))
        }
    }

    fun toggleTablet() {
        val snap = store.current
        // Don't allow accidentally dismissing the pre-shift Intro Briefing or Drone Inspection via Y button
        if (snap.missionPhase == MissionPhase.INTRO_BRIEFING ||
            snap.missionPhase == MissionPhase.EXTRACTING_GEAR ||
            snap.missionPhase == MissionPhase.DRONE_INSPECTION ||
            snap.missionPhase == MissionPhase.BUSTED_TIMEOUT
        ) {
            return
        }
        val next = !snap.tabletVisible
        if (next) {
            tabletNeedsAnchor = true
            hideTeleportVisuals()
        }
        store.update { it.copy(tabletVisible = next) }
        updateTabletVisibility(next)
        applyToolVisibility(store.current.activeTool)
    }

    fun setLocomotionMode(mode: LocomotionMode) {
        hideTeleportVisuals()
        store.update {
            it.copy(
                locomotionMode = mode,
                statusToast = if (mode == LocomotionMode.TELEPORT) {
                    "已切换【弧线瞬移】· 推左摇杆瞄准落点，松手眨眼瞬移"
                } else {
                    "已切换【防晕慢走】· 左摇杆柔顺移动 + 周边舒适暗角"
                },
            )
        }
    }

    fun setComfortVignetteEnabled(enabled: Boolean) {
        store.update {
            it.copy(
                comfortVignetteEnabled = enabled,
                statusToast = if (enabled) "防晕周边暗角：已开启" else "防晕周边暗角：已关闭",
            )
        }
    }

    fun selectTool(tool: ToolType) {
        if (tool == ToolType.FOAM_GUN && !store.current.foamGunUnlocked) {
            showTransientBanner("生物泡沫枪将在第 2 关（码头冷库）配发解锁！", 2.0f)
            return
        }
        val changed = store.current.activeTool != tool
        if (changed && !ToolPermissionPolicy.canPickOrCarryProps(tool)) {
            releaseAnyHeldPropsGracefully()
        }
        store.update { it.copy(activeTool = tool, statusToast = "已切换：${tool.displayName} — ${tool.usageTip}") }
        showTransientBanner("当前工具：${tool.displayName} · ${tool.usageTip}", 2.2f)
        applyToolVisibility(tool)
        if (changed) {
            toolEquipSpring.triggerDraw()
            sceneAssets?.audioEngine?.playToolEquip()
        }
        pulseHaptic(HandController.Right, HandControllerHapticType(level = 110, frequency = 220, duration = 22))
    }

    private fun releaseAnyHeldPropsGracefully() {
        val assets = sceneAssets ?: return
        carryingFurniture?.let { held ->
            val tf = held.entity.components.get<TransformComponent>()
            if (tf != null && !held.id.startsWith("painting")) {
                activeDropSettleAnims.add(
                    DropSettleAnim(held.entity, tf.position.x, tf.position.z, tf.position.y, 0f, CarryPhysicsSolver.massProfileForProp(held.id).massKg, EulerAngles(0f, carryFurnAngleDeg, 0f))
                )
            } else if (tf != null && held.id.startsWith("painting")) {
                // Return dropped wall painting cleanly back onto its wall hook instead of leaving it floating in mid-air
                tf.position = held.initialPos
                tf.eulerAngles = held.initialEuler
            }
            carryingFurniture = null
            furnSpring = null
            carryFurnHoldSec = 0f
            wasFurnAlignedLastFrame = false
            store.update { it.copy(holdingFurnitureLabel = null) }
        }
        carryingBodyProp?.let { bodyHeld ->
            carryingBodyProp = null
            bodySpring = null
            carryBodyHoldSec = 0f
            bodyHeld.entity.components.get<TransformComponent>()?.let { tf ->
                activeDropSettleAnims.add(
                    DropSettleAnim(bodyHeld.entity, tf.position.x, tf.position.z, tf.position.y, 0f, CarryMassProfile.HEAVY_BODY.massKg, tf.eulerAngles)
                )
            }
            store.update { it.copy(carryingBody = false) }
        }
        if (holdingBucket) {
            holdingBucket = false
            bucketSpring = null
            assets.bucketEntity.components.get<TransformComponent>()?.let { bt ->
                activeDropSettleAnims.add(
                    DropSettleAnim(assets.bucketEntity, bt.position.x, bt.position.z, bt.position.y, 0f, CarryMassProfile.UTILITY.massKg, bt.eulerAngles)
                )
            }
        }
        clearHoveredPropVisuals()
    }

    fun cycleTool(step: Int) {
        val all = ToolType.availableFor(store.current.foamGunUnlocked)
        val curIdx = all.indexOf(store.current.activeTool).coerceAtLeast(0)
        val nextIdx = Math.floorMod(curIdx + step, all.size)
        selectTool(all[nextIdx])
    }

    fun toggleTorch() {
        val nextOn = !(store.current.uvLightOn || store.current.cleanerSenseActive)
        applyTorchVisuals(torchOn = nextOn, senseActive = false)
        sceneAssets?.audioEngine?.playFlashlightClick()
        store.update {
            it.copy(
                uvLightOn = nextOn,
                cleanerSenseActive = false,
                statusToast = if (nextOn) "战术手电已开启 · 按 X 切换紫外线感应" else "战术手电已关闭",
            )
        }
        showTransientBanner(if (nextOn) "战术手电：已开启" else "战术手电：已关闭", 1.5f)
        refreshTargetRingsAndGhosts()
        pulseHaptic(HandController.Left, HandControllerHapticType.Step)
    }

    fun toggleUvMode() {
        val snap = store.current
        if (snap.isOpticPingActive || snap.cleanerSenseActive) {
            applyTorchVisuals(torchOn = false, senseActive = false)
            opticPingWaveSec = -1f
            sceneAssets?.opticPingRingEntity?.let { setScaleVisible(it, false) }
            store.update {
                it.copy(
                    cleanerSenseActive = false,
                    uvLightOn = false,
                    opticPingRemainingSec = 0f,
                    statusToast = "义眼全息扫描已关闭",
                )
            }
            refreshTargetRingsAndGhosts()
            pulseHaptic(HandController.Left, HandControllerHapticType.Step)
            return
        }
        triggerOpticPing()
    }

    /**
     * DarkSweep Cyber-Optic Ping: fires an expanding holographic scan wave (3.5s active, 6.0s cooldown),
     * highlighting all remaining evidence, Data Shards, Security Terminal, furniture blueprints, and dirtiest blood zones.
     */
    fun triggerOpticPing() {
        val snap = store.current
        if (!snap.isOpticPingReady) {
            val cd = kotlin.math.ceil(snap.opticPingCooldownSec.toDouble()).toInt().coerceAtLeast(1)
            showTransientBanner("⚡ 义眼冷却中（${cd}s）", 1.2f)
            return
        }
        onboardingUsedUv = true
        applyTorchVisuals(torchOn = true, senseActive = true)
        opticPingWaveSec = 0f
        opticPingOrigin = Vector3(rig.worldFeetPos.x, 0.04f, rig.worldFeetPos.z)
        sceneAssets?.audioEngine?.playOpticPing()
        val termHint = if (snap.mechanismCompleted) "终端已抹除" else "监控终端待黑入(+${episodeSpec.mechanismTimeBonusSec}s)"
        val summary = "⚡ 义眼脉冲扫描：血迹 ${snap.bloodCleanedPercent}% · 证物 ${snap.evidenceCollected}/${snap.evidenceTotal} · 芯片 ${snap.dataShardsCollected}/${snap.dataShardsTotal} · $termHint"
        store.update {
            it.copy(
                cleanerSenseActive = true,
                uvLightOn = true,
                opticPingRemainingSec = OPTIC_PING_DURATION_SEC,
                opticPingCooldownSec = OPTIC_PING_COOLDOWN_SEC,
                statusToast = summary,
            )
        }
        showTransientBanner(summary, 3.2f)
        refreshTargetRingsAndGhosts()
        pulseHaptic(HandController.Left, HandControllerHapticType(level = 175, frequency = 240, duration = 45))
    }

    /**
     * DarkSweep Overcharge Plasma Flash-Purge: releases a 2.4m (3.2m with Capacitor) UV-plasma shockwave
     * that instantaneously vaporizes blood, wash-water, and stubborn clots around the player!
     */
    fun triggerOverchargePurge() {
        val assets = sceneAssets ?: return
        val snap = store.current
        if (snap.missionPhase != MissionPhase.ACTIVE || snap.tabletVisible) return
        if (!snap.isOverchargeReady) {
            val pct = (snap.overchargeProgress * 100f).toInt().coerceIn(0, 99)
            showTransientBanner("⚡ 等离子过载充能 $pct%（继续清理血迹即可满能）", 1.5f)
            return
        }
        val radiusM = upgradeModifiers.overchargeRadiusM
        val origin = Vector3(rig.worldFeetPos.x, 0.02f, rig.worldFeetPos.z)
        val vaporized = assets.bloodSurface.overchargeFlashPurge(origin.x, origin.y, origin.z, radiusMeters = radiusM)
        assets.bloodSurface.clearResidualIfComplete()
        val newRem = assets.bloodSurface.totalBloodWeight().toInt()
        val newPct = assets.bloodSurface.cleanedPercent()
        val remStubborn = assets.bloodSurface.totalStubbornWeight() > 0L
        val remWashWater = assets.bloodSurface.totalWashWaterWeight() > 0L

        overchargeWaveSec = 0f
        overchargeOrigin = origin
        overchargeReadyCelebrated = false
        assets.particles.triggerOverchargeBurst(origin, isShardPickup = false)
        assets.audioEngine.playOverchargePurge()
        pulseHaptic(HandController.Left, HandControllerHapticType(level = 245, frequency = 110, duration = 120))
        pulseHaptic(HandController.Right, HandControllerHapticType(level = 245, frequency = 210, duration = 120))

        store.update {
            it.copy(
                overchargeProgress = 0f,
                overchargePurgeCount = it.overchargePurgeCount + 1,
                bootBloodiness = 0f,
                mopDirtiness = (it.mopDirtiness - 0.50f).coerceAtLeast(0f),
                bloodRemainingWeight = newRem,
                bloodCleanedPercent = newPct,
                stubbornBloodRemaining = remStubborn,
                washWaterRemaining = remWashWater,
                statusToast = "⚡ 等离子过载闪蒸！半径 ${"%.1f".format(radiusM)}m 瞬清完成（血迹 $newPct%）",
            )
        }
        refreshMaterialsAndBucket()
        showTransientBanner("⚡ 等离子闪蒸脉冲释放！清污半径 ${"%.1f".format(radiusM)}m · 当前 $newPct%", 2.8f)
        if (newPct >= 100 && !bloodCompleteCelebrated) {
            bloodCompleteCelebrated = true
            celebrateMilestone("✓ 等离子过载闪蒸清场！全部血迹归零 (100%)")
            checkAutoComplete()
        }
        Log.i(TAG, "[CYBERPUNK] Overcharge Flash-Purge fired at (${"%.2f".format(origin.x)},${"%.2f".format(origin.z)}) r=$radiusM vaporized=$vaporized newPct=$newPct%")
    }

    private fun accumulateOvercharge(cleanedUnits: Int) {
        if (cleanedUnits <= 0) return
        val cur = store.current.overchargeProgress
        if (cur >= 1f) return
        // Dynamic per-episode normalization: ~22% of map blood fills 100% Overcharge (~15% with Overcharge Capacitor!)
        val denom = (store.current.bloodTotalWeight.toFloat().coerceAtLeast(100_000f) * 0.22f)
        val delta = (cleanedUnits.toFloat() / denom) * upgradeModifiers.overchargeChargeMult
        val next = (cur + delta).coerceIn(0f, 1f)
        store.update { it.copy(overchargeProgress = next) }
        if (next >= 1f && !overchargeReadyCelebrated) {
            overchargeReadyCelebrated = true
            sceneAssets?.audioEngine?.playLockSnap()
            pulseHaptic(HandController.Left, HandControllerHapticType(level = 190, frequency = 240, duration = 60))
            showTransientBanner("⚡ 等离子过载 100% 就绪！按【左手侧键】释放闪蒸清扫脉冲！", 3.4f)
        }
    }

    /** Steps Cyber-Optic Ping duration/cooldown, expanding holographic scan ring, and Overcharge Plasma shockwave ring. */
    private fun stepCyberpunkWavesAndTimers(dt: Float, assets: BuiltCrimeScene) {
        val snap = store.current
        if (snap.opticPingRemainingSec > 0f || snap.opticPingCooldownSec > 0f) {
            val nextRem = (snap.opticPingRemainingSec - dt).coerceAtLeast(0f)
            val nextCd = (snap.opticPingCooldownSec - dt).coerceAtLeast(0f)
            val pingJustEnded = snap.opticPingRemainingSec > 0f && nextRem <= 0f
            opticPingUiSyncAccum += dt
            if (pingJustEnded || nextCd <= 0f || opticPingUiSyncAccum >= 0.12f) {
                opticPingUiSyncAccum = 0f
                if (pingJustEnded) {
                    applyTorchVisuals(torchOn = false, senseActive = false)
                }
                store.update {
                    it.copy(
                        opticPingRemainingSec = nextRem,
                        opticPingCooldownSec = nextCd,
                        cleanerSenseActive = if (pingJustEnded) false else it.cleanerSenseActive,
                        uvLightOn = if (pingJustEnded) false else it.uvLightOn,
                    )
                }
                if (pingJustEnded) {
                    refreshTargetRingsAndGhosts()
                }
            }
        }

        // Expanding neon-cyan Cyber-Optic Ping radar ring (0.35m -> 10.5m over 1.15s)
        if (opticPingWaveSec >= 0f) {
            opticPingWaveSec += dt
            val dur = 1.15f
            if (opticPingWaveSec >= dur) {
                opticPingWaveSec = -1f
                setScaleVisible(assets.opticPingRingEntity, false)
            } else {
                val p = (opticPingWaveSec / dur).coerceIn(0f, 1f)
                val eased = 1f - (1f - p) * (1f - p)
                val s = 0.45f + eased * 13.5f
                val alpha = ((1f - p) * 0.85f).coerceIn(0f, 0.85f)
                assets.opticPingRingEntity.apply {
                    if (!enabled) enabled = true
                    setModelVisibleRecursive(this, true)
                    components.get<TransformComponent>()?.apply {
                        position = Vector3(opticPingOrigin.x, 0.045f + eased * 0.14f, opticPingOrigin.z)
                        eulerAngles = EulerAngles(0f, (p * 120f) % 360f, 0f)
                        scaleVector = Vector3(s, 1.0f, s)
                    }
                }
                assets.opticPingRingMaterial.apply {
                    setBaseColor(Color4(0.10f, 0.96f, 1.0f, alpha))
                    setOpacity(alpha)
                }
            }
        }

        // Expanding electric violet-emerald Overcharge Plasma shockwave ring
        if (overchargeWaveSec >= 0f) {
            overchargeWaveSec += dt
            val dur = 0.68f
            if (overchargeWaveSec >= dur) {
                overchargeWaveSec = -1f
                setScaleVisible(assets.overchargeWaveEntity, false)
            } else {
                val p = (overchargeWaveSec / dur).coerceIn(0f, 1f)
                val eased = 1f - (1f - p) * (1f - p)
                val maxScale = upgradeModifiers.overchargeRadiusM * 2.15f
                val s = 0.35f + eased * maxScale
                val alpha = ((1f - p) * 0.94f).coerceIn(0f, 0.94f)
                assets.overchargeWaveEntity.apply {
                    if (!enabled) enabled = true
                    setModelVisibleRecursive(this, true)
                    components.get<TransformComponent>()?.apply {
                        position = Vector3(overchargeOrigin.x, 0.055f + eased * 0.18f, overchargeOrigin.z)
                        eulerAngles = EulerAngles(0f, (-p * 240f) % 360f, 0f)
                        scaleVector = Vector3(s, 1.4f, s)
                    }
                }
                assets.overchargeWaveMaterial.apply {
                    val col = lerpColor(Color4(0.14f, 1.0f, 0.88f, alpha), Color4(0.72f, 0.24f, 1.0f, alpha), p)
                    setBaseColor(col)
                    setOpacity(alpha)
                }
            }
        }
    }

    private fun applyTorchVisuals(torchOn: Boolean, senseActive: Boolean) {
        val assets = sceneAssets ?: return
        val active = torchOn || senseActive
        if (active) {
            assets.leftSpotLight.apply {
                color = if (senseActive) Color4(0.55f, 0.16f, 1.0f, 1.0f) else Color4(1.0f, 0.95f, 0.86f, 1.0f)
                intensity = if (senseActive) 24000f else 13000f
            }
            if (!assets.flashlightEmitterEntity.components.has(SpotLightComponent::class.java)) {
                assets.flashlightEmitterEntity.components.set(assets.leftSpotLight)
            }
            assets.flashlightLensMaterial?.apply {
                val c = if (senseActive) Color4(0.62f, 0.28f, 1.0f, 1f) else Color4(0.98f, 0.94f, 0.84f, 1f)
                setBaseColor(c)
                setEmissiveColor(c)
            }
        } else {
            assets.flashlightEmitterEntity.components.remove(SpotLightComponent::class.java)
            assets.flashlightLensMaterial?.apply {
                setBaseColor(Color4(0.18f, 0.20f, 0.24f, 1f))
                setEmissiveColor(Color4(0f, 0f, 0f, 1f))
            }
        }
    }

    fun setSnapTurn(enabled: Boolean) {
        store.update { it.copy(snapTurnEnabled = enabled) }
    }

    fun setAudioMuted(muted: Boolean) {
        sceneAssets?.audioEngine?.setMuted(muted)
        store.update { it.copy(audioMuted = muted) }
    }

    fun setTimedMode(enabled: Boolean) {
        store.update { old ->
            val rem = if (enabled && old.remainingSeconds <= 0) episodeSpec.timeLimitSeconds else old.remainingSeconds
            old.copy(
                timedModeEnabled = enabled,
                remainingSeconds = rem,
                pressureTier = InspectionEngine.evaluatePressureTier(rem, enabled, episodeSpec),
                statusToast = if (enabled) "已开启标准限时模式（${InspectionEngine.formatCountdown(rem)}）" else "已切换自由练习模式（无限时）",
            )
        }
    }

    /**
     * Player triggers exit via Wall Exit Switch or Tablet -> locks door, holsters tools,
     * physically evacuates Cryo Bio-Pod, Waste Compactor, Bucket & WorkLight through the exit doorway,
     * fades smoothly to black, and cuts to the fixed high-corner NCPD CCTV feed with ZERO cleaner gear left behind!
     */
    fun triggerExitAndDroneInspection(skipExtractionAnim: Boolean = false) {
        val assets = sceneAssets ?: return
        val snap = store.current
        if (snap.missionPhase != MissionPhase.ACTIVE) return

        releaseAnyHeldPropsGracefully()
        clearHoveredPropVisuals()
        applyTorchVisuals(torchOn = false, senseActive = false)
        hideTeleportVisuals()
        setScaleVisible(assets.foamSprayBeamEntity, false)
        setScaleVisible(assets.vacVortexBeamEntity, false)
        setScaleVisible(assets.waterJetBeamEntity, false)
        setScaleVisible(assets.waterSplashFanEntity, false)
        setScaleVisible(assets.pickRayEntity, false)
        setScaleVisible(assets.pickHitDotEntity, false)
        setScaleVisible(assets.alignTetherEntity, false)
        setScaleVisible(assets.aimReticleEntity, false)
        setScaleVisible(assets.waypointBeaconEntity, false)
        setScaleVisible(assets.extractionRingEntity, false)
        assets.props.forEach { p ->
            p.ringEntity?.let { setScaleVisible(it, false) }
            p.ghostEntity?.let { setScaleVisible(it, false) }
        }
        wristHudEntity?.let {
            if (it.enabled) {
                it.enabled = false
                onWristVisibleChange?.invoke(false)
            }
        }
        updateTabletVisibility(false)

        if (skipExtractionAnim) {
            enterDroneInspectionNow(assets, useBlinkFade = true)
            return
        }

        // Start 4.35s 1st-person VR Open-Door Gear & Walk-Out Evacuation Movie before cutting to CCTV!
        extractAnimElapsedSec = 0f
        extractFadeAlpha = 0f
        extractVignetteAlpha = 0f
        extractTrailTimerSec = 0f
        extractTriggeredEvents = 0
        extractStartVantageZ = if (episodeSpec.id == EpisodeCatalog.EPISODE_1_BAD_CALL.id) {
            episodeSpec.exitSwitchPos.z - 2.35f
        } else {
            episodeSpec.exitSwitchPos.z - 3.65f
        }
        // Always stage camera via a crisp 0.22s comfort blink facing the Exit Doorway & ALL containment gear dead-center
        // (so players standing nose-to-wall at the side Exit Switch or clicking from Tablet NEVER miss the 3D door-opening movie!)
        val needBlinkStage = qaRealExtractActiveHoldSec <= 0f
        if (needBlinkStage) {
            comfortController.triggerBlink(durationSec = 0.22f, peakAlpha = 0.96f) {
                rig.snapToObserverVantage(Vec2f(0f, extractStartVantageZ), 180f, latestHmdRotStage)
            }
        } else {
            rig.snapToObserverVantage(Vec2f(0f, extractStartVantageZ), 180f, latestHmdRotStage)
        }
        extractBucketStartPos = assets.bucketEntity.components.get<TransformComponent>()?.position
            ?: Vector3(anchors.bucketSpawn.x, 0f, anchors.bucketSpawn.z)
        applyExitDoorOpenFraction(assets, 0f)
        bioPodLidState = BioPodLidSolver.LidState()
        wasteLidOpenDeg = 0f
        assets.bioPodLidEntity?.components?.get<TransformComponent>()?.eulerAngles = EulerAngles(0f, 0f, 0f)
        assets.extractionLidEntity?.components?.get<TransformComponent>()?.eulerAngles = EulerAngles(0f, 0f, 0f)
        // Bodies already sealed inside the opaque Bio-Pod travel with the pod -> hide them the instant the lid locks!
        assets.props.filter { it.kind == PropKind.BODY && it.completed }.forEach { body ->
            setScaleVisible(body.entity, false)
            body.shadowEntity?.let { setScaleVisible(it, false) }
        }
        // Hide floating center prompt/progress bar completely so pure 3D open-door cinema takes center stage!
        worldPromptEntity?.enabled = false
        lastPromptSentToPanel = null
        onPromptTextChange?.invoke(null)
        val lockCyan = Color4(0.14f, 0.96f, 1.0f, 1f)
        assets.bioPodLedMaterial?.apply { setBaseColor(lockCyan); setEmissiveColor(lockCyan) }
        assets.extractionCrateLedMaterial?.apply { setBaseColor(lockCyan); setEmissiveColor(lockCyan) }
        assets.exitLedMaterial?.apply { setBaseColor(lockCyan); setEmissiveColor(lockCyan) }
        assets.audioEngine.playLockSnap()
        assets.audioEngine.playToolEquip()
        pulseHaptic(HandController.Right, HandControllerHapticType.Press)
        pulseHaptic(HandController.Left, HandControllerHapticType.Press)
        val initBanner = ExtractionSequenceSolver.evaluateFrame(0f).bannerText
        store.update {
            it.copy(
                tabletVisible = false,
                uvLightOn = false,
                cleanerSenseActive = false,
                hoveredPrompt = null,
                missionPhase = MissionPhase.EXTRACTING_GEAR,
                inspectionBanner = initBanner,
                statusToast = initBanner,
            )
        }
        Log.i(TAG, "[EXTRACTION] Started 4.35s 1st-person open-door evacuation movie ep=${episodeSpec.id} vantageZ=$extractStartVantageZ bucketStart=$extractBucketStartPos")
    }

    private fun applyExitDoorOpenFraction(assets: BuiltCrimeScene, openFrac: Float) {
        val f = openFrac.coerceIn(0f, 1f)
        when (assets.exitDoorKind) {
            com.pico.crimescenecleaner.scene.ExitDoorMotionKind.HINGED_SWING_OUT -> {
                assets.exitDoorEntityA.components.get<TransformComponent>()?.apply {
                    position = assets.exitDoorBasePosA
                    eulerAngles = EulerAngles(0f, -95f * f, 0f)
                    scaleVector = Vector3(1f, 1f, 1f)
                }
            }
            com.pico.crimescenecleaner.scene.ExitDoorMotionKind.ROLLUP_SHUTTER -> {
                val yScale = (1f - 0.94f * f).coerceIn(0.06f, 1f)
                assets.exitDoorEntityA.components.get<TransformComponent>()?.apply {
                    position = assets.exitDoorBasePosA
                    eulerAngles = EulerAngles(0f, 0f, 0f)
                    scaleVector = Vector3(1f, yScale, 1f)
                }
            }
            com.pico.crimescenecleaner.scene.ExitDoorMotionKind.TWIN_SLIDING_ELEVATOR -> {
                val slide = 1.36f * f
                assets.exitDoorEntityA.components.get<TransformComponent>()?.apply {
                    position = Vector3(assets.exitDoorBasePosA.x - slide, assets.exitDoorBasePosA.y, assets.exitDoorBasePosA.z)
                    eulerAngles = EulerAngles(0f, 0f, 0f)
                    scaleVector = Vector3(1f, 1f, 1f)
                }
                val bPos = assets.exitDoorBasePosB ?: assets.exitDoorBasePosA
                assets.exitDoorEntityB?.components?.get<TransformComponent>()?.apply {
                    position = Vector3(bPos.x + slide, bPos.y, bPos.z)
                    eulerAngles = EulerAngles(0f, 0f, 0f)
                    scaleVector = Vector3(1f, 1f, 1f)
                }
            }
        }
    }

    private fun hideAllCleanerGearForInspection(assets: BuiltCrimeScene) {
        setScaleVisible(assets.flashlightToolEntity, false)
        setScaleVisible(assets.foamGunToolEntity, false)
        setScaleVisible(assets.foamSprayBeamEntity, false)
        setScaleVisible(assets.washerToolEntity, false)
        setScaleVisible(assets.mopToolEntity, false)
        setScaleVisible(assets.vacVortexBeamEntity, false)
        setScaleVisible(assets.gravPickerToolEntity, false)
        setScaleVisible(assets.waterJetBeamEntity, false)
        setScaleVisible(assets.waterSplashFanEntity, false)
        setScaleVisible(assets.pickRayEntity, false)
        setScaleVisible(assets.pickHitDotEntity, false)
        setScaleVisible(assets.alignTetherEntity, false)
        setScaleVisible(assets.aimReticleEntity, false)
        setScaleVisible(assets.waypointBeaconEntity, false)
        setScaleVisible(assets.extractionRingEntity, false)
        assets.bioPodEntity?.let { setScaleVisible(it, false) }
        assets.bioPodShadowEntity?.let { setScaleVisible(it, false) }
        setScaleVisible(assets.extractionCrateEntity, false)
        assets.extractionCrateShadowEntity?.let { setScaleVisible(it, false) }
        assets.workLightEntity?.let { setScaleVisible(it, false) }
        assets.workLightShadowEntity?.let { setScaleVisible(it, false) }
        setScaleVisible(assets.bucketEntity, false)
        assets.props.firstOrNull { it.kind == PropKind.BUCKET }?.shadowEntity?.let { setScaleVisible(it, false) }
        assets.props.filter { it.kind == PropKind.BODY && it.completed }.forEach { body ->
            setScaleVisible(body.entity, false)
            body.shadowEntity?.let { setScaleVisible(it, false) }
        }
        assets.depositedBagEntities.forEach { setScaleVisible(it, false) }
    }

    private fun enterDroneInspectionNow(assets: BuiltCrimeScene, useBlinkFade: Boolean) {
        val snap = store.current
        // Player & ALL cleaner containment equipment have physically exited the room -> close exit door & hide ALL cleaner gear!
        applyExitDoorOpenFraction(assets, 0f)
        extractVignetteAlpha = 0f
        hideAllCleanerGearForInspection(assets)
        wristHudEntity?.let {
            if (it.enabled) {
                it.enabled = false
                onWristVisibleChange?.invoke(false)
            }
        }
        updateTabletVisibility(false)

        val unextractedBody = assets.props.firstOrNull { it.kind == PropKind.BODY && !it.completed }
        val missedEvidence = assets.props.firstOrNull { it.kind == PropKind.EVIDENCE && !it.completed }
        val dirtiestBlood = assets.bloodSurface.findDirtiestTileCenter()
        val bodyPos = unextractedBody?.entity?.components?.get<TransformComponent>()?.position?.let { Vec3f(it.x, it.y, it.z) }
        val evidPos = missedEvidence?.entity?.components?.get<TransformComponent>()?.position?.let { Vec3f(it.x, it.y, it.z) }
        val bloodPos = dirtiestBlood?.let { Vec3f(it.x, it.y, it.z) }

        val verdict = InspectionEngine.evaluateInspection(
            state = snap,
            spec = episodeSpec,
            unextractedBodyPos = bodyPos,
            missedEvidencePos = evidPos,
            missedEvidenceLabel = missedEvidence?.label,
            dirtiestBloodPos = bloodPos,
        )
        activeVerdict = verdict
        lastDroneBeamColor = null
        lastDroneRedStrobe = null
        lastDroneBlueStrobe = null
        lastCctvHudSyncMs = 0L
        useSecondaryCctvFeed = false
        cctvTimeSpeedMultiplier = 18f
        hideTeleportVisuals()
        if (useBlinkFade) {
            comfortController.triggerBlink(durationSec = 0.24f, peakAlpha = 0.98f) {
                rig.enterCctvView(episodeSpec.cctvCameraPos, episodeSpec.cctvLookYawDeg, latestHmdRotStage)
                setScaleVisible(assets.cctvCameraEntity, false)
            }
        } else {
            // Already faded cleanly to 0.98 black by EXTRACTING_GEAR -> snap directly to CCTV & fade smoothly back in!
            extractFadeAlpha = 0.98f
            rig.enterCctvView(episodeSpec.cctvCameraPos, episodeSpec.cctvLookYawDeg, latestHmdRotStage)
            setScaleVisible(assets.cctvCameraEntity, false)
        }
        droneDirector.startInspection(episodeSpec, verdict)
        assets.audioEngine.playCctvSnap()
        assets.audioEngine.playPoliceSiren(volume = 0.32f, minIntervalMs = 0L)
        pulseHaptic(HandController.Right, HandControllerHapticType.Press)
        pulseHaptic(HandController.Left, HandControllerHapticType.Press)
        if (snap.onboardingEnabled && !onboardingDoneReported && snap.episodeId == EpisodeCatalog.EPISODE_1_BAD_CALL.id) {
            onboardingDoneReported = true
            onOnboardingCompleted?.invoke()
        }
        store.update {
            it.copy(
                tabletVisible = false,
                uvLightOn = false,
                cleanerSenseActive = false,
                onboardingStep = if (it.episodeId == EpisodeCatalog.EPISODE_1_BAD_CALL.id) OnboardingStep.COMPLETED else it.onboardingStep,
                missionPhase = MissionPhase.DRONE_INSPECTION,
                inspectionBanner = "已撤离现场 · 切入固定监控视角【${episodeSpec.cctvCameraLabel}】快进等待警方抵达...",
                statusToast = "已撤离现场 · 正在通过【${episodeSpec.cctvCameraLabel}】远程监视警方验收",
            )
        }
        Log.i(TAG, "[INSPECTION] Switched to CCTV ${episodeSpec.cctvCameraLabel} pos=${episodeSpec.cctvCameraPos} yaw=${episodeSpec.cctvLookYawDeg} expectedPass=${verdict.passed} grade=${verdict.grade.letter}")
    }

    private fun stepGearExtractionSequence(
        dt: Float,
        assets: BuiltCrimeScene,
        input: com.pico.crimescenecleaner.locomotion.RigInputFrame,
        worldPosStage: Vector3,
        facingFwdX: Float,
        facingFwdZ: Float,
    ) {
        extractAnimElapsedSec += dt
        if (qaRealExtractActiveHoldSec > 0f && extractAnimElapsedSec >= qaRealExtractActiveHoldSec) {
            extractAnimElapsedSec = qaRealExtractActiveHoldSec
        }
        val frame = ExtractionSequenceSolver.evaluateFrame(extractAnimElapsedSec)
        extractFadeAlpha = frame.fadeAlpha
        extractVignetteAlpha = frame.comfortVignetteAlpha

        // 1. Holster handheld right tool & left flashlight smoothly downward out of sight (0.00s..0.42s)
        val toolsStillVisible = extractAnimElapsedSec < 0.42f
        if (toolsStillVisible) {
            val leftPos = Vector3(input.leftHandStagePos.x, input.leftHandStagePos.y - frame.toolHolsterDropM, input.leftHandStagePos.z)
            val rightPos = Vector3(input.rightHandStagePos.x, input.rightHandStagePos.y - frame.toolHolsterDropM, input.rightHandStagePos.z)
            assets.leftHandRoot.components.get<TransformComponent>()?.apply {
                position = assets.sceneRoot.convertPositionFrom(leftPos, null)
                quaternion = assets.sceneRoot.convertRotationFrom(input.leftHandStageRot, null)
            }
            assets.rightHandRoot.components.get<TransformComponent>()?.apply {
                position = assets.sceneRoot.convertPositionFrom(rightPos, null)
                quaternion = assets.sceneRoot.convertRotationFrom(input.rightAimRotStage, null)
            }
            val sc = Vector3(frame.toolScale, frame.toolScale, frame.toolScale)
            assets.flashlightToolEntity.components.get<TransformComponent>()?.scaleVector = sc
            val activeToolEnt = when (store.current.activeTool) {
                ToolType.FOAM_GUN -> assets.foamGunToolEntity
                ToolType.WASHER -> assets.washerToolEntity
                ToolType.MOP -> assets.mopToolEntity
                ToolType.GRAV_PICKER -> assets.gravPickerToolEntity
            }
            activeToolEnt.components.get<TransformComponent>()?.scaleVector = sc
        } else if ((extractTriggeredEvents and 32) == 0) {
            extractTriggeredEvents = extractTriggeredEvents or 32
            setScaleVisible(assets.flashlightToolEntity, false)
            setScaleVisible(assets.foamGunToolEntity, false)
            setScaleVisible(assets.washerToolEntity, false)
            setScaleVisible(assets.mopToolEntity, false)
            setScaleVisible(assets.gravPickerToolEntity, false)
        }

        // 2. Animate REAL physical Exit Door / Rolling Shutter / Twin 68F Bronze Elevator Doors opening!
        applyExitDoorOpenFraction(assets, frame.doorOpenFrac)
        if (extractAnimElapsedSec >= ExtractionSequenceSolver.DOOR_OPEN_START_SEC && (extractTriggeredEvents and 64) == 0) {
            extractTriggeredEvents = extractTriggeredEvents or 64
            if (assets.exitDoorKind == com.pico.crimescenecleaner.scene.ExitDoorMotionKind.TWIN_SLIDING_ELEVATOR) {
                assets.audioEngine.playEvidence() // crisp golden elevator chime!
            } else {
                assets.audioEngine.playHeavyDrop() // heavy industrial shutter/latch release!
            }
            pulseHaptic(HandController.Left, HandControllerHapticType(level = 120, frequency = 160, duration = 45))
            pulseHaptic(HandController.Right, HandControllerHapticType(level = 120, frequency = 160, duration = 45))
        }

        // 3. Staggered inner-to-outer anti-gravity gear flight STRAIGHT OUT THROUGH THE OPEN DOORWAY into Van / Elevator / Corridor / Stairs!
        val exitTargetY = if (episodeSpec.id == EpisodeCatalog.EPISODE_4_MIDNIGHT_SUBWAY.id) 1.15f else 0.42f
        val exitDoorTarget = Vec3f(0f, exitTargetY, episodeSpec.exitSwitchPos.z + 2.15f)
        extractTrailTimerSec += dt
        val emitTrailNow = extractTrailTimerSec >= 0.16f
        if (emitTrailNow) extractTrailTimerSec = 0f

        fun applyGearAnim(
            entity: Entity?,
            shadowEntity: Entity?,
            startPos: Vector3,
            startSec: Float,
            endSec: Float,
            liftHeightM: Float,
            eventBit: Int,
            baseYawDeg: Float = 0f,
            playAudio: Boolean = true,
        ) {
            if (entity == null) return
            val motion = ExtractionSequenceSolver.evaluateGear(
                elapsedSec = extractAnimElapsedSec,
                startSec = startSec,
                endSec = endSec,
                startPos = Vec3f(startPos.x, startPos.y, startPos.z),
                exitDoorPos = exitDoorTarget,
                liftHeightM = liftHeightM,
            )
            if (motion.activeLift && (extractTriggeredEvents and eventBit) == 0) {
                extractTriggeredEvents = extractTriggeredEvents or eventBit
                shadowEntity?.let { setScaleVisible(it, false) }
                assets.particles.triggerOverchargeBurst(Vector3(startPos.x, startPos.y + 0.35f, startPos.z))
                if (playAudio) assets.audioEngine.playGravBeam()
                pulseHaptic(HandController.Right, HandControllerHapticType(level = 135, frequency = 200, duration = 26))
            }
            if (!motion.visible) {
                if (entity.enabled) setScaleVisible(entity, false)
            } else if (motion.activeLift) {
                val u = ((extractAnimElapsedSec - startSec) / (endSec - startSec)).coerceIn(0f, 1f)
                entity.components.get<TransformComponent>()?.apply {
                    position = Vector3(motion.pos.x, motion.pos.y, motion.pos.z)
                    eulerAngles = EulerAngles(-8.5f * sin(u * PI.toFloat()), baseYawDeg, 0f)
                    scaleVector = Vector3(motion.scale, motion.scale, motion.scale)
                }
                if (emitTrailNow && u in 0.12f..0.84f) {
                    assets.particles.triggerOverchargeBurst(Vector3(motion.pos.x, motion.pos.y + 0.15f, motion.pos.z))
                }
            }
        }

        // Wait until doorway is opening (>1.05s) so every piece visibly flies straight OUT THROUGH THE OPEN PORTAL!
        applyGearAnim(assets.extractionCrateEntity, assets.extractionCrateShadowEntity, assets.extractionCrateInitialPos, 1.05f, 2.15f, 0.24f, 2)
        val bucketShadow = assets.props.firstOrNull { it.kind == PropKind.BUCKET }?.shadowEntity
        applyGearAnim(assets.bucketEntity, bucketShadow, extractBucketStartPos, 1.28f, 2.32f, 0.34f, 4)
        applyGearAnim(assets.bioPodEntity, assets.bioPodShadowEntity, assets.bioPodInitialPos, 1.52f, 2.68f, 0.28f, 1)
        assets.workLightInitialPos?.let { wlPos ->
            applyGearAnim(assets.workLightEntity, assets.workLightShadowEntity, wlPos, 1.70f, 2.75f, 0.22f, 8, baseYawDeg = 38f, playAudio = false)
        }

        // 4. 1st-person VR player glides smoothly forward across the open exit doorway threshold (2.65s..3.85s)!
        if (frame.walkOutProgress > 0.001f) {
            val walkDistM = if (episodeSpec.id == EpisodeCatalog.EPISODE_1_BAD_CALL.id) 1.75f else 2.35f
            val curZ = extractStartVantageZ + walkDistM * frame.walkOutProgress
            rig.teleportToWorldFeet(Vec2f(0f, curZ), input.hmdPosStage)
        }

        // 5. Heavy exit door seal thump as door closes & screen fades smoothly to CCTV!
        if (extractAnimElapsedSec >= ExtractionSequenceSolver.FADE_START_SEC && (extractTriggeredEvents and 16) == 0) {
            extractTriggeredEvents = extractTriggeredEvents or 16
            assets.audioEngine.playHeavyDrop()
            assets.audioEngine.playLockSnap()
            pulseHaptic(HandController.Left, HandControllerHapticType.Press)
            pulseHaptic(HandController.Right, HandControllerHapticType.Press)
        }

        // ZERO center progress-bar clutter: keep worldPromptEntity hidden so the full 3D open-door exit movie shines!
        if (worldPromptEntity?.enabled == true) {
            worldPromptEntity?.enabled = false
        }

        if (frame.readyForCctv) {
            enterDroneInspectionNow(assets, useBlinkFade = false)
        }
    }

    private fun triggerTimeoutBusted(playerWorld: Vector3, facingFwdX: Float, facingFwdZ: Float) {
        val assets = sceneAssets ?: return
        val snap = store.current
        if (snap.missionPhase != MissionPhase.ACTIVE) return

        releaseAnyHeldPropsGracefully()
        clearHoveredPropVisuals()
        applyTorchVisuals(torchOn = false, senseActive = false)
        setScaleVisible(assets.foamGunToolEntity, false)
        setScaleVisible(assets.foamSprayBeamEntity, false)
        setScaleVisible(assets.washerToolEntity, false)
        setScaleVisible(assets.mopToolEntity, false)
        setScaleVisible(assets.vacVortexBeamEntity, false)
        setScaleVisible(assets.gravPickerToolEntity, false)
        setScaleVisible(assets.waterJetBeamEntity, false)
        setScaleVisible(assets.waterSplashFanEntity, false)
        setScaleVisible(assets.pickRayEntity, false)
        setScaleVisible(assets.pickHitDotEntity, false)
        setScaleVisible(assets.alignTetherEntity, false)
        setScaleVisible(assets.aimReticleEntity, false)
        setScaleVisible(assets.waypointBeaconEntity, false)
        updateTabletVisibility(false)

        val verdict = InspectionEngine.createTimeoutBustedVerdict(episodeSpec)
        activeVerdict = verdict
        lastDroneBeamColor = null
        lastDroneRedStrobe = null
        lastDroneBlueStrobe = null
        droneDirector.startTimeoutBusted(
            episodeSpec = episodeSpec,
            playerWorldPos = Vec3f(playerWorld.x, playerWorld.y, playerWorld.z),
            facingFwdX = facingFwdX,
            facingFwdZ = facingFwdZ,
            bustedVerdict = verdict,
        )
        assets.audioEngine.playPoliceSiren(volume = 0.88f, minIntervalMs = 0L)
        assets.audioEngine.playDroneAlarm()
        pulseHaptic(HandController.Right, HandControllerHapticType(level = 255, frequency = 140, duration = 120))
        pulseHaptic(HandController.Left, HandControllerHapticType(level = 255, frequency = 140, duration = 120))
        store.update {
            it.copy(
                remainingSeconds = 0,
                pressureTier = PressureTier.EXPIRED,
                tabletVisible = false,
                uvLightOn = false,
                cleanerSenseActive = false,
                missionPhase = MissionPhase.BUSTED_TIMEOUT,
                failReason = verdict.failReason,
                failSummary = verdict.failSummary,
                policeReportNote = verdict.policeReportNote,
                inspectionBanner = "🚨 倒计时归零！警用无人机破门突入——当场抓获！",
                statusToast = verdict.failSummary,
            )
        }
        Log.i(TAG, "[INSPECTION] BUSTED_TIMEOUT triggered at player=(${"%.2f".format(playerWorld.x)},${"%.2f".format(playerWorld.z)})")
    }

    private fun finalizeDroneVerdict(verdict: InspectionVerdict, keepDroneVisible: Boolean = !verdict.passed) {
        val assets = sceneAssets ?: return
        cctvTimeSpeedMultiplier = 1f
        setScaleVisible(assets.droneGroundRingEntity, false)
        setScaleVisible(assets.droneScanConeEntity, false)
        if (!keepDroneVisible) {
            setScaleVisible(assets.policeDroneEntity, false)
            resetPoliceWindowStrobe(assets)
        }
        worldPromptEntity?.enabled = false
        if (verdict.passed) {
            assets.audioEngine.playCashPayout()
            assets.audioEngine.playVerdictVo(passed = true)
            pulseHaptic(HandController.Right, HandControllerHapticType(level = 220, frequency = 240, duration = 70))
            pulseHaptic(HandController.Left, HandControllerHapticType(level = 200, frequency = 220, duration = 60))
        } else {
            assets.audioEngine.playDroneAlarm()
            assets.audioEngine.playVerdictVo(passed = false)
            pulseHaptic(HandController.Right, HandControllerHapticType(level = 255, frequency = 135, duration = 110))
            pulseHaptic(HandController.Left, HandControllerHapticType(level = 255, frequency = 135, duration = 110))
        }
        tabletNeedsAnchor = true
        store.update {
            it.copy(
                missionPhase = if (verdict.passed) MissionPhase.COMPLETED_PASS else MissionPhase.COMPLETED_FAIL,
                missionCompleted = true,
                tabletVisible = true,
                failReason = verdict.failReason,
                failSummary = if (verdict.passed) null else verdict.failSummary,
                policeReportNote = verdict.policeReportNote,
                inspectionBanner = null,
                statusToast = if (verdict.passed) {
                    "✓ 警方无人机验收通过！综合评级：${verdict.grade.letter}"
                } else {
                    "✕ 行动失败：${verdict.failSummary}"
                },
            )
        }
        if (verdict.passed) {
            val snapNow = store.current
            val payout = InspectionEngine.computePayoutBreakdown(snapNow, episodeSpec)
            onCampaignSavingsUpdated?.invoke(payout.newSavingsUsd)
            val recordUpdate = onShiftPassedRecorded?.invoke(
                verdict.grade,
                snapNow.elapsedSeconds,
                snapNow.overallPercent,
                payout,
            )
            if (recordUpdate != null) {
                val prof = recordUpdate.updatedProfile
                upgradeModifiers = prof.computeModifiers()
                store.update {
                    it.copy(
                        campaignSavingsUsd = prof.surgerySavingsUsd,
                        blackMarketCreditsUsd = prof.blackMarketCreditsUsd,
                        ownedUpgrades = prof.ownedUpgrades,
                        episodeBestBadge = prof.formatEpisodeBadge(episodeSpec.id),
                        lastCreditsEarnedUsd = recordUpdate.creditsEarnedUsd,
                        isNewBestTime = recordUpdate.isNewBestTime,
                        isNewBestGrade = recordUpdate.isNewBestGrade,
                        unlockedEnding = recordUpdate.unlockedEnding,
                    )
                }
            }
        }
        updateTabletVisibility(true)
        applyToolVisibility(store.current.activeTool)
        Log.i(TAG, "[INSPECTION] Finalized verdict passed=${verdict.passed} grade=${verdict.grade.letter} reason=${verdict.failReason} keepDrone=$keepDroneVisible")
    }

    fun completeShiftNow() {
        triggerExitAndDroneInspection()
    }

    fun resetShift(showIntro: Boolean = false) {
        val assets = sceneAssets ?: return
        clearHoveredPropVisuals()
        hideTeleportVisuals()
        comfortController.reset()
        lastVignetteOpacitySent = -1f
        lastBlinkOpacitySent = -1f
        holdingBucket = false
        carryingBodyProp = null
        carryBodyHoldSec = 0f
        carryingFurniture = null
        furnSpring = null
        bodySpring = null
        bucketSpring = null
        carryFurnHoldSec = 0f
        prevHandYawForCarry = null
        wasFurnAlignedLastFrame = false
        ghostAlignedLastFrame = null
        washerTriggerWasActive = false
        lastHoveredPropId = null
        lastGravCoreMode = -1
        lastWasherLedBucket = -1
        lastFoamLedBucket = -1
        lastVacVortexMode = -1
        vacTurbineSpinDeg = 0f
        lastExitLedBucket = -1
        forceExitHoldSec = 0f
        lastMechLedBucket = -1
        vacPurgeProgress = 0f
        bucketDumpState = SewageBucketSolver.DumpState()
        bucketRefillProgress = 0f
        wasteDepositProgress = 0f
        bioPodLidState = BioPodLidSolver.LidState()
        wasteLidOpenDeg = 0f
        lastBioPodLedMode = -1
        lastWasteLedMode = -1
        terminalHackState = TerminalHackSolver.HackState()
        lastHackVisualKey = -1
        cctvDroopPitchDeg = 0f
        assets.bioPodLidEntity?.components?.get<TransformComponent>()?.eulerAngles = EulerAngles(0f, 0f, 0f)
        assets.extractionLidEntity?.components?.get<TransformComponent>()?.eulerAngles = EulerAngles(0f, 0f, 0f)
        assets.cctvCameraEntity.components.get<TransformComponent>()?.eulerAngles = EulerAngles(0f, episodeSpec.cctvPropYawDeg, 0f)
        assets.hackProgressBarEntity?.components?.get<TransformComponent>()?.scaleVector = Vector3(0.02f, 1f, 1f)
        assets.hackNodeEntities.forEach { it?.components?.get<TransformComponent>()?.scaleVector = Vector3(1f, 1f, 1f) }
        onboardingUsedUv = false
        onboardingWashedBlood = false
        onboardingVackedBlood = false
        voPolice60sPlayed = false
        voPolice15sPlayed = false
        voDroneScanPlayed = false
        assets.audioEngine.stopActiveVoiceover()
        assets.particles.updateFreezerMist(false, Vector3.ZERO)
        lastPoliceStrobeBucket = -1
        lastDroneBeamColor = null
        lastDroneRedStrobe = null
        lastDroneBlueStrobe = null
        lastSplashBloody = null
        bloodCompleteCelebrated = false
        stubbornDissolvedCelebrated = false
        thickBloodClearedCelebrated = false
        fullCleanCelebrated = false
        exitReadyCelebrated = false
        useSecondaryCctvFeed = false
        lastCctvLedOn = null
        extractAnimElapsedSec = 0f
        extractFadeAlpha = 0f
        extractVignetteAlpha = 0f
        extractTrailTimerSec = 0f
        extractTriggeredEvents = 0
        qaRealExtractActiveHoldSec = 0f
        applyExitDoorOpenFraction(assets, 0f)
        assets.exitSwitchEntity.components.get<TransformComponent>()?.scaleVector = Vector3(1f, 1f, 1f)
        activeVerdict = null
        cctvTimeSpeedMultiplier = 1f
        lastCctvHudSyncMs = 0L
        droneDirector.reset()
        setScaleVisible(assets.policeDroneEntity, false)
        setScaleVisible(assets.droneGroundRingEntity, false)
        setScaleVisible(assets.cctvCameraEntity, true)
        setScaleVisible(assets.flashlightToolEntity, true)
        // Restore ALL cleaner containment equipment (Bio-Pod, Waste Compactor, WorkLight & shadows) cleanly to initial poses!
        assets.bioPodEntity?.let { pod ->
            setScaleVisible(pod, true)
            pod.components.get<TransformComponent>()?.apply {
                position = assets.bioPodInitialPos
                eulerAngles = EulerAngles(0f, 0f, 0f)
                scaleVector = Vector3(1f, 1f, 1f)
            }
        }
        assets.bioPodShadowEntity?.let { setScaleVisible(it, true) }
        setScaleVisible(assets.extractionCrateEntity, true)
        assets.extractionCrateEntity.components.get<TransformComponent>()?.apply {
            position = assets.extractionCrateInitialPos
            eulerAngles = EulerAngles(0f, 0f, 0f)
            scaleVector = Vector3(1f, 1f, 1f)
        }
        assets.extractionCrateShadowEntity?.let { setScaleVisible(it, true) }
        assets.workLightEntity?.let { wl ->
            setScaleVisible(wl, true)
            assets.workLightInitialPos?.let { wlPos ->
                wl.components.get<TransformComponent>()?.apply {
                    position = wlPos
                    eulerAngles = EulerAngles(0f, 38f, 0f)
                    scaleVector = Vector3(1f, 1f, 1f)
                }
            }
        }
        assets.workLightShadowEntity?.let { setScaleVisible(it, true) }
        resetPoliceWindowStrobe(assets)
        transientBannerText = null
        transientBannerTimerSec = 0f
        narrativeDirector.reset()
        stormDirector.reset()
        toolEquipSpring.resetSettled()
        tabletNeedsAnchor = true
        activeFurnitureAnims.clear()
        activeCollectAnims.clear()
        activeDropSettleAnims.clear()
        elapsedAccum = 0f
        stepDistAccum = 0f
        rig.resetPose()
        prevFeetPos = rig.worldFeetPos
        assets.bloodSurface.resetEpisodeStains()
        assets.props.forEach { p ->
            p.completed = false
            p.entity.enabled = true
            p.colliderEntity?.enabled = true
            setModelVisibleRecursive(p.entity, true)
            p.entity.components.get<TransformComponent>()?.apply {
                position = p.initialPos
                eulerAngles = p.initialEuler
                scaleVector = Vector3(1f, 1f, 1f)
            }
        }
        val initialBlood = assets.bloodSurface.totalBloodWeight().toInt()
        val hasStubborn = assets.bloodSurface.totalStubbornWeight() > 0L
        val defaultTool = if (episodeSpec.foamGunUnlocked) ToolType.FOAM_GUN else ToolType.WASHER
        opticPingWaveSec = -1f
        overchargeWaveSec = -1f
        overchargeReadyCelebrated = false
        setScaleVisible(assets.opticPingRingEntity, false)
        setScaleVisible(assets.overchargeWaveEntity, false)
        store.update {
            GameStateSnapshot(
                sceneMode = it.sceneMode,
                episodeId = episodeSpec.id,
                episodeTitle = episodeSpec.title,
                episodeLocation = episodeSpec.locationLabel,
                shiftStarted = !showIntro,
                tabletVisible = showIntro,
                activeTool = defaultTool,
                foamGunUnlocked = episodeSpec.foamGunUnlocked,
                stubbornBloodRemaining = hasStubborn,
                washWaterRemaining = false,
                trashTotal = episodeSpec.trashCount,
                evidenceTotal = episodeSpec.evidenceCount,
                furnitureTotal = episodeSpec.furnitureCount,
                bodiesTotal = episodeSpec.bodyCount,
                bodyExtracted = false,
                bodiesExtracted = 0,
                locomotionMode = it.locomotionMode,
                comfortVignetteEnabled = it.comfortVignetteEnabled,
                snapTurnEnabled = it.snapTurnEnabled,
                audioMuted = it.audioMuted,
                hideSystemHands = it.hideSystemHands,
                timedModeEnabled = it.timedModeEnabled,
                timeLimitSeconds = episodeSpec.timeLimitSeconds,
                remainingSeconds = episodeSpec.timeLimitSeconds,
                pressureTier = PressureTier.CALM,
                missionPhase = if (showIntro) MissionPhase.INTRO_BRIEFING else MissionPhase.ACTIVE,
                bloodTotalWeight = initialBlood,
                bloodRemainingWeight = initialBlood,
                bloodCleanedPercent = assets.bloodSurface.cleanedPercent(),
                campaignSavingsUsd = it.campaignSavingsUsd,
                blackMarketCreditsUsd = it.blackMarketCreditsUsd,
                ownedUpgrades = it.ownedUpgrades,
                episodeBestBadge = it.episodeBestBadge,
                mechanismLabel = episodeSpec.mechanismLabel,
                mechanismCompleted = false,
                counterHackTimeAddedSec = 0,
                opticPingRemainingSec = 0f,
                opticPingCooldownSec = 0f,
                overchargeProgress = 0f,
                overchargePurgeCount = 0,
                dataShardsCollected = 0,
                dataShardsTotal = episodeSpec.dataShardCount,
                dataShardBonusCr = 0,
                onboardingEnabled = it.onboardingEnabled,
                onboardingStep = if (it.onboardingEnabled && episodeSpec.id == EpisodeCatalog.EPISODE_1_BAD_CALL.id) {
                    OnboardingStep.USE_UV_SCAN
                } else {
                    OnboardingStep.COMPLETED
                },
                rushContractBadge = it.rushContractBadge,
                rushContractsCleared = it.rushContractsCleared,
            )
        }
        applyTorchVisuals(torchOn = false, senseActive = false)
        applyToolVisibility(defaultTool)
        refreshMaterialsAndBucket()
        refreshDepositedBags()
        refreshTargetRingsAndGhosts()
        updateTabletVisibility(showIntro)
        if (showIntro) {
            assets.audioEngine.playPhoneRing()
        }
    }

    fun updateFrame(context: SceneUpdateContext) {
        val assets = sceneAssets ?: return
        val dt = context.deltaTime.coerceIn(0f, 0.1f)
        assets.particles.tick(dt)
        stepFurnitureRestoreAnims(dt)
        stepDropSettleAnims(dt)

        // Living noir rainy storm outside Ep 1 window & Ep 3 Penthouse thunderstorm flashes!
        val hasStormAtmosphere = assets.hasRainWindow || episodeSpec.id == EpisodeCatalog.EPISODE_3_PENTHOUSE_CLUB.id
        if (hasStormAtmosphere) {
            val stormDt = if (cctvTimeSpeedMultiplier > 1.5f) dt * 5.5f else dt
            val storm = stormDirector.step(stormDt)
            if (assets.hasRainWindow) {
                assets.windowRainEntity?.components?.get<TransformComponent>()?.position = Vector3(0f, storm.rainOffsetY, 0f)
            }
            if (storm.lightningFlash > 0f || prevStormFlash > 0f) {
                prevStormFlash = storm.lightningFlash
                val flash = storm.lightningFlash
                assets.windowRainMaterial?.apply {
                    setOpacity((0.56f + flash * 0.36f).coerceIn(0.45f, 0.94f))
                    setEmissiveColor(Color4(0.62f + flash * 0.38f, 0.78f + flash * 0.22f, 1.0f, 1f))
                }
                // Drive crisp cold-blue room lightning flash ONLY when police siren strobe isn't active
                if (lastPoliceStrobeBucket == -1) {
                    if (flash > 0.04f) {
                        if (!assets.atmosphereLightEntity.enabled) assets.atmosphereLightEntity.enabled = true
                        assets.atmosphereLightComponent.color = Color4(0.74f, 0.86f, 1.0f, 1f)
                        assets.atmosphereLightComponent.intensity = 1200f + flash * 4600f
                    } else if (assets.atmosphereLightEntity.enabled) {
                        assets.atmosphereLightEntity.enabled = false
                    }
                }
            }
            if (storm.triggerThunderAudio) {
                assets.audioEngine.playDistantThunder()
            }
        }

        val snap = store.current
        val isGameplayActive = snap.missionPhase == MissionPhase.ACTIVE
        val walkSpeedOverride = when {
            carryingBody -> 1.05f
            carryingFurniture != null -> 1.18f
            else -> null
        }
        val input = rig.stepFrame(
            dtSeconds = dt,
            snapTurnEnabled = snap.snapTurnEnabled,
            frozenForUi = !isGameplayActive || snap.missionCompleted || snap.tabletVisible,
            walkSpeedOverride = walkSpeedOverride,
            lockRightStickForPlacement = false,
            teleportModeEnabled = snap.locomotionMode == LocomotionMode.TELEPORT,
            deferSnapTurnForBlink = true,
        )
        latestHmdRotStage = input.hmdRotStage
        if (input.requestedSnapTurnDeg != 0f) {
            val deltaDeg = input.requestedSnapTurnDeg
            comfortController.triggerBlink(durationSec = 0.11f, peakAlpha = 0.88f) {
                rig.applyYawDeltaAroundHmd(deltaDeg)
            }
            pulseHaptic(HandController.Right, HandControllerHapticType.Step)
        }
        val shouldShowUpperLimb = input.usingHandTracking && !rig.isInCctvMode &&
            snap.missionPhase != MissionPhase.EXTRACTING_GEAR &&
            snap.missionPhase != MissionPhase.DRONE_INSPECTION
        if (lastReportedUsingHands != shouldShowUpperLimb) {
            lastReportedUsingHands = shouldShowUpperLimb
            onTrackingModeChanged?.invoke(shouldShowUpperLimb)
        }

        // Comfort Vignette & Blink Fade overlays run BEFORE any early returns so every transition blinks smoothly!
        updateComfortOverlays(dt, assets, input.hmdPosStage, input.hmdRotStage, input.moveIntensity, snap.comfortVignetteEnabled)

        // 1. Update World Root in sceneRoot local space using SDK convertPositionFrom/RotationFrom
        val (worldPosStage, worldRotStage) = rig.computeWorldRootTransform(input.hmdPosStage)
        val worldPosLocal = assets.sceneRoot.convertPositionFrom(worldPosStage, null)
        val worldRotLocal = assets.sceneRoot.convertRotationFrom(worldRotStage, null)
        assets.worldRoot.components.get<TransformComponent>()?.apply {
            position = worldPosLocal
            quaternion = worldRotLocal
        }
        if (!loggedInitialTransform) {
            loggedInitialTransform = true
            val originInScene = assets.sceneRoot.convertPositionFrom(Vector3.ZERO, null)
            Log.i(
                TAG,
                "Initial rig frame: hmdStage=(${"%.2f".format(input.hmdPosStage.x)},${"%.2f".format(input.hmdPosStage.y)},${"%.2f".format(input.hmdPosStage.z)}) " +
                    "worldStage=(${"%.2f".format(worldPosStage.x)},${"%.2f".format(worldPosStage.y)},${"%.2f".format(worldPosStage.z)}) " +
                    "worldLocal=(${"%.2f".format(worldPosLocal.x)},${"%.2f".format(worldPosLocal.y)},${"%.2f".format(worldPosLocal.z)}) " +
                    "stageZeroInScene=(${"%.2f".format(originInScene.x)},${"%.2f".format(originInScene.y)},${"%.2f".format(originInScene.z)})",
            )
        }

        // Keep arrested/failed Police Drone subtly alive & strobing behind the Failure/Arrest Dossier!
        if (snap.missionPhase == MissionPhase.COMPLETED_FAIL && assets.policeDroneEntity.enabled) {
            stepPoliceWindowStrobe(dt, assets, fast = false)
            assets.droneRotorsEntity?.components?.get<TransformComponent>()?.apply {
                eulerAngles = EulerAngles(0f, (eulerAngles.yaw + dt * 1650f) % 360f, 0f)
            }
        }

        val playerWorldEarly = Vector3(rig.worldFeetPos.x, 1.0f, rig.worldFeetPos.z)
        val playerYawRadEarly = rig.currentFacingYawRad(input.hmdRotStage)
        val facingFwdXEarly = -sin(playerYawRadEarly)
        val facingFwdZEarly = -cos(playerYawRadEarly)

        // Countdown pressure tick + approaching police sirens & window red/blue strobes during ACTIVE gameplay!
        if (snap.shiftStarted && isGameplayActive) {
            elapsedAccum += dt
            if (elapsedAccum >= 1f) {
                val addSec = elapsedAccum.toInt()
                elapsedAccum -= addSec
                val nextRem = if (snap.timedModeEnabled) {
                    (snap.remainingSeconds - addSec).coerceAtLeast(0)
                } else {
                    snap.remainingSeconds
                }
                val nextTier = InspectionEngine.evaluatePressureTier(nextRem, snap.timedModeEnabled, episodeSpec)
                store.update {
                    it.copy(
                        elapsedSeconds = it.elapsedSeconds + addSec,
                        remainingSeconds = nextRem,
                        pressureTier = nextTier,
                    )
                }
                if (nextTier == PressureTier.EXPIRED) {
                    triggerTimeoutBusted(playerWorldEarly, facingFwdXEarly, facingFwdZEarly)
                    return
                }
                if (nextTier == PressureTier.CRITICAL_15S) {
                    pulseHaptic(HandController.Left, HandControllerHapticType(level = 135, frequency = 165, duration = 35))
                }
            }
            val tierNow = store.current.pressureTier
            if (snap.timedModeEnabled && store.current.remainingSeconds in 1..60 && !voPolice60sPlayed) {
                voPolice60sPlayed = true
                assets.audioEngine.playPolice60sVo()
            }
            when (tierNow) {
                PressureTier.SIREN_45S -> {
                    assets.audioEngine.playPoliceSiren(volume = 0.40f, minIntervalMs = 5800L)
                    stepPoliceWindowStrobe(dt, assets, fast = false)
                }
                PressureTier.CRITICAL_15S -> {
                    if (!voPolice15sPlayed) {
                        voPolice15sPlayed = true
                        assets.audioEngine.playPolice15sVo()
                    }
                    assets.audioEngine.playPoliceSiren(volume = 0.72f, minIntervalMs = 2600L)
                    stepPoliceWindowStrobe(dt, assets, fast = true)
                }
                else -> resetPoliceWindowStrobe(assets)
            }
        }

        // Ep 2 Walk-In -18°C Blast Freezer atmospheric cold mist (enabled ONLY when near/inside freezer!)
        if (episodeSpec.id == EpisodeCatalog.EPISODE_2_DOCK_COLD_STORAGE.id) {
            val inFreezerZone = playerWorldEarly.x in -8.0f..-1.1f && playerWorldEarly.z in -7.0f..-0.6f
            assets.particles.updateFreezerMist(
                active = inFreezerZone && !rig.isInCctvMode,
                anchorPos = Vector3(-4.5f, 1.15f, -4.1f),
            )
        }

        // Live Exit Evac Switch LED status + Blinking Wall CCTV Camera Red REC LED (powers down & droops once hacked!)
        if (!rig.isInCctvMode) {
            val hacked = store.current.mechanismCompleted
            val cctvLedOn = !hacked && ((SystemClock.uptimeMillis() / 650L) % 2L) == 0L
            if (cctvLedOn != lastCctvLedOn) {
                lastCctvLedOn = cctvLedOn
                val c = when {
                    hacked -> Color4(0.06f, 0.06f, 0.07f, 1f)
                    cctvLedOn -> Color4(1.0f, 0.14f, 0.14f, 1f)
                    else -> Color4(0.18f, 0.03f, 0.03f, 1f)
                }
                assets.cctvRecLedMaterial?.apply { setBaseColor(c); setEmissiveColor(c) }
            }
            val targetDroop = if (hacked) -38f else 0f
            if (abs(cctvDroopPitchDeg - targetDroop) > 0.1f) {
                val step = 72f * dt
                cctvDroopPitchDeg = if (cctvDroopPitchDeg > targetDroop) {
                    (cctvDroopPitchDeg - step).coerceAtLeast(targetDroop)
                } else {
                    (cctvDroopPitchDeg + step).coerceAtMost(targetDroop)
                }
                assets.cctvCameraEntity.components.get<TransformComponent>()?.eulerAngles =
                    EulerAngles(cctvDroopPitchDeg, episodeSpec.cctvPropYawDeg, 0f)
            }
        }
        if (isGameplayActive && store.current.readyForSafeExtraction && !exitReadyCelebrated) {
            exitReadyCelebrated = true
            assets.audioEngine.playRadioDispatch()
            showTransientBanner("📻 验收底线已达成！随时可去玄关【EXIT】撤离，或继续清理冲 S 级！", 3.6f)
            pulseHaptic(HandController.Left, HandControllerHapticType(level = 160, frequency = 230, duration = 40))
        }
        val exitLedBucket = when {
            !isGameplayActive -> 0
            store.current.readyForSafeExtraction -> if (sin(policeStrobePhase * 4.5f + elapsedAccum * 5f) > 0f) 2 else 3
            else -> 1
        }
        if (exitLedBucket != lastExitLedBucket) {
            lastExitLedBucket = exitLedBucket
            assets.exitLedMaterial?.apply {
                val c = when (exitLedBucket) {
                    2 -> Color4(0.14f, 1.0f, 0.56f, 1f)
                    3 -> Color4(0.08f, 0.72f, 0.38f, 1f)
                    1 -> Color4(1.0f, 0.68f, 0.14f, 1f)
                    else -> Color4(0.24f, 0.28f, 0.34f, 1f)
                }
                setBaseColor(c)
                setEmissiveColor(c)
            }
        }

        // Cinematic 1st-Person VR Gear & Containment Evacuation Sequence (before cutting to NCPD CCTV)
        val phaseNow = store.current.missionPhase
        if (phaseNow == MissionPhase.EXTRACTING_GEAR) {
            qaWalkPoseSpec?.let { sp ->
                qaWalkPoseSpec = null
                qaRealExtractActiveHoldSec = 0f
                runQaWalkPoseOnFrame(sp)
                return
            }
            if (qaRealExtractRequested) {
                qaRealExtractRequested = false
                runQaRealExtractOnFrame(assets)
                return
            }
            stepGearExtractionSequence(
                dt = dt,
                assets = assets,
                input = input,
                worldPosStage = worldPosStage,
                facingFwdX = facingFwdXEarly,
                facingFwdZ = facingFwdZEarly,
            )
            assets.bloodSurface.tickWetnessEvaporation(dt)
            assets.bloodSurface.flushDirtyTextures()
            return
        }

        // Cinematic Police Recon Drone Sequence (DRONE_INSPECTION or BUSTED_TIMEOUT)
        if (phaseNow == MissionPhase.DRONE_INSPECTION || phaseNow == MissionPhase.BUSTED_TIMEOUT) {
            stepPoliceDroneSequence(
                dt = dt,
                assets = assets,
                hmdPosStage = input.hmdPosStage,
                hmdRotStage = input.hmdRotStage,
                worldPosStage = worldPosStage,
                facingFwdX = facingFwdXEarly,
                facingFwdZ = facingFwdZEarly,
                toggleCctvPressed = !input.usingHandTracking && (input.rightTriggerJustPressed || input.aJustPressed || input.bJustPressed),
            )
            if (qaDroneShowcaseRequested) {
                qaDroneShowcaseRequested = false
                runQaDroneShowcaseOnFrame(assets)
            }
            if (qaActiveOpsRequested) {
                qaActiveOpsRequested = false
                runQaActiveOpsOnFrame(assets)
            }
            qaVerdictPreviewMode?.let { passed ->
                qaVerdictPreviewMode = null
                runQaVerdictPreviewOnFrame(passed, assets)
            }
            qaToolShowcaseTag?.let { tag ->
                qaToolShowcaseTag = null
                runQaToolShowcaseOnFrame(tag, assets)
            }
            qaWalkPoseSpec?.let { sp ->
                qaWalkPoseSpec = null
                runQaWalkPoseOnFrame(sp)
            }
            if (qaRealExtractRequested) {
                qaRealExtractRequested = false
                runQaRealExtractOnFrame(assets)
            }
            if (qaAutoPlayRequested) {
                qaAutoPlayRequested = false
                qaAutoPlayStage = 0
                qaAutoPlayTimer = 0f
                Log.i(TAG, "[QA_PLAYTEST] Starting live end-to-end Swan playthrough...")
            }
            if (qaAutoPlayStage >= 0) {
                stepLiveQaAutoPlaytest(dt, assets)
            }
            assets.bloodSurface.tickWetnessEvaporation(dt)
            assets.bloodSurface.flushDirtyTextures()
            return
        }

        // 2. Update Left & Right Hands in sceneRoot local space (unified 0-deg parallax cyber-grip across all 4 tools!)
        val rightToolRotStage = input.rightAimRotStage
        assets.leftHandRoot.components.get<TransformComponent>()?.apply {
            position = assets.sceneRoot.convertPositionFrom(input.leftHandStagePos, null)
            quaternion = assets.sceneRoot.convertRotationFrom(input.leftHandStageRot, null)
        }
        assets.rightHandRoot.components.get<TransformComponent>()?.apply {
            position = assets.sceneRoot.convertPositionFrom(input.rightHandStagePos, null)
            quaternion = assets.sceneRoot.convertRotationFrom(rightToolRotStage, null)
        }

        // Left-Wrist HUD: cleanly mounted on left inner wrist ONLY when in 1st-person mode (hidden in CCTV feed!)
        wristHudEntity?.apply {
            val showWrist = (input.leftTracked || qaToolFireTimerSec > 0f) && !snap.tabletVisible && !rig.isInCctvMode
            if (enabled != showWrist) {
                enabled = showWrist
                onWristVisibleChange?.invoke(showWrist)
            }
            if (showWrist) {
                components.get<TransformComponent>()?.apply {
                    val watchOffset = if (input.leftTracked) {
                        input.leftHandStageRot.rotateVector(Vector3(0.03f, 0.115f, 0.055f))
                    } else {
                        input.hmdRotStage.rotateVector(Vector3(-0.24f, -0.08f, -0.58f))
                    }
                    val watchStagePos = if (input.leftTracked) {
                        Vector3(
                            input.leftHandStagePos.x + watchOffset.x,
                            input.leftHandStagePos.y + watchOffset.y,
                            input.leftHandStagePos.z + watchOffset.z,
                        )
                    } else {
                        Vector3(
                            input.hmdPosStage.x + watchOffset.x,
                            input.hmdPosStage.y + watchOffset.y,
                            input.hmdPosStage.z + watchOffset.z,
                        )
                    }
                    val watchStageRot = if (input.leftTracked) {
                        input.leftHandStageRot * EulerAngles(-38f, 16f, 0f).toQuat()
                    } else {
                        input.hmdRotStage * EulerAngles(-8f, 18f, 0f).toQuat()
                    }
                    position = assets.sceneRoot.convertPositionFrom(watchStagePos, null)
                    quaternion = assets.sceneRoot.convertRotationFrom(watchStageRot, null)
                    scaleVector = Vector3(0.54f, 0.54f, 0.54f)
                }
            }
        }

        // Spatial Pop-Up Tablet (Intro / Live Ops / Verdict): Ergonomic 1.18m distance, 1.24x scale, crisp 0.24s spring pop-in,
        // and smooth lazy head-follow whenever player turns >24 deg away or walks across the room (rock-steady inside deadzone!).
        if (snap.tabletVisible) {
            val hmdFwd = input.hmdRotStage.rotateVector(Vector3(0f, 0f, -1f))
            val headVec = Vec3f(input.hmdPosStage.x, input.hmdPosStage.y, input.hmdPosStage.z)
            val verticalOff = if (rig.isInCctvMode) {
                hmdFwd.y.coerceIn(-0.28f, 0.04f) * 0.50f - 0.06f
            } else {
                SpatialPopupFollowSolver.EYE_OFFSET_Y_M
            }
            val popupRes = if (tabletNeedsAnchor || (input.hmdTracked && !tabletAnchoredWithValidHmd)) {
                tabletNeedsAnchor = false
                tabletAnchoredWithValidHmd = input.hmdTracked
                SpatialPopupFollowSolver.snapToHead(headVec, hmdFwd.x, hmdFwd.z, verticalOff)
            } else {
                SpatialPopupFollowSolver.step(tabletPopupState, headVec, hmdFwd.x, hmdFwd.z, dt, verticalOff)
            }
            tabletPopupState = popupRes.next
            val phonePitchDeg = if (rig.isInCctvMode) {
                (hmdFwd.y.coerceIn(-0.28f, 0.06f) * 20f) - 2f
            } else {
                -4f
            }
            val phoneStagePos = Vector3(popupRes.renderPos.x, popupRes.renderPos.y, popupRes.renderPos.z)
            val phoneStageRot = EulerAngles(phonePitchDeg, popupRes.renderYawDeg, 0f).toQuat()
            val sc = popupRes.renderScale
            tabletEntity?.components?.get<TransformComponent>()?.apply {
                position = assets.sceneRoot.convertPositionFrom(phoneStagePos, null)
                quaternion = assets.sceneRoot.convertRotationFrom(phoneStageRot, null)
                scaleVector = Vector3(sc, sc, sc)
            }
        }

        // Pre-shift Intro Briefing or active Tablet UI: keep right-hand 3D tool hidden so ONLY PICO OS UI pointer is active!
        if (snap.missionPhase == MissionPhase.INTRO_BRIEFING || snap.tabletVisible) {
            hideTeleportVisuals()
            if (assets.pickRayEntity.enabled) setScaleVisible(assets.pickRayEntity, false)
            if (assets.pickHitDotEntity.enabled) setScaleVisible(assets.pickHitDotEntity, false)
            if (assets.aimReticleEntity.enabled) setScaleVisible(assets.aimReticleEntity, false)
            if (assets.waterJetBeamEntity.enabled) setScaleVisible(assets.waterJetBeamEntity, false)
            if (assets.waterSplashFanEntity.enabled) setScaleVisible(assets.waterSplashFanEntity, false)
            if (assets.foamSprayBeamEntity.enabled) setScaleVisible(assets.foamSprayBeamEntity, false)
            if (assets.vacVortexBeamEntity.enabled) setScaleVisible(assets.vacVortexBeamEntity, false)
            assets.particles.updateGravOrbit(null)
            if (worldPromptEntity?.enabled == true) worldPromptEntity?.enabled = false
            if (input.yJustPressed && snap.missionPhase == MissionPhase.ACTIVE) {
                toggleTablet()
            }
            if (qaDroneShowcaseRequested) {
                qaDroneShowcaseRequested = false
                runQaDroneShowcaseOnFrame(assets)
            }
            if (qaActiveOpsRequested) {
                qaActiveOpsRequested = false
                runQaActiveOpsOnFrame(assets)
            }
            qaVerdictPreviewMode?.let { passed ->
                qaVerdictPreviewMode = null
                runQaVerdictPreviewOnFrame(passed, assets)
            }
            qaToolShowcaseTag?.let { tag ->
                qaToolShowcaseTag = null
                runQaToolShowcaseOnFrame(tag, assets)
            }
            qaWalkPoseSpec?.let { sp ->
                qaWalkPoseSpec = null
                runQaWalkPoseOnFrame(sp)
            }
            if (qaRealExtractRequested) {
                qaRealExtractRequested = false
                runQaRealExtractOnFrame(assets)
            }
            if (qaAutoPlayRequested) {
                qaAutoPlayRequested = false
                qaAutoPlayStage = 0
                qaAutoPlayTimer = 0f
                Log.i(TAG, "[QA_PLAYTEST] Starting live end-to-end Swan playthrough...")
            }
            if (qaAutoPlayStage >= 0) {
                stepLiveQaAutoPlaytest(dt, assets)
            }
            assets.bloodSurface.tickWetnessEvaporation(dt)
            assets.bloodSurface.flushDirtyTextures()
            return
        }

        // Convert hand poses & unified 0°-offset aim rays directly into Apartment World space with ZERO frame lag!
        val leftHandWorld = rig.stagePointToWorld(input.leftHandStagePos, worldPosStage)
        val rightHandWorld = rig.stagePointToWorld(input.rightAimOriginStage, worldPosStage)
        val rightDirStage = input.rightAimDirStage
        val rightDirWorld = rig.stageDirToWorld(rightDirStage)
        // Exact Anti-Gravity Emitter Core world origin (strictly collinear with tool_grav_picker barrel & pickRay -> 0mm parallax!)
        val gravEmitterLocal = Vector3(0f, 0.022f, -0.268f)
        val gravEmitterOffsetStage = input.rightAimRotStage.rotateVector(gravEmitterLocal)
        val gravEmitterWorld = rig.stagePointToWorld(
            Vector3(
                input.rightHandStagePos.x + gravEmitterOffsetStage.x,
                input.rightHandStagePos.y + gravEmitterOffsetStage.y,
                input.rightHandStagePos.z + gravEmitterOffsetStage.z,
            ),
            worldPosStage,
        )
        val gravRayOriginWorld = Vector3(
            gravEmitterWorld.x - rightDirWorld.x * 0.14f,
            gravEmitterWorld.y - rightDirWorld.y * 0.14f,
            gravEmitterWorld.z - rightDirWorld.z * 0.14f,
        )
        val playerWorld = Vector3(rig.worldFeetPos.x, 1.0f, rig.worldFeetPos.z)
        val playerYawRad = rig.currentFacingYawRad(input.hmdRotStage)
        val playerYawDeg = (playerYawRad * 180f / PI.toFloat())
        val facingFwdX = -sin(playerYawRad)
        val facingFwdZ = -cos(playerYawRad)

        // Optional Parabolic Teleport Mode (when toggled on in Briefing/Tablet): push left stick to aim arc, release to blink-teleport!
        if (isGameplayActive && snap.locomotionMode == LocomotionMode.TELEPORT) {
            stepTeleportAimAndExecute(assets, input, worldPosStage, leftHandWorld)
        } else {
            hideTeleportVisuals()
        }

        // Sole world auxiliary prop ref: Yellow Mop Bucket (carried exclusively via Right-Hand Anti-Gravity Picker!)
        val bucketEntity = assets.bucketEntity
        val bucketTransform = bucketEntity.components.get<TransformComponent>()
        val currentBucketPos = bucketTransform?.position ?: Vector3(anchors.bucketSpawn.x, 0f, anchors.bucketSpawn.z)
        val faucetPosEarly = Vector3(anchors.faucetZoneCenter.x, anchors.faucetZoneCenter.y, anchors.faucetZoneCenter.z)
        val effectiveLeftTriggerTorch = if (input.usingHandTracking) {
            input.leftIndexPinchJustPressed
        } else {
            input.leftTriggerJustPressed
        }

        // 3. Discrete Controller Buttons (A/B snap-rotate held furniture 45° when carrying, else tool cycle; Left Grip = Overcharge Purge!)
        if (input.yJustPressed) toggleTablet()
        if (input.xJustPressed) toggleUvMode()
        if (effectiveLeftTriggerTorch) toggleTorch()
        if (input.leftGripJustPressed && isGameplayActive && !snap.tabletVisible) triggerOverchargePurge()
        if (carryingFurniture != null) {
            if (input.aJustPressed) {
                carryFurnAngleDeg += if (carryingFurniture?.id?.startsWith("painting") == true) 10f else 45f
                pulseHaptic(HandController.Right, HandControllerHapticType.Step)
            }
            if (input.bJustPressed) {
                carryFurnAngleDeg -= if (carryingFurniture?.id?.startsWith("painting") == true) 10f else 45f
                pulseHaptic(HandController.Right, HandControllerHapticType.Step)
            }
        } else {
            if (input.aJustPressed) cycleTool(1)
            if (input.bJustPressed) cycleTool(-1)
        }

        // 4. Bloody Boot Footprints tracking (suppressed when Tactical Boot Covers upgrade is equipped!)
        val feetNow = rig.worldFeetPos
        val dxFeet = feetNow.x - prevFeetPos.x
        val dzFeet = feetNow.z - prevFeetPos.z
        val feetMoved = sqrt(dxFeet * dxFeet + dzFeet * dzFeet)
        prevFeetPos = feetNow
        if (!upgradeModifiers.preventBloodyBoots && feetMoved > 0.002f) {
            val floorAlphaHere = assets.bloodSurface.sampleBloodAlphaAtWorld(feetNow.x, 0.005f, feetNow.z)
            if (floorAlphaHere >= 145) {
                if (snap.bootBloodiness < 0.9f) {
                    store.update { it.copy(bootBloodiness = 1.0f) }
                }
            } else if (snap.bootBloodiness > 0.15f) {
                stepDistAccum += feetMoved
                if (stepDistAccum >= 0.48f) {
                    stepDistAccum = 0f
                    if (floorAlphaHere < 65) {
                        assets.bloodSurface.stampBootPrint(feetNow.x, feetNow.z, playerYawRad, nextFootLeft)
                        nextFootLeft = !nextFootLeft
                        assets.audioEngine.playBootSquelch()
                    }
                    val nextBoot = (snap.bootBloodiness - 0.20f).coerceAtLeast(0f)
                    store.update {
                        it.copy(
                            bootBloodiness = nextBoot,
                            statusToast = if (nextBoot > 0.15f) "注意：鞋底沾血留下了脚印！请先冲洗脚下血泊" else it.statusToast,
                        )
                    }
                }
            }
        }

        // 5. Anti-Gravity Tractor Carry: Yellow Mop Bucket + Tactile Toilet/Drain Sewage Pour & Faucet Refill!
        var consumedActionForProp = false
        var activeCarryBeamTarget: Vector3? = null
        var activeCarryBeamLocked = false
        val utilityRotLerp = (dt * 12f).coerceIn(0.08f, 1f)
        val drainPosEarly = Vector3(anchors.drainZoneCenter.x, anchors.drainZoneCenter.y, anchors.drainZoneCenter.z)
        var bucketDumpingNow = false
        var bucketRefillingNow = false
        if (holdingBucket) {
            if (abs(input.rightStickY) > 0.22f) {
                carryBucketDistance = (carryBucketDistance + input.rightStickY * 0.95f * dt).coerceIn(0.68f, 1.60f)
            }
            val cb = anchors.furnitureClampBounds
            val targetBPos = Vector3(
                (rightHandWorld.x + rightDirWorld.x * carryBucketDistance).coerceIn(cb.minX, cb.maxX),
                (rightHandWorld.y + rightDirWorld.y * carryBucketDistance - 0.14f).coerceIn(0.14f, 1.35f),
                (rightHandWorld.z + rightDirWorld.z * carryBucketDistance).coerceIn(cb.minZ, cb.maxZ),
            )
            var nextBucketPos = currentBucketPos
            val inDrainZone = distXZ(currentBucketPos, drainPosEarly) < anchors.drainZoneRadius
            val overDrainWithDirty = inDrainZone && (bucketDumpState.isLatched || snap.bucketDirtiness > 0.04f)
            val overFaucetEmpty = distXZ(currentBucketPos, faucetPosEarly) < anchors.faucetZoneRadius && !snap.bucketHasWater
            val triggerHeldForBucket = input.rightTriggerValue > 0.35f
            val dumpStep = SewageBucketSolver.stepDump(
                state = bucketDumpState,
                overDrainZone = inDrainZone,
                triggerHeld = triggerHeldForBucket,
                currentBucketDirtiness = snap.bucketDirtiness,
                dt = dt,
            )
            bucketDumpState = dumpStep.next
            bucketDumpingNow = dumpStep.pouringNow
            bucketRefillingNow = !bucketDumpingNow && overFaucetEmpty && triggerHeldForBucket

            bucketTransform?.apply {
                val spring = bucketSpring ?: SpringCarryState(position, CarryMassProfile.UTILITY).also { bucketSpring = it }
                nextBucketPos = spring.step(targetBPos, dt)
                position = nextBucketPos
                val baseEuler = if (bucketDumpingNow) {
                    // Physically tilt the dirty bucket 52 deg toward the bathroom toilet/floor drain while pouring!
                    EulerAngles(14f, playerYawDeg + 25f, 52f)
                } else {
                    spring.computeInertiaEuler(EulerAngles(0f, playerYawDeg + 25f, 0f), false, false)
                }
                quaternion = Quat.slerp(quaternion, baseEuler.toQuat(), utilityRotLerp)
            }
            activeCarryBeamTarget = Vector3(nextBucketPos.x, nextBucketPos.y + 0.22f, nextBucketPos.z)
            activeCarryBeamLocked = overDrainWithDirty || overFaucetEmpty
            assets.audioEngine.playGravBeam()

            val nowMs = SystemClock.uptimeMillis()
            if (bucketDumpingNow) {
                store.update { it.copy(bucketDirtiness = dumpStep.visualDirtiness) }
                refreshMaterialsAndBucket()
                if (nowMs - lastContinuousVfxMs >= 110L) {
                    lastContinuousVfxMs = nowMs
                    assets.particles.triggerBucketPurgeStream(
                        Vector3(nextBucketPos.x, nextBucketPos.y + 0.30f, nextBucketPos.z),
                        drainPosEarly,
                        cleanWater = false,
                    )
                    throttledScrubHaptic(HandControllerHapticType(level = 165, frequency = 145, duration = 26))
                }
                if (nowMs - lastContinuousAudioMs >= 320L) {
                    lastContinuousAudioMs = nowMs
                    assets.audioEngine.playRinse()
                }
                if (dumpStep.justFinished) {
                    store.update {
                        it.copy(
                            bucketDirtiness = 0f,
                            bucketHasWater = false,
                            statusToast = "✓ 污水已排入浴室下水道！请移到浴室洗手台龙头下按住扳机接清水",
                        )
                    }
                    showTransientBanner("✓ 污水已倾倒排净（空桶）→ 移至洗手台龙头接清水", 2.8f)
                    assets.particles.triggerBucketSplash(drainPosEarly, bloody = true)
                    assets.audioEngine.playLockSnap()
                    refreshMaterialsAndBucket()
                    pulseHapticSpec(HandController.Right, CarryPhysicsSolver.dropImpactHaptic(CarryMassProfile.UTILITY, true))
                }
                consumedActionForProp = true
            } else if (bucketRefillingNow) {
                bucketRefillProgress = (bucketRefillProgress + dt / SewageBucketSolver.REFILL_DURATION_SEC).coerceAtMost(1f)
                // Visibly raise sparkling clean water inside the bucket as tap fills it!
                assets.bucketWaterEntity?.apply {
                    setScaleVisible(this, true)
                    components.get<TransformComponent>()?.apply {
                        position = Vector3(position.x, -0.17f + bucketRefillProgress * 0.17f, position.z)
                    }
                }
                assets.bucketWaterMaterial?.setBaseColor(Color4(0.24f, 0.76f, 0.94f, 0.86f))
                if (nowMs - lastContinuousVfxMs >= 110L) {
                    lastContinuousVfxMs = nowMs
                    assets.particles.triggerBucketPurgeStream(
                        Vector3(faucetPosEarly.x + 0.25f, 1.04f, faucetPosEarly.z),
                        Vector3(nextBucketPos.x, nextBucketPos.y + 0.28f, nextBucketPos.z),
                        cleanWater = true,
                    )
                    throttledScrubHaptic(HandControllerHapticType(level = 130, frequency = (180 + bucketRefillProgress * 75).toInt(), duration = 22))
                }
                if (nowMs - lastContinuousAudioMs >= 340L) {
                    lastContinuousAudioMs = nowMs
                    assets.audioEngine.playRefill()
                }
                if (bucketRefillProgress >= 1f) {
                    bucketRefillProgress = 0f
                    store.update {
                        it.copy(
                            bucketDirtiness = 0f,
                            bucketHasWater = true,
                            statusToast = "✓ 排污桶已接满清水！可带回客厅继续吸污排污",
                        )
                    }
                    showTransientBanner("✓ 洗手台清水已接满！(100%)", 2.2f)
                    assets.audioEngine.playLockSnap()
                    refreshMaterialsAndBucket()
                    pulseHapticSpec(HandController.Right, CarryPhysicsSolver.dropImpactHaptic(CarryMassProfile.UTILITY, true))
                }
                consumedActionForProp = true
            } else {
                bucketRefillProgress = (bucketRefillProgress - dt * 1.4f).coerceAtLeast(0f)
            }

            // Inside drain/faucet zone, Trigger is dedicated to Hold-to-Pour / Hold-to-Refill; Grip drops the bucket cleanly!
            val releaseBucket = if (overDrainWithDirty || overFaucetEmpty) {
                input.rightGripJustPressed
            } else {
                input.rightGripJustPressed || input.rightTriggerJustPressed
            }
            if (releaseBucket) {
                holdingBucket = false
                bucketSpring = null
                bucketDumpState = SewageBucketSolver.DumpState()
                bucketRefillProgress = 0f
                activeDropSettleAnims.add(
                    DropSettleAnim(
                        entity = bucketEntity,
                        x = nextBucketPos.x,
                        z = nextBucketPos.z,
                        startY = nextBucketPos.y,
                        floorY = 0f,
                        massKg = CarryMassProfile.UTILITY.massKg,
                        targetEuler = EulerAngles(0f, playerYawDeg + 25f, 0f),
                    )
                )
                store.update { it.copy(statusToast = "已放下排污桶") }
                assets.audioEngine.playHeavyDrop()
                pulseHapticSpec(HandController.Right, CarryPhysicsSolver.dropImpactHaptic(CarryMassProfile.UTILITY, false))
                consumedActionForProp = true
            }
        } else {
            bucketDumpState = SewageBucketSolver.DumpState()
        }

        // 6. Anti-Gravity Tractor Haul: Victim Body Bags -> Articulated Darkweb Cryo Bio-Pod!
        val bodyProp = carryingBodyProp
        val extractCenter = Vector3(anchors.bioPodPos.x, anchors.bioPodPos.y, anchors.bioPodPos.z)
        var bodyNearBioPod = false
        var bodyOverBioPodCavity = false
        if (bodyProp != null && !bodyProp.completed) {
            if (input.rightGripHeld) carryBodyHoldSec += dt
            val targetAhead = Vector3(
                playerWorld.x + facingFwdX * 0.96f,
                0.48f,
                playerWorld.z + facingFwdZ * 0.96f,
            )
            val bodyTf = bodyProp.entity.components.get<TransformComponent>()
            val spring = bodySpring ?: SpringCarryState(bodyTf?.position ?: targetAhead, CarryMassProfile.HEAVY_BODY).also { bodySpring = it }
            val nextBodyPos = spring.step(targetAhead, dt)
            val bodyRotSmooth = (dt * 7.5f).coerceIn(0.06f, 1f)
            val distToPod = distXZ(nextBodyPos, extractCenter)
            bodyNearBioPod = distToPod < 1.75f
            val podSnapRadius = if (assets.bioPodEntity != null) 0.72f else (anchors.extractionZoneRadius + 0.55f)
            bodyOverBioPodCavity = distToPod < podSnapRadius
            val targetBodyEuler = if (bodyOverBioPodCavity && assets.bioPodEntity != null) {
                bodyProp.targetEuler ?: EulerAngles(0f, 0f, 0f)
            } else {
                spring.computeInertiaEuler(EulerAngles(4.5f, playerYawDeg, 0f), lockedToBlueprint = false, isWallPainting = false)
            }
            bodyTf?.apply {
                position = nextBodyPos
                quaternion = Quat.slerp(quaternion, targetBodyEuler.toQuat(), bodyRotSmooth)
            }
            assets.audioEngine.playGravBeam()
            CarryPhysicsSolver.heavyCarryStrainHaptic(CarryMassProfile.HEAVY_BODY, spring.horizontalSpeedMps())?.let { strain ->
                throttledCarryStrainHaptic(strain, bothHands = true)
            }
            activeCarryBeamTarget = Vector3(nextBodyPos.x, nextBodyPos.y + 0.14f, nextBodyPos.z)
            activeCarryBeamLocked = bodyOverBioPodCavity
            val releaseBody = input.rightGripJustPressed ||
                input.rightTriggerJustPressed ||
                (carryBodyHoldSec > 0.28f && input.rightGripJustReleased)
            if (releaseBody) {
                carryingBodyProp = null
                carryBodyHoldSec = 0f
                bodySpring = null
                if (bodyOverBioPodCavity) {
                    bodyProp.completed = true
                    bodyProp.colliderEntity?.enabled = false
                    val dest = bodyProp.targetPos ?: Vector3(extractCenter.x, 0.135f, extractCenter.z)
                    activeDropSettleAnims.add(
                        DropSettleAnim(bodyProp.entity, dest.x, dest.z, nextBodyPos.y, dest.y, CarryMassProfile.HEAVY_BODY.massKg, bodyProp.targetEuler ?: EulerAngles(0f, 0f, 0f))
                    )
                    // Hold lid wide open 0.44s until body settles cleanly inside cryo tray BEFORE hydraulic slam-shut (ZERO clipping!)
                    bioPodLidState = BioPodLidSolver.onBodyReleasedInside(bioPodLidState)
                    assets.audioEngine.playFurniture()
                    pulseHapticSpec(HandController.Right, CarryPhysicsSolver.dropImpactHaptic(CarryMassProfile.HEAVY_BODY, snappedToBlueprint = true))
                    pulseHapticSpec(HandController.Left, CarryPhysicsSolver.dropImpactHaptic(CarryMassProfile.HEAVY_BODY, snappedToBlueprint = true))
                    val doneBodies = assets.props.count { it.kind == PropKind.BODY && it.completed }
                    val totalBodies = snap.bodiesTotal.coerceAtLeast(1)
                    store.update {
                        it.copy(
                            carryingBody = false,
                            bodiesExtracted = doneBodies,
                            bodyExtracted = doneBodies >= totalBodies,
                        )
                    }
                    if (doneBodies >= totalBodies) {
                        val destLabel = if (assets.bioPodEntity != null) "暗网冷链收尸箱并液压封锁" else "撤离收容区"
                        celebrateMilestone("✓ 全部裹尸袋已封入$destLabel！($doneBodies/$totalBodies)")
                    } else {
                        celebrateMilestone("✓ 已封入 ${bodyProp.label} ($doneBodies/$totalBodies) · 继续搬运其余遗体！")
                    }
                    checkAutoComplete()
                } else {
                    val dropFloorY = if (episodeSpec.id == EpisodeCatalog.EPISODE_1_NEON_LOFT.id) {
                        when {
                            nextBodyPos.x in -1.55f..1.25f && nextBodyPos.z in -1.85f..0.75f -> 0.006f
                            nextBodyPos.x in -0.38f..1.32f && nextBodyPos.z in 1.60f..3.48f -> 0.011f
                            else -> 0f
                        }
                    } else 0f
                    activeDropSettleAnims.add(
                        DropSettleAnim(bodyProp.entity, nextBodyPos.x, nextBodyPos.z, nextBodyPos.y, dropFloorY, CarryMassProfile.HEAVY_BODY.massKg, EulerAngles(0f, playerYawDeg, 0f))
                    )
                    assets.audioEngine.playHeavyDrop()
                    pulseHapticSpec(HandController.Right, CarryPhysicsSolver.dropImpactHaptic(CarryMassProfile.HEAVY_BODY, snappedToBlueprint = false))
                    val hintDest = if (assets.bioPodEntity != null) "玄关【暗网冷链收尸箱】开口正上方" else "撤离区"
                    store.update { it.copy(carryingBody = false, statusToast = "已放下 ${bodyProp.label} · 请牵引至${hintDest}松手封箱") }
                }
                refreshTargetRingsAndGhosts()
                consumedActionForProp = true
            }
        }
        // Smoothly animate articulated Cryo Bio-Pod clamshell lid w/ 0.44s post-drop hold-open so lid NEVER clips falling body!
        assets.bioPodLidEntity?.let { lidEnt ->
            val prevDeg = bioPodLidState.openDeg
            val lidStep = BioPodLidSolver.step(bioPodLidState, bodyNearBioPod, dt)
            bioPodLidState = lidStep.next
            if (abs(bioPodLidState.openDeg - prevDeg) > 0.05f) {
                lidEnt.components.get<TransformComponent>()?.eulerAngles = EulerAngles(0f, 0f, -bioPodLidState.openDeg)
            }
            if (lidStep.justSealedShut) {
                assets.audioEngine.playLockSnap()
                assets.particles.triggerOverchargeBurst(Vector3(extractCenter.x, 0.44f, extractCenter.z), isShardPickup = false)
                pulseHaptic(HandController.Right, HandControllerHapticType(level = 215, frequency = 140, duration = 45))
                // Sub-floor cryo chute transfer: once lid slams shut in multi-body episodes, clear tray cleanly for next body!
                if (episodeSpec.bodyCount > 1) {
                    assets.props.filter { it.kind == PropKind.BODY && it.completed }.forEach { sealedBody ->
                        setModelVisibleRecursive(sealedBody.entity, false)
                        sealedBody.entity.enabled = false
                    }
                }
            }
            val podLedMode = when {
                snap.allBodiesExtracted -> 3
                bodyOverBioPodCavity -> 2
                bodyNearBioPod || bioPodLidState.holdOpenTimerSec > 0f -> 1
                else -> 0
            }
            if (podLedMode != lastBioPodLedMode) {
                lastBioPodLedMode = podLedMode
                val col = when (podLedMode) {
                    3 -> Color4(0.12f, 1.00f, 0.52f, 1f) // Emerald sealed!
                    2 -> Color4(0.16f, 1.00f, 0.86f, 1f) // Aligned lock-on!
                    1 -> Color4(0.14f, 0.86f, 1.00f, 1f) // Lid opening cyan!
                    else -> Color4(0.98f, 0.64f, 0.14f, 1f) // Idle amber!
                }
                assets.bioPodLedMaterial?.apply { setBaseColor(col); setEmissiveColor(col) }
            }
        }

        // 7. Industrial Bio-Vac flat suction nozzle tip (-Z 0.361m) & close-range tactile bucket / drain / faucet targets
        val updatedBucketPos = bucketTransform?.position ?: currentBucketPos
        val tipWorld = when (snap.activeTool) {
            ToolType.MOP -> {
                val vacNozzleStage = rightToolRotStage.rotateVector(Vector3(0f, 0.016f, -0.361f))
                val vacTipStage = Vector3(
                    input.rightHandStagePos.x + vacNozzleStage.x,
                    input.rightHandStagePos.y + vacNozzleStage.y,
                    input.rightHandStagePos.z + vacNozzleStage.z,
                )
                rig.stagePointToWorld(vacTipStage, worldPosStage)
            }
            else -> rightHandWorld
        }

        val aimingBucketForPurge = ToolPermissionPolicy.canRinseInBucket(snap.activeTool) &&
            snap.mopDirtiness > 0.02f &&
            distXZ(rightHandWorld, updatedBucketPos) < 1.25f &&
            WorldRaycastSolver.raycastProps(
                rayOriginWorld = rightHandWorld,
                rayDirWorld = rightDirWorld,
                targets = listOf(ObbTarget("bucket_purge", updatedBucketPos, Quat.identity(), 0.28f, Vector3(0.56f, 0.62f, 0.56f))),
                wallBlockers = anchors.fullHeightWallBlockers,
                maxLen = 1.30f,
            ) != null
        val nearBucket = aimingBucketForPurge ||
            dist3(tipWorld, Vector3(updatedBucketPos.x, updatedBucketPos.y + 0.30f, updatedBucketPos.z)) < 0.55f
        val faucetPos = Vector3(anchors.faucetZoneCenter.x, anchors.faucetZoneCenter.y, anchors.faucetZoneCenter.z)
        val drainPos = Vector3(anchors.drainZoneCenter.x, anchors.drainZoneCenter.y, anchors.drainZoneCenter.z)
        val nearFaucetWithBucket = distXZ(updatedBucketPos, faucetPos) < anchors.faucetZoneRadius
        val nearDrainWithBucket = distXZ(updatedBucketPos, drainPos) < anchors.drainZoneRadius

        var prompt: String? = null
        var promptAnchorWorld = Vector3(updatedBucketPos.x, updatedBucketPos.y + 0.65f, updatedBucketPos.z)

        // Priority 1: Tactile Bio-Pod Body Seal, Bucket Drain/Refill, & Sealed Waste Compactor Hold-to-Deposit!
        var isGravPicker = ToolPermissionPolicy.canPickOrCarryProps(snap.activeTool)
        var tacticalLaserTargetWorld: Vector3? = null
        var tacticalLaserColor: Color4? = null
        var activeWallTargetKey: String? = null
        val wasteCenter = Vector3(anchors.wasteCratePos.x, anchors.wasteCratePos.y, anchors.wasteCratePos.z)
        val aimAtWasteHit = WorldRaycastSolver.raycastProps(
            rayOriginWorld = rightHandWorld,
            rayDirWorld = rightDirWorld,
            targets = listOf(ObbTarget("waste_crate", wasteCenter, Quat.identity(), 0.34f, Vector3(0.72f, 0.74f, 0.62f))),
            wallBlockers = anchors.fullHeightWallBlockers,
            maxLen = 1.65f,
        )
        val aimAtWasteCrate = aimAtWasteHit != null
        val nearWasteCrate = distXZ(playerWorld, wasteCenter) < 1.50f && (aimAtWasteCrate || distXZ(playerWorld, wasteCenter) < 1.05f)
        // Animate Waste Compactor articulated top hatch (opens +74 deg whenever player approaches with bagged trash!)
        val wasteHatchOpen = nearWasteCrate && snap.bagFillCount > 0 && !carryingBody && !holdingBucket
        assets.extractionLidEntity?.let { wLid ->
            val targetWDeg = if (wasteHatchOpen) 74f else 0f
            if (abs(wasteLidOpenDeg - targetWDeg) > 0.1f) {
                wasteLidOpenDeg = if (wasteLidOpenDeg < targetWDeg) {
                    (wasteLidOpenDeg + 185f * dt).coerceAtMost(targetWDeg)
                } else {
                    (wasteLidOpenDeg - 210f * dt).coerceAtLeast(targetWDeg)
                }
                wLid.components.get<TransformComponent>()?.eulerAngles = EulerAngles(wasteLidOpenDeg, 0f, 0f)
            }
            val wLedMode = when {
                wasteDepositProgress > 0.02f -> 2
                wasteHatchOpen -> 1
                else -> 0
            }
            if (wLedMode != lastWasteLedMode) {
                lastWasteLedMode = wLedMode
                val col = when (wLedMode) {
                    2 -> Color4(0.14f, 1.00f, 0.56f, 1f)
                    1 -> Color4(0.16f, 0.90f, 1.00f, 1f)
                    else -> Color4(0.98f, 0.66f, 0.14f, 1f)
                }
                assets.extractionCrateLedMaterial?.apply { setBaseColor(col); setEmissiveColor(col) }
            }
        }

        if (carryingBody) {
            prompt = if (bodyOverBioPodCavity) {
                "冷链收尸箱：✓ 已对准舱口 · 松手或按扳机封箱"
            } else {
                "裹尸袋：移至玄关【冷链收尸箱】上方（靠近自动开盖）"
            }
            promptAnchorWorld = Vector3(extractCenter.x, 0.86f, extractCenter.z)
        } else if (holdingBucket) {
            prompt = when {
                nearDrainWithBucket && (bucketDumpState.isLatched || snap.bucketDirtiness > 0.04f) -> {
                    val pct = (bucketDumpState.progress * 100).toInt()
                    if (pct > 0) "排污桶：倾倒污水中 $pct%…（保持按住扳机）"
                    else "排污桶：✓ 已对准马桶/地漏 · 按住扳机 1.2s 倾倒（侧键放下）"
                }
                nearFaucetWithBucket && !snap.bucketHasWater -> {
                    val pct = (bucketRefillProgress * 100).toInt()
                    if (pct > 0) "排污桶：水龙头接水中 $pct%…（保持按住扳机）"
                    else "排污桶：✓ 已对准水龙头 · 按住扳机 1.0s 接满清水（侧键放下）"
                }
                snap.bucketDirtiness > 0.04f -> "排污桶：污水 ${(snap.bucketDirtiness * 100).toInt()}% · 移至浴室马桶/地漏倾倒"
                !snap.bucketHasWater -> "排污桶：空桶 · 移至浴室洗手台水龙头下接满清水"
                else -> "排污桶：牵引中 · 按侧键或扳机放下"
            }
            promptAnchorWorld = Vector3(updatedBucketPos.x, (updatedBucketPos.y + 0.68f).coerceAtLeast(0.68f), updatedBucketPos.z)
        } else if (nearWasteCrate && snap.bagFillCount > 0) {
            promptAnchorWorld = Vector3(wasteCenter.x, 0.88f, wasteCenter.z)
            activeWallTargetKey = "waste_crate"
            tacticalLaserTargetWorld = aimAtWasteHit?.worldPos ?: Vector3(wasteCenter.x, wasteCenter.y + 0.52f, wasteCenter.z)
            tacticalLaserColor = Color4(0.16f, 0.96f, 0.62f, 0.92f)
            // Seamless contextual auto-switch: squeezing Grip at open Waste Compactor auto-equips Grav Picker & compacts!
            if (!ToolPermissionPolicy.canDepositTrash(snap.activeTool) && input.rightGripJustPressed && !consumedActionForProp) {
                selectTool(ToolType.GRAV_PICKER)
                isGravPicker = true
            }
            if (ToolPermissionPolicy.canDepositTrash(store.current.activeTool)) {
                val holdWaste = !consumedActionForProp && (input.rightTriggerValue > 0.35f || input.rightGripHeld)
                if (holdWaste) {
                    wasteDepositProgress = (wasteDepositProgress + dt / 0.80f).coerceAtMost(1f)
                    throttledScrubHaptic(HandControllerHapticType(level = 160, frequency = (145 + wasteDepositProgress * 95).toInt(), duration = 22))
                    prompt = "压缩封装 ${snap.bagFillCount} 件垃圾 ${(wasteDepositProgress * 100).toInt()}%…"
                    if (wasteDepositProgress >= 1f) {
                        wasteDepositProgress = 0f
                        val deposited = snap.bagFillCount
                        val totalAfter = (snap.trashCollected + deposited).coerceAtMost(snap.trashTotal)
                        store.update {
                            it.copy(
                                trashCollected = totalAfter,
                                bagFillCount = 0,
                                statusToast = "✓ 已压缩封存 $deposited 件垃圾进垃圾箱！($totalAfter/${it.trashTotal})",
                            )
                        }
                        assets.audioEngine.playTrash()
                        assets.audioEngine.playLockSnap()
                        assets.particles.triggerOverchargeBurst(Vector3(wasteCenter.x, wasteCenter.y + 0.55f, wasteCenter.z), isShardPickup = true)
                        if (totalAfter >= snap.trashTotal) {
                            celebrateMilestone("✓ 全部现场垃圾已压缩封存！($totalAfter/${snap.trashTotal})")
                        } else {
                            pulseHaptic(HandController.Right, HandControllerHapticType(level = 220, frequency = 210, duration = 45))
                        }
                        refreshDepositedBags()
                        checkAutoComplete()
                    }
                    consumedActionForProp = true
                } else {
                    wasteDepositProgress = (wasteDepositProgress - dt * 1.6f).coerceAtLeast(0f)
                    prompt = "垃圾压缩箱：✓ 已开启 · 按住扳机投放 ${snap.bagFillCount} 件垃圾"
                }
            } else {
                wasteDepositProgress = 0f
                prompt = "垃圾压缩箱：✓ 已开启 · 按住侧键一键投放 ${snap.bagFillCount} 件垃圾"
            }
        } else {
            wasteDepositProgress = (wasteDepositProgress - dt * 2.0f).coerceAtLeast(0f)
        }

        // Priority 1A: Foyer Exit / Evac Switch (clean missing-items checklist + 1.2s hold-to-force-evac when incomplete!)
        val exitSwPos = Vector3(episodeSpec.exitSwitchPos.x, episodeSpec.exitSwitchPos.y, episodeSpec.exitSwitchPos.z)
        var holdingForceExitNow = false
        if (prompt == null && isGameplayActive && !snap.tabletVisible && !carryingBody && !holdingBucket && carryingFurniture == null) {
            val distToExit = distXZ(playerWorld, exitSwPos)
            val aimAtExitHit = WorldRaycastSolver.raycastProps(
                rayOriginWorld = rightHandWorld,
                rayDirWorld = rightDirWorld,
                targets = listOf(ObbTarget("exit_switch", exitSwPos, Quat.identity(), 0f, Vector3(0.42f, 0.50f, 0.24f))),
                wallBlockers = anchors.fullHeightWallBlockers,
                maxLen = 2.65f,
            )
            val aimAtExit = aimAtExitHit != null
            if (aimAtExit || (distToExit < episodeSpec.exitZoneRadius && facingFwdZ > 0.25f)) {
                activeWallTargetKey = "exit_switch"
                tacticalLaserTargetWorld = aimAtExitHit?.worldPos ?: exitSwPos
                tacticalLaserColor = if (snap.readyForSafeExtraction) Color4(0.14f, 1.0f, 0.56f, 0.85f) else Color4(0.98f, 0.72f, 0.18f, 0.80f)
                promptAnchorWorld = Vector3(exitSwPos.x, exitSwPos.y + 0.28f, exitSwPos.z - 0.14f)
                if (snap.readyForSafeExtraction) {
                    prompt = "撤离门锁：✓ 现场已达标 · 按扳机立即撤离"
                    if (!consumedActionForProp && (input.rightTriggerJustPressed || input.rightGripJustPressed)) {
                        consumedActionForProp = true
                        triggerExitAndDroneInspection()
                        return
                    }
                } else {
                    val rules = episodeSpec.inspectionRules
                    val missingParts = buildList {
                        if (rules.requireBodyExtracted && !snap.allBodiesExtracted) add("遗体 ${snap.bodiesExtracted}/${snap.bodiesTotal}")
                        if (rules.requireAllEvidence && snap.evidenceCollected < snap.evidenceTotal) add("证物 ${snap.evidenceCollected}/${snap.evidenceTotal}")
                        if (snap.bloodCleanedPercent < rules.minBloodCleanedPercent) add("血迹 ${snap.bloodCleanedPercent}%/${rules.minBloodCleanedPercent}%")
                    }
                    val missingSummary = missingParts.joinToString(" · ").ifBlank { "现场痕迹未清完" }
                    val holdEvac = !consumedActionForProp && (input.rightTriggerValue > 0.40f || input.rightGripHeld)
                    if (holdEvac) {
                        holdingForceExitNow = true
                        consumedActionForProp = true
                        forceExitHoldSec = (forceExitHoldSec + dt).coerceAtMost(1.20f)
                        val pct = ((forceExitHoldSec / 1.20f) * 100f).toInt().coerceIn(1, 100)
                        prompt = "撤离门锁：长按覆盖门禁锁定…"
                        val pulseScale = 1.0f + 0.08f * sin(forceExitHoldSec * 28f)
                        assets.exitSwitchEntity.components.get<TransformComponent>()?.scaleVector = Vector3(pulseScale, pulseScale, pulseScale)
                        throttledScrubHaptic(HandControllerHapticType(level = 135, frequency = (140 + pct), duration = 22))
                        if (forceExitHoldSec >= 1.20f) {
                            forceExitHoldSec = 0f
                            assets.exitSwitchEntity.components.get<TransformComponent>()?.scaleVector = Vector3(1f, 1f, 1f)
                            triggerExitAndDroneInspection()
                            return
                        }
                    } else {
                        prompt = "撤离门锁：未完成（$missingSummary）· 长按扳机强行撤离"
                    }
                }
            }
        }
        if (!holdingForceExitNow && forceExitHoldSec > 0f) {
            forceExitHoldSec = (forceExitHoldSec - dt * 2.5f).coerceAtLeast(0f)
            if (forceExitHoldSec <= 0.01f) {
                assets.exitSwitchEntity.components.get<TransformComponent>()?.scaleVector = Vector3(1f, 1f, 1f)
            }
        }

        // Priority 1A2: True Per-Node 3-Target Interactive NCPD Security Terminal Breach (ALWAYS shows pinpoint laser beam & hit dot!)
        val mechPos = Vector3(episodeSpec.mechanismPos.x, episodeSpec.mechanismPos.y, episodeSpec.mechanismPos.z)
        var activelyHackingNow = false
        var wrongHackNodeNow = false
        if (prompt == null && !snap.mechanismCompleted && isGameplayActive && !snap.tabletVisible && !carryingBody && !holdingBucket && carryingFurniture == null) {
            val distToMech = distXZ(playerWorld, mechPos)
            val mechQuat = EulerAngles(0f, episodeSpec.mechanismYawDeg, 0f).toQuat()
            val aimAtMechHit = WorldRaycastSolver.raycastProps(
                rayOriginWorld = rightHandWorld,
                rayDirWorld = rightDirWorld,
                targets = listOf(ObbTarget("security_terminal", mechPos, mechQuat, 0f, Vector3(0.48f, 0.58f, 0.36f))),
                wallBlockers = anchors.fullHeightWallBlockers,
                maxLen = 2.65f,
            )
            val aimAtMech = aimAtMechHit != null
            if (aimAtMech) {
                promptAnchorWorld = Vector3(mechPos.x, mechPos.y + 0.34f, mechPos.z)
                if (distToMech > 1.65f) {
                    activeWallTargetKey = "security_terminal_far"
                    tacticalLaserTargetWorld = aimAtMechHit!!.worldPos
                    tacticalLaserColor = Color4(0.24f, 0.86f, 1.0f, 0.85f)
                    prompt = "安保终端：请靠近至 1.6m 内 · 依次瞄准 3 枚发光节点破解"
                } else {
                    // Per-node analytic OBB raycast across the 3 individual physical terminal buttons!
                    val nodeTargets = (0..2).map { idx ->
                        val np = TerminalHackSolver.nodeWorldPos(episodeSpec.mechanismPos, episodeSpec.mechanismYawDeg, idx)
                        ObbTarget("hack_node_$idx", Vector3(np.x, np.y, np.z), mechQuat, 0f, Vector3(0.086f, 0.098f, 0.080f))
                    }
                    val aimedNodeHit = WorldRaycastSolver.raycastProps(
                        rayOriginWorld = rightHandWorld,
                        rayDirWorld = rightDirWorld,
                        targets = nodeTargets,
                        wallBlockers = anchors.fullHeightWallBlockers,
                        maxLen = 1.95f,
                    )
                    val aimedPhysicalNode = aimedNodeHit?.id?.removePrefix("hack_node_")?.toIntOrNull() ?: -1
                    activeWallTargetKey = if (aimedPhysicalNode in 0..2) "hack_node_$aimedPhysicalNode" else "security_terminal"
                    tacticalLaserTargetWorld = aimedNodeHit?.worldPos ?: aimAtMechHit!!.worldPos
                    val expectedPhysIdx = terminalHackState.activePhysicalNodeIndex
                    tacticalLaserColor = when {
                        aimedPhysicalNode == expectedPhysIdx && (input.rightTriggerValue > 0.35f || input.rightGripHeld) -> Color4(1.0f, 0.84f, 0.16f, 0.96f)
                        aimedPhysicalNode == expectedPhysIdx -> Color4(0.14f, 1.0f, 0.62f, 0.96f)
                        aimedPhysicalNode in 0..2 -> Color4(1.0f, 0.24f, 0.26f, 0.92f)
                        else -> Color4(0.20f, 0.92f, 1.0f, 0.85f)
                    }
                    val hasShardBoost = snap.dataShardsCollected > 0
                    val boostTag = if (hasShardBoost) " [芯片 2× 加速]" else ""
                    val triggerHeldForHack = !consumedActionForProp && (input.rightTriggerValue > 0.35f || input.rightGripHeld)
                    val nodePosLabel = when (expectedPhysIdx) {
                        0 -> "左侧"
                        1 -> "中间"
                        else -> "右侧"
                    }
                    val hackRes = TerminalHackSolver.step(
                        state = terminalHackState,
                        aimedPhysicalNode = aimedPhysicalNode,
                        triggerHeld = triggerHeldForHack,
                        hasShardBoost = hasShardBoost,
                        dt = dt,
                    )
                    terminalHackState = hackRes.next
                    if (triggerHeldForHack && aimedPhysicalNode == expectedPhysIdx) {
                        activelyHackingNow = true
                        consumedActionForProp = true
                        val pct = (terminalHackState.activeNodeProgress * 100).toInt()
                        prompt = "安保终端：破解${nodePosLabel}节点 (${terminalHackState.nodesCompleted + 1}/3 · $pct%)$boostTag"
                        throttledScrubHaptic(HandControllerHapticType(level = 145, frequency = (155 + terminalHackState.activeNodeProgress * 110).toInt(), duration = 20))
                        val nowMs = SystemClock.uptimeMillis()
                        if (nowMs - lastContinuousAudioMs >= 280L) {
                            lastContinuousAudioMs = nowMs
                            assets.audioEngine.playSensePing()
                        }
                    } else if (hackRes.wrongNodeAttempted) {
                        wrongHackNodeNow = true
                        consumedActionForProp = true
                        prompt = "安保终端：顺序错误 · 请瞄准发光【${nodePosLabel}节点】按住扳机"
                        throttledScrubHaptic(HandControllerHapticType(level = 110, frequency = 95, duration = 28))
                    } else if (aimedPhysicalNode == expectedPhysIdx) {
                        prompt = "安保终端：已锁定${nodePosLabel}节点 · 按住扳机破解 (${terminalHackState.nodesCompleted + 1}/3)$boostTag"
                    } else {
                        prompt = "安保终端：瞄准发光【${nodePosLabel}节点】按住扳机 (${terminalHackState.nodesCompleted + 1}/3)$boostTag"
                    }
                    if (hackRes.nodeJustBreached) {
                        assets.audioEngine.playLockSnap()
                        assets.particles.triggerOverchargeBurst(mechPos, isShardPickup = true)
                        pulseHaptic(HandController.Right, HandControllerHapticType(level = 225, frequency = 255, duration = 52))
                        if (hackRes.allJustCompleted) {
                            store.update { InspectionEngine.applyCounterHack(it, episodeSpec) }
                            assets.audioEngine.playCounterHack()
                            assets.audioEngine.playMechDoneVo()
                            pulseHaptic(HandController.Left, HandControllerHapticType(level = 205, frequency = 215, duration = 58))
                            val timeStr = if (snap.timedModeEnabled) " · NCPD 倒计时 +${episodeSpec.mechanismTimeBonusSec}s" else ""
                            celebrateMilestone("⚡ 3/3 物理节点全部攻破！CCTV 已断电低头停机$timeStr · +${episodeSpec.mechanismBonusUsd} CR")
                        } else {
                            val nextLabel = when (terminalHackState.activePhysicalNodeIndex) {
                                0 -> "左侧"
                                1 -> "中间"
                                else -> "右侧"
                            }
                            showTransientBanner("⚡ 节点 ${terminalHackState.nodesCompleted}/3 已攻破！移向【${nextLabel}】青光节点", 1.8f)
                        }
                    }
                }
            }
        }
        if (!activelyHackingNow && terminalHackState.activeNodeProgress > 0f) {
            terminalHackState = terminalHackState.copy(activeNodeProgress = (terminalHackState.activeNodeProgress - dt * 1.6f).coerceAtLeast(0f))
        }
        updateSecurityTerminalLed(assets, store.current.mechanismCompleted, activelyHackingNow, wrongHackNodeNow)

        // Priority 1A3: Risk/Reward Corporate Encrypted Data Shards (Physically grounded NVMe drives w/ cyan LED — zero mid-air floating!)
        dataShardSpinPhase += dt
        if (prompt == null && isGameplayActive && !snap.tabletVisible && !carryingBody && !holdingBucket && carryingFurniture == null) {
            val shardTargets = assets.props
                .filter { it.kind == PropKind.DATA_SHARD && !it.completed }
                .map { s ->
                    val p = s.entity.components.get<TransformComponent>()?.position ?: s.initialPos
                    ObbTarget(s.id, p, Quat.identity(), s.pickCenterY, s.pickBoxSize)
                }
            val hitShardId = if (shardTargets.isNotEmpty()) {
                WorldRaycastSolver.raycastProps(
                    rayOriginWorld = rightHandWorld,
                    rayDirWorld = rightDirWorld,
                    targets = shardTargets,
                    wallBlockers = anchors.fullHeightWallBlockers,
                    maxLen = 3.15f,
                )?.id
            } else null
            val hitShard = hitShardId?.let { id -> assets.props.firstOrNull { it.id == id && !it.completed } }
            if (hitShard != null) {
                val sp = hitShard.entity.components.get<TransformComponent>()?.position ?: hitShard.initialPos
                promptAnchorWorld = Vector3(sp.x, sp.y + 0.28f, sp.z)
                prompt = "加密芯片：按扳机截获${hitShard.label}（+${episodeSpec.dataShardValueCr} CR）"
                if (!consumedActionForProp && (input.rightTriggerJustPressed || input.rightGripJustPressed)) {
                    consumedActionForProp = true
                    hitShard.completed = true
                    hideProp(hitShard.entity)
                    assets.particles.triggerOverchargeBurst(sp, isShardPickup = true)
                    assets.audioEngine.playDataShard()
                    pulseHaptic(HandController.Right, HandControllerHapticType(level = 205, frequency = 260, duration = 55))
                    val collectedCount = assets.props.count { it.kind == PropKind.DATA_SHARD && it.completed }
                    val shardTotal = assets.props.count { it.kind == PropKind.DATA_SHARD }.coerceAtLeast(episodeSpec.dataShardCount)
                    store.update {
                        it.copy(
                            dataShardsCollected = collectedCount,
                            dataShardsTotal = shardTotal,
                            dataShardBonusCr = it.dataShardBonusCr + episodeSpec.dataShardValueCr,
                            statusToast = "💎 截获${hitShard.label}！额外黑市赏金 +${episodeSpec.dataShardValueCr} CR ($collectedCount/$shardTotal)",
                        )
                    }
                    celebrateMilestone("💎 截获暗网数据芯片 ($collectedCount/$shardTotal) · +${episodeSpec.dataShardValueCr} CR")
                }
            }
        }

        // Priority 1B: Interactive VR Furniture Carry & Auto-Align Magnetic Snap (Option A: ZERO manual rotation required!)
        var hoveredFurnId: String? = null
        var tetherActive = false
        val heldFurn = carryingFurniture
        if (heldFurn != null && !heldFurn.completed) {
            hoveredFurnId = heldFurn.id
            if (input.rightGripHeld) carryFurnHoldSec += dt
            val isPainting = heldFurn.id.startsWith("painting")
            val isSym180 = heldFurn.id.startsWith("table") ||
                heldFurn.id.startsWith("lamp") ||
                heldFurn.id.startsWith("crate") ||
                heldFurn.id.startsWith("stool") ||
                heldFurn.id.startsWith("cart")
            val targetPos = heldFurn.targetPos ?: heldFurn.initialPos
            val targetEuler = heldFurn.targetEuler ?: EulerAngles(0f, 0f, 0f)
            val targetAngle = if (isPainting) targetEuler.roll else targetEuler.yaw
            val wallXMin = targetPos.x - 1.25f
            val wallXMax = targetPos.x + 1.25f

            // Depth adjust with right stick Y (right stick X stays free for comfortable snap-turning while carrying!)
            if (abs(input.rightStickY) > 0.22f) {
                carryFurnDistance = (carryFurnDistance + input.rightStickY * 1.15f * dt).coerceIn(0.85f, 2.35f)
            }

            // First project carried position, then smoothly AUTO-ALIGN rotation as furniture approaches its cyan blueprint!
            val rawDesired = FurniturePlacementMath.computeCarriedPose(
                handPosWorld = gravEmitterWorld,
                aimDirWorld = rightDirWorld,
                carryDistance = carryFurnDistance,
                userAngleDeg = carryFurnAngleDeg,
                isWallPainting = isPainting,
                clampBounds = anchors.furnitureClampBounds,
                wallZ = targetPos.z,
                wallXMin = wallXMin,
                wallXMax = wallXMax,
            )
            val distToBlueprint = if (isPainting) {
                val dx = rawDesired.position.x - targetPos.x
                val dy = rawDesired.position.y - targetPos.y
                sqrt(dx * dx + dy * dy)
            } else {
                val dx = rawDesired.position.x - targetPos.x
                val dz = rawDesired.position.z - targetPos.z
                sqrt(dx * dx + dz * dz)
            }
            carryFurnAngleDeg = FurniturePlacementMath.computeAutoAlignedAngleDeg(
                currentAngleDeg = carryFurnAngleDeg,
                targetAngleDeg = targetAngle,
                distanceMeters = distToBlueprint,
                isWallPainting = isPainting,
                symmetric180 = isSym180,
                dtSeconds = dt,
            )

            val desired = FurniturePlacementMath.computeCarriedPose(
                handPosWorld = gravEmitterWorld,
                aimDirWorld = rightDirWorld,
                carryDistance = carryFurnDistance,
                userAngleDeg = carryFurnAngleDeg,
                isWallPainting = isPainting,
                clampBounds = anchors.furnitureClampBounds,
                wallZ = targetPos.z,
                wallXMin = wallXMin,
                wallXMax = wallXMax,
            )
            val tf = heldFurn.entity.components.get<TransformComponent>()
            if (tf != null) {
                val massProfile = CarryPhysicsSolver.massProfileForProp(heldFurn.id)
                val spring = furnSpring ?: SpringCarryState(tf.position, massProfile).also { furnSpring = it }
                val alignPreview = FurniturePlacementMath.evaluateAlignment(
                    currentPos = desired.position,
                    currentAngleDeg = carryFurnAngleDeg,
                    targetPos = targetPos,
                    targetAngleDeg = targetAngle,
                    isWallPainting = isPainting,
                    symmetric180 = isSym180,
                )
                // Generous 72% magnetic pull + full rotation alignment once inside snap radius -> effortless snap!
                val pull = if (alignPreview.isAligned) 0.72f else 0f
                val hoverLiftY = if (isPainting) 0f else if (alignPreview.isAligned) 0.010f else 0.095f
                val goalPos = Vector3(
                    desired.position.x + (targetPos.x - desired.position.x) * pull,
                    desired.position.y + (targetPos.y - desired.position.y) * pull + hoverLiftY,
                    desired.position.z + (targetPos.z - desired.position.z) * pull,
                )
                val nextPos = spring.step(goalPos, dt)
                val rotSmooth = (dt * (if (massProfile == CarryMassProfile.HEAVY_FURN) 11.5f else 15.0f)).coerceIn(0.10f, 1f)
                val goalQuat = if (alignPreview.isAligned) {
                    Quat.slerp(desired.euler.toQuat(), targetEuler.toQuat(), 0.85f)
                } else {
                    spring.computeInertiaEuler(desired.euler, lockedToBlueprint = false, isWallPainting = isPainting).toQuat()
                }
                tf.position = nextPos
                tf.quaternion = Quat.slerp(tf.quaternion, goalQuat, rotSmooth)

                assets.audioEngine.playGravBeam()
                CarryPhysicsSolver.heavyCarryStrainHaptic(massProfile, spring.horizontalSpeedMps())?.let { strain ->
                    throttledCarryStrainHaptic(strain, bothHands = false)
                }

                val align = FurniturePlacementMath.evaluateAlignment(
                    currentPos = nextPos,
                    currentAngleDeg = carryFurnAngleDeg,
                    targetPos = targetPos,
                    targetAngleDeg = targetAngle,
                    isWallPainting = isPainting,
                    symmetric180 = isSym180,
                )
                updateGhostBlueprintColor(assets, aligned = align.isAligned, dt = dt)
                val anchorY = if (isPainting) 0f else 0.34f
                activeCarryBeamTarget = Vector3(nextPos.x, nextPos.y + anchorY, nextPos.z)
                activeCarryBeamLocked = align.isAligned
                updateAlignmentTether(
                    assets = assets,
                    fromWorld = Vector3(nextPos.x, nextPos.y + anchorY, nextPos.z),
                    toWorld = Vector3(targetPos.x, targetPos.y + anchorY, targetPos.z),
                    aligned = align.isAligned,
                )
                tetherActive = true

                if (align.isAligned && !wasFurnAlignedLastFrame) {
                    assets.audioEngine.playLockSnap()
                    pulseHaptic(HandController.Right, HandControllerHapticType(level = 215, frequency = 255, duration = 42))
                }
                wasFurnAlignedLastFrame = align.isAligned

                promptAnchorWorld = Vector3(targetPos.x, (targetPos.y + 0.86f).coerceAtLeast(0.86f), targetPos.z)
                prompt = if (align.isAligned) {
                    "家具归位：✓ 已对齐原位 · 松手或按扳机放置 ${heldFurn.label}"
                } else {
                    val distStr = "%.1fm".format(align.distanceMeters)
                    "家具归位：移向青色虚影（距 $distStr · 靠近自动摆正）"
                }

                val releasePressed = input.rightGripJustPressed ||
                    input.rightTriggerJustPressed ||
                    (carryFurnHoldSec > 0.25f && input.rightGripJustReleased)
                if (releasePressed) {
                    carryingFurniture = null
                    furnSpring = null
                    carryFurnHoldSec = 0f
                    prevHandYawForCarry = null
                    wasFurnAlignedLastFrame = false
                    updateGhostBlueprintColor(assets, aligned = false, dt = 0f)
                    if (align.isAligned) {
                        heldFurn.completed = true
                        heldFurn.colliderEntity?.enabled = false
                        activeFurnitureAnims.add(
                            FurnitureRestoreAnim(
                                prop = heldFurn,
                                startPos = nextPos,
                                startEuler = desired.euler,
                                targetPos = targetPos,
                                targetEuler = targetEuler,
                            )
                        )
                        val nextFurn = (snap.furnitureRestored + 1).coerceAtMost(snap.furnitureTotal)
                        store.update {
                            it.copy(
                                holdingFurnitureLabel = null,
                                furnitureRestored = nextFurn,
                                statusToast = "✓ 已归位 ${heldFurn.label} ($nextFurn/${it.furnitureTotal})",
                            )
                        }
                        assets.audioEngine.playFurniture()
                        if (nextFurn >= snap.furnitureTotal) {
                            celebrateMilestone("✓ 所有翻倒家具已复原！($nextFurn/${snap.furnitureTotal})")
                        } else {
                            pulseHapticSpec(HandController.Right, CarryPhysicsSolver.dropImpactHaptic(massProfile, snappedToBlueprint = true))
                        }
                        checkAutoComplete()
                    } else {
                        if (isPainting) {
                            tf.position = desired.position
                            tf.eulerAngles = desired.euler
                        } else {
                            activeDropSettleAnims.add(
                                DropSettleAnim(
                                    entity = heldFurn.entity,
                                    x = nextPos.x,
                                    z = nextPos.z,
                                    startY = nextPos.y,
                                    floorY = 0f,
                                    massKg = massProfile.massKg,
                                    targetEuler = desired.euler,
                                )
                            )
                        }
                        store.update {
                            it.copy(
                                holdingFurnitureLabel = null,
                                statusToast = "已放下 ${heldFurn.label} · 拖至青色虚影处会自动摆正并亮绿磁吸",
                            )
                        }
                        assets.audioEngine.playHeavyDrop()
                        pulseHapticSpec(HandController.Right, CarryPhysicsSolver.dropImpactHaptic(massProfile, snappedToBlueprint = false))
                    }
                    consumedActionForProp = true
                }
            }
        } else {
            updateGhostBlueprintColor(assets, aligned = false, dt = dt)
        }
        if (!tetherActive && assets.alignTetherEntity.enabled) {
            setScaleVisible(assets.alignTetherEntity, false)
        }

        // Tactile hover detent haptic when entering any wall panel / terminal button / exit switch!
        if (activeWallTargetKey != lastWallTargetKey) {
            if (activeWallTargetKey != null) {
                pulseHaptic(HandController.Right, HandControllerHapticType(level = 58, frequency = 275, duration = 12))
            }
            lastWallTargetKey = activeWallTargetKey
        }

        // Priority 2: Unified Zero-Parallax Analytic OBB Picking + Seamless Smart Contextual Grip Quick-Grab!
        // Players holding WASHER/MOP/FOAM can hover & press Right Grip on ANY prop to auto-equip Grav Picker & grab in 1 press!
        var pickHit: PropPickHit? = null
        var quickGrabHoverOnly = false
        if (!carryingBody && carryingFurniture == null && !holdingBucket && !snap.tabletVisible && !snap.missionCompleted) {
            if (isGravPicker) {
                pickHit = raycastInteractableProp(
                    assets = assets,
                    rightHandWorld = gravRayOriginWorld,
                    rightDirWorld = rightDirWorld,
                    maxLen = 4.35f,
                )
            } else if (input.rightTriggerValue < 0.25f && prompt == null) {
                val quickHit = raycastInteractableProp(assets, rightHandWorld, rightDirWorld, 3.60f)
                if (quickHit != null) {
                    if (input.rightGripJustPressed && !consumedActionForProp) {
                        // Seamless 1-press Quick-Grab: auto-equip Anti-Gravity Picker & immediately grab/collect this frame!
                        selectTool(ToolType.GRAV_PICKER)
                        isGravPicker = true
                        pickHit = quickHit
                    } else {
                        pickHit = quickHit
                        quickGrabHoverOnly = true
                    }
                }
            }
        }

        // Priority 2B: Tactile Sink Refill (Empty Bucket at Bathroom Faucet) & Close-Range Hold-to-Purge (Vac -> Bucket)
        val aimingOtherProp = pickHit != null && pickHit.prop.kind != PropKind.BUCKET
        var purgingVacNow = false
        var standingRefillNow = false
        if (prompt == null && !holdingBucket && nearFaucetWithBucket && !snap.bucketHasWater && distXZ(playerWorld, faucetPos) < 1.45f) {
            promptAnchorWorld = Vector3(faucetPos.x, 1.32f, faucetPos.z)
            if (!consumedActionForProp && input.rightTriggerValue > 0.35f) {
                standingRefillNow = true
                consumedActionForProp = true
                bucketRefillProgress = (bucketRefillProgress + dt / 1.00f).coerceAtMost(1f)
                prompt = "打开洗手台水龙头接水中 ${(bucketRefillProgress * 100).toInt()}%…（保持按住扳机）"
                assets.bucketWaterEntity?.apply {
                    setScaleVisible(this, true)
                    components.get<TransformComponent>()?.apply {
                        position = Vector3(position.x, -0.17f + bucketRefillProgress * 0.17f, position.z)
                    }
                }
                assets.bucketWaterMaterial?.setBaseColor(Color4(0.24f, 0.76f, 0.94f, 0.86f))
                val nowMs = SystemClock.uptimeMillis()
                if (nowMs - lastContinuousVfxMs >= 110L) {
                    lastContinuousVfxMs = nowMs
                    assets.particles.triggerBucketPurgeStream(
                        Vector3(faucetPos.x + 0.25f, 1.04f, faucetPos.z),
                        Vector3(updatedBucketPos.x, updatedBucketPos.y + 0.28f, updatedBucketPos.z),
                        cleanWater = true,
                    )
                    throttledScrubHaptic(HandControllerHapticType(level = 130, frequency = (180 + bucketRefillProgress * 75).toInt(), duration = 22))
                }
                if (nowMs - lastContinuousAudioMs >= 340L) {
                    lastContinuousAudioMs = nowMs
                    assets.audioEngine.playRefill()
                }
                if (bucketRefillProgress >= 1f) {
                    bucketRefillProgress = 0f
                    store.update {
                        it.copy(
                            bucketDirtiness = 0f,
                            bucketHasWater = true,
                            statusToast = "✓ 排污桶已接满清水！",
                        )
                    }
                    showTransientBanner("✓ 洗手台清水已接满！(100%)", 2.0f)
                    assets.audioEngine.playLockSnap()
                    refreshMaterialsAndBucket()
                    pulseHaptic(HandController.Right, HandControllerHapticType.Press)
                }
            } else {
                prompt = "排污桶：按住扳机 1.0s 打开水龙头接满清水"
            }
        } else if (prompt == null && ToolPermissionPolicy.canRinseInBucket(snap.activeTool) && !aimingOtherProp && nearBucket && snap.mopDirtiness > 0.02f) {
            promptAnchorWorld = Vector3(updatedBucketPos.x, (updatedBucketPos.y + 0.68f).coerceAtLeast(0.68f), updatedBucketPos.z)
            if (!snap.bucketHasWater) {
                prompt = "排污桶：空桶 · 按侧键拎至浴室洗手台龙头接清水"
            } else if (snap.bucketDirtiness >= 0.94f) {
                prompt = "排污桶：污水已满 (100%) · 按侧键拎至浴室马桶/地漏倾倒"
            } else if (!consumedActionForProp && input.rightTriggerValue > 0.35f) {
                purgingVacNow = true
                consumedActionForProp = true
                val drainStep = (dt * 0.92f).coerceAtMost(snap.mopDirtiness)
                vacPurgeProgress = (vacPurgeProgress + dt / 1.10f).coerceAtMost(1f)
                val nextMopDirt = (snap.mopDirtiness - drainStep).coerceAtLeast(0f)
                val nextBucketDirt = (snap.bucketDirtiness + drainStep * SewageBucketSolver.VAC_TO_BUCKET_DIRT_RATIO).coerceIn(0f, 1f)
                store.update {
                    it.copy(
                        mopDirtiness = nextMopDirt,
                        bucketDirtiness = nextBucketDirt,
                    )
                }
                refreshMaterialsAndBucket()
                val nowMs = SystemClock.uptimeMillis()
                if (nowMs - lastContinuousVfxMs >= 110L) {
                    lastContinuousVfxMs = nowMs
                    assets.particles.triggerBucketPurgeStream(tipWorld, updatedBucketPos)
                    assets.particles.triggerBucketSplash(updatedBucketPos, bloody = true)
                    throttledScrubHaptic(HandControllerHapticType(level = 175, frequency = 155, duration = 26))
                }
                if (nowMs - lastContinuousAudioMs >= 320L) {
                    lastContinuousAudioMs = nowMs
                    assets.audioEngine.playRinse()
                }
                prompt = "正在排污入桶 ${(100 - (nextMopDirt * 100).toInt())}%…（保持对准桶口按住扳机）"
                if (nextMopDirt <= 0.01f || nextBucketDirt >= 0.96f) {
                    vacPurgeProgress = 0f
                    store.update {
                        it.copy(
                            mopDirtiness = if (nextMopDirt <= 0.01f) 0f else nextMopDirt,
                            statusToast = if (nextBucketDirt >= 0.94f) {
                                "🚨 排污桶已满！请拎去浴室马桶/地漏倾倒污水！"
                            } else {
                                "✓ 吸污仓已排空！排污桶污水 ${(nextBucketDirt * 100).toInt()}%"
                            },
                        )
                    }
                    showTransientBanner(
                        if (nextBucketDirt >= 0.94f) "🚨 排污桶已满！拎去浴室马桶/地漏倾倒" else "✓ 吸污仓排污完成 (0%)",
                        2.0f,
                    )
                    assets.audioEngine.playLockSnap()
                    pulseHaptic(HandController.Right, HandControllerHapticType(level = 225, frequency = 175, duration = 56))
                }
            } else {
                prompt = "排污桶：✓ 对准桶口 · 按住扳机排空污液 (${(snap.mopDirtiness * 100).toInt()}% → 0%)"
            }
        }
        if (!purgingVacNow) {
            vacPurgeProgress = (vacPurgeProgress - dt * 1.5f).coerceAtLeast(0f)
        }
        if (!holdingBucket && !standingRefillNow) {
            bucketRefillProgress = (bucketRefillProgress - dt * 1.5f).coerceAtLeast(0f)
        }

        // Priority 3: Anti-Gravity Picker Remote Targeting, Quick-Grab Preview, Tractor Collection & Weighted Lift!
        if (prompt == null && pickHit != null && (isGravPicker || quickGrabHoverOnly)) {
            val candidate = pickHit.prop
            if (lastHoveredPropId != candidate.id) {
                lastHoveredPropId = candidate.id
                pulseHaptic(HandController.Right, HandControllerHapticType(level = 54, frequency = 270, duration = 12))
            }
            if (candidate.kind == PropKind.FURNITURE) hoveredFurnId = candidate.id
            val pPos = candidate.entity.components.get<TransformComponent>()?.position ?: candidate.initialPos
            promptAnchorWorld = Vector3(pPos.x, (pPos.y + 0.56f).coerceAtLeast(0.56f), pPos.z)
            if (quickGrabHoverOnly) {
                prompt = "快抓：按侧键交互 · ${candidate.label}"
                tacticalLaserTargetWorld = pickHit.hitWorldPos
                tacticalLaserColor = Color4(1.0f, 0.78f, 0.20f, 0.78f)
            } else {
                val actionHint = if (input.usingHandTracking) "捏合" else "扳机 / 侧键"
                val liftHint = if (input.usingHandTracking) "捏合" else "按住侧键 / 扳机"
                prompt = when (candidate.kind) {
                    PropKind.EVIDENCE -> "【$actionHint】收纳 ${candidate.label}"
                    PropKind.DATA_SHARD -> "💎 【$actionHint】截获 ${candidate.label} (+${episodeSpec.dataShardValueCr} CR)"
                    PropKind.TRASH -> "【$actionHint】吸入 ${candidate.label}"
                    PropKind.FURNITURE -> "【$liftHint】牵引归位 ${candidate.label}"
                    PropKind.BODY -> "【$liftHint】拖运 ${candidate.label} → 冷链收尸箱"
                    PropKind.BUCKET -> "【$liftHint】拎起 ${candidate.label}"
                }
            }

            // Inside GRAV_PICKER mode, BOTH Trigger and Grip engage the anti-gravity emitter naturally!
            val gravPressed = !quickGrabHoverOnly && (input.rightGripJustPressed || input.rightTriggerJustPressed)

            if (!consumedActionForProp && gravPressed) {
                when (candidate.kind) {
                    PropKind.EVIDENCE -> {
                        clearHoveredPropVisuals()
                        candidate.completed = true
                        candidate.colliderEntity?.enabled = false
                        val tc = candidate.entity.components.get<TransformComponent>()
                        activeCollectAnims.add(
                            CollectFlyAnim(
                                prop = candidate,
                                startPos = tc?.position ?: pPos,
                                startQuat = tc?.quaternion ?: Quat.identity(),
                            )
                        )
                        val nextEvid = (snap.evidenceCollected + 1).coerceAtMost(snap.evidenceTotal)
                        val clueNote = NarrativeDirector.forensicClueCaption(candidate.id)
                        store.update {
                            it.copy(
                                evidenceCollected = nextEvid,
                                statusToast = clueNote ?: "✓ 已收纳 ${candidate.label} ($nextEvid/${it.evidenceTotal})",
                            )
                        }
                        assets.audioEngine.playEvidence()
                        if (nextEvid >= snap.evidenceTotal) {
                            celebrateMilestone("✓ 全部关键证物已收齐！($nextEvid/${snap.evidenceTotal})")
                        } else {
                            if (clueNote != null) showTransientBanner("✓ $clueNote ($nextEvid/${snap.evidenceTotal})", 3.2f)
                            pulseHaptic(HandController.Right, HandControllerHapticType(level = 180, frequency = 215, duration = 35))
                        }
                        checkAutoComplete()
                        consumedActionForProp = true
                    }
                    PropKind.DATA_SHARD -> {
                        clearHoveredPropVisuals()
                        candidate.completed = true
                        hideProp(candidate.entity)
                        assets.particles.triggerOverchargeBurst(pPos, isShardPickup = true)
                        assets.audioEngine.playDataShard()
                        pulseHaptic(HandController.Right, HandControllerHapticType(level = 205, frequency = 260, duration = 55))
                        val collectedCount = assets.props.count { it.kind == PropKind.DATA_SHARD && it.completed }
                        val shardTotal = assets.props.count { it.kind == PropKind.DATA_SHARD }.coerceAtLeast(episodeSpec.dataShardCount)
                        store.update {
                            it.copy(
                                dataShardsCollected = collectedCount,
                                dataShardsTotal = shardTotal,
                                dataShardBonusCr = it.dataShardBonusCr + episodeSpec.dataShardValueCr,
                                statusToast = "💎 截获${candidate.label}！黑市赏金 +${episodeSpec.dataShardValueCr} CR ($collectedCount/$shardTotal)",
                            )
                        }
                        celebrateMilestone("💎 截获暗网数据芯片 ($collectedCount/$shardTotal) · +${episodeSpec.dataShardValueCr} CR")
                        consumedActionForProp = true
                    }
                    PropKind.TRASH -> if (snap.bagFillCount < snap.bagCapacity) {
                        clearHoveredPropVisuals()
                        candidate.completed = true
                        candidate.colliderEntity?.enabled = false
                        val tc = candidate.entity.components.get<TransformComponent>()
                        val originPos = tc?.position ?: pPos
                        activeCollectAnims.add(
                            CollectFlyAnim(
                                prop = candidate,
                                startPos = originPos,
                                startQuat = tc?.quaternion ?: Quat.identity(),
                            )
                        )
                        var sweptCount = 1
                        val magnetRadius = upgradeModifiers.gravMagnetRadiusM
                        if (magnetRadius > 0.1f && snap.bagFillCount + sweptCount < snap.bagCapacity) {
                            assets.props
                                .filter { other ->
                                    !other.completed &&
                                        other.kind == PropKind.TRASH &&
                                        other.id != candidate.id
                                }
                                .sortedBy { other ->
                                    val op = other.entity.components.get<TransformComponent>()?.position ?: other.initialPos
                                    dist3(originPos, op)
                                }
                                .forEach { other ->
                                    if (snap.bagFillCount + sweptCount >= snap.bagCapacity) return@forEach
                                    val otc = other.entity.components.get<TransformComponent>()
                                    val op = otc?.position ?: other.initialPos
                                    if (dist3(originPos, op) <= magnetRadius) {
                                        other.completed = true
                                        other.colliderEntity?.enabled = false
                                        activeCollectAnims.add(
                                            CollectFlyAnim(
                                                prop = other,
                                                startPos = op,
                                                startQuat = otc?.quaternion ?: Quat.identity(),
                                            )
                                        )
                                        sweptCount++
                                    }
                                }
                        }
                        val nextBag = (snap.bagFillCount + sweptCount).coerceAtMost(snap.bagCapacity)
                        store.update {
                            it.copy(
                                bagFillCount = nextBag,
                                statusToast = when {
                                    sweptCount > 1 -> "🧲 反重力磁吸群收 $sweptCount 件垃圾！($nextBag/${it.bagCapacity})"
                                    nextBag >= it.bagCapacity -> "反重力收纳仓已满 ($nextBag/${it.bagCapacity}) · 请对准玄关【垃圾压缩箱】按住扳机投放！"
                                    else -> "已吸入 ${candidate.label} ($nextBag/${it.bagCapacity}) · 玄关【垃圾压缩箱】按住扳机投放"
                                },
                            )
                        }
                        if (sweptCount > 1) {
                            showTransientBanner("🧲 反重力磁吸群收 +$sweptCount 件垃圾！", 2.0f)
                        }
                        assets.audioEngine.playTrash()
                        pulseHaptic(HandController.Right, HandControllerHapticType(level = if (sweptCount > 1) 215 else 170, frequency = 195, duration = 34))
                        consumedActionForProp = true
                    } else {
                        showTransientBanner("收纳仓已满！请对准玄关【垃圾压缩箱】按住扳机投放", 2.0f)
                    }
                    PropKind.FURNITURE -> {
                        clearHoveredPropVisuals()
                        carryingFurniture = candidate
                        carryFurnHoldSec = 0f
                        val startP = candidate.entity.components.get<TransformComponent>()?.position ?: pPos
                        val massProfile = CarryPhysicsSolver.massProfileForProp(candidate.id)
                        furnSpring = SpringCarryState(startP, massProfile)
                        carryFurnDistance = distXZ(rightHandWorld, pPos).coerceIn(1.05f, 2.05f)
                        carryFurnAngleDeg = if (candidate.id.startsWith("painting")) {
                            candidate.entity.components.get<TransformComponent>()?.eulerAngles?.roll ?: 22f
                        } else {
                            candidate.entity.components.get<TransformComponent>()?.eulerAngles?.yaw ?: 0f
                        }
                        prevHandYawForCarry = null
                        wasFurnAlignedLastFrame = false
                        store.update {
                            it.copy(
                                holdingFurnitureLabel = candidate.label,
                                statusToast = "牵引 ${candidate.label} → 移向青色原位虚影（靠近自动摆正，变绿松手归位）",
                            )
                        }
                        assets.audioEngine.playGravBeam()
                        pulseHaptic(HandController.Right, HandControllerHapticType(level = massProfile.carryHapticLevel, frequency = massProfile.carryHapticFreq, duration = 48))
                        refreshTargetRingsAndGhosts(candidate.id)
                        consumedActionForProp = true
                    }
                    PropKind.BODY -> {
                        clearHoveredPropVisuals()
                        carryingBodyProp = candidate
                        carryBodyHoldSec = 0f
                        val startP = candidate.entity.components.get<TransformComponent>()?.position ?: pPos
                        bodySpring = SpringCarryState(startP, CarryMassProfile.HEAVY_BODY)
                        store.update { it.copy(carryingBody = true, statusToast = "反重力拖运 ${candidate.label} (68kg) · 移至玄关【冷链收尸箱】开口松手封箱") }
                        assets.audioEngine.playGravBeam()
                        // Heavy two-handed lift thud on both controllers!
                        pulseHaptic(HandController.Right, HandControllerHapticType(level = CarryMassProfile.HEAVY_BODY.carryHapticLevel, frequency = CarryMassProfile.HEAVY_BODY.carryHapticFreq, duration = 68))
                        pulseHaptic(HandController.Left, HandControllerHapticType(level = 195, frequency = 118, duration = 56))
                        refreshTargetRingsAndGhosts(hoveredFurnId)
                        consumedActionForProp = true
                    }
                    PropKind.BUCKET -> {
                        clearHoveredPropVisuals()
                        holdingBucket = true
                        bucketSpring = SpringCarryState(currentBucketPos, CarryMassProfile.UTILITY)
                        store.update { it.copy(statusToast = "反重力拎起排污桶 · 污水去浴室马桶/地漏按住倾倒，空桶去洗手台龙头接清水") }
                        assets.audioEngine.playGravBeam()
                        pulseHaptic(HandController.Right, HandControllerHapticType(level = CarryMassProfile.UTILITY.carryHapticLevel, frequency = CarryMassProfile.UTILITY.carryHapticFreq, duration = 42))
                        consumedActionForProp = true
                    }
                }
            }
        } else {
            lastHoveredPropId = null
        }

        // Update 3D object emissive hover glow + micro-pop, magnetic collect fly-in, & Anti-Gravity / Tactical Precision Laser!
        val activeHovered = if ((isGravPicker || quickGrabHoverOnly) && prompt != null && pickHit != null && !consumedActionForProp && carryingFurniture == null && !carryingBody && !holdingBucket) {
            pickHit.prop
        } else {
            null
        }
        updatePropHoverHighlight(dt, activeHovered)
        stepCollectFlyAnims(dt, if (isGravPicker) gravEmitterWorld else rightHandWorld)
        assets.particles.updateGravOrbit(if (isGravPicker) activeCarryBeamTarget else null)
        updatePickRayAndDot(
            assets = assets,
            rayStartWorld = if (isGravPicker) gravEmitterWorld else rightHandWorld,
            rightDirWorld = rightDirWorld,
            pickHit = if (isGravPicker && activeHovered != null) pickHit else null,
            carryBeamTargetWorld = if (isGravPicker) activeCarryBeamTarget else null,
            carryBeamLocked = activeCarryBeamLocked,
            showIdlePointer = isGravPicker &&
                carryingFurniture == null && !carryingBody && !holdingBucket && !snap.tabletVisible && !snap.missionCompleted,
            tacticalTargetWorld = tacticalLaserTargetWorld,
            tacticalTargetColor = tacticalLaserColor,
        )
        // Live Anti-Gravity Core Orb color tinting (only sync IPC when state bucket changes!)
        if (isGravPicker) {
            val gravMode = when {
                activeCarryBeamLocked -> 4
                activeCarryBeamTarget != null -> 3
                activeHovered?.kind == PropKind.EVIDENCE -> 2
                activeHovered != null -> 1
                else -> 0
            }
            if (gravMode != lastGravCoreMode) {
                lastGravCoreMode = gravMode
                val coreCol = when (gravMode) {
                    4 -> Color4(0.14f, 1.0f, 0.54f, 1f)   // Emerald locked!
                    3 -> Color4(0.18f, 0.96f, 1.0f, 1f)   // Bright tractor cyan active!
                    2 -> Color4(1.0f, 0.82f, 0.18f, 1f)   // Gold evidence lock!
                    1 -> Color4(0.45f, 0.98f, 0.52f, 1f)  // Target acquired!
                    else -> Color4(0.16f, 0.72f, 0.88f, 1f)
                }
                assets.gravCoreMaterial?.apply {
                    setBaseColor(coreCol)
                    setEmissiveColor(coreCol)
                }
            }
        }

        // Show Ghost Blueprints dynamically when carrying/hovering un-restored furniture or during Cleaner Sense
        refreshTargetRingsAndGhosts(hoveredFurnId)

        // Priority 4: 3-Stage Cyber Forensic Cleaning (extracted so ART JIT compiles updateFrame() natively below 16k dex ops!)
        val cleanRes = stepActiveForensicCleaning(
            dt = dt,
            assets = assets,
            input = input,
            snap = snap,
            worldPosStage = worldPosStage,
            rightHandWorld = rightHandWorld,
            rightDirWorld = rightDirWorld,
            tipWorld = tipWorld,
            consumedActionForProp = consumedActionForProp,
            initialPrompt = prompt,
        )
        prompt = cleanRes.prompt

        // Priority 5: Equip Spring, 3D Waypoint Beacon, QA Driver, Narrative/Onboarding & Floating HUD Prompt
        stepActivePostUpdateAndHud(
            dt = dt,
            assets = assets,
            input = input,
            snap = snap,
            worldPosStage = worldPosStage,
            extractCenter = extractCenter,
            facingFwdX = facingFwdX,
            facingFwdZ = facingFwdZ,
            isGameplayActive = isGameplayActive,
            prompt = prompt,
            promptAnchorWorld = promptAnchorWorld,
            cleanRes = cleanRes,
        )
    }

    private data class CleaningFrameResult(
        val isScrubbingNow: Boolean,
        val waterJetActive: Boolean,
        val foamSprayActive: Boolean,
        val vacVortexActive: Boolean,
        val prompt: String?,
    )

    private fun stepActiveForensicCleaning(
        dt: Float,
        assets: BuiltCrimeScene,
        input: com.pico.crimescenecleaner.locomotion.RigInputFrame,
        snap: GameStateSnapshot,
        worldPosStage: Vector3,
        rightHandWorld: Vector3,
        rightDirWorld: Vector3,
        tipWorld: Vector3,
        consumedActionForProp: Boolean,
        initialPrompt: String?,
    ): CleaningFrameResult {
        var prompt = initialPrompt
        // Priority 4: 3-Stage Cyber Forensic Cleaning (BIO-FOAM GUN -> PRESSURE WASHER -> CYBER VAC-X9) + Live 3D Aim Reticle
        var isScrubbingNow = false
        var waterJetActive = false
        var waterFanActive = false
        var foamSprayActive = false
        var vacVortexActive = false
        val isCleaningTool = ToolPermissionPolicy.canCleanBlood(store.current.activeTool)

        if (isCleaningTool && !snap.tabletVisible && !snap.missionCompleted) {
            val mods = upgradeModifiers
            val rayLen = when (snap.activeTool) {
                ToolType.FOAM_GUN -> 3.25f
                ToolType.WASHER -> 3.65f + mods.washerRangeBonusM
                ToolType.MOP -> 3.45f
                else -> 1.85f
            }
            val brushRadius = when (snap.activeTool) {
                ToolType.FOAM_GUN -> 0.42f * mods.foamRadiusMult
                ToolType.WASHER -> 0.36f * mods.washerRadiusMult
                ToolType.MOP -> 0.62f * mods.vacRadiusMult
                else -> 0.22f
            }

            val washerNozzleLocal = Vector3(0f, 0.020f, -0.561f)
            val foamNozzleLocal = Vector3(0f, 0.024f, -0.322f)
            val vacNozzleLocal = Vector3(0f, 0.016f, -0.361f)
            val activeNozzleLocal = when (snap.activeTool) {
                ToolType.FOAM_GUN -> foamNozzleLocal
                ToolType.MOP -> vacNozzleLocal
                else -> washerNozzleLocal
            }
            val nozzleOffsetStage = input.rightAimRotStage.rotateVector(activeNozzleLocal)
            val nozzleWorld = rig.stagePointToWorld(
                Vector3(
                    input.rightHandStagePos.x + nozzleOffsetStage.x,
                    input.rightHandStagePos.y + nozzleOffsetStage.y,
                    input.rightHandStagePos.z + nozzleOffsetStage.z,
                ),
                worldPosStage,
            )
            // Zero-parallax ray strictly collinear with tool nozzle & volumetric beam!
            val cleanRayOrigin = when (snap.activeTool) {
                ToolType.WASHER -> Vector3(
                    nozzleWorld.x - rightDirWorld.x * 0.25f,
                    nozzleWorld.y - rightDirWorld.y * 0.25f,
                    nozzleWorld.z - rightDirWorld.z * 0.25f,
                )
                ToolType.FOAM_GUN, ToolType.MOP -> Vector3(
                    nozzleWorld.x - rightDirWorld.x * 0.16f,
                    nozzleWorld.y - rightDirWorld.y * 0.16f,
                    nozzleWorld.z - rightDirWorld.z * 0.16f,
                )
                else -> rightHandWorld
            }
            var aimHit = raycastCleanable(cleanRayOrigin, rightDirWorld, rayLen)
            if (aimHit == null && snap.activeTool == ToolType.MOP) {
                if (abs(tipWorld.y) < 0.34f) {
                    aimHit = CleanSurfaceHit(Vector3(tipWorld.x, 0.005f, tipWorld.z), isWall = false)
                } else {
                    val nearWall = anchors.cleanableSurfaces.firstOrNull { s ->
                        !s.isFloor && abs(tipWorld.z - s.minZ) < 0.34f && tipWorld.x in s.minX..s.maxX && tipWorld.y in s.yBottom..s.yTop
                    }
                    if (nearWall != null) {
                        aimHit = CleanSurfaceHit(Vector3(tipWorld.x, tipWorld.y, nearWall.minZ), isWall = true)
                    }
                }
            }

            updateAimReticle(aimHit, brushRadius, snap.activeTool, snap.activeToolDirtiness, assets)

            val effectiveRightTrigger = maxOf(input.rightTriggerValue, if (qaToolFireTimerSec > 0f) 0.95f else 0f)
            if (qaToolFireTimerSec > 0f) {
                qaToolFireTimerSec = (qaToolFireTimerSec - dt).coerceAtLeast(0f)
                if (snap.activeTool == ToolType.GRAV_PICKER) {
                    val orbCenter = Vector3(
                        nozzleWorld.x + rightDirWorld.x * 1.45f,
                        (nozzleWorld.y + rightDirWorld.y * 1.45f).coerceAtLeast(0.55f),
                        nozzleWorld.z + rightDirWorld.z * 1.45f,
                    )
                    assets.particles.updateGravOrbit(orbCenter)
                }
            }
            if (!consumedActionForProp) {
                when (snap.activeTool) {
                    ToolType.FOAM_GUN -> {
                        if (effectiveRightTrigger > 0.20f) {
                            if (snap.foamCanister > 0.03f) {
                                foamSprayActive = true
                                sprayVfxPhase += dt
                                val sprayLen = if (aimHit != null) {
                                    dist3(nozzleWorld, aimHit.worldPos).coerceIn(0.24f, 3.25f)
                                } else {
                                    2.25f
                                }
                                val wPulse = 0.92f + 0.20f * sin(sprayVfxPhase * 28f)
                                val hPulse = 0.92f + 0.18f * cos(sprayVfxPhase * 24f)
                                assets.foamSprayBeamEntity.apply {
                                    if (!enabled) enabled = true
                                    setModelVisibleRecursive(this, true)
                                    components.get<TransformComponent>()?.apply {
                                        position = foamNozzleLocal
                                        eulerAngles = EulerAngles(0f, 0f, (sprayVfxPhase * 235f) % 360f)
                                        scaleVector = Vector3(wPulse, hPulse, sprayLen)
                                    }
                                }
                                assets.foamGunToolEntity.components.get<TransformComponent>()?.apply {
                                    position = Vector3(0f, 0f, 0.006f + 0.003f * sin(sprayVfxPhase * 42f))
                                    eulerAngles = EulerAngles(0.9f * sin(sprayVfxPhase * 32f), 0f, 0f)
                                }
                                assets.audioEngine.playFoamSpray()
                                val nextCanister = (snap.foamCanister - 0.060f * dt).coerceAtLeast(0f)

                                if (aimHit != null) {
                                    val hp = aimHit.worldPos
                                    // Always billow lush rising neon-mint bio-foam bubbles right on impact!
                                    assets.particles.triggerFoamSpray(hp, aimHit.isWall)
                                    val strength = (0.94f * (0.55f + dt * 13f) * mods.foamStrengthMult).coerceIn(0.45f, 1.0f)
                                    val outcome = assets.bloodSurface.scrubWorld(hp.x, hp.y, hp.z, brushRadius, strength, 0f, mode = ScrubMode.FOAM)
                                    val dissolvedAny = outcome.dissolvedStubbornUnits > 0
                                    val hapticSpec = CarryPhysicsSolver.foamSprayHaptic(
                                        hittingBlood = dissolvedAny || outcome.cleanedAlphaUnits > 0,
                                        tankNormalized = nextCanister,
                                    )
                                    throttledScrubHapticSpec(hapticSpec)
                                    if (dissolvedAny || outcome.cleanedAlphaUnits > 0) {
                                        if (dissolvedAny) {
                                            assets.audioEngine.playStubbornDissolve()
                                        }
                                        assets.bloodSurface.clearResidualIfComplete()
                                        val newRem = assets.bloodSurface.totalBloodWeight().toInt()
                                        val newPct = assets.bloodSurface.cleanedPercent()
                                        val remStubborn = assets.bloodSurface.totalStubbornWeight() > 0L
                                        val remWashWater = assets.bloodSurface.totalWashWaterWeight() > 0L
                                        store.update {
                                            it.copy(
                                                foamCanister = nextCanister,
                                                bloodRemainingWeight = newRem,
                                                bloodCleanedPercent = newPct,
                                                stubbornBloodRemaining = remStubborn,
                                                washWaterRemaining = remWashWater,
                                            )
                                        }
                                        accumulateOvercharge(outcome.cleanedAlphaUnits + outcome.dissolvedStubbornUnits)
                                        if (dissolvedAny && !remStubborn && !stubbornDissolvedCelebrated) {
                                            stubbornDissolvedCelebrated = true
                                            celebrateMilestone("✓ 全部顽固凝血块已溶解！切【高压水枪】冲净厚血！")
                                        } else if (newPct >= 100 && !bloodCompleteCelebrated) {
                                            bloodCompleteCelebrated = true
                                            celebrateMilestone("✓ 全部现场血迹已彻底清理完毕！(100%)")
                                            checkAutoComplete()
                                        }
                                    } else {
                                        store.update { it.copy(foamCanister = nextCanister) }
                                    }
                                } else {
                                    throttledScrubHapticSpec(CarryPhysicsSolver.foamSprayHaptic(false, nextCanister))
                                    store.update { it.copy(foamCanister = nextCanister) }
                                }
                            } else {
                                prompt = "生物酶泡沫瓶充压中… 松开扳机 1 秒自动回压"
                            }
                        } else if (snap.foamCanister < 1f) {
                            store.update { it.copy(foamCanister = (it.foamCanister + 0.45f * dt).coerceAtMost(1f)) }
                        }
                    }

                    ToolType.WASHER -> {
                        if (effectiveRightTrigger > 0.20f) {
                            if (snap.washerPressure > 0.03f) {
                                // Realistic pressurized aerated flat-fan water sheet (NO artificial lightsaber spin!)
                                waterJetActive = true
                                sprayVfxPhase += dt
                                val jetLen = if (aimHit != null) {
                                    dist3(nozzleWorld, aimHit.worldPos).coerceIn(0.25f, 3.65f)
                                } else {
                                    2.75f
                                }
                                val trigPower = ((effectiveRightTrigger - 0.20f) / 0.80f).coerceIn(0.35f, 1.0f)
                                val widthFlutter = (0.78f + 0.22f * trigPower) * (0.94f + 0.14f * sin(sprayVfxPhase * 58f))
                                val heightFlutter = (0.78f + 0.22f * trigPower) * (0.95f + 0.12f * cos(sprayVfxPhase * 49f))
                                val fanJitterRoll = 3.2f * sin(sprayVfxPhase * 46f)
                                assets.waterJetBeamEntity.apply {
                                    if (!enabled) enabled = true
                                    setModelVisibleRecursive(this, true)
                                    components.get<TransformComponent>()?.apply {
                                        position = washerNozzleLocal
                                        eulerAngles = EulerAngles(0f, 0f, fanJitterRoll)
                                        scaleVector = Vector3(widthFlutter, heightFlutter, jetLen)
                                    }
                                }
                                assets.washerToolEntity.components.get<TransformComponent>()?.apply {
                                    position = Vector3(0f, 0f, (0.006f + 0.006f * trigPower) + 0.004f * sin(sprayVfxPhase * 68f))
                                    eulerAngles = EulerAngles((1.0f + 0.8f * trigPower) * sin(sprayVfxPhase * 48f), 0f, 0f)
                                }
                                assets.audioEngine.playWasherSpray()
                                val isIgnitionKick = !washerTriggerWasActive
                                washerTriggerWasActive = true
                                val nextPressure = (snap.washerPressure - 0.075f * dt).coerceAtLeast(0f)

                                if (aimHit != null) {
                                    val hp = aimHit.worldPos
                                    waterFanActive = true
                                    val fanScale = 0.92f + 0.18f * sin(sprayVfxPhase * 44f)
                                    assets.waterSplashFanEntity.apply {
                                        if (!enabled) enabled = true
                                        setModelVisibleRecursive(this, true)
                                        components.get<TransformComponent>()?.apply {
                                            if (aimHit.isWall) {
                                                position = Vector3(hp.x, hp.y.coerceIn(0.85f, 2.25f), hp.z + 0.018f)
                                                eulerAngles = EulerAngles(90f, (sprayVfxPhase * 220f) % 360f, 0f)
                                            } else {
                                                position = Vector3(hp.x, 0.015f, hp.z)
                                                eulerAngles = EulerAngles(0f, (sprayVfxPhase * 220f) % 360f, 0f)
                                            }
                                            scaleVector = Vector3(fanScale, 0.92f + 0.22f * cos(sprayVfxPhase * 52f), fanScale)
                                        }
                                    }
                                    val strength = (0.98f * (0.58f + dt * 14f) * mods.washerStrengthMult).coerceIn(0.48f, 1.0f)
                                    val outcome = assets.bloodSurface.scrubWorld(hp.x, hp.y, hp.z, brushRadius, strength, 0f, mode = ScrubMode.WASHER)
                                    // Natural wash-off mist tint: diluted pinkish-crimson spray while lifting blood -> translucent mist-white when clean!
                                    val isBloodySplash = outcome.cleanedAlphaUnits > 0
                                    if (isBloodySplash != lastSplashBloody) {
                                        lastSplashBloody = isBloodySplash
                                        assets.waterSplashFanMaterial?.apply {
                                            if (isBloodySplash) {
                                                setBaseColor(Color4(0.92f, 0.44f, 0.48f, 0.88f))
                                                setEmissiveColor(Color4(0.28f, 0.08f, 0.10f, 1.0f))
                                            } else {
                                                setBaseColor(Color4(0.95f, 0.98f, 1.0f, 0.85f))
                                                setEmissiveColor(Color4(0.22f, 0.24f, 0.26f, 1.0f))
                                            }
                                        }
                                    }
                                    assets.particles.triggerWasherJet(hp, aimHit.isWall)
                                    if (outcome.blockedByStubborn) {
                                        prompt = "顽固血块：水枪无法冲散 · 按 A/B 切【生物泡沫枪】溶解"
                                        throttledScrubHaptic(HandControllerHapticType(level = 92, frequency = 110, duration = 24))
                                    } else {
                                        // 3-tier dynamic washer haptic: ignition kick -> strong blood-blast rumble -> subtle floor hum -> low-tank sputter!
                                        val spec = CarryPhysicsSolver.washerSprayHaptic(
                                            isInitialTriggerBurst = isIgnitionKick,
                                            pressureNormalized = nextPressure,
                                            hittingBlood = outcome.cleanedAlphaUnits > 0,
                                        )
                                        if (isIgnitionKick) pulseHapticSpec(HandController.Right, spec) else throttledScrubHapticSpec(spec)
                                    }
                                    if (outcome.cleanedAlphaUnits > 0) {
                                        onboardingWashedBlood = true
                                        assets.bloodSurface.clearResidualIfComplete()
                                        val newRem = assets.bloodSurface.totalBloodWeight().toInt()
                                        val newPct = assets.bloodSurface.cleanedPercent()
                                        val remStubborn = assets.bloodSurface.totalStubbornWeight() > 0L
                                        val remThick = assets.bloodSurface.totalThickBloodWeight()
                                        val remWashWater = assets.bloodSurface.totalWashWaterWeight() > 0L
                                        store.update {
                                            it.copy(
                                                washerPressure = nextPressure,
                                                bloodRemainingWeight = newRem,
                                                bloodCleanedPercent = newPct,
                                                stubbornBloodRemaining = remStubborn,
                                                washWaterRemaining = remWashWater,
                                            )
                                        }
                                        accumulateOvercharge(outcome.cleanedAlphaUnits)
                                        if (newPct >= 100 && !bloodCompleteCelebrated) {
                                            bloodCompleteCelebrated = true
                                            celebrateMilestone("✓ 全部现场血迹已彻底冲洗干净！(100%)")
                                            checkAutoComplete()
                                        } else if (!remStubborn && remThick == 0L && remWashWater && !thickBloodClearedCelebrated) {
                                            thickBloodClearedCelebrated = true
                                            celebrateMilestone("✓ 厚血泊已冲散！切【脉冲吸污仪】大口径吸干血水并紫外烘干！")
                                        }
                                    } else {
                                        if (!outcome.blockedByStubborn && !aimHit.isWall && assets.bloodSurface.sampleWashWaterAtWorld(hp.x, hp.y, hp.z) > 18) {
                                            prompt = "稀释血水：按 A/B 切【脉冲吸污仪】吸干地面血水"
                                        }
                                        store.update { it.copy(washerPressure = nextPressure) }
                                    }
                                } else {
                                    val spec = CarryPhysicsSolver.washerSprayHaptic(
                                        isInitialTriggerBurst = isIgnitionKick,
                                        pressureNormalized = nextPressure,
                                        hittingBlood = false,
                                    )
                                    if (isIgnitionKick) pulseHapticSpec(HandController.Right, spec) else throttledScrubHapticSpec(spec)
                                    store.update { it.copy(washerPressure = nextPressure) }
                                }
                            } else {
                                washerTriggerWasActive = false
                                prompt = "水压蓄能中… 请松开扳机 1 秒自动恢复"
                            }
                        } else {
                            washerTriggerWasActive = false
                            if (snap.washerPressure < 1f) {
                                store.update { it.copy(washerPressure = (it.washerPressure + 0.55f * dt).coerceAtMost(1f)) }
                            }
                        }
                    }

                    ToolType.MOP -> {
                        val dirtiness = snap.mopDirtiness
                        val activeTrigger = effectiveRightTrigger > 0.20f
                        if (activeTrigger) {
                            vacVortexActive = true
                            sprayVfxPhase += dt
                            vacTurbineSpinDeg = (vacTurbineSpinDeg + dt * 1680f) % 360f
                            assets.vacTurbineEntity?.components?.get<TransformComponent>()?.eulerAngles =
                                EulerAngles(vacTurbineSpinDeg, 0f, 0f)

                            val vacLen = if (aimHit != null) {
                                dist3(nozzleWorld, aimHit.worldPos).coerceIn(0.28f, 3.45f)
                            } else {
                                2.35f
                            }
                            val wPulse = 0.94f + 0.14f * sin(sprayVfxPhase * 42f)
                            val hPulse = 0.94f + 0.12f * cos(sprayVfxPhase * 37f)
                            assets.vacVortexBeamEntity.apply {
                                if (!enabled) enabled = true
                                setModelVisibleRecursive(this, true)
                                components.get<TransformComponent>()?.apply {
                                    position = vacNozzleLocal
                                    eulerAngles = EulerAngles(0f, 0f, (-sprayVfxPhase * 460f) % 360f)
                                    scaleVector = Vector3(wPulse, hPulse, vacLen)
                                }
                            }
                            // Crisp high-RPM cyberpunk turbine vibration on tool body
                            assets.mopToolEntity.components.get<TransformComponent>()?.apply {
                                position = Vector3(0f, 0f, -0.004f + 0.0025f * sin(sprayVfxPhase * 74f))
                                eulerAngles = EulerAngles(0.75f * sin(sprayVfxPhase * 52f), 0f, 0.55f * cos(sprayVfxPhase * 48f))
                            }
                            assets.audioEngine.playScrub()

                            var vortexMode = 0 // 0=idle cyan, 1=active emerald-sludge suction, 2=full tank red warning
                            if (aimHit != null) {
                                val hp = aimHit.worldPos
                                isScrubbingNow = true
                                val outcome = assets.bloodSurface.scrubWorld(
                                    wx = hp.x,
                                    wy = hp.y,
                                    wz = hp.z,
                                    brushRadiusMeters = brushRadius,
                                    cleanStrength = (0.88f * (0.55f + dt * 14f) * mods.vacStrengthMult).coerceIn(0.46f, 1.0f),
                                    toolDirtiness = dirtiness,
                                    mode = ScrubMode.MOP,
                                )
                                if (outcome.blockedByStubborn) {
                                    vortexMode = 2
                                    prompt = "顽固血块：无法直接吸除 · 按 A/B 切【生物泡沫枪】溶解"
                                    val spec = CarryPhysicsSolver.vacSuctionHaptic(hittingLiquid = false, dirtinessNormalized = dirtiness, blockedOrFull = true)
                                    throttledScrubHaptic(HandControllerHapticType(level = spec.level, frequency = spec.frequency, duration = spec.durationMs))
                                } else if (outcome.blockedByDryBlood && outcome.moppedWashWaterUnits == 0 && outcome.cleanedAlphaUnits == 0) {
                                    vortexMode = 2
                                    prompt = "凝固血迹：按 A/B 切【高压水枪】先冲散再吸干"
                                    val nowMsDry = SystemClock.uptimeMillis()
                                    if (nowMsDry - lastContinuousVfxMs >= 160L) {
                                        lastContinuousVfxMs = nowMsDry
                                        assets.particles.triggerOverchargeBurst(Vector3(hp.x, hp.y + 0.03f, hp.z), isShardPickup = false)
                                    }
                                    val spec = CarryPhysicsSolver.vacSuctionHaptic(hittingLiquid = false, dirtinessNormalized = dirtiness, blockedOrFull = true)
                                    throttledScrubHaptic(HandControllerHapticType(level = spec.level, frequency = spec.frequency, duration = spec.durationMs))
                                } else if (outcome.smeared) {
                                    vortexMode = 2
                                    prompt = "吸污仓已满：靠近黄色排污桶（1m 内）按住扳机排污"
                                    val spec = CarryPhysicsSolver.vacSuctionHaptic(hittingLiquid = false, dirtinessNormalized = 1f, blockedOrFull = true)
                                    throttledScrubHaptic(HandControllerHapticType(level = spec.level, frequency = spec.frequency, duration = spec.durationMs))
                                } else if (outcome.cleanedAlphaUnits > 0) {
                                    vortexMode = 1
                                    onboardingVackedBlood = true
                                    assets.bloodSurface.clearResidualIfComplete()
                                    val newDirt = (dirtiness + outcome.dirtAbsorbed * 0.78f * mods.vacDirtBuildMult).coerceIn(0f, 1f)
                                    val newRem = assets.bloodSurface.totalBloodWeight().toInt()
                                    val newPct = assets.bloodSurface.cleanedPercent()
                                    val remStubborn = assets.bloodSurface.totalStubbornWeight() > 0L
                                    val remWashWater = assets.bloodSurface.totalWashWaterWeight() > 0L
                                    assets.particles.triggerVacSuction(
                                        fromFloorWorld = hp,
                                        toNozzleWorld = nozzleWorld,
                                        drinkingWashWater = outcome.moppedWashWaterUnits > 0 || outcome.cleanedAlphaUnits > 0,
                                    )
                                    store.update { st ->
                                        st.copy(
                                            mopDirtiness = newDirt,
                                            bloodRemainingWeight = newRem,
                                            bloodCleanedPercent = newPct,
                                            stubbornBloodRemaining = remStubborn,
                                            washWaterRemaining = remWashWater,
                                            statusToast = if (newDirt >= BloodMaskTile.SMEAR_THRESHOLD) "🚨 吸污仓已满！瞄准黄桶按扳机排污" else st.statusToast,
                                        )
                                    }
                                    accumulateOvercharge(outcome.cleanedAlphaUnits)
                                    refreshMaterialsAndBucket()
                                    // Dynamic turbine-pitch suction haptic: ramps 132Hz -> 288Hz as tank fills!
                                    val vacSpec = CarryPhysicsSolver.vacSuctionHaptic(
                                        hittingLiquid = outcome.moppedWashWaterUnits > 0 || outcome.cleanedAlphaUnits > 0,
                                        dirtinessNormalized = newDirt,
                                    )
                                    throttledScrubHaptic(HandControllerHapticType(level = vacSpec.level, frequency = vacSpec.frequency, duration = vacSpec.durationMs))
                                    if (newPct >= 100 && !bloodCompleteCelebrated) {
                                        bloodCompleteCelebrated = true
                                        celebrateMilestone("✓ 全部血迹与残余血水已彻底吸干紫外烘干！(100%)")
                                        checkAutoComplete()
                                    }
                                } else {
                                    // Smooth light vacuum airflow hum + cyan plasma suction pull over clean floor
                                    assets.particles.triggerVacSuction(hp, nozzleWorld, drinkingWashWater = false)
                                    val idleSpec = CarryPhysicsSolver.vacSuctionHaptic(hittingLiquid = false, dirtinessNormalized = dirtiness)
                                    throttledScrubHaptic(HandControllerHapticType(level = idleSpec.level, frequency = idleSpec.frequency, duration = idleSpec.durationMs))
                                    throttledScrubHaptic(HandControllerHapticType(level = 42, frequency = 250, duration = 14))
                                }
                            } else {
                                throttledScrubHaptic(HandControllerHapticType(level = 36, frequency = 250, duration = 12))
                            }

                            if (vortexMode != lastVacVortexMode) {
                                lastVacVortexMode = vortexMode
                                val (vBase, vEm, vOp) = when (vortexMode) {
                                    1 -> Triple(Color4(0.16f, 1.0f, 0.68f, 0.82f), Color4(0.14f, 1.0f, 0.68f, 1f), 0.82f)
                                    2 -> Triple(Color4(1.0f, 0.22f, 0.26f, 0.78f), Color4(1.0f, 0.16f, 0.18f, 1f), 0.78f)
                                    else -> Triple(Color4(0.28f, 0.78f, 1.0f, 0.68f), Color4(0.42f, 0.48f, 1.0f, 1f), 0.68f)
                                }
                                assets.vacVortexMaterial?.apply {
                                    setBaseColor(vBase)
                                    setEmissiveColor(vEm)
                                    setOpacity(vOp)
                                }
                            }
                        }
                    }

                    ToolType.GRAV_PICKER -> Unit
                }
            }
        } else {
            setScaleVisible(assets.aimReticleEntity, false)
        }

        // Disable inactive volumetric spray meshes immediately so GPU cost is strictly 0 when idle
        if (!waterJetActive && assets.waterJetBeamEntity.enabled) {
            setScaleVisible(assets.waterJetBeamEntity, false)
            assets.washerToolEntity.components.get<TransformComponent>()?.apply {
                position = Vector3.ZERO
                eulerAngles = EulerAngles(0f, 0f, 0f)
            }
        }
        if (!waterFanActive && assets.waterSplashFanEntity.enabled) {
            setScaleVisible(assets.waterSplashFanEntity, false)
        }
        if (!foamSprayActive && assets.foamSprayBeamEntity.enabled) {
            setScaleVisible(assets.foamSprayBeamEntity, false)
            assets.foamGunToolEntity.components.get<TransformComponent>()?.apply {
                position = Vector3.ZERO
                eulerAngles = EulerAngles(0f, 0f, 0f)
            }
        }
        if (!vacVortexActive && assets.vacVortexBeamEntity.enabled) {
            setScaleVisible(assets.vacVortexBeamEntity, false)
            assets.mopToolEntity.components.get<TransformComponent>()?.apply {
                position = Vector3.ZERO
                eulerAngles = EulerAngles(0f, 0f, 0f)
            }
        }

        // Live rear pressure LED indicator on Pressure Washer / Bio-Foam Gun (only sync material IPC on bucket change!)
        if (snap.activeTool == ToolType.WASHER) {
            val p = store.current.washerPressure
            val ledBucket = when {
                p > 0.45f -> 2
                p > 0.18f -> 1
                else -> if (sin(elapsedAccum * 16f) > 0f) 0 else -1
            }
            if (ledBucket != lastWasherLedBucket) {
                lastWasherLedBucket = ledBucket
                assets.washerLedMaterial?.apply {
                    val ledCol = when (ledBucket) {
                        2 -> Color4(0.14f, 0.96f, 0.66f, 1f)
                        1 -> Color4(0.98f, 0.74f, 0.14f, 1f)
                        0 -> Color4(1.0f, 0.16f, 0.16f, 1f)
                        else -> Color4(0.32f, 0.04f, 0.04f, 1f)
                    }
                    setBaseColor(ledCol)
                    setEmissiveColor(ledCol)
                }
            }
        } else if (snap.activeTool == ToolType.FOAM_GUN) {
            val f = store.current.foamCanister
            val fBucket = when {
                f > 0.45f -> 2
                f > 0.18f -> 1
                else -> if (sin(elapsedAccum * 16f) > 0f) 0 else -1
            }
            if (fBucket != lastFoamLedBucket) {
                lastFoamLedBucket = fBucket
                val col = when (fBucket) {
                    2 -> Color4(0.14f, 0.96f, 0.88f, 1f)
                    1 -> Color4(0.98f, 0.78f, 0.16f, 1f)
                    0 -> Color4(1.0f, 0.18f, 0.18f, 1f)
                    else -> Color4(0.26f, 0.04f, 0.04f, 1f)
                }
                assets.foamLedMaterial?.apply { setBaseColor(col); setEmissiveColor(col) }
                assets.foamTankMaterial?.setEmissiveColor(
                    if (fBucket >= 2) Color4(0.08f, 0.68f, 0.62f, 1f) else Color4(0.35f, 0.24f, 0.05f, 1f)
                )
            }
        }
        return CleaningFrameResult(
            isScrubbingNow = isScrubbingNow,
            waterJetActive = waterJetActive,
            foamSprayActive = foamSprayActive,
            vacVortexActive = vacVortexActive,
            prompt = prompt,
        )
    }

    private fun stepActivePostUpdateAndHud(
        dt: Float,
        assets: BuiltCrimeScene,
        input: com.pico.crimescenecleaner.locomotion.RigInputFrame,
        snap: GameStateSnapshot,
        worldPosStage: Vector3,
        extractCenter: Vector3,
        facingFwdX: Float,
        facingFwdZ: Float,
        isGameplayActive: Boolean,
        prompt: String?,
        promptAnchorWorld: Vector3,
        cleanRes: CleaningFrameResult,
    ) {
        val isScrubbingNow = cleanRes.isScrubbingNow
        val waterJetActive = cleanRes.waterJetActive
        val foamSprayActive = cleanRes.foamSprayActive
        val vacVortexActive = cleanRes.vacVortexActive

        // Tactile spring-draw animation when switching tools (A/B buttons)
        val equipOff = toolEquipSpring.step(dt)
        val activeToolEnt = when (store.current.activeTool) {
            ToolType.FOAM_GUN -> assets.foamGunToolEntity
            ToolType.WASHER -> assets.washerToolEntity
            ToolType.MOP -> assets.mopToolEntity
            ToolType.GRAV_PICKER -> assets.gravPickerToolEntity
        }
        if (toolEquipSpring.isAnimating) {
            activeToolEnt?.components?.get<TransformComponent>()?.apply {
                position = Vector3(0f, equipOff.offsetY, equipOff.offsetZ)
                eulerAngles = EulerAngles(equipOff.pitchDeg, 0f, 0f)
            }
        } else if (!waterJetActive && !foamSprayActive && !vacVortexActive && !isScrubbingNow) {
            activeToolEnt?.components?.get<TransformComponent>()?.apply {
                position = Vector3.ZERO
                eulerAngles = EulerAngles(0f, 0f, 0f)
            }
        }

        // Guided 3D Objective Waypoint Beacon (Crisp bobbing 3D diamond chevron + particle shimmer!)
        var beaconColor = Color4(1.0f, 0.82f, 0.22f, 0.88f)
        val exitBeaconPos = Vector3(episodeSpec.exitSwitchPos.x, episodeSpec.exitSwitchPos.y + 0.08f, episodeSpec.exitSwitchPos.z - 0.16f)
        val guidedBeaconTarget: Vector3? = when {
            snap.missionCompleted || snap.missionPhase != MissionPhase.ACTIVE -> null
            snap.pressureTier == PressureTier.CRITICAL_15S && snap.readyForSafeExtraction -> {
                beaconColor = Color4(0.14f, 1.0f, 0.56f, 0.95f)
                exitBeaconPos
            }
            carryingBody || snap.bagFillCount >= snap.bagCapacity -> {
                beaconColor = Color4(0.18f, 0.98f, 0.56f, 0.92f)
                Vector3(extractCenter.x, 0.35f, extractCenter.z)
            }
            carryingFurniture != null -> {
                beaconColor = Color4(0.18f, 0.92f, 1.0f, 0.88f)
                carryingFurniture?.targetPos
            }
            else -> {
                val nextEvid = assets.props.firstOrNull { !it.completed && it.kind == PropKind.EVIDENCE }
                val bodyRem = assets.props.firstOrNull { !it.completed && it.kind == PropKind.BODY }
                val nextTrash = assets.props.firstOrNull { !it.completed && it.kind == PropKind.TRASH }
                val nextFurn = assets.props.firstOrNull { !it.completed && it.kind == PropKind.FURNITURE }
                when {
                    nextEvid != null -> {
                        beaconColor = Color4(1.0f, 0.82f, 0.22f, 0.90f)
                        nextEvid.entity.components.get<TransformComponent>()?.position
                    }
                    bodyRem != null -> {
                        beaconColor = Color4(0.18f, 0.98f, 0.64f, 0.90f)
                        bodyRem.entity.components.get<TransformComponent>()?.position
                    }
                    snap.bloodCleanedPercent < 100 -> {
                        beaconColor = Color4(1.0f, 0.34f, 0.36f, 0.88f)
                        assets.bloodSurface.findDirtiestTileCenter()
                    }
                    nextTrash != null -> {
                        beaconColor = Color4(0.74f, 0.98f, 0.24f, 0.88f)
                        nextTrash.entity.components.get<TransformComponent>()?.position
                    }
                    snap.bagFillCount > 0 -> {
                        beaconColor = Color4(0.18f, 0.98f, 0.56f, 0.92f)
                        Vector3(extractCenter.x, 0.35f, extractCenter.z)
                    }
                    nextFurn != null -> {
                        beaconColor = Color4(0.24f, 0.86f, 1.0f, 0.88f)
                        nextFurn.entity.components.get<TransformComponent>()?.position
                    }
                    !snap.mechanismCompleted -> {
                        beaconColor = Color4(1.0f, 0.24f, 0.62f, 0.94f)
                        Vector3(episodeSpec.mechanismPos.x, episodeSpec.mechanismPos.y, episodeSpec.mechanismPos.z)
                    }
                    else -> {
                        // Everything 100% clean -> guide player straight to the Foyer Exit Evac Switch!
                        beaconColor = Color4(0.14f, 1.0f, 0.56f, 0.95f)
                        exitBeaconPos
                    }
                }
            }
        }
        val beaconTarget = if (!snap.tabletVisible && !waterJetActive && !foamSprayActive && !vacVortexActive) guidedBeaconTarget else null
        assets.particles.updateSenseBeacon(beaconTarget != null && snap.cleanerSenseActive, beaconTarget)
        if (beaconTarget != null) {
            beaconPhase += dt
            val bobY = 0.54f + 0.08f * sin(beaconPhase * 3.4f)
            val targetBaseY = beaconTarget.y.coerceAtLeast(0.05f)
            assets.waypointBeaconEntity.apply {
                if (!enabled) enabled = true
                setModelVisibleRecursive(this, true)
                components.get<TransformComponent>()?.apply {
                    position = Vector3(beaconTarget.x, targetBaseY + bobY, beaconTarget.z)
                    eulerAngles = EulerAngles(0f, (beaconPhase * 78f) % 360f, 0f)
                    scaleVector = Vector3(1.1f, 1.1f, 1.1f)
                }
            }
            assets.waypointBeaconMaterial?.apply {
                setBaseColor(beaconColor)
                setEmissiveColor(beaconColor)
            }
        } else if (assets.waypointBeaconEntity.enabled) {
            setScaleVisible(assets.waypointBeaconEntity, false)
        }

        // Step DarkSweep Cyberpunk Timers & Expanding Hologram Shockwaves (Optic Ping + Overcharge Purge)
        stepCyberpunkWavesAndTimers(dt, assets)

        // Optional QA Auto-Playtest Driver (ONLY runs when explicitly requested by adb broadcast!)
        if (qaDroneShowcaseRequested) {
            qaDroneShowcaseRequested = false
            runQaDroneShowcaseOnFrame(assets)
            return
        }
        if (qaActiveOpsRequested) {
            qaActiveOpsRequested = false
            runQaActiveOpsOnFrame(assets)
            return
        }
        qaVerdictPreviewMode?.let { passed ->
            qaVerdictPreviewMode = null
            runQaVerdictPreviewOnFrame(passed, assets)
            return
        }
        qaToolShowcaseTag?.let { tag ->
            qaToolShowcaseTag = null
            runQaToolShowcaseOnFrame(tag, assets)
            return
        }
        qaWalkPoseSpec?.let { sp ->
            qaWalkPoseSpec = null
            runQaWalkPoseOnFrame(sp)
            return
        }
        if (qaRealExtractRequested) {
            qaRealExtractRequested = false
            runQaRealExtractOnFrame(assets)
            return
        }
        if (qaAutoPlayRequested) {
            qaAutoPlayRequested = false
            qaAutoPlayStage = 0
            qaAutoPlayTimer = 0f
            Log.i(TAG, "[QA_PLAYTEST] Starting live end-to-end Swan playthrough...")
        }
        if (qaAutoPlayStage >= 0) {
            stepLiveQaAutoPlaytest(dt, assets)
        }

        assets.bloodSurface.tickWetnessEvaporation(dt)
        assets.bloodSurface.flushDirtyTextures()

        // Transient tool-switch, noir radio dispatch & milestone celebration floating banner (never blocks prop prompts!)
        if (transientBannerTimerSec > 0f) {
            transientBannerTimerSec = (transientBannerTimerSec - dt).coerceAtLeast(0f)
            if (transientBannerTimerSec <= 0f) transientBannerText = null
        }
        val narrativeCue = narrativeDirector.update(
            dtSeconds = dt,
            state = store.current,
            canDisplayNow = (!snap.tabletVisible || snap.missionCompleted) && transientBannerTimerSec <= 0.05f,
        )
        if (narrativeCue != null) {
            when (narrativeCue.audioCue) {
                NarrativeAudioCue.PHONE_RING -> assets.audioEngine.playPhoneRing()
                NarrativeAudioCue.RADIO_DISPATCH -> assets.audioEngine.playRadioDispatch()
                NarrativeAudioCue.NONE -> Unit
            }
            if (narrativeCue.hapticBuzz) {
                pulseHaptic(HandController.Left, HandControllerHapticType(level = 140, frequency = 165, duration = 70))
            }
            showTransientBanner(narrativeCue.text, narrativeCue.durationSec)
            store.update { it.copy(statusToast = narrativeCue.text) }
            Log.i(TAG, "[NARRATIVE] cue=${narrativeCue.id} audio=${narrativeCue.audioCue}")
        }
        val evaluatedOnbStep = OnboardingGuide.evaluateStep(
            enabled = store.current.onboardingEnabled,
            currentStep = store.current.onboardingStep,
            state = store.current,
            usedUvOnce = onboardingUsedUv,
            washedBloodOnce = onboardingWashedBlood,
            vackedBloodOnce = onboardingVackedBlood,
        )
        if (evaluatedOnbStep != store.current.onboardingStep) {
            store.update { it.copy(onboardingStep = evaluatedOnbStep) }
            if (evaluatedOnbStep == OnboardingStep.COMPLETED && !onboardingDoneReported && store.current.onboardingEnabled) {
                onboardingDoneReported = true
                onOnboardingCompleted?.invoke()
                showTransientBanner("🎓 新手引导完成！随时可按左 X 紫外感应查看遗漏目标", 3.2f)
            } else if (evaluatedOnbStep != OnboardingStep.COMPLETED) {
                pulseHaptic(HandController.Left, HandControllerHapticType(level = 110, frequency = 195, duration = 26))
            }
        }
        val onboardingBanner = if (isGameplayActive && evaluatedOnbStep != OnboardingStep.COMPLETED && evaluatedOnbStep.prompt.isNotBlank()) {
            "🎓 ${evaluatedOnbStep.badge} · ${evaluatedOnbStep.prompt}"
        } else {
            null
        }
        val displayedPrompt = prompt ?: transientBannerText ?: onboardingBanner
        val eyeWorld = rig.stagePointToWorld(input.hmdPosStage, worldPosStage)
        val safePromptWorld: Vector3
        val promptScale: Float
        if (prompt == null && (transientBannerText != null || onboardingBanner != null)) {
            // Pull banner closer if standing near a wall so it NEVER clips behind walls!
            val wallHit = WorldRaycastSolver.raycastCleanableSurface(
                eyeWorld,
                Vector3(facingFwdX, 0f, facingFwdZ),
                anchors.cleanableSurfaces,
                anchors.fullHeightWallBlockers,
                1.25f,
            )
            val safeDist = ((wallHit?.distance ?: 1.24f) - 0.18f).coerceIn(0.72f, 1.22f)
            // Lift head-locked onboarding & status notifications into upper-peripheral HUD (~13 deg above gaze) so center crosshair stays 100% clear!
            val verticalOffset = if (transientBannerText != null) +0.27f else +0.25f
            safePromptWorld = Vector3(
                eyeWorld.x + facingFwdX * safeDist,
                (eyeWorld.y + verticalOffset).coerceIn(1.25f, 2.38f),
                eyeWorld.z + facingFwdZ * safeDist,
            )
            promptScale = if (transientBannerText != null) 0.72f else 0.68f
        } else {
            // Pull prop prompt 0.24m toward eye & clamp distance so it NEVER clips inside props/walls!
            val toEyeX = eyeWorld.x - promptAnchorWorld.x
            val toEyeY = eyeWorld.y - promptAnchorWorld.y
            val toEyeZ = eyeWorld.z - promptAnchorWorld.z
            val dEye = sqrt(toEyeX * toEyeX + toEyeY * toEyeY + toEyeZ * toEyeZ).coerceAtLeast(0.05f)
            val pull = (0.24f).coerceAtMost(dEye * 0.35f)
            safePromptWorld = Vector3(
                promptAnchorWorld.x + (toEyeX / dEye) * pull,
                (promptAnchorWorld.y + (toEyeY / dEye) * pull).coerceIn(0.45f, 2.15f),
                promptAnchorWorld.z + (toEyeZ / dEye) * pull,
            )
            promptScale = (0.74f + (dEye - pull).coerceIn(0.55f, 2.5f) * 0.20f)
        }

        if (displayedPrompt != store.current.hoveredPrompt) {
            store.update { it.copy(hoveredPrompt = displayedPrompt) }
        }
        val showPrompt = !displayedPrompt.isNullOrBlank() && !snap.tabletVisible
        worldPromptEntity?.apply {
            val wasEnabled = enabled
            if (enabled != showPrompt) enabled = showPrompt
            if (showPrompt) {
                val prevP = smoothedPromptPos
                val finalP = if (!wasEnabled || prevP == null || dist3(prevP, safePromptWorld) > 1.35f) {
                    safePromptWorld
                } else {
                    val alpha = (1f - kotlin.math.exp(-13.5f * dt)).coerceIn(0.12f, 1f)
                    Vector3(
                        prevP.x + (safePromptWorld.x - prevP.x) * alpha,
                        prevP.y + (safePromptWorld.y - prevP.y) * alpha,
                        prevP.z + (safePromptWorld.z - prevP.z) * alpha,
                    )
                }
                smoothedPromptPos = finalP
                components.get<TransformComponent>()?.apply {
                    position = finalP
                    scaleVector = Vector3(promptScale, promptScale, promptScale)
                }
            } else {
                smoothedPromptPos = null
            }
        }
        // Only push Compose redraws to worldPromptPanel when its host Entity is enabled so PXR-HWUI never hits frame-cache timeout!
        if (showPrompt && displayedPrompt != lastPromptSentToPanel) {
            lastPromptSentToPanel = displayedPrompt
            onPromptTextChange?.invoke(displayedPrompt)
        }
    }

    private fun updateSecurityTerminalLed(
        assets: BuiltCrimeScene,
        completed: Boolean,
        hackingActive: Boolean = false,
        wrongNodeFlash: Boolean = false,
    ) {
        val pulse = sin(elapsedAccum * 5.6f) > 0f
        val bucket = when {
            completed -> 2
            wrongNodeFlash -> 4
            hackingActive -> 3
            pulse -> 1
            else -> 0
        }
        if (bucket != lastMechLedBucket) {
            lastMechLedBucket = bucket
            assets.securityTerminalLedMaterial?.apply {
                val c = when (bucket) {
                    2 -> Color4(0.14f, 0.98f, 0.56f, 1f)
                    3 -> Color4(0.14f, 0.94f, 1.00f, 1f)
                    4 -> Color4(1.00f, 0.14f, 0.14f, 1f)
                    1 -> Color4(1.0f, 0.18f, 0.22f, 1f)
                    else -> Color4(0.55f, 0.08f, 0.12f, 1f)
                }
                setBaseColor(c)
                setEmissiveColor(c)
            }
        }
        // Update 3 physical 3D Hacking Node buttons (cross-panel sequence 0 -> 2 -> 1, active button physically pops out 1.18x!)
        val doneCount = if (completed) 3 else terminalHackState.nodesCompleted
        val activePhys = if (completed) -1 else terminalHackState.activePhysicalNodeIndex
        val key = (doneCount shl 4) or ((if (hackingActive) 1 else 0) shl 2) or ((if (wrongNodeFlash) 1 else 0) shl 1) or (if (pulse) 1 else 0)
        if (key != lastHackVisualKey) {
            lastHackVisualKey = key
            assets.hackNodeMaterials.forEachIndexed { physIdx, mat ->
                val isBreached = completed || terminalHackState.isPhysicalNodeBreached(physIdx)
                val isTarget = physIdx == activePhys
                val c = when {
                    isBreached -> Color4(0.12f, 1.00f, 0.50f, 1f)                  // Breached Emerald!
                    isTarget && hackingActive -> Color4(1.00f, 0.82f, 0.14f, 1f)   // Active Breach Gold!
                    isTarget && pulse -> Color4(0.14f, 0.96f, 1.00f, 1f)           // Ready-to-aim Cyan blink!
                    isTarget -> Color4(0.08f, 0.46f, 0.58f, 1f)
                    wrongNodeFlash -> Color4(1.00f, 0.10f, 0.10f, 1f)              // Wrong node flash!
                    else -> Color4(0.75f, 0.14f, 0.14f, 1f)                        // Locked Dim Red!
                }
                mat?.apply { setBaseColor(c); setEmissiveColor(c) }
                // Physically protrude the active target button so players instantly know WHICH of the 3 buttons to aim at!
                val scale = if (isTarget) (if (hackingActive) 1.18f else if (pulse) 1.14f else 1.08f) else 1.0f
                assets.hackNodeEntities.getOrNull(physIdx)?.components?.get<TransformComponent>()?.scaleVector = Vector3(scale, scale, scale)
            }
        }
        val totalFill = if (completed) 1f else ((doneCount + terminalHackState.activeNodeProgress) / 3f).coerceIn(0.02f, 1f)
        assets.hackProgressBarEntity?.components?.get<TransformComponent>()?.scaleVector = Vector3(totalFill, 1f, 1f)
    }

    private fun updateAimReticle(
        hit: CleanSurfaceHit?,
        radiusMeters: Float,
        activeTool: ToolType,
        dirtiness: Float,
        assets: BuiltCrimeScene,
    ) {
        val tf = assets.aimReticleEntity.components.get<TransformComponent>() ?: return
        if (hit == null) {
            if (assets.aimReticleEntity.enabled) assets.aimReticleEntity.enabled = false
            setModelVisibleRecursive(assets.aimReticleEntity, false)
            tf.scaleVector = Vector3(0.0001f, 0.0001f, 0.0001f)
            return
        }
        if (!assets.aimReticleEntity.enabled) assets.aimReticleEntity.enabled = true
        setModelVisibleRecursive(assets.aimReticleEntity, true)
        val hp = hit.worldPos
        if (hit.isWall) {
            tf.position = Vector3(hp.x, hp.y.coerceIn(0.85f, 2.25f), hp.z + 0.012f)
            tf.eulerAngles = EulerAngles(90f, 0f, 0f)
        } else {
            tf.position = Vector3(hp.x, 0.011f, hp.z)
            tf.eulerAngles = EulerAngles(0f, 0f, 0f)
        }
        tf.scaleVector = Vector3(radiusMeters, 1.0f, radiusMeters)

        val stubbornHere = assets.bloodSurface.sampleStubbornAtWorld(hp.x, hp.y, hp.z)
        val bloodHere = assets.bloodSurface.sampleBloodAlphaAtWorld(hp.x, hp.y, hp.z)
        val washWaterHere = assets.bloodSurface.sampleWashWaterAtWorld(hp.x, hp.y, hp.z)
        val color = when {
            dirtiness >= BloodMaskTile.SMEAR_THRESHOLD -> Color4(1.0f, 0.22f, 0.22f, 0.92f)
            stubbornHere > 16 && activeTool == ToolType.FOAM_GUN -> Color4(0.14f, 0.98f, 0.90f, 0.94f) // Bio-foam target lock!
            stubbornHere > 16 -> Color4(1.0f, 0.56f, 0.12f, 0.94f) // Amber warning: needs Bio-Foam Gun first!
            washWaterHere > 16 && activeTool == ToolType.MOP -> Color4(0.16f, 1.0f, 0.62f, 0.92f) // Mop ready to dry wash-water!
            bloodHere > BloodMaskTile.DRY_BLOOD_VAC_BLOCK_THRESHOLD && washWaterHere <= 16 && activeTool == ToolType.MOP -> Color4(1.0f, 0.52f, 0.14f, 0.92f) // Amber warning: dry thick blood needs Pressure Washer first!
            washWaterHere > 16 && bloodHere <= 12 && activeTool == ToolType.WASHER -> Color4(0.98f, 0.72f, 0.22f, 0.85f) // Needs mop!
            bloodHere > 12 -> Color4(0.18f, 0.96f, 0.60f, 0.90f)
            else -> Color4(0.82f, 0.90f, 0.98f, 0.42f)
        }
        assets.aimReticleMaterial?.apply {
            setBaseColor(color)
            setEmissiveColor(color)
        }
    }

    private fun stepFurnitureRestoreAnims(dt: Float) {
        if (activeFurnitureAnims.isEmpty()) return
        val iter = activeFurnitureAnims.iterator()
        while (iter.hasNext()) {
            val anim = iter.next()
            anim.elapsed += dt
            val rawT = (anim.elapsed / anim.duration).coerceIn(0f, 1f)
            val t = rawT * rawT * (3f - 2f * rawT) // smoothstep
            anim.prop.entity.components.get<TransformComponent>()?.apply {
                position = Vector3(
                    anim.startPos.x + (anim.targetPos.x - anim.startPos.x) * t,
                    anim.startPos.y + (anim.targetPos.y - anim.startPos.y) * t,
                    anim.startPos.z + (anim.targetPos.z - anim.startPos.z) * t,
                )
                quaternion = Quat.slerp(anim.startEuler.toQuat(), anim.targetEuler.toQuat(), t)
            }
            if (rawT >= 1f) {
                iter.remove()
            }
        }
    }

    private fun checkAutoComplete() {
        val st = store.current
        if (!fullCleanCelebrated && st.missionPhase == MissionPhase.ACTIVE && st.overallPercent >= 100) {
            fullCleanCelebrated = true
            celebrateMilestone("✓ 现场 100% 清理完毕！快去玄关大门按【EXIT 撤离】迎接无人机验收！")
        }
    }

    private fun stepPoliceWindowStrobe(dt: Float, assets: BuiltCrimeScene, fast: Boolean) {
        policeStrobePhase += dt * (if (fast) 9.5f else 5.2f)
        val bucket = (policeStrobePhase.toInt() % 2)
        if (bucket != lastPoliceStrobeBucket) {
            lastPoliceStrobeBucket = bucket
            val col = if (bucket == 0) {
                Color4(1.0f, 0.16f, 0.18f, 1f)
            } else {
                Color4(0.18f, 0.52f, 1.0f, 1f)
            }
            assets.windowRainMaterial?.apply {
                setEmissiveColor(col)
                setOpacity(if (fast) 0.82f else 0.68f)
            }
            if (!assets.atmosphereLightEntity.enabled) assets.atmosphereLightEntity.enabled = true
            assets.atmosphereLightComponent.color = col
            assets.atmosphereLightComponent.intensity = if (fast) 2400f else 1450f
            assets.atmosphereLightEntity.components.get<TransformComponent>()?.eulerAngles =
                EulerAngles(-36f, (policeStrobePhase * 48f) % 360f, 0f)
        }
    }

    private fun resetPoliceWindowStrobe(assets: BuiltCrimeScene) {
        if (lastPoliceStrobeBucket != -1) {
            lastPoliceStrobeBucket = -1
            assets.windowRainMaterial?.apply {
                setEmissiveColor(Color4(0.62f, 0.78f, 1.0f, 1f))
                setOpacity(0.56f)
            }
            if (assets.atmosphereLightEntity.enabled && prevStormFlash <= 0.04f) {
                assets.atmosphereLightEntity.enabled = false
            }
        }
    }

    private fun stepPoliceDroneSequence(
        dt: Float,
        assets: BuiltCrimeScene,
        hmdPosStage: Vector3,
        hmdRotStage: Quat,
        worldPosStage: Vector3,
        facingFwdX: Float,
        facingFwdZ: Float,
        toggleCctvPressed: Boolean,
    ) {
        val frame = droneDirector.step(dt)
        cctvTimeSpeedMultiplier = frame.timeSpeedMultiplier
        val isCctvInspection = store.current.missionPhase == MissionPhase.DRONE_INSPECTION

        // Optional dual-feed fixed CCTV switch (player can tap Trigger / A / B to toggle secondary fixed security camera!)
        if (isCctvInspection && toggleCctvPressed) {
            useSecondaryCctvFeed = !useSecondaryCctvFeed
            val camPos = if (useSecondaryCctvFeed) episodeSpec.secondaryCctvPos else episodeSpec.cctvCameraPos
            val camYaw = if (useSecondaryCctvFeed) episodeSpec.secondaryCctvLookYawDeg else episodeSpec.cctvLookYawDeg
            assets.audioEngine.playCctvSnap()
            pulseHaptic(HandController.Right, HandControllerHapticType.Step)
            comfortController.triggerBlink(durationSec = 0.12f, peakAlpha = 0.92f) {
                rig.enterCctvView(camPos, camYaw, hmdRotStage)
                // Only show the primary 3D camera body when viewing from the secondary angle!
                setScaleVisible(assets.cctvCameraEntity, useSecondaryCctvFeed)
            }
        }

        if (frame.isTimeLapse) {
            // Empty-room CCTV fast-forward time-lapse: player is gone, drone not yet arrived!
            if (assets.policeDroneEntity.enabled) setScaleVisible(assets.policeDroneEntity, false)
            if (assets.droneScanConeEntity.enabled) setScaleVisible(assets.droneScanConeEntity, false)
            if (assets.droneGroundRingEntity.enabled) setScaleVisible(assets.droneGroundRingEntity, false)
            // Subtle dawn/storm sky progression & rising approaching sirens as +15 minutes rush by!
            if (frame.timeLapseProgress > 0.45f) {
                stepPoliceWindowStrobe(dt * 1.8f, assets, fast = false)
                assets.audioEngine.playPoliceSiren(volume = 0.28f + frame.timeLapseProgress * 0.36f, minIntervalMs = 1700L)
            } else {
                assets.windowRainMaterial?.apply {
                    val p = frame.timeLapseProgress
                    setEmissiveColor(Color4(0.55f + p * 0.25f, 0.72f + p * 0.18f, 0.96f, 1f))
                    setOpacity(0.58f + p * 0.14f)
                }
            }
            if (frame.playTimeTick) {
                assets.audioEngine.playCctvFastForward()
                pulseHaptic(HandController.Left, HandControllerHapticType(level = 42, frequency = 240, duration = 12))
            }
            if (frame.justSnappedToLive) {
                assets.audioEngine.playCctvSnap()
                if (!voDroneScanPlayed) {
                    voDroneScanPlayed = true
                    assets.audioEngine.playDroneScanVo()
                }
                pulseHaptic(HandController.Right, HandControllerHapticType(level = 140, frequency = 210, duration = 28))
            }
        } else {
            stepPoliceWindowStrobe(dt, assets, fast = frame.beamColor == DroneBeamColor.ALARM_STROBE)
        }

        if (frame.visible) {
            assets.policeDroneEntity.apply {
                if (!enabled) enabled = true
                setModelVisibleRecursive(this, true)
                components.get<TransformComponent>()?.apply {
                    position = Vector3(frame.pos.x, frame.pos.y, frame.pos.z)
                    eulerAngles = EulerAngles(frame.pitchDeg, frame.yawDeg, frame.rollDeg)
                    scaleVector = Vector3(1f, 1f, 1f)
                }
            }
            assets.droneRotorsEntity?.components?.get<TransformComponent>()?.eulerAngles =
                EulerAngles(0f, frame.rotorSpinDeg, 0f)

            val showCone = frame.beamColor != DroneBeamColor.OFF
            assets.droneScanConeEntity.apply {
                if (enabled != showCone) enabled = showCone
                setModelVisibleRecursive(this, showCone)
                if (showCone) {
                    components.get<TransformComponent>()?.apply {
                        position = Vector3(0f, -0.105f, -0.072f)
                        eulerAngles = EulerAngles(frame.beamSweepPitchDeg, 0f, frame.beamSweepRollDeg)
                        scaleVector = Vector3(1f, frame.beamLengthM, 1f)
                    }
                }
            }

            // Projected Forensic Laser Scan Reticle (projects VERTICALLY onto walls during wall scans, FLAT onto floor during floor scans!)
            droneGroundRingSpinDeg = (droneGroundRingSpinDeg + dt * 76f) % 360f
            val showGroundRing = showCone && frame.pos.y > 0.45f
            assets.droneGroundRingEntity.apply {
                if (enabled != showGroundRing) enabled = showGroundRing
                setModelVisibleRecursive(this, showGroundRing)
                if (showGroundRing) {
                    val t = frame.scanTargetPos
                    val pulse = 0.84f + 0.10f * sin(droneGroundRingSpinDeg * 0.08f)
                    components.get<TransformComponent>()?.apply {
                        if (frame.scanTargetIsWall) {
                            val wallNormalRad = frame.scanTargetWallYawDeg * PI.toFloat() / 180f
                            val wallScale = pulse * 0.92f
                            position = Vector3(
                                t.x + sin(wallNormalRad) * 0.026f,
                                t.y.coerceIn(0.65f, 2.55f),
                                t.z + cos(wallNormalRad) * 0.026f,
                            )
                            quaternion = EulerAngles(90f, frame.scanTargetWallYawDeg, 0f).toQuat() *
                                EulerAngles(0f, droneGroundRingSpinDeg, 0f).toQuat()
                            scaleVector = Vector3(wallScale, 1f, wallScale)
                        } else {
                            val floorScale = pulse * (frame.beamLengthM / 2.05f).coerceIn(0.75f, 1.30f)
                            position = Vector3(t.x, 0.018f, t.z)
                            quaternion = EulerAngles(0f, droneGroundRingSpinDeg, 0f).toQuat()
                            scaleVector = Vector3(floorScale, 1f, floorScale)
                        }
                    }
                }
            }

            if (frame.beamColor != lastDroneBeamColor) {
                lastDroneBeamColor = frame.beamColor
                val (baseCol, emCol, op) = when (frame.beamColor) {
                    DroneBeamColor.SCAN_RED -> Triple(Color4(1.0f, 0.14f, 0.14f, 0.54f), Color4(1.0f, 0.12f, 0.12f, 1f), 0.54f)
                    DroneBeamColor.ALARM_STROBE -> Triple(Color4(1.0f, 0.08f, 0.08f, 0.78f), Color4(1.0f, 0.06f, 0.06f, 1f), 0.78f)
                    DroneBeamColor.CLEAR_GREEN -> Triple(Color4(0.14f, 1.0f, 0.56f, 0.52f), Color4(0.12f, 1.0f, 0.52f, 1f), 0.52f)
                    DroneBeamColor.OFF -> Triple(Color4(0f, 0f, 0f, 0f), Color4(0f, 0f, 0f, 1f), 0f)
                }
                assets.droneScanConeMaterial?.apply {
                    setBaseColor(baseCol)
                    setEmissiveColor(emCol)
                    setOpacity(op)
                }
                val (ringBase, ringEm, ringOp) = when (frame.beamColor) {
                    DroneBeamColor.SCAN_RED -> Triple(Color4(1.0f, 0.14f, 0.14f, 0.86f), Color4(0.92f, 0.10f, 0.10f, 1f), 0.86f)
                    DroneBeamColor.ALARM_STROBE -> Triple(Color4(1.0f, 0.06f, 0.06f, 0.96f), Color4(0.98f, 0.05f, 0.05f, 1f), 0.96f)
                    DroneBeamColor.CLEAR_GREEN -> Triple(Color4(0.12f, 1.0f, 0.54f, 0.90f), Color4(0.10f, 0.92f, 0.48f, 1f), 0.90f)
                    DroneBeamColor.OFF -> Triple(Color4(0f, 0f, 0f, 0f), Color4(0f, 0f, 0f, 1f), 0f)
                }
                assets.droneGroundRingMaterial?.apply {
                    setBaseColor(ringBase)
                    setEmissiveColor(ringEm)
                    setOpacity(ringOp)
                }
                assets.droneEyeLensMaterial?.apply {
                    setBaseColor(emCol)
                    setEmissiveColor(emCol)
                }
            }
            if (frame.redStrobeOn != lastDroneRedStrobe) {
                lastDroneRedStrobe = frame.redStrobeOn
                val c = if (frame.redStrobeOn) Color4(1.0f, 0.12f, 0.12f, 1f) else Color4(0.18f, 0.03f, 0.03f, 1f)
                assets.droneStrobeRedMaterial?.apply { setBaseColor(c); setEmissiveColor(c) }
            }
            if (frame.blueStrobeOn != lastDroneBlueStrobe) {
                lastDroneBlueStrobe = frame.blueStrobeOn
                val c = if (frame.blueStrobeOn) Color4(0.12f, 0.52f, 1.0f, 1f) else Color4(0.03f, 0.08f, 0.20f, 1f)
                assets.droneStrobeBlueMaterial?.apply { setBaseColor(c); setEmissiveColor(c) }
            }

            assets.audioEngine.playDroneHum()
            if (frame.playScanPing) assets.audioEngine.playDroneScan()
            if (frame.playAlarmKlaxon) {
                assets.audioEngine.playDroneAlarm()
                pulseHaptic(HandController.Right, HandControllerHapticType(level = 240, frequency = 145, duration = 95))
                pulseHaptic(HandController.Left, HandControllerHapticType(level = 220, frequency = 145, duration = 95))
            }
            if (frame.playClearChime) {
                assets.audioEngine.playDroneClear()
                pulseHaptic(HandController.Right, HandControllerHapticType(level = 195, frequency = 245, duration = 65))
            }
        }

        // Update Security CCTV Overlay HUD (upper-center of view) OR 1st-person BUSTED alarm banner!
        val rawBanner = frame.hudBanner
        if (rawBanner != null) {
            val formattedBanner = if (isCctvInspection) {
                val liveClock = InspectionEngine.formatWorldClockHHMMSS(
                    episodeSpec.caseStartMinuteOfDay,
                    store.current.elapsedSeconds + frame.simulatedExtraSeconds,
                )
                val activeCamLabel = if (useSecondaryCctvFeed) episodeSpec.secondaryCctvLabel else episodeSpec.cctvCameraLabel
                val speedTag = if (frame.isTimeLapse) "⏩ 18× 快进" else "▶ 1× LIVE"
                val progStr = String.format(java.util.Locale.US, "%.2f", frame.timeLapseProgress)
                val recBlink = if (((SystemClock.uptimeMillis() / 550L) % 2L) == 0L) "1" else "0"
                "CCTV|$activeCamLabel|$speedTag|$liveClock|$rawBanner|$progStr|$recBlink"
            } else {
                rawBanner
            }
            val eyeWorld = rig.stagePointToWorld(hmdPosStage, worldPosStage)
            worldPromptEntity?.apply {
                if (!enabled) enabled = true
                components.get<TransformComponent>()?.apply {
                    if (isCctvInspection) {
                        // Gaze-aligned upper-center CCTV monitor OSD bar (clamped strictly below ceiling in ALL episodes -> ZERO ceiling slicing!)
                        val hmdFwdWorld = rig.stageDirToWorld(hmdRotStage.rotateVector(Vector3(0f, 0f, -1f)))
                        val hmdUpWorld = rig.stageDirToWorld(hmdRotStage.rotateVector(Vector3(0f, 1f, 0f)))
                        val ceilingCapY = when (episodeSpec.episodeNumber) {
                            1 -> 2.48f
                            2 -> 3.85f
                            else -> 3.75f
                        }
                        val rawY = eyeWorld.y + hmdFwdWorld.y * 1.12f + hmdUpWorld.y * 0.17f
                        position = Vector3(
                            eyeWorld.x + hmdFwdWorld.x * 1.12f + hmdUpWorld.x * 0.17f,
                            rawY.coerceAtMost(ceilingCapY),
                            eyeWorld.z + hmdFwdWorld.z * 1.12f + hmdUpWorld.z * 0.17f,
                        )
                        scaleVector = Vector3(0.86f, 0.86f, 0.86f)
                    } else {
                        position = Vector3(
                            eyeWorld.x + facingFwdX * 1.05f,
                            (eyeWorld.y - 0.24f).coerceIn(0.95f, 1.68f),
                            eyeWorld.z + facingFwdZ * 1.05f,
                        )
                        scaleVector = Vector3(0.82f, 0.82f, 0.82f)
                    }
                }
            }
            val nowMs = SystemClock.uptimeMillis()
            val minSyncMs = if (frame.isTimeLapse) 115L else 320L
            if (formattedBanner != lastPromptSentToPanel && (nowMs - lastCctvHudSyncMs >= minSyncMs || !frame.isTimeLapse)) {
                lastCctvHudSyncMs = nowMs
                lastPromptSentToPanel = formattedBanner
                onPromptTextChange?.invoke(formattedBanner)
                if (rawBanner != store.current.inspectionBanner) {
                    store.update { it.copy(inspectionBanner = rawBanner, hoveredPrompt = formattedBanner) }
                }
            }
        }

        if (frame.finished) {
            val verdict = activeVerdict ?: InspectionEngine.createTimeoutBustedVerdict(episodeSpec)
            finalizeDroneVerdict(verdict, keepDroneVisible = frame.keepVisibleOnFinish)
        }
    }

    private fun stepCollectFlyAnims(dt: Float, rightHandWorld: Vector3) {
        if (activeCollectAnims.isEmpty()) return
        val iter = activeCollectAnims.iterator()
        while (iter.hasNext()) {
            val anim = iter.next()
            anim.elapsed += dt
            val rawT = (anim.elapsed / anim.duration).coerceIn(0f, 1f)
            val t = rawT * rawT * (3f - 2f * rawT)
            val arcY = sin(rawT * PI.toFloat()) * 0.24f
            val scale = (1f - 0.86f * t).coerceAtLeast(0.08f)
            anim.prop.entity.components.get<TransformComponent>()?.apply {
                position = Vector3(
                    anim.startPos.x + (rightHandWorld.x - anim.startPos.x) * t,
                    anim.startPos.y + (rightHandWorld.y - anim.startPos.y) * t + arcY,
                    anim.startPos.z + (rightHandWorld.z - anim.startPos.z) * t,
                )
                quaternion = anim.startQuat * EulerAngles(rawT * 210f, rawT * 320f, 0f).toQuat()
                scaleVector = Vector3(scale, scale, scale)
            }
            if (rawT >= 1f) {
                hideProp(anim.prop.entity)
                iter.remove()
            }
        }
    }

    /**
     * Zero-lag analytic Ray-vs-OBB prop picker in Apartment World space (with solid-wall occlusion check
     * and direct hand reach / narrow cone assist for micro evidence items).
     */
    private fun raycastInteractableProp(
        assets: BuiltCrimeScene,
        rightHandWorld: Vector3,
        rightDirWorld: Vector3,
        maxLen: Float,
    ): PropPickHit? {
        val obbList = ArrayList<ObbTarget>(assets.props.size)
        val propById = HashMap<String, PropEntityEntry>(assets.props.size)
        for (p in assets.props) {
            if (p.completed) continue
            val tc = p.entity.components.get<TransformComponent>() ?: continue
            obbList.add(
                ObbTarget(
                    id = p.id,
                    worldPos = tc.position,
                    worldQuat = tc.quaternion,
                    localCenterY = p.pickCenterY,
                    boxSize = p.pickBoxSize,
                )
            )
            propById[p.id] = p
        }
        val hit = WorldRaycastSolver.raycastProps(
            rayOriginWorld = rightHandWorld,
            rayDirWorld = rightDirWorld,
            targets = obbList,
            wallBlockers = anchors.fullHeightWallBlockers,
            maxLen = maxLen,
        ) ?: return null
        val prop = propById[hit.id] ?: return null
        return PropPickHit(prop, hit.worldPos, hit.distance, fromRay = hit.fromDirectRay)
    }

    /** Live end-to-end QA self-playtest sequence running on real Swan hardware ECS/renderer across all 3 episodes. */
    private fun stepLiveQaAutoPlaytest(dt: Float, assets: BuiltCrimeScene) {
        qaAutoPlayTimer += dt
        if (qaAutoPlayTimer < 0.35f) return
        qaAutoPlayTimer = 0f

        when (qaAutoPlayStage) {
            0 -> {
                resetShift(showIntro = false)
                Log.i(TAG, "[QA_PLAYTEST] Stage 0 RESET ep=${episodeSpec.id} ok: blood=${store.current.bloodCleanedPercent}% stubborn=${store.current.stubbornBloodRemaining} props=${assets.props.size} tool=${store.current.activeTool}")
            }
            1 -> {
                // Verify all unlocked tools for this episode switch cleanly & permission gates hold
                val unlocked = ToolType.availableFor(store.current.foamGunUnlocked)
                unlocked.forEach { selectTool(it) }
                selectTool(if (episodeSpec.foamGunUnlocked) ToolType.FOAM_GUN else ToolType.WASHER)
                val permOk = !ToolPermissionPolicy.canPickOrCarryProps(ToolType.FOAM_GUN) &&
                    !ToolPermissionPolicy.canPickOrCarryProps(ToolType.WASHER) &&
                    !ToolPermissionPolicy.canPickOrCarryProps(ToolType.MOP) &&
                    ToolPermissionPolicy.canPickOrCarryProps(ToolType.GRAV_PICKER) &&
                    ToolPermissionPolicy.canDissolveStubborn(ToolType.FOAM_GUN) &&
                    !ToolPermissionPolicy.canDissolveStubborn(ToolType.WASHER) &&
                    !ToolPermissionPolicy.canCleanBlood(ToolType.GRAV_PICKER)
                Log.i(TAG, "[QA_PLAYTEST] Stage 1 TOOLS ep=${episodeSpec.id} ok: cycled ${unlocked.size} unlocked tools permOk=$permOk -> active=${store.current.activeTool}")
            }
            2 -> {
                // Switch to Anti-Gravity Picker & verify live analytic raycast hits EVERY interactive prop!
                selectTool(ToolType.GRAV_PICKER)
                var hitCount = 0
                val missIds = mutableListOf<String>()
                val offsets = listOf(
                    Vec2f(0f, 0.95f),
                    Vec2f(0f, -0.95f),
                    Vec2f(0.95f, 0f),
                    Vec2f(-0.95f, 0f),
                    Vec2f(0.68f, 0.68f),
                    Vec2f(-0.68f, 0.68f),
                    Vec2f(0.68f, -0.68f),
                    Vec2f(-0.68f, -0.68f),
                )
                for (p in assets.props) {
                    val tc = p.entity.components.get<TransformComponent>() ?: continue
                    val centerOff = tc.quaternion.rotateVector(Vector3(0f, p.pickCenterY, 0f))
                    val targetCenter = Vector3(tc.position.x + centerOff.x, tc.position.y + centerOff.y, tc.position.z + centerOff.z)
                    var matched = false
                    var lastGot: String? = null
                    for (off in offsets) {
                        val handPos = Vector3(
                            targetCenter.x + off.x,
                            (targetCenter.y + 0.72f).coerceIn(1.02f, 1.55f),
                            targetCenter.z + off.z,
                        )
                        val dir = Vector3(targetCenter.x - handPos.x, targetCenter.y - handPos.y, targetCenter.z - handPos.z).normalize()
                        val hit = raycastInteractableProp(assets, handPos, dir, 4.20f)
                        if (hit != null && hit.prop.id == p.id) {
                            matched = true
                            break
                        }
                        lastGot = hit?.prop?.id
                    }
                    if (matched) hitCount++ else missIds.add("${p.id}->$lastGot")
                }
                Log.i(TAG, "[QA_PLAYTEST] Stage 2 RAYCAST_ALL_PROPS ep=${episodeSpec.id} hit=$hitCount/${assets.props.size} misses=$missIds")
            }
            3 -> {
                // Collect all episode evidence props (4 / 6 / 8)
                val evidProps = assets.props.filter { it.kind == PropKind.EVIDENCE }
                for (e in evidProps) {
                    e.completed = true
                    e.colliderEntity?.enabled = false
                    hideProp(e.entity)
                }
                store.update { it.copy(evidenceCollected = evidProps.size) }
                celebrateMilestone("✓ [QA] 证物收齐 ${evidProps.size}/${evidProps.size}")
                Log.i(TAG, "[QA_PLAYTEST] Stage 3 EVIDENCE ep=${episodeSpec.id} ok: ${store.current.evidenceCollected}/${store.current.evidenceTotal}")
            }
            4 -> {
                // Haul & extract ALL victim body bags (1 / 2 / 3) onto Blue Tarp
                val bodies = assets.props.filter { it.kind == PropKind.BODY }
                for (body in bodies) {
                    body.completed = true
                    body.colliderEntity?.enabled = false
                    body.entity.components.get<TransformComponent>()?.apply {
                        position = body.targetPos ?: Vector3(anchors.extractionZoneCenter.x, 0f, anchors.extractionZoneCenter.z)
                        eulerAngles = body.targetEuler ?: EulerAngles(0f, 0f, 0f)
                    }
                }
                store.update { it.copy(bodiesExtracted = bodies.size, bodyExtracted = true, carryingBody = false) }
                Log.i(TAG, "[QA_PLAYTEST] Stage 4 BODIES_EXTRACTED ep=${episodeSpec.id} ok: ${store.current.bodiesExtracted}/${store.current.bodiesTotal}")
            }
            5 -> {
                // Verify real 3-Stage Cleaning Chemistry across ALL episode surfaces:
                // 1) FOAM dissolves stubborn clots (Ep 2 & Ep 3)
                // 2) WASHER blasts thick blood into persistent floor wash-water (clean < 100%)
                // 3) MOP dries wash-water puddles to 100%!
                val wallSpec = anchors.cleanableSurfaces.firstOrNull { !it.isFloor }
                val wallHitOk = if (wallSpec != null) {
                    val wx = (wallSpec.minX + wallSpec.maxX) * 0.5f
                    val wy = (wallSpec.yBottom + wallSpec.yTop) * 0.5f
                    val aim = raycastCleanable(Vector3(wx, wy - 0.1f, wallSpec.minZ + 1.4f), Vector3(0f, 0.08f, -1f).normalize(), 3.60f)
                    aim != null && aim.isWall
                } else {
                    true
                }

                fun sweepAllSurfaces(mode: ScrubMode) {
                    for (spec in anchors.cleanableSurfaces) {
                        if (spec.isFloor) {
                            var wx = spec.minX
                            while (wx <= spec.maxX) {
                                var wz = spec.minZ
                                while (wz <= spec.maxZ) {
                                    assets.bloodSurface.scrubWorld(wx, spec.yBottom, wz, 0.48f, 1.0f, 0f, mode = mode)
                                    wz += 0.38f
                                }
                                wx += 0.38f
                            }
                        } else {
                            var wx = spec.minX
                            while (wx <= spec.maxX) {
                                var wy = spec.yBottom
                                while (wy <= spec.yTop) {
                                    assets.bloodSurface.scrubWorld(wx, wy, spec.minZ, 0.48f, 1.0f, 0f, mode = mode)
                                    wy += 0.38f
                                }
                                wx += 0.38f
                            }
                        }
                    }
                }

                val stubbornInit = assets.bloodSurface.totalStubbornWeight()
                if (episodeSpec.foamGunUnlocked && stubbornInit > 0L) {
                    selectTool(ToolType.FOAM_GUN)
                    sweepAllSurfaces(ScrubMode.FOAM)
                }
                val stubbornAfterFoam = assets.bloodSurface.totalStubbornWeight()

                selectTool(ToolType.WASHER)
                sweepAllSurfaces(ScrubMode.WASHER)
                val pctAfterWasher = assets.bloodSurface.cleanedPercent()
                val washWaterAfterWasher = assets.bloodSurface.totalWashWaterWeight()

                selectTool(ToolType.MOP)
                sweepAllSurfaces(ScrubMode.MOP)
                assets.bloodSurface.clearResidualIfComplete()
                assets.bloodSurface.flushDirtyTextures()
                val pctAfterMop = assets.bloodSurface.cleanedPercent()
                val washWaterAfterMop = assets.bloodSurface.totalWashWaterWeight()
                val wetTiles = assets.bloodSurface.activeResidueTileCount()
                store.update {
                    it.copy(
                        bloodCleanedPercent = pctAfterMop,
                        bloodRemainingWeight = assets.bloodSurface.totalBloodWeight().toInt(),
                        stubbornBloodRemaining = assets.bloodSurface.totalStubbornWeight() > 0L,
                        washWaterRemaining = washWaterAfterMop > 0L,
                    )
                }
                Log.i(
                    TAG,
                    "[QA_PLAYTEST] Stage 5 BLOOD_3STAGE ep=${episodeSpec.id} ok: wallRayHit=$wallHitOk " +
                        "stubborn=$stubbornInit->$stubbornAfterFoam afterWasher=$pctAfterWasher%(washWater=$washWaterAfterWasher) " +
                        "afterMop=$pctAfterMop%(washWater=$washWaterAfterMop) wetResidueTiles=$wetTiles",
                )
            }
            6 -> {
                // Bag & deposit all trash + restore all furniture items, then test live Police Recon Drone Inspection!
                val trash = assets.props.filter { it.kind == PropKind.TRASH }
                trash.forEach { t -> t.completed = true; t.colliderEntity?.enabled = false; hideProp(t.entity) }
                val furn = assets.props.filter { it.kind == PropKind.FURNITURE }
                furn.forEach { f ->
                    f.completed = true
                    f.colliderEntity?.enabled = false
                    f.entity.components.get<TransformComponent>()?.apply {
                        position = f.targetPos ?: f.initialPos
                        eulerAngles = f.targetEuler ?: f.initialEuler
                    }
                }
                store.update {
                    it.copy(
                        trashCollected = trash.size,
                        bagFillCount = 0,
                        furnitureRestored = furn.size,
                    )
                }
                refreshDepositedBags()
                checkAutoComplete()
                // Trigger real live Police Recon Drone sweep on Swan GPU (verifying ALL cleaner gear evacuated cleanly!)
                triggerExitAndDroneInspection(skipExtractionAnim = true)
                val st = store.current
                val gearEvacuated = !assets.bucketEntity.enabled &&
                    !assets.extractionCrateEntity.enabled &&
                    (assets.bioPodEntity == null || !assets.bioPodEntity.enabled) &&
                    (assets.workLightEntity == null || !assets.workLightEntity.enabled)
                val droneChildScalesOk = assets.policeDroneEntity.getChildren().all { child ->
                    val s = child.components.get<TransformComponent>()?.scaleVector ?: Vector3(1f, 1f, 1f)
                    s.x > 0.5f && s.y > 0.5f && s.z > 0.5f
                }
                Log.i(TAG, "[QA_PLAYTEST] Stage 6 DRONE_INSPECTION_STARTED ep=${episodeSpec.id} ok: overall=${st.overallPercent}% phase=${st.missionPhase} gearEvacuated=$gearEvacuated droneActive=${droneDirector.isActive} droneChildScalesOk=$droneChildScalesOk")
            }
            7 -> {
                // Confirm real drone frames rendered on Swan GPU, advance to verdict settlement, then reset pristine!
                val droneRendered = assets.policeDroneEntity.enabled
                val v = activeVerdict
                if (v != null && store.current.missionPhase == MissionPhase.DRONE_INSPECTION) {
                    finalizeDroneVerdict(v)
                }
                val stPass = store.current
                Log.i(TAG, "[QA_PLAYTEST] Stage 7 DRONE_VERDICT_PASS ep=${episodeSpec.id} ok: droneRendered=$droneRendered phase=${stPass.missionPhase} grade=${stPass.shiftGrade.letter} missionCompleted=${stPass.missionCompleted} tabletVisible=${stPass.tabletVisible}")
                resetShift(showIntro = false)
                val stReset = store.current
                val gearRestored = assets.bucketEntity.enabled &&
                    assets.extractionCrateEntity.enabled &&
                    (assets.bioPodEntity == null || assets.bioPodEntity.enabled) &&
                    (assets.workLightEntity == null || assets.workLightEntity.enabled)
                Log.i(TAG, "[QA_PLAYTEST] Stage 8 CLEAN_RESET_COMPLETE ep=${episodeSpec.id} ok: overall=${stReset.overallPercent}% blood=${stReset.bloodCleanedPercent}% remSec=${stReset.remainingSeconds} phase=${stReset.missionPhase} tool=${stReset.activeTool} gearRestored=$gearRestored")
                qaAutoPlayStage = -1
                return
            }
        }
        qaAutoPlayStage++
    }

    private fun clearHoveredPropVisuals() {
        val prev = hoveredPropRef ?: return
        for (cm in prev.highlightMaterials) {
            cm.material.setEmissiveColor(cm.baseEmissive)
        }
        if (!prev.completed && (prev.kind == PropKind.EVIDENCE || prev.kind == PropKind.TRASH)) {
            prev.entity.components.get<TransformComponent>()?.scaleVector = Vector3(1f, 1f, 1f)
        }
        hoveredPropRef = null
    }

    private fun updatePropHoverHighlight(dt: Float, nextHovered: PropEntityEntry?) {
        if (nextHovered !== hoveredPropRef) {
            clearHoveredPropVisuals()
            hoveredPropRef = nextHovered
            hoverPulsePhase = 0f
        }
        val active = hoveredPropRef ?: return
        if (active.completed) {
            clearHoveredPropVisuals()
            return
        }
        hoverPulsePhase += dt * 5.2f
        val glow = 0.22f + 0.12f * sin(hoverPulsePhase)
        val (hr, hg, hb) = when (active.kind) {
            PropKind.EVIDENCE -> Triple(1.00f, 0.78f, 0.16f)
            PropKind.DATA_SHARD -> Triple(0.12f, 0.96f, 1.00f)
            PropKind.FURNITURE, PropKind.BODY -> Triple(0.14f, 0.94f, 0.66f)
            PropKind.TRASH -> Triple(0.72f, 0.96f, 0.22f)
            PropKind.BUCKET -> Triple(0.28f, 0.78f, 1.00f)
        }
        for (cm in active.highlightMaterials) {
            cm.material.setEmissiveColor(
                Color4(
                    (cm.baseEmissive.red + hr * glow).coerceAtMost(1f),
                    (cm.baseEmissive.green + hg * glow).coerceAtMost(1f),
                    (cm.baseEmissive.blue + hb * glow).coerceAtMost(1f),
                    1f,
                )
            )
        }
        // Subtle tactile micro-pop scale on small pickable items so the prop visibly responds to aim!
        if (active.kind == PropKind.EVIDENCE || active.kind == PropKind.TRASH) {
            val s = 1.035f + 0.020f * sin(hoverPulsePhase)
            active.entity.components.get<TransformComponent>()?.scaleVector = Vector3(s, s, s)
        }
    }

    private fun orientWorldBeam(
        beamEntity: Entity,
        fromWorld: Vector3,
        toWorld: Vector3,
        thicknessScale: Float,
    ) {
        val dx = toWorld.x - fromWorld.x
        val dy = toWorld.y - fromWorld.y
        val dz = toWorld.z - fromWorld.z
        val dist = sqrt(dx * dx + dy * dy + dz * dz)
        if (dist < 0.03f) {
            if (beamEntity.enabled) setScaleVisible(beamEntity, false)
            return
        }
        val yawDeg = atan2(-dx.toDouble(), -dz.toDouble()).toFloat() * 180f / PI.toFloat()
        val horiz = sqrt(dx * dx + dz * dz).coerceAtLeast(1e-4f)
        val pitchDeg = atan2(dy.toDouble(), horiz.toDouble()).toFloat() * 180f / PI.toFloat()
        beamEntity.apply {
            if (!enabled) enabled = true
            setModelVisibleRecursive(this, true)
            components.get<TransformComponent>()?.apply {
                position = fromWorld
                eulerAngles = EulerAngles(pitchDeg, yawDeg, 0f)
                scaleVector = Vector3(thicknessScale, thicknessScale, dist)
            }
        }
    }

    private fun updatePickRayAndDot(
        assets: BuiltCrimeScene,
        rayStartWorld: Vector3,
        rightDirWorld: Vector3,
        pickHit: PropPickHit?,
        carryBeamTargetWorld: Vector3?,
        carryBeamLocked: Boolean,
        showIdlePointer: Boolean,
        tacticalTargetWorld: Vector3? = null,
        tacticalTargetColor: Color4? = null,
    ) {
        val rayOrigin = Vector3(
            rayStartWorld.x + rightDirWorld.x * 0.015f,
            rayStartWorld.y + rightDirWorld.y * 0.015f,
            rayStartWorld.z + rightDirWorld.z * 0.015f,
        )
        val gyroSpinDeg = ((SystemClock.uptimeMillis() % 360000L).toFloat() * 0.16f) % 360f
        if (carryBeamTargetWorld != null) {
            // Active Anti-Gravity Multi-Ring Tractor Beam + Gyroscopic 3D Orbital Cage enveloping carried prop!
            val col = if (carryBeamLocked) Color4(0.14f, 1.0f, 0.56f, 0.92f) else Color4(0.24f, 0.88f, 1.0f, 0.88f)
            orientWorldBeam(assets.pickRayEntity, rayOrigin, carryBeamTargetWorld, 1.25f)
            assets.pickRayMaterial?.apply {
                setBaseColor(col)
                setEmissiveColor(col)
            }
            assets.pickHitDotEntity.apply {
                if (!enabled) enabled = true
                setModelVisibleRecursive(this, true)
                components.get<TransformComponent>()?.apply {
                    position = carryBeamTargetWorld
                    eulerAngles = EulerAngles(gyroSpinDeg * 0.65f, gyroSpinDeg, 0f)
                    scaleVector = Vector3(1.55f, 1.55f, 1.55f)
                }
            }
            assets.pickHitDotMaterial?.apply {
                setBaseColor(col)
                setEmissiveColor(col)
            }
        } else if (tacticalTargetWorld != null) {
            // Pinpoint Sleek Laser Sight + Subtle Reticle Dot for Terminal Nodes, Exit Switch, Compactor & Quick-Grab!
            val col = tacticalTargetColor ?: Color4(0.16f, 0.96f, 1.0f, 0.75f)
            orientWorldBeam(assets.pickRayEntity, rayOrigin, tacticalTargetWorld, 0.62f)
            assets.pickRayMaterial?.apply {
                setBaseColor(col)
                setEmissiveColor(col)
            }
            val dotPulse = 0.72f + 0.12f * sin(elapsedAccum * 8f)
            assets.pickHitDotEntity.apply {
                if (!enabled) enabled = true
                setModelVisibleRecursive(this, true)
                components.get<TransformComponent>()?.apply {
                    position = tacticalTargetWorld
                    eulerAngles = EulerAngles(0f, gyroSpinDeg, 0f)
                    scaleVector = Vector3(dotPulse, dotPulse, dotPulse)
                }
            }
            assets.pickHitDotMaterial?.apply {
                setBaseColor(col)
                setEmissiveColor(col)
            }
        } else if (pickHit != null) {
            val color = when (pickHit.prop.kind) {
                PropKind.EVIDENCE -> Color4(1.0f, 0.82f, 0.20f, 0.92f)
                PropKind.DATA_SHARD -> Color4(0.12f, 0.96f, 1.0f, 0.95f)
                PropKind.FURNITURE, PropKind.BODY -> Color4(0.16f, 0.96f, 0.72f, 0.92f)
                PropKind.TRASH -> Color4(0.76f, 0.98f, 0.24f, 0.90f)
                PropKind.BUCKET -> Color4(0.32f, 0.82f, 1.0f, 0.88f)
            }
            orientWorldBeam(assets.pickRayEntity, rayOrigin, pickHit.hitWorldPos, 1.05f)
            assets.pickRayMaterial?.apply {
                setBaseColor(color)
                setEmissiveColor(color)
            }
            val dotPulse = 0.96f + 0.18f * sin(hoverPulsePhase * 1.6f)
            assets.pickHitDotEntity.apply {
                if (!enabled) enabled = true
                setModelVisibleRecursive(this, true)
                components.get<TransformComponent>()?.apply {
                    position = pickHit.hitWorldPos
                    eulerAngles = EulerAngles(gyroSpinDeg * 0.55f, gyroSpinDeg, 0f)
                    scaleVector = Vector3(dotPulse, dotPulse, dotPulse)
                }
            }
            assets.pickHitDotMaterial?.apply {
                setBaseColor(color)
                setEmissiveColor(color)
            }
        } else if (showIdlePointer) {
            val idleColor = Color4(0.95f, 0.82f, 0.34f, 0.38f)
            val idleEnd = Vector3(
                rayOrigin.x + rightDirWorld.x * 1.45f,
                rayOrigin.y + rightDirWorld.y * 1.45f,
                rayOrigin.z + rightDirWorld.z * 1.45f,
            )
            orientWorldBeam(assets.pickRayEntity, rayOrigin, idleEnd, 0.55f)
            assets.pickRayMaterial?.apply {
                setBaseColor(idleColor)
                setEmissiveColor(idleColor)
            }
            if (assets.pickHitDotEntity.enabled) {
                setScaleVisible(assets.pickHitDotEntity, false)
            }
        } else {
            if (assets.pickRayEntity.enabled) setScaleVisible(assets.pickRayEntity, false)
            if (assets.pickHitDotEntity.enabled) setScaleVisible(assets.pickHitDotEntity, false)
        }
    }

    private fun updateAlignmentTether(
        assets: BuiltCrimeScene,
        fromWorld: Vector3,
        toWorld: Vector3,
        aligned: Boolean,
    ) {
        val dx = toWorld.x - fromWorld.x
        val dy = toWorld.y - fromWorld.y
        val dz = toWorld.z - fromWorld.z
        val dist = sqrt(dx * dx + dy * dy + dz * dz)
        if (dist < 0.05f) {
            if (assets.alignTetherEntity.enabled) setScaleVisible(assets.alignTetherEntity, false)
            return
        }
        val yawDeg = atan2(-dx.toDouble(), -dz.toDouble()).toFloat() * 180f / PI.toFloat()
        val horiz = sqrt(dx * dx + dz * dz).coerceAtLeast(1e-4f)
        val pitchDeg = atan2(dy.toDouble(), horiz.toDouble()).toFloat() * 180f / PI.toFloat()
        val col = if (aligned) Color4(0.14f, 1.0f, 0.54f, 0.92f) else Color4(0.18f, 0.80f, 1.0f, 0.68f)
        assets.alignTetherEntity.apply {
            if (!enabled) enabled = true
            setModelVisibleRecursive(this, true)
            components.get<TransformComponent>()?.apply {
                position = fromWorld
                eulerAngles = EulerAngles(pitchDeg, yawDeg, 0f)
                scaleVector = Vector3(1f, 1f, dist)
            }
        }
        assets.alignTetherMaterial?.apply {
            setBaseColor(col)
            setEmissiveColor(col)
        }
    }

    private fun updateGhostBlueprintColor(assets: BuiltCrimeScene, aligned: Boolean, dt: Float) {
        ghostPulsePhase += dt * 3.8f
        val pulse = 0.5f + 0.5f * sin(ghostPulsePhase)
        val shouldSync = (ghostAlignedLastFrame != aligned) || (carryingFurniture != null)
        if (!shouldSync) return
        ghostAlignedLastFrame = aligned
        assets.ghostBlueprintMaterial.apply {
            if (aligned) {
                val op = 0.68f + pulse * 0.12f
                setBaseColor(Color4(0.12f, 1.0f, 0.54f, op))
                setEmissiveColor(Color4(0.16f, 1.0f, 0.58f, 1.0f))
                setOpacity(op)
            } else {
                val op = 0.48f + pulse * 0.16f
                setBaseColor(Color4(0.10f, 0.90f, 1.0f, op))
                setEmissiveColor(Color4(0.12f, 0.88f, 1.0f, 1.0f))
                setOpacity(op)
            }
        }
    }

    private fun updateComfortOverlays(
        dt: Float,
        assets: BuiltCrimeScene,
        hmdPosStage: Vector3,
        hmdRotStage: Quat,
        moveIntensity: Float,
        vignetteEnabled: Boolean,
    ) {
        val overlay = comfortController.step(dt, moveIntensity, vignetteEnabled)
        val hmdFwd = hmdRotStage.rotateVector(Vector3(0f, 0f, -1f))
        val eyeRotLocal = assets.sceneRoot.convertRotationFrom(hmdRotStage, null)

        val combinedVigOpacity = maxOf(overlay.vignetteOpacity, extractVignetteAlpha)
        val showVig = combinedVigOpacity > 0.006f
        if (assets.comfortVignetteEntity.enabled != showVig) {
            setScaleVisible(assets.comfortVignetteEntity, showVig)
        }
        if (showVig) {
            val vigStage = Vector3(
                hmdPosStage.x + hmdFwd.x * 0.36f,
                hmdPosStage.y + hmdFwd.y * 0.36f,
                hmdPosStage.z + hmdFwd.z * 0.36f,
            )
            assets.comfortVignetteEntity.components.get<TransformComponent>()?.apply {
                position = assets.sceneRoot.convertPositionFrom(vigStage, null)
                quaternion = eyeRotLocal
                scaleVector = Vector3(1f, 1f, 1f)
            }
            if (abs(combinedVigOpacity - lastVignetteOpacitySent) > 0.012f) {
                lastVignetteOpacitySent = combinedVigOpacity
                assets.comfortVignetteMaterial.setOpacity(combinedVigOpacity)
            }
        } else if (lastVignetteOpacitySent != 0f) {
            lastVignetteOpacitySent = 0f
            assets.comfortVignetteMaterial.setOpacity(0f)
        }

        if (store.current.missionPhase != MissionPhase.EXTRACTING_GEAR && extractFadeAlpha > 0f) {
            extractFadeAlpha = (extractFadeAlpha - dt * 2.8f).coerceAtLeast(0f)
        }
        val combinedBlinkOpacity = maxOf(overlay.blinkOpacity, extractFadeAlpha)
        val showBlink = combinedBlinkOpacity > 0.006f
        if (assets.blinkFadeEntity.enabled != showBlink) {
            setScaleVisible(assets.blinkFadeEntity, showBlink)
        }
        if (showBlink) {
            val blinkStage = Vector3(
                hmdPosStage.x + hmdFwd.x * 0.33f,
                hmdPosStage.y + hmdFwd.y * 0.33f,
                hmdPosStage.z + hmdFwd.z * 0.33f,
            )
            assets.blinkFadeEntity.components.get<TransformComponent>()?.apply {
                position = assets.sceneRoot.convertPositionFrom(blinkStage, null)
                quaternion = eyeRotLocal
                scaleVector = Vector3(1f, 1f, 1f)
            }
            if (abs(combinedBlinkOpacity - lastBlinkOpacitySent) > 0.015f) {
                lastBlinkOpacitySent = combinedBlinkOpacity
                assets.blinkFadeMaterial.setOpacity(combinedBlinkOpacity)
            }
        } else if (lastBlinkOpacitySent != 0f) {
            lastBlinkOpacitySent = 0f
            assets.blinkFadeMaterial.setOpacity(0f)
        }
    }

    private fun stepTeleportAimAndExecute(
        assets: BuiltCrimeScene,
        input: com.pico.crimescenecleaner.locomotion.RigInputFrame,
        worldPosStage: Vector3,
        leftHandWorld: Vector3,
    ) {
        val stickMag = sqrt(input.leftStickX * input.leftStickX + input.leftStickY * input.leftStickY)
        if (stickMag > 0.45f) {
            teleportAiming = true
            val aimOriginWorld: Vector3
            val aimDirWorld: Vector3
            if (input.leftTracked) {
                aimOriginWorld = leftHandWorld
                aimDirWorld = rig.stageDirToWorld(input.leftHandStageRot.rotateVector(Vector3(0f, 0f, -1f)))
            } else {
                aimOriginWorld = rig.stagePointToWorld(
                    Vector3(input.hmdPosStage.x, input.hmdPosStage.y - 0.25f, input.hmdPosStage.z),
                    worldPosStage,
                )
                aimDirWorld = rig.stageDirToWorld(input.hmdRotStage.rotateVector(Vector3(0f, -0.22f, -1f)))
            }
            val result = TeleportArcSolver.traceArc(
                originWorld = aimOriginWorld,
                aimDirWorld = aimDirWorld,
                colliders = anchors.wallAndFurnitureColliders,
                wallBlockers = anchors.fullHeightWallBlockers,
                walkableZones = anchors.walkableFloorZones,
            )
            lastTeleportResult = result

            if (lastTeleportValidTint != result.isValid) {
                lastTeleportValidTint = result.isValid
                val arcCol = if (result.isValid) Color4(0.14f, 0.96f, 1.0f, 0.92f) else Color4(1.0f, 0.28f, 0.28f, 0.86f)
                val ringCol = if (result.isValid) Color4(0.14f, 1.0f, 0.58f, 0.90f) else Color4(1.0f, 0.24f, 0.24f, 0.85f)
                assets.teleportArcMaterial.setBaseColor(arcCol)
                assets.teleportRingMaterial.setBaseColor(ringCol)
            }
            assets.teleportArcBeads.forEachIndexed { idx, bead ->
                val pt = result.points.getOrNull(idx)
                if (pt != null) {
                    if (!bead.enabled) setScaleVisible(bead, true)
                    bead.components.get<TransformComponent>()?.apply {
                        position = pt
                        scaleVector = Vector3(1f, 1f, 1f)
                    }
                } else if (bead.enabled) {
                    setScaleVisible(bead, false)
                }
            }
            val land = result.landingPos
            if (land != null) {
                if (!assets.teleportRingEntity.enabled) assets.teleportRingEntity.enabled = true
                setModelVisibleRecursive(assets.teleportRingEntity, true)
                assets.teleportRingEntity.components.get<TransformComponent>()?.apply {
                    position = Vector3(land.x, 0.018f, land.z)
                    scaleVector = Vector3(0.68f, 1.0f, 0.68f)
                }
            } else if (assets.teleportRingEntity.enabled) {
                setScaleVisible(assets.teleportRingEntity, false)
            }
        } else if (teleportAiming && stickMag < 0.22f) {
            val res = lastTeleportResult
            hideTeleportVisuals()
            if (res != null && res.isValid && res.landingPos != null) {
                val dest = res.landingPos
                comfortController.triggerBlink(durationSec = 0.14f, peakAlpha = 0.94f) {
                    rig.teleportToWorldFeet(dest)
                }
                pulseHaptic(HandController.Left, HandControllerHapticType.Step)
            }
        }
    }

    private fun hideTeleportVisuals() {
        teleportAiming = false
        lastTeleportResult = null
        lastTeleportValidTint = null
        val assets = sceneAssets ?: return
        for (bead in assets.teleportArcBeads) {
            if (bead.enabled) setScaleVisible(bead, false)
        }
        if (assets.teleportRingEntity.enabled) {
            setScaleVisible(assets.teleportRingEntity, false)
        }
    }

    private fun rinseActiveTool(bucketPos: Vector3, nozzleWorld: Vector3? = null) {
        val snap = store.current
        if (!ToolPermissionPolicy.canRinseInBucket(snap.activeTool)) return
        val addBucketDirt = snap.activeToolDirtiness * 0.28f
        val newBucketDirt = (snap.bucketDirtiness + addBucketDirt).coerceIn(0f, 1f)
        store.update {
            it.copy(
                mopDirtiness = 0f,
                bucketDirtiness = newBucketDirt,
                statusToast = "✓ 吸污仓已高压排空！污水桶余量 ${(100 - (newBucketDirt * 100).toInt())}%",
            )
        }
        showTransientBanner("✓ 脉冲吸污仓已排空归零！", 1.5f)
        if (nozzleWorld != null) {
            sceneAssets?.particles?.triggerBucketPurgeStream(nozzleWorld, bucketPos)
        } else {
            sceneAssets?.particles?.triggerBucketSplash(bucketPos, bloody = true)
        }
        sceneAssets?.audioEngine?.playRinse()
        refreshMaterialsAndBucket()
        pulseHaptic(HandController.Right, HandControllerHapticType(level = 225, frequency = 165, duration = 64))
    }

    private fun refreshMaterialsAndBucket() {
        val assets = sceneAssets ?: return
        val snap = store.current
        // Cyber Vac-X9 translucent Bio-Sludge Canister shifts neon emerald (empty) -> amber (half) -> warning crimson (full!)
        val d = snap.mopDirtiness.coerceIn(0f, 1f)
        val tankCol = if (d < 0.5f) {
            lerpColor(Color4(0.14f, 0.96f, 0.72f, 0.92f), Color4(1.0f, 0.74f, 0.16f, 0.94f), d * 2f)
        } else {
            lerpColor(Color4(1.0f, 0.74f, 0.16f, 0.94f), Color4(1.0f, 0.14f, 0.18f, 0.96f), (d - 0.5f) * 2f)
        }
        assets.mopHeadMaterial?.apply {
            setBaseColor(tankCol)
            setEmissiveColor(tankCol)
        }
        assets.vacNozzleMaterial?.apply {
            val nozCol = if (d >= BloodMaskTile.SMEAR_THRESHOLD) Color4(1.0f, 0.18f, 0.20f, 1f) else Color4(0.14f, 0.98f, 0.80f, 1f)
            setBaseColor(nozCol)
            setEmissiveColor(nozCol)
        }
        val bDirt = snap.bucketDirtiness.coerceIn(0f, 1f)
        if (!snap.bucketHasWater) {
            assets.bucketWaterEntity?.let { setScaleVisible(it, false) }
        } else {
            assets.bucketWaterEntity?.let { we ->
                setScaleVisible(we, true)
                we.components.get<TransformComponent>()?.apply {
                    position = Vector3(position.x, bDirt * 0.045f, position.z)
                }
            }
            assets.bucketWaterMaterial?.setBaseColor(
                lerpColor(Color4(0.24f, 0.68f, 0.86f, 0.84f), Color4(0.38f, 0.06f, 0.07f, 0.94f), bDirt)
            )
        }
    }

    private fun refreshDepositedBags() {
        val assets = sceneAssets ?: return
        // Ep1 uses our articulated sealed Waste Compactor Bin — NEVER spawn loose trash bags outside the sealed bin!
        if (assets.bioPodEntity != null) {
            assets.depositedBagEntities.forEach { setScaleVisible(it, false) }
            return
        }
        val count = store.current.trashCollected
        assets.depositedBagEntities.forEachIndexed { idx, ent ->
            val show = count >= (idx * 3 + 1)
            setScaleVisible(ent, show)
        }
    }

    private fun refreshTargetRingsAndGhosts(hoveredFurnitureId: String? = null) {
        val assets = sceneAssets ?: return
        val sense = store.current.cleanerSenseActive
        val showGravGuides = ToolPermissionPolicy.canPickOrCarryProps(store.current.activeTool)
        val carriedId = carryingFurniture?.id
        for (p in assets.props) {
            if (p.kind == PropKind.FURNITURE) {
                // When actively carrying furniture, focus exclusively on THAT item's blueprint & ring so there is zero confusion!
                val show = if (carriedId != null) {
                    !p.completed && p.id == carriedId
                } else {
                    !p.completed && (sense || showGravGuides || p.id == hoveredFurnitureId)
                }
                p.ringEntity?.let { setScaleVisible(it, show) }
                p.ghostEntity?.let { setScaleVisible(it, show) }
            } else if (!p.completed && (p.kind == PropKind.EVIDENCE || p.kind == PropKind.DATA_SHARD)) {
                // Cyber-Optic Ping illuminates all uncollected Evidence (amber) and Data Shards (cyan-gold) across the room!
                if (sense) {
                    val glow = if (p.kind == PropKind.DATA_SHARD) {
                        Color4(0.14f, 0.96f, 1.0f, 1f)
                    } else {
                        Color4(1.0f, 0.78f, 0.16f, 1f)
                    }
                    p.highlightMaterials.forEach { it.material.setEmissiveColor(glow) }
                } else if (p.id != lastHoveredPropId) {
                    p.highlightMaterials.forEach { it.material.setEmissiveColor(it.baseEmissive) }
                }
            }
            // Keep soft horizontal grounded contact shadow locked to each floor prop & hidden while carried/collected!
            p.shadowEntity?.let { sh ->
                val isCarried = (p == carryingFurniture) || (p == carryingBodyProp) || (p.kind == PropKind.BUCKET && holdingBucket)
                val isHidden = !p.entity.enabled || (p.completed && p.kind != PropKind.FURNITURE)
                val showShadow = !isCarried && !isHidden
                if (sh.enabled != showShadow) {
                    sh.enabled = showShadow
                    setModelVisibleRecursive(sh, showShadow)
                }
                if (showShadow) {
                    val ptf = p.entity.components.get<TransformComponent>()
                    val stf = sh.components.get<TransformComponent>()
                    if (ptf != null && stf != null) {
                        stf.position = Vector3(ptf.position.x, p.shadowBaseY, ptf.position.z)
                        stf.eulerAngles = EulerAngles(-90f, ptf.eulerAngles.yaw, 0f)
                    }
                }
            }
        }
        val showExtract = carryingBody || store.current.bagFillCount > 0 || sense
        assets.extractionRingEntity.enabled = showExtract
        setModelVisibleRecursive(assets.extractionRingEntity, showExtract)
        assets.extractionRingEntity.components.get<TransformComponent>()?.scaleVector =
            if (showExtract) Vector3(1.35f, 1.0f, 1.35f) else Vector3(0.0001f, 0.0001f, 0.0001f)
    }

    private fun applyToolVisibility(tool: ToolType) {
        val assets = sceneAssets ?: return
        val snap = store.current
        val hideToolsForUiOrCutscene = snap.tabletVisible ||
            rig.isInCctvMode ||
            snap.missionPhase == MissionPhase.INTRO_BRIEFING ||
            snap.missionPhase == MissionPhase.EXTRACTING_GEAR ||
            snap.missionPhase == MissionPhase.DRONE_INSPECTION ||
            snap.missionPhase == MissionPhase.BUSTED_TIMEOUT
        setScaleVisible(
            assets.flashlightToolEntity,
            !rig.isInCctvMode && snap.missionPhase != MissionPhase.EXTRACTING_GEAR && snap.missionPhase != MissionPhase.DRONE_INSPECTION,
        )
        setScaleVisible(assets.foamGunToolEntity, !hideToolsForUiOrCutscene && tool == ToolType.FOAM_GUN)
        setScaleVisible(assets.washerToolEntity, !hideToolsForUiOrCutscene && tool == ToolType.WASHER)
        setScaleVisible(assets.mopToolEntity, !hideToolsForUiOrCutscene && tool == ToolType.MOP)
        setScaleVisible(assets.gravPickerToolEntity, !hideToolsForUiOrCutscene && tool == ToolType.GRAV_PICKER)
        if (hideToolsForUiOrCutscene || tool != ToolType.WASHER) {
            setScaleVisible(assets.waterJetBeamEntity, false)
            setScaleVisible(assets.waterSplashFanEntity, false)
        }
        if (hideToolsForUiOrCutscene || tool != ToolType.FOAM_GUN) {
            setScaleVisible(assets.foamSprayBeamEntity, false)
            lastFoamLedBucket = -1
        }
        if (hideToolsForUiOrCutscene || tool != ToolType.MOP) {
            setScaleVisible(assets.vacVortexBeamEntity, false)
            lastVacVortexMode = -1
        }
        if (hideToolsForUiOrCutscene || tool != ToolType.GRAV_PICKER) {
            lastGravCoreMode = -1
        }
        refreshTargetRingsAndGhosts()
    }

    private fun hideProp(entity: Entity) {
        setModelVisibleRecursive(entity, false)
        entity.enabled = false
        entity.components.get<TransformComponent>()?.apply {
            position = Vector3(0f, -10f, 0f)
            scaleVector = Vector3(0.0001f, 0.0001f, 0.0001f)
        }
    }

    private fun setScaleVisible(entity: Entity, visible: Boolean) {
        if (entity.enabled != visible) entity.enabled = visible
        setModelVisibleRecursive(entity, visible)
        entity.components.get<TransformComponent>()?.scaleVector =
            if (visible) Vector3(1f, 1f, 1f) else Vector3(0.0001f, 0.0001f, 0.0001f)
    }

    private fun setModelVisibleRecursive(entity: Entity, visible: Boolean) {
        entity.components.get<ModelComponent>()?.isVisible = visible
        entity.getChildren().forEach { setModelVisibleRecursive(it, visible) }
    }

    private fun updateTabletVisibility(visible: Boolean) {
        if (visible) {
            tabletNeedsAnchor = true
            tabletPopupState = SpatialPopupFollowSolver.PopupState()
        }
        tabletEntity?.apply {
            if (enabled != visible) enabled = visible
            val sc = if (visible) SpatialPopupFollowSolver.BASE_PANEL_SCALE else 0.0001f
            components.get<TransformComponent>()?.scaleVector = Vector3(sc, sc, sc)
        }
        onTabletVisibleChange?.invoke(visible)
    }

    private fun stageDirToWorldRoot(worldRoot: Entity, originStage: Vector3, dirStage: Vector3): Vector3 {
        val originWorld = worldRoot.convertPositionFrom(originStage, null)
        val endWorld = worldRoot.convertPositionFrom(
            Vector3(originStage.x + dirStage.x, originStage.y + dirStage.y, originStage.z + dirStage.z),
            null,
        )
        return (endWorld - originWorld).normalize()
    }

    private fun raycastCleanable(
        rayOriginWorld: Vector3,
        rayDirWorld: Vector3,
        length: Float,
    ): CleanSurfaceHit? {
        val hit = WorldRaycastSolver.raycastCleanableSurface(
            rayOriginWorld = rayOriginWorld,
            rayDirWorld = rayDirWorld,
            surfaces = anchors.cleanableSurfaces,
            wallBlockers = anchors.fullHeightWallBlockers,
            maxLen = length,
        ) ?: return null
        return CleanSurfaceHit(hit.worldPos, hit.isWall)
    }

    private fun stepDropSettleAnims(dt: Float) {
        if (activeDropSettleAnims.isEmpty()) return
        val iter = activeDropSettleAnims.iterator()
        while (iter.hasNext()) {
            val anim = iter.next()
            anim.elapsed += dt
            val tNorm = (anim.elapsed / anim.duration).coerceIn(0f, 1f)
            val yNow = CarryPhysicsSolver.computeDropSettleY(anim.startY, anim.floorY, tNorm, anim.massKg)
            anim.entity.components.get<TransformComponent>()?.apply {
                position = Vector3(anim.x, yNow, anim.z)
                if (tNorm >= 0.62f) {
                    quaternion = Quat.slerp(quaternion, anim.targetEuler.toQuat(), (dt * 18f).coerceIn(0.2f, 1f))
                }
            }
            if (tNorm >= 1f) {
                anim.entity.components.get<TransformComponent>()?.apply {
                    position = Vector3(anim.x, anim.floorY, anim.z)
                    eulerAngles = anim.targetEuler
                }
                iter.remove()
            }
        }
    }

    private fun pulseHaptic(hand: HandController, type: HandControllerHapticType) {
        runCatching { haptic?.feedback(type, hand) }
    }

    private fun pulseHapticSpec(hand: HandController, spec: HapticPulseSpec) {
        pulseHaptic(hand, HandControllerHapticType(level = spec.level, frequency = spec.frequency, duration = spec.durationMs))
    }

    private fun throttledScrubHapticSpec(spec: HapticPulseSpec) {
        throttledScrubHaptic(HandControllerHapticType(level = spec.level, frequency = spec.frequency, duration = spec.durationMs))
    }

    private fun throttledCarryStrainHaptic(spec: HapticPulseSpec, bothHands: Boolean) {
        val now = SystemClock.uptimeMillis()
        if (now - lastCarryStrainHapticMs >= 135L) {
            lastCarryStrainHapticMs = now
            pulseHapticSpec(HandController.Right, spec)
            if (bothHands) pulseHapticSpec(HandController.Left, spec)
        }
    }

    private fun throttledScrubHaptic(type: HandControllerHapticType) {
        val now = SystemClock.uptimeMillis()
        if (now - lastHapticMs >= 55L) {
            lastHapticMs = now
            pulseHaptic(HandController.Right, type)
        }
    }

    private fun lerpColor(a: Color4, b: Color4, t: Float): Color4 {
        val k = t.coerceIn(0f, 1f)
        return Color4(
            a.red + (b.red - a.red) * k,
            a.green + (b.green - a.green) * k,
            a.blue + (b.blue - a.blue) * k,
            a.alpha + (b.alpha - a.alpha) * k,
        )
    }

    private fun distXZ(a: Vector3, b: Vector3): Float {
        val dx = a.x - b.x
        val dz = a.z - b.z
        return sqrt(dx * dx + dz * dz)
    }

    private fun dist3(a: Vector3, b: Vector3): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        val dz = a.z - b.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    fun dispose() {
        if (ActiveSessionHolder.current === this) ActiveSessionHolder.current = null
        rig.stop()
        sceneAssets?.dispose()
        sceneAssets = null
    }

    companion object {
        private const val TAG = "DarkSweepXR"
        const val OPTIC_PING_DURATION_SEC = 3.5f
        const val OPTIC_PING_COOLDOWN_SEC = 6.0f
    }
}

object ActiveSessionHolder {
    @Volatile
    var current: CrimeSceneCoordinator? = null
}

/** Zero-arg ECS System registered with `registerSystem<CrimeSceneGameSystem>()`. */
class CrimeSceneGameSystem : System() {
    override fun update(context: SceneUpdateContext) {
        ActiveSessionHolder.current?.updateFrame(context)
    }
}
