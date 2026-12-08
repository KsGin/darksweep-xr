package com.pico.crimescenecleaner.locomotion

import android.util.Log
import com.pico.crimescenecleaner.core.SurfaceAnchorProvider
import com.pico.crimescenecleaner.core.Vec2f
import com.pico.crimescenecleaner.core.Vec3f
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.controller.ControllerActionData
import com.pico.spatial.tracking.controller.ControllerPose
import com.pico.spatial.tracking.controller.ControllerTrackingData
import com.pico.spatial.tracking.controller.ControllerTrackingProvider
import com.pico.spatial.tracking.hand.HandJoint
import com.pico.spatial.tracking.hand.HandPose
import com.pico.spatial.tracking.hand.HandTrackingData
import com.pico.spatial.tracking.hand.HandTrackingProvider
import com.pico.spatial.tracking.hmd.HMDPose
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

enum class HandSource {
    CONTROLLER,
    HAND,
    FALLBACK,
}

object HandPoseMath {
    private const val EPS = 1e-4f

    /**
     * Converts right-handed orthonormal column basis [xAxis, yAxis, zAxis] to a normalized [Quat].
     */
    fun basisToQuat(xAxis: Vector3, yAxis: Vector3, zAxis: Vector3): Quat {
        val m00 = xAxis.x
        val m10 = xAxis.y
        val m20 = xAxis.z
        val m01 = yAxis.x
        val m11 = yAxis.y
        val m21 = yAxis.z
        val m02 = zAxis.x
        val m12 = zAxis.y
        val m22 = zAxis.z

        val trace = m00 + m11 + m22
        val qx: Float
        val qy: Float
        val qz: Float
        val qw: Float
        when {
            trace > 0f -> {
                val s = sqrt((trace + 1f).coerceAtLeast(EPS)) * 2f
                qw = 0.25f * s
                qx = (m21 - m12) / s
                qy = (m02 - m20) / s
                qz = (m10 - m01) / s
            }
            m00 > m11 && m00 > m22 -> {
                val s = sqrt((1f + m00 - m11 - m22).coerceAtLeast(EPS)) * 2f
                qw = (m21 - m12) / s
                qx = 0.25f * s
                qy = (m01 + m10) / s
                qz = (m02 + m20) / s
            }
            m11 > m22 -> {
                val s = sqrt((1f + m11 - m00 - m22).coerceAtLeast(EPS)) * 2f
                qw = (m02 - m20) / s
                qx = (m01 + m10) / s
                qy = 0.25f * s
                qz = (m12 + m21) / s
            }
            else -> {
                val s = sqrt((1f + m22 - m00 - m11).coerceAtLeast(EPS)) * 2f
                qw = (m10 - m01) / s
                qx = (m02 + m20) / s
                qy = (m12 + m21) / s
                qz = 0.25f * s
            }
        }
        val mag = sqrt(qx * qx + qy * qy + qz * qz + qw * qw)
        if (!mag.isFinite() || mag < EPS) return Quat.identity()
        return Quat(qx / mag, qy / mag, qz / mag, qw / mag)
    }

    /**
     * Derives an anatomical grip quaternion with -Z pointing out of the hand toward fingers
     * and +Y pointing toward the thumb/radial edge. Works identically for left and right hands.
     */
    fun computeGripRotation(
        wrist: Vector3,
        middleProximal: Vector3,
        indexProximal: Vector3,
        littleProximal: Vector3,
    ): Quat? {
        val rawZ = Vector3(
            wrist.x - middleProximal.x,
            wrist.y - middleProximal.y,
            wrist.z - middleProximal.z,
        )
        val lenZ = rawZ.length()
        if (!lenZ.isFinite() || lenZ < 0.01f) return null
        val zAxis = rawZ / lenZ

        val upApproxRaw = Vector3(
            indexProximal.x - littleProximal.x,
            indexProximal.y - littleProximal.y,
            indexProximal.z - littleProximal.z,
        )
        val lenUp = upApproxRaw.length()
        if (!lenUp.isFinite() || lenUp < 0.01f) return null
        val upApprox = upApproxRaw / lenUp

        val rawX = Vector3.cross(upApprox, zAxis)
        val lenX = rawX.length()
        if (!lenX.isFinite() || lenX < 0.01f) return null
        val xAxis = rawX / lenX
        val yAxis = Vector3.cross(zAxis, xAxis).normalize()
        return basisToQuat(xAxis, yAxis, zAxis)
    }
}

data class RigInputFrame(
    val hmdPosStage: Vector3,
    val hmdRotStage: Quat,
    val leftHandStagePos: Vector3,
    val leftHandStageRot: Quat,
    val rightHandStagePos: Vector3,
    val rightHandStageRot: Quat,
    val rightAimOriginStage: Vector3,
    val rightAimRotStage: Quat,
    val rightAimDirStage: Vector3,
    val leftTracked: Boolean,
    val rightTracked: Boolean,
    val usingHandTracking: Boolean,
    val controllersTracked: Boolean,
    val leftStickX: Float,
    val leftStickY: Float,
    val rightStickX: Float,
    val rightStickY: Float,
    val rightTriggerValue: Float,
    val rightTriggerJustPressed: Boolean,
    val leftTriggerValue: Float,
    val leftTriggerJustPressed: Boolean,
    val leftIndexPinchJustPressed: Boolean,
    val leftGripJustPressed: Boolean,
    val rightGripJustPressed: Boolean,
    val rightGripHeld: Boolean = false,
    val rightGripJustReleased: Boolean = false,
    val aJustPressed: Boolean,
    val bJustPressed: Boolean,
    val xJustPressed: Boolean,
    val yJustPressed: Boolean,
    val moveIntensity: Float = 0f,
    val requestedSnapTurnDeg: Float = 0f,
    val hmdTracked: Boolean = false,
)

/**
 * Manages HMD, Controller, and Hand tracking providers, comfort locomotion + blink-ready snap turning,
 * 100% head-locked 6DOF world anchoring (zero wall/UI head-drag!), and Stage <-> Apartment-World transforms.
 */
class FirstPersonRig(private val anchors: SurfaceAnchorProvider) {
    private val hmdProvider = HMDTrackingProvider()
    private val controllerProvider = ControllerTrackingProvider()
    private val handProvider = HandTrackingProvider()

    @Volatile
    private var latestActions: ControllerActionData? = null

    @Volatile
    private var latestCtrlFlow: ControllerTrackingData? = null

    @Volatile
    private var latestHandFlow: HandTrackingData? = null

    private var flowScope: CoroutineScope? = null
    private var flowJobs: MutableList<Job> = mutableListOf()

    private val actionListener = object : ControllerTrackingProvider.ControllerActionListener {
        override fun onControllerAction(action: ControllerActionData) {
            latestActions = action
        }
    }

    /** Player logical floor position inside apartment world space (meters). */
    var worldFeetPos = Vec2f(anchors.playerSpawn.x, anchors.playerSpawn.z)
        private set

    /** Additional yaw offset in degrees from right-stick or HUD turning. */
    var worldYawOffsetDeg = 0f
        private set

    /**
     * Canonical Stage-space XZ translation of Apartment WorldRoot.
     * NEVER modified by physical HMD movement or UI freeze -> 100% locked 6DOF room with zero head-drag nausea!
     */
    private var worldRootStageXZ = Vec2f(-anchors.playerSpawn.x, -anchors.playerSpawn.z)
    private var worldRootInitialized = false
    private var lastHmdPosStage = Vector3(0f, DEFAULT_EYE_HEIGHT, 0f)
    private var prevHmdStageY: Float? = null
    private var lockedFloorCompY: Float? = null

    // Fixed high-corner CCTV surveillance camera mode (activated after player evacuates the crime scene)
    private var cctvActive: Boolean = false
    private var cctvWorldEyePos: Vec3f = Vec3f(0f, 2.38f, 0f)
    private var cctvStageAnchorY: Float = DEFAULT_EYE_HEIGHT

    val isInCctvMode: Boolean
        get() = cctvActive

    // Comfort smooth-walk velocity ramp (prevents vestibular start/stop acceleration spikes)
    private var smoothVelWorld = Vec2f(0f, 0f)

    // Provider lazy-retry & transition logging
    private var retryTimerSec = 0f
    private var retryCount = 0
    private var lastModeSignature: String? = null
    private var lastCtrlRetrySig: String? = null
    private var lastHandRetrySig: String? = null
    private var smoothedHandAimRot: Quat? = null

    // Edge-detection latches
    private var prevA = false
    private var prevB = false
    private var prevX = false
    private var prevY = false
    private var prevRightTrigger = false
    private var prevLeftTrigger = false
    private var prevLeftIndexPinch = false
    private var prevLeftGrip = false
    private var prevRightGrip = false
    private var snapTurnArmed = true
    private var started = false

    fun start() {
        if (started) return
        started = true
        retryTimerSec = 0f
        retryCount = 0
        runCatching {
            val hmdRes = hmdProvider.start()
            val ctrlRes = controllerProvider.start()
            val handRes = handProvider.start()
            controllerProvider.addControllerActionListener(actionListener)

            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            flowScope = scope
            flowJobs.add(scope.launch { controllerProvider.dataFlow.collect { latestCtrlFlow = it } })
            flowJobs.add(scope.launch { handProvider.dataFlow.collect { latestHandFlow = it } })

            Log.i(
                TAG,
                "Tracking started: hmd=$hmdRes(${hmdProvider.state}/${hmdProvider.supportState}), " +
                    "ctrl=$ctrlRes(${controllerProvider.state}/${controllerProvider.supportState}), " +
                    "hand=$handRes(${handProvider.state}/${handProvider.supportState})",
            )
        }.onFailure {
            Log.w(TAG, "Tracking start warning: ${it.message}")
        }
    }

    fun stop() {
        if (!started) return
        started = false
        flowJobs.forEach { it.cancel() }
        flowJobs.clear()
        flowScope?.cancel()
        flowScope = null
        runCatching {
            controllerProvider.removeControllerActionListener(actionListener)
            controllerProvider.stop()
            handProvider.stop()
            hmdProvider.stop()
        }
    }

    private var initializedWithValidHmd = false

    fun resetPose() {
        cctvActive = false
        worldFeetPos = Vec2f(anchors.playerSpawn.x, anchors.playerSpawn.z)
        worldYawOffsetDeg = 0f
        smoothVelWorld = Vec2f(0f, 0f)
        worldRootInitialized = false
        initializedWithValidHmd = false
        prevHmdStageY = null
        lockedFloorCompY = null
        placeWorldFeetUnderHmd(worldFeetPos, lastHmdPosStage)
    }

    /**
     * Switches cleanly from first-person player mode to a fixed wall-mounted high-corner CCTV security camera
     * looking across the empty crime scene while keeping horizon 100% level & 6DOF locked (zero VR nausea).
     */
    fun enterCctvView(
        cameraWorldPos: Vec3f,
        desiredLookYawDeg: Float,
        hmdRotStage: Quat,
        hmdPosStage: Vector3 = lastHmdPosStage,
    ) {
        val hmdFwd = hmdRotStage.rotateVector(Vector3(0f, 0f, -1f))
        val hmdYawDeg = (atan2(-hmdFwd.x.toDouble(), -hmdFwd.z.toDouble()) * 180.0 / PI).toFloat()
        smoothVelWorld = Vec2f(0f, 0f)
        worldYawOffsetDeg = (desiredLookYawDeg - hmdYawDeg) % 360f
        cctvWorldEyePos = cameraWorldPos
        cctvStageAnchorY = hmdPosStage.y
        cctvActive = true
        placeWorldFeetUnderHmd(Vec2f(cameraWorldPos.x, cameraWorldPos.z), hmdPosStage)
    }

    /** Leaves fixed CCTV surveillance camera mode and returns to first-person standing height at [restoreFeetPos]. */
    fun exitCctvView(
        restoreFeetPos: Vec2f = Vec2f(anchors.playerSpawn.x, anchors.playerSpawn.z),
        desiredWorldYawDeg: Float = 0f,
        hmdRotStage: Quat = Quat.identity(),
        hmdPosStage: Vector3 = lastHmdPosStage,
    ) {
        cctvActive = false
        val hmdFwd = hmdRotStage.rotateVector(Vector3(0f, 0f, -1f))
        val hmdYawDeg = (atan2(-hmdFwd.x.toDouble(), -hmdFwd.z.toDouble()) * 180.0 / PI).toFloat()
        smoothVelWorld = Vec2f(0f, 0f)
        worldYawOffsetDeg = (desiredWorldYawDeg - hmdYawDeg) % 360f
        placeWorldFeetUnderHmd(restoreFeetPos, hmdPosStage)
    }

    /**
     * Places the player cleanly at an episode's safe post-exit observation vantage so they can
     * watch the Police Recon Drone patrol without clipping walls or drifting.
     */
    fun snapToObserverVantage(
        feetPos: Vec2f,
        desiredWorldYawDeg: Float,
        hmdRotStage: Quat,
        hmdPosStage: Vector3 = lastHmdPosStage,
    ) {
        val hmdFwd = hmdRotStage.rotateVector(Vector3(0f, 0f, -1f))
        val hmdYawDeg = (atan2(-hmdFwd.x.toDouble(), -hmdFwd.z.toDouble()) * 180.0 / PI).toFloat()
        smoothVelWorld = Vec2f(0f, 0f)
        worldYawOffsetDeg = (desiredWorldYawDeg - hmdYawDeg) % 360f
        placeWorldFeetUnderHmd(feetPos, hmdPosStage)
    }

    /** Teleports player cleanly so their current physical HMD stands on [targetFeet] in Apartment World. */
    fun teleportToWorldFeet(targetFeet: Vec2f, hmdPosStage: Vector3 = lastHmdPosStage) {
        smoothVelWorld = Vec2f(0f, 0f)
        placeWorldFeetUnderHmd(targetFeet, hmdPosStage)
    }

    /** Rotates player facing yaw by [deltaDeg] pivoting cleanly around their physical eye position. */
    fun applyYawDeltaAroundHmd(deltaDeg: Float, hmdPosStage: Vector3 = lastHmdPosStage) {
        if (!worldRootInitialized) {
            worldYawOffsetDeg = (worldYawOffsetDeg + deltaDeg) % 360f
            return
        }
        syncWorldFeetFromStage(hmdPosStage)
        val pivotFeet = worldFeetPos
        worldYawOffsetDeg = (worldYawOffsetDeg + deltaDeg) % 360f
        placeWorldFeetUnderHmd(pivotFeet, hmdPosStage)
    }

    /** Steps player forward/backward cleanly in the current looking direction (used by bare-hand HUD nav). */
    fun stepVirtualForward(meters: Float, hmdRotStage: Quat) {
        val totalYawRad = currentFacingYawRad(hmdRotStage)
        val dx = -sin(totalYawRad) * meters
        val dz = -cos(totalYawRad) * meters
        applyVirtualWorldMove(Vec2f(dx, dz))
    }

    /** Rotates player facing yaw by deltaDeg degrees (used by bare-hand HUD turn controls). */
    fun turnYawDegrees(deltaDeg: Float) {
        applyYawDeltaAroundHmd(deltaDeg, lastHmdPosStage)
    }

    /** Moves player directly via RoomCollisionSolver (used by automated QA playthrough verification). */
    fun moveWorldDelta(dx: Float, dz: Float) {
        applyVirtualWorldMove(Vec2f(dx, dz))
    }

    private fun placeWorldFeetUnderHmd(targetFeet: Vec2f, hmdPosStage: Vector3) {
        val invYaw = EulerAngles(0f, -worldYawOffsetDeg, 0f).toQuat()
        val rotatedFeet = invYaw.rotateVector(Vector3(targetFeet.x, 0f, targetFeet.z))
        worldRootStageXZ = Vec2f(hmdPosStage.x - rotatedFeet.x, hmdPosStage.z - rotatedFeet.z)
        worldFeetPos = targetFeet
        worldRootInitialized = true
    }

    private fun syncWorldFeetFromStage(hmdPosStage: Vector3) {
        val yawQuat = EulerAngles(0f, worldYawOffsetDeg, 0f).toQuat()
        val rel = yawQuat.rotateVector(
            Vector3(hmdPosStage.x - worldRootStageXZ.x, 0f, hmdPosStage.z - worldRootStageXZ.z),
        )
        worldFeetPos = Vec2f(rel.x, rel.z)
    }

    private fun applyVirtualWorldMove(deltaWorld: Vec2f) {
        val nextFeet = RoomCollisionSolver.moveAndSlide(
            current = worldFeetPos,
            delta = deltaWorld,
            colliders = anchors.wallAndFurnitureColliders,
        )
        val appliedX = nextFeet.x - worldFeetPos.x
        val appliedZ = nextFeet.z - worldFeetPos.z
        if (abs(appliedX) > 1e-6f || abs(appliedZ) > 1e-6f) {
            val invYaw = EulerAngles(0f, -worldYawOffsetDeg, 0f).toQuat()
            val stageDelta = invYaw.rotateVector(Vector3(appliedX, 0f, appliedZ))
            worldRootStageXZ = Vec2f(worldRootStageXZ.x - stageDelta.x, worldRootStageXZ.z - stageDelta.z)
            worldFeetPos = nextFeet
        }
    }

    fun stepFrame(
        dtSeconds: Float,
        snapTurnEnabled: Boolean,
        frozenForUi: Boolean,
        walkSpeedOverride: Float? = null,
        lockRightStickForPlacement: Boolean = false,
        teleportModeEnabled: Boolean = false,
        deferSnapTurnForBlink: Boolean = true,
    ): RigInputFrame {
        // Periodic lazy retry whenever hand/controller tracking isn't STARTED (e.g. waiting for permission prompt)
        if (dtSeconds > 0f) {
            retryTimerSec += dtSeconds
            if (retryTimerSec >= PROVIDER_RETRY_INTERVAL_SEC) {
                retryTimerSec = 0f
                retryCount++
                maybeRetryProviders()
            }
        }

        val hmdData = runCatching { hmdProvider.latestData }.getOrNull()
        val hmdValid = hmdData?.hmdPose?.let { p ->
            p.position.isFinite() &&
                (abs(p.position.x) > 0.0005f || abs(p.position.y) > 0.05f || abs(p.position.z) > 0.0005f)
        } == true
        val hmdPose: HMDPose = if (hmdValid) hmdData!!.hmdPose else HMDPose(Vector3(0f, DEFAULT_EYE_HEIGHT, 0f), Quat.identity())
        val hmdPos = hmdPose.position
        val hmdRot = hmdPose.rotation
        lastHmdPosStage = hmdPos

        // Initialize worldRootStageXZ once cleanly onto playerSpawn (and re-anchor once on first real HMD pose).
        // After initialization, worldRootStageXZ NEVER shifts on physical head lean or UI freeze -> 0 head-drag nausea!
        if (!worldRootInitialized || (hmdValid && !initializedWithValidHmd)) {
            placeWorldFeetUnderHmd(worldFeetPos, hmdPos)
            if (hmdValid) initializedWithValidHmd = true
        } else {
            syncWorldFeetFromStage(hmdPos)
        }

        // Self-healing floor compensation: preserves true 1:1 crouching/standing while automatically
        // recalibrating if the app launched on a desk and was later put onto the user's head.
        if (hmdValid) {
            val prevY = prevHmdStageY
            val currentComp = lockedFloorCompY
            val eyeInRoom = if (currentComp != null) hmdPos.y - currentComp else Float.NaN
            val suddenJump = prevY != null && abs(hmdPos.y - prevY) > 0.35f
            val outOfRoomBounds = currentComp == null || eyeInRoom < 0.45f || eyeInRoom > 2.25f
            if (outOfRoomBounds || suddenJump) {
                val nextComp = computeCalibratedFloorCompY(hmdPos.y)
                if (nextComp != lockedFloorCompY) {
                    lockedFloorCompY = nextComp
                    Log.i(
                        TAG,
                        "Floor calibration updated: hmdY=${"%.2f".format(hmdPos.y)} -> " +
                            "compY=${"%.2f".format(nextComp)} (eyeInRoom=${"%.2f".format(hmdPos.y - nextComp)})",
                    )
                }
            }
            prevHmdStageY = hmdPos.y
        }

        val ctrlData: ControllerTrackingData? =
            runCatching { controllerProvider.latestData }.getOrNull() ?: latestCtrlFlow
        val handData: HandTrackingData? =
            runCatching { handProvider.latestData }.getOrNull() ?: latestHandFlow
        val actions = latestActions

        val leftCtrlPose = ctrlData?.left
        val rightCtrlPose = ctrlData?.right
        val leftCtrlValid = hasValidPose(leftCtrlPose)
        val rightCtrlValid = hasValidPose(rightCtrlPose)
        // Clear stale controller actions whenever controllers are asleep/untracked so buttons never stick!
        val activeActions = if (leftCtrlValid || rightCtrlValid) actions else null

        val leftHandPose = handData?.left
        val rightHandPose = handData?.right
        val leftHandGrip = if (!leftCtrlValid) extractHandGrip(leftHandPose) else null
        val rightHandGrip = if (!rightCtrlValid) extractHandGrip(rightHandPose) else null

        val leftSource = when {
            leftCtrlValid -> HandSource.CONTROLLER
            leftHandGrip != null -> HandSource.HAND
            else -> HandSource.FALLBACK
        }
        val rightSource = when {
            rightCtrlValid -> HandSource.CONTROLLER
            rightHandGrip != null -> HandSource.HAND
            else -> HandSource.FALLBACK
        }

        val modeSig = "L=$leftSource,R=$rightSource"
        if (modeSig != lastModeSignature) {
            lastModeSignature = modeSig
            Log.i(TAG, "Tracking active hands: $modeSig")
        }

        val leftPosStage = when (leftSource) {
            HandSource.CONTROLLER -> leftCtrlPose!!.position
            HandSource.HAND -> leftHandGrip!!.first
            HandSource.FALLBACK -> fallbackLeftHandPos(hmdPos, hmdRot)
        }
        val leftRotStage = when (leftSource) {
            HandSource.CONTROLLER -> leftCtrlPose!!.rotation
            HandSource.HAND -> leftHandGrip!!.second
            HandSource.FALLBACK -> fallbackHandRot(hmdRot, -10f, 12f)
        }
        val rightPosStage = when (rightSource) {
            HandSource.CONTROLLER -> rightCtrlPose!!.position
            HandSource.HAND -> rightHandGrip!!.first
            HandSource.FALLBACK -> fallbackRightHandPos(hmdPos, hmdRot)
        }
        val rightRotStage = when (rightSource) {
            HandSource.CONTROLLER -> rightCtrlPose!!.rotation
            HandSource.HAND -> rightHandGrip!!.second
            HandSource.FALLBACK -> fallbackHandRot(hmdRot, -12f, 12f)
        }

        val leftTracked = leftSource != HandSource.FALLBACK
        val rightTracked = rightSource != HandSource.FALLBACK
        val usingHands = (leftSource == HandSource.HAND || rightSource == HandSource.HAND) &&
            leftSource != HandSource.CONTROLLER && rightSource != HandSource.CONTROLLER

        val lStickX = activeActions?.left?.thumbstickValue?.x ?: 0f
        val lStickY = activeActions?.left?.thumbstickValue?.y ?: 0f
        val rStickX = activeActions?.right?.thumbstickValue?.x ?: 0f
        val rStickY = activeActions?.right?.thumbstickValue?.y ?: 0f

        // Right Index Pinch (HandTracking) OR Right Trigger (Controller)
        val rightHandPinch = max(
            handData?.rightPinch?.takeIf { it.isReady }?.pinchValue ?: 0f,
            tipPinchValue(rightHandPose, HandJoint.Index.THUMB_TIP, HandJoint.Index.INDEX_TIP),
        )
        val rightMiddlePinch = tipPinchValue(rightHandPose, HandJoint.Index.THUMB_TIP, HandJoint.Index.MIDDLE_TIP)

        // Left Index/Middle/Ring Pinches (HandTracking) OR Left Trigger/Buttons (Controller)
        val leftHandIndexPinch = max(
            handData?.leftPinch?.takeIf { it.isReady }?.pinchValue ?: 0f,
            tipPinchValue(leftHandPose, HandJoint.Index.THUMB_TIP, HandJoint.Index.INDEX_TIP),
        )
        val leftHandMiddlePinch = tipPinchValue(leftHandPose, HandJoint.Index.THUMB_TIP, HandJoint.Index.MIDDLE_TIP)
        val leftHandRingPinch = tipPinchValue(leftHandPose, HandJoint.Index.THUMB_TIP, HandJoint.Index.RING_TIP)

        val ctrlRTrig = activeActions?.right?.triggerValue ?: 0f
        val rTrig = max(ctrlRTrig, if (rightSource == HandSource.HAND) rightHandPinch else 0f)
        val rTrigDown = (activeActions?.right?.triggerPressed == true) || ctrlRTrig > 0.45f ||
            (rightSource == HandSource.HAND && rightHandPinch > 0.62f)

        val ctrlLTrig = activeActions?.left?.triggerValue ?: 0f
        val leftPinchActiveNow = leftSource == HandSource.HAND && leftHandIndexPinch > 0.62f
        val lTrig = max(ctrlLTrig, if (leftSource == HandSource.HAND) leftHandIndexPinch else 0f)
        val lTrigDown = (activeActions?.left?.triggerPressed == true) || ctrlLTrig > 0.45f || leftPinchActiveNow

        val lGripVal = activeActions?.left?.gripValue ?: 0f
        val rGripVal = activeActions?.right?.gripValue ?: 0f
        val lGrip = (activeActions?.left?.gripPressed == true) ||
            (if (prevLeftGrip) lGripVal > 0.35f else lGripVal > 0.55f)
        val rGrip = (activeActions?.right?.gripPressed == true) ||
            (if (prevRightGrip) rGripVal > 0.35f else rGripVal > 0.55f) ||
            (rightSource == HandSource.HAND && rightMiddlePinch > 0.72f)

        // Unified 1:1 native controller aim pose (0° pitch offset — matches PICO OS native controller ray & GLB grip angle!)
        val rightAimOriginStage: Vector3
        val rightAimRotStage: Quat
        when (rightSource) {
            HandSource.CONTROLLER -> {
                smoothedHandAimRot = null
                rightAimRotStage = rightRotStage
                rightAimOriginStage = rightPosStage
            }
            HandSource.HAND -> {
                val pinchPose = handData?.rightPinch?.takeIf { it.isReady }?.pinchPose
                val rawAimRot = if (pinchPose != null && pinchPose.rotation.isFinite()) pinchPose.rotation else rightRotStage
                val smoothRot = smoothedHandAimRot?.let { prev -> Quat.slerp(prev, rawAimRot, 0.36f) } ?: rawAimRot
                smoothedHandAimRot = smoothRot
                rightAimRotStage = smoothRot
                rightAimOriginStage = if (pinchPose != null && pinchPose.position.isFinite()) pinchPose.position else rightPosStage
            }
            HandSource.FALLBACK -> {
                smoothedHandAimRot = null
                rightAimRotStage = rightRotStage
                rightAimOriginStage = rightPosStage
            }
        }
        val rightAimDirStage = rightAimRotStage.rotateVector(Vector3(0f, 0f, -1f)).normalize()

        val aNow = (activeActions?.right?.aButtonPressed == true) ||
            (leftSource == HandSource.HAND && leftHandMiddlePinch > 0.72f)
        val bNow = activeActions?.right?.bButtonPressed == true
        val xNow = activeActions?.left?.xButtonPressed == true
        val yNow = (activeActions?.left?.yButtonPressed == true) ||
            (leftSource == HandSource.HAND && leftHandRingPinch > 0.72f)

        var requestedSnapTurnDeg = 0f
        var moveIntensity = 0f

        if (!frozenForUi && dtSeconds > 0f && dtSeconds < 0.25f) {
            // 1. Turning (right stick X — 30-deg blink snap turn by default; optional constant-velocity smooth turn + strong vignette!)
            if (!lockRightStickForPlacement) {
                if (snapTurnEnabled) {
                    if (snapTurnArmed && abs(rStickX) > 0.62f) {
                        val deltaDeg = if (rStickX > 0f) -30f else 30f
                        if (deferSnapTurnForBlink) {
                            requestedSnapTurnDeg = deltaDeg
                        } else {
                            applyYawDeltaAroundHmd(deltaDeg, hmdPos)
                        }
                        snapTurnArmed = false
                    } else if (!snapTurnArmed && abs(rStickX) < 0.28f) {
                        snapTurnArmed = true
                    }
                } else if (abs(rStickX) > TURN_DEADZONE) {
                    // Constant-velocity turn (zero angular acceleration ramp -> far less inner-ear conflict!) + strong vignette
                    val sign = if (rStickX > 0f) -1f else 1f
                    applyYawDeltaAroundHmd(sign * SMOOTH_TURN_DPS * dtSeconds, hmdPos)
                    moveIntensity = max(moveIntensity, 1.0f)
                }
            }

            // 2. Comfort Smooth Walk (1.35 m/s default + quadratic stick ramp + smooth accel/decel for anti-nausea!)
            if (!teleportModeEnabled) {
                val stickMag = sqrt(lStickX * lStickX + lStickY * lStickY)
                var targetVx = 0f
                var targetVz = 0f
                if (stickMag > STICK_DEADZONE) {
                    val normMag = ((stickMag - STICK_DEADZONE) / (1f - STICK_DEADZONE)).coerceIn(0f, 1f)
                    // Gentle quadratic curve so subtle stick pressure glides slowly inside tight rooms
                    val curvedMag = normMag * (0.45f + 0.55f * normMag)
                    val sx = (lStickX / stickMag) * curvedMag
                    val sy = (lStickY / stickMag) * curvedMag

                    val totalYawRad = currentFacingYawRad(hmdRot)
                    val worldFwdX = -sin(totalYawRad)
                    val worldFwdZ = -cos(totalYawRad)
                    val worldRightX = cos(totalYawRad)
                    val worldRightZ = -sin(totalYawRad)

                    val moveSpeed = walkSpeedOverride ?: if (activeActions?.left?.thumbstickPressed == true) SPRINT_MPS else WALK_MPS
                    targetVx = (worldRightX * sx + worldFwdX * sy) * moveSpeed
                    targetVz = (worldRightZ * sx + worldFwdZ * sy) * moveSpeed
                }

                val accelRate = if (targetVx * targetVx + targetVz * targetVz > 1e-4f) SMOOTH_ACCEL_RATE else SMOOTH_DECEL_RATE
                val blend = (dtSeconds * accelRate).coerceIn(0f, 1f)
                val nextVx = smoothVelWorld.x + (targetVx - smoothVelWorld.x) * blend
                val nextVz = smoothVelWorld.z + (targetVz - smoothVelWorld.z) * blend
                val nextSpeed = sqrt(nextVx * nextVx + nextVz * nextVz)
                if (nextSpeed < 0.012f && targetVx == 0f && targetVz == 0f) {
                    smoothVelWorld = Vec2f(0f, 0f)
                } else {
                    smoothVelWorld = Vec2f(nextVx, nextVz)
                    applyVirtualWorldMove(Vec2f(nextVx * dtSeconds, nextVz * dtSeconds))
                    moveIntensity = max(moveIntensity, (nextSpeed / WALK_MPS).coerceIn(0f, 1f))
                }
            } else {
                smoothVelWorld = Vec2f(0f, 0f)
            }
        } else {
            smoothVelWorld = Vec2f(0f, 0f)
        }

        val frame = RigInputFrame(
            hmdPosStage = hmdPos,
            hmdRotStage = hmdRot,
            leftHandStagePos = leftPosStage,
            leftHandStageRot = leftRotStage,
            rightHandStagePos = rightPosStage,
            rightHandStageRot = rightRotStage,
            rightAimOriginStage = rightAimOriginStage,
            rightAimRotStage = rightAimRotStage,
            rightAimDirStage = rightAimDirStage,
            leftTracked = leftTracked,
            rightTracked = rightTracked,
            usingHandTracking = usingHands,
            controllersTracked = leftTracked || rightTracked,
            leftStickX = lStickX,
            leftStickY = lStickY,
            rightStickX = rStickX,
            rightStickY = rStickY,
            rightTriggerValue = rTrig,
            rightTriggerJustPressed = rTrigDown && !prevRightTrigger,
            leftTriggerValue = lTrig,
            leftTriggerJustPressed = lTrigDown && !prevLeftTrigger,
            leftIndexPinchJustPressed = leftPinchActiveNow && !prevLeftIndexPinch,
            leftGripJustPressed = lGrip && !prevLeftGrip,
            rightGripJustPressed = rGrip && !prevRightGrip,
            rightGripHeld = rGrip,
            rightGripJustReleased = !rGrip && prevRightGrip,
            aJustPressed = aNow && !prevA,
            bJustPressed = bNow && !prevB,
            xJustPressed = xNow && !prevX,
            yJustPressed = yNow && !prevY,
            moveIntensity = moveIntensity,
            requestedSnapTurnDeg = requestedSnapTurnDeg,
            hmdTracked = hmdValid,
        )

        prevA = aNow
        prevB = bNow
        prevX = xNow
        prevY = yNow
        prevRightTrigger = rTrigDown
        prevLeftTrigger = lTrigDown
        prevLeftIndexPinch = leftPinchActiveNow
        prevLeftGrip = lGrip
        prevRightGrip = rGrip

        return frame
    }

    private fun maybeRetryProviders() {
        runCatching {
            val ctrlState = controllerProvider.state
            if (ctrlState != DataProvider.State.STARTED) {
                val res = controllerProvider.start()
                val sig = "$res/${controllerProvider.state}/${controllerProvider.supportState}"
                if (sig != lastCtrlRetrySig) {
                    lastCtrlRetrySig = sig
                    Log.i(TAG, "ControllerProvider retry #$retryCount -> $sig")
                }
            }
            val handState = handProvider.state
            if (handState != DataProvider.State.STARTED) {
                val res = handProvider.start()
                val sig = "$res/${handProvider.state}/${handProvider.supportState}"
                if (sig != lastHandRetrySig) {
                    lastHandRetrySig = sig
                    Log.i(TAG, "HandProvider retry #$retryCount -> $sig")
                }
            }
        }
    }

    private fun extractHandGrip(pose: HandPose?): Pair<Vector3, Quat>? {
        if (pose == null || pose.handJoints.isEmpty()) return null
        val palm = jointOrNull(pose, HandJoint.Index.PALM)
        val wrist = jointOrNull(pose, HandJoint.Index.WRIST)
        val anchor = palm ?: wrist ?: return null
        val p = anchor.position
        if (!p.isFinite() || (abs(p.x) < 0.002f && abs(p.y) < 0.002f && abs(p.z) < 0.002f)) return null

        val midProx = jointOrNull(pose, HandJoint.Index.MIDDLE_PROXIMAL)
        val gripPos = if (palm != null && midProx != null && midProx.position.isFinite()) {
            Vector3(
                palm.position.x * 0.65f + midProx.position.x * 0.35f,
                palm.position.y * 0.65f + midProx.position.y * 0.35f,
                palm.position.z * 0.65f + midProx.position.z * 0.35f,
            )
        } else {
            p
        }

        val idxProx = jointOrNull(pose, HandJoint.Index.INDEX_PROXIMAL)
        val litProx = jointOrNull(pose, HandJoint.Index.LITTLE_PROXIMAL)
        val gripRot = if (wrist != null && midProx != null && idxProx != null && litProx != null) {
            HandPoseMath.computeGripRotation(
                wrist = wrist.position,
                middleProximal = midProx.position,
                indexProximal = idxProx.position,
                littleProximal = litProx.position,
            ) ?: anchor.rotation
        } else {
            anchor.rotation
        }
        return gripPos to (if (gripRot.isFinite()) gripRot else Quat.identity())
    }

    private fun jointOrNull(pose: HandPose?, index: HandJoint.Index): HandJoint? =
        pose?.handJoints?.firstOrNull { it.index == index }

    private fun tipPinchValue(pose: HandPose?, a: HandJoint.Index, b: HandJoint.Index): Float {
        if (pose == null) return 0f
        val ja = jointOrNull(pose, a)?.position ?: return 0f
        val jb = jointOrNull(pose, b)?.position ?: return 0f
        if (!ja.isFinite() || !jb.isFinite()) return 0f
        val d = Vector3.distance(ja, jb)
        if (d < 1e-4f) return 0f
        return ((0.055f - d) / 0.030f).coerceIn(0f, 1f)
    }

    private fun floorCompensationY(hmdY: Float): Float = lockedFloorCompY ?: computeCalibratedFloorCompY(hmdY)

    /**
     * World Root transform anchored directly to [worldRootStageXZ] so physical 6DOF head motion
     * NEVER drags or swims the virtual apartment!
     */
    fun computeWorldRootTransform(hmdPosStage: Vector3): Pair<Vector3, Quat> {
        if (!worldRootInitialized) {
            placeWorldFeetUnderHmd(worldFeetPos, hmdPosStage)
        }
        val invYawQuat = EulerAngles(0f, -worldYawOffsetDeg, 0f).toQuat()
        val rootY = if (cctvActive) {
            // Fixed elevated CCTV mount: puts player eye rigidly at cctvWorldEyePos.y with 0 head-bob drag
            cctvStageAnchorY - cctvWorldEyePos.y
        } else {
            floorCompensationY(hmdPosStage.y)
        }
        return Vector3(worldRootStageXZ.x, rootY, worldRootStageXZ.z) to invYawQuat
    }

    /** Exact zero-frame-lag Stage -> Apartment World point conversion using current worldRoot transform. */
    fun stagePointToWorld(stagePoint: Vector3, worldPosStage: Vector3): Vector3 =
        stagePointToWorldMath(stagePoint, worldPosStage, worldYawOffsetDeg)

    /** Converts a Stage-space unit direction vector into Apartment World direction with zero frame lag. */
    fun stageDirToWorld(stageDir: Vector3): Vector3 = stageDirVecToWorld(stageDir).normalize()

    private fun stageDirVecToWorld(stageDelta: Vector3): Vector3 {
        val yawQuat = EulerAngles(0f, worldYawOffsetDeg, 0f).toQuat()
        return yawQuat.rotateVector(stageDelta)
    }

    /** Current horizontal player look yaw in radians in Apartment World space. */
    fun currentFacingYawRad(hmdRotStage: Quat): Float {
        val hmdFwd = hmdRotStage.rotateVector(Vector3(0f, 0f, -1f))
        val hmdYaw = atan2(-hmdFwd.x.toDouble(), -hmdFwd.z.toDouble()).toFloat()
        return hmdYaw + (worldYawOffsetDeg * PI.toFloat() / 180f)
    }

    private fun hasValidPose(pose: ControllerPose?): Boolean {
        if (pose == null) return false
        val p = pose.position
        return p.isFinite() && (abs(p.x) > 0.002f || abs(p.y) > 0.002f || abs(p.z) > 0.002f)
    }

    private fun fallbackLeftHandPos(hmdPos: Vector3, hmdRot: Quat): Vector3 {
        val offset = hmdRot.rotateVector(Vector3(-0.26f, -0.17f, -0.40f))
        return Vector3(hmdPos.x + offset.x, (hmdPos.y + offset.y).coerceAtLeast(hmdPos.y - 0.55f), hmdPos.z + offset.z)
    }

    private fun fallbackRightHandPos(hmdPos: Vector3, hmdRot: Quat): Vector3 {
        val offset = hmdRot.rotateVector(Vector3(0.24f, -0.15f, -0.44f))
        return Vector3(hmdPos.x + offset.x, (hmdPos.y + offset.y).coerceAtLeast(hmdPos.y - 0.55f), hmdPos.z + offset.z)
    }

    private fun fallbackHandRot(hmdRot: Quat, pitchDeg: Float, yawDeg: Float): Quat =
        hmdRot * EulerAngles(pitchDeg, yawDeg, 0f).toQuat()

    companion object {
        private const val TAG = "CrimeSceneCleaner"
        private const val DEFAULT_EYE_HEIGHT = 1.60f
        const val WALK_MPS = 1.35f
        private const val SPRINT_MPS = 1.75f
        private const val SMOOTH_TURN_DPS = 56f
        private const val TURN_DEADZONE = 0.24f
        private const val STICK_DEADZONE = 0.16f
        private const val SMOOTH_ACCEL_RATE = 8.5f
        private const val SMOOTH_DECEL_RATE = 11.5f
        private const val PROVIDER_RETRY_INTERVAL_SEC = 1.5f

        /** Pure math check: verifies physical HMD delta leaves worldRootStageXZ strictly invariant! */
        fun computeWorldFeetFromRootMath(
            worldRootStageXZ: Vec2f,
            worldYawOffsetDeg: Float,
            hmdPosStage: Vector3,
        ): Vec2f {
            val yawQuat = EulerAngles(0f, worldYawOffsetDeg, 0f).toQuat()
            val rel = yawQuat.rotateVector(
                Vector3(hmdPosStage.x - worldRootStageXZ.x, 0f, hmdPosStage.z - worldRootStageXZ.z),
            )
            return Vec2f(rel.x, rel.z)
        }

        fun computeWorldRootTransformMath(
            worldFeetPos: Vec2f,
            worldYawOffsetDeg: Float,
            hmdPosStage: Vector3,
            compY: Float,
        ): Pair<Vector3, Quat> {
            val invYawQuat = EulerAngles(0f, -worldYawOffsetDeg, 0f).toQuat()
            val rotatedFeet = invYawQuat.rotateVector(Vector3(worldFeetPos.x, 0f, worldFeetPos.z))
            val pos = Vector3(hmdPosStage.x - rotatedFeet.x, compY, hmdPosStage.z - rotatedFeet.z)
            return pos to invYawQuat
        }

        /** Pure math for elevated fixed CCTV camera: maps [hmdAnchorStage] rigidly onto [cameraWorldPos]. */
        fun computeCctvWorldRootTransformMath(
            cameraWorldPos: Vec3f,
            worldYawOffsetDeg: Float,
            hmdAnchorStage: Vector3,
        ): Pair<Vector3, Quat> {
            val invYawQuat = EulerAngles(0f, -worldYawOffsetDeg, 0f).toQuat()
            val rotatedCamXZ = invYawQuat.rotateVector(Vector3(cameraWorldPos.x, 0f, cameraWorldPos.z))
            val pos = Vector3(
                hmdAnchorStage.x - rotatedCamXZ.x,
                hmdAnchorStage.y - cameraWorldPos.y,
                hmdAnchorStage.z - rotatedCamXZ.z,
            )
            return pos to invYawQuat
        }

        fun stagePointToWorldMath(
            stagePoint: Vector3,
            worldPosStage: Vector3,
            worldYawOffsetDeg: Float,
        ): Vector3 {
            val yawQuat = EulerAngles(0f, worldYawOffsetDeg, 0f).toQuat()
            return yawQuat.rotateVector(
                Vector3(
                    stagePoint.x - worldPosStage.x,
                    stagePoint.y - worldPosStage.y,
                    stagePoint.z - worldPosStage.z,
                )
            )
        }

        /**
         * Returns the apartment worldRoot Y offset for a given Stage HMD height.
         * Normal standing/seated Stage heights (0.70m..2.15m) keep floor=0 (1:1 real floor);
         * desk or head-anchored origins shift worldRoot so eye height stays at 1.55m inside the apartment.
         */
        fun computeCalibratedFloorCompY(hmdY: Float): Float =
            if (hmdY in 0.70f..2.15f) 0f else (hmdY - 1.55f)
    }
}
