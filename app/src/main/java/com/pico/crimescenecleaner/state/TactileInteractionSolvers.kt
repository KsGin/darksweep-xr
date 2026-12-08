package com.pico.crimescenecleaner.state

import com.pico.crimescenecleaner.core.Vec3f
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure, deterministic state machines & world-space solvers for Ep1 V3+ tactile XR interactions:
 *  1. [TerminalHackSolver]: True per-node 3-target aiming breach (sequence 0 -> 2 -> 1 across the console),
 *     rejecting wrong-node clicks, applying 2x Data-Shard boost, and preserving completed nodes on release.
 *  2. [SewageBucketSolver]: Latched toilet/drain dumping that NEVER aborts early as dirtiness decays below 4%,
 *     cleanly transitioning dirty -> empty -> faucet-refilled clean water.
 *  3. [BioPodLidSolver]: Delayed hydraulic lid closing so released bodies settle completely inside the cryo
 *     cavity BEFORE the armored clamshell lid swings shut (zero body-lid clipping!).
 */
object TerminalHackSolver {
    /** Cross-panel lock sequence: Left (0) -> Right (2) -> Center (1) so players actively aim across all 3 buttons! */
    val NODE_SEQUENCE: IntArray = intArrayOf(0, 2, 1)

    /** Local Swan offsets of HackNode0, HackNode1, HackNode2 matching prop_security_terminal.glb. */
    val NODE_LOCAL_OFFSETS: Array<Vec3f> = arrayOf(
        Vec3f(-0.084f, -0.068f, 0.034f),
        Vec3f(0.000f, -0.068f, 0.034f),
        Vec3f(0.084f, -0.068f, 0.034f),
    )

    const val BASE_NODE_DURATION_SEC = 1.15f
    const val SHARD_BOOST_NODE_DURATION_SEC = 0.58f

    /** Computes exact world position of physical terminal button [nodeIndex] (0..2) given terminal pose & yaw. */
    fun nodeWorldPos(terminalPos: Vec3f, terminalYawDeg: Float, nodeIndex: Int): Vec3f {
        val local = NODE_LOCAL_OFFSETS[nodeIndex.coerceIn(0, 2)]
        val rad = terminalYawDeg * (PI.toFloat() / 180f)
        val c = cos(rad)
        val s = sin(rad)
        // Standard right-handed Y-up yaw rotation: x' = x*cos + z*sin, z' = -x*sin + z*cos
        val rx = local.x * c + local.z * s
        val rz = -local.x * s + local.z * c
        return Vec3f(terminalPos.x + rx, terminalPos.y + local.y, terminalPos.z + rz)
    }

    data class HackState(
        val nodesCompleted: Int = 0,
        val activeNodeProgress: Float = 0f,
    ) {
        val isComplete: Boolean get() = nodesCompleted >= NODE_SEQUENCE.size
        val activePhysicalNodeIndex: Int
            get() = if (isComplete) -1 else NODE_SEQUENCE[nodesCompleted]

        fun isPhysicalNodeBreached(physicalIdx: Int): Boolean {
            for (step in 0 until nodesCompleted.coerceAtMost(NODE_SEQUENCE.size)) {
                if (NODE_SEQUENCE[step] == physicalIdx) return true
            }
            return false
        }
    }

    data class HackStepResult(
        val next: HackState,
        val nodeJustBreached: Boolean = false,
        val allJustCompleted: Boolean = false,
        val wrongNodeAttempted: Boolean = false,
    )

    /**
     * Advances the 3-node breach state machine for one frame.
     * [aimedPhysicalNode] is 0, 1, or 2 when raycast hits a specific button, or -1 if aiming elsewhere.
     */
    fun step(
        state: HackState,
        aimedPhysicalNode: Int,
        triggerHeld: Boolean,
        hasShardBoost: Boolean,
        dt: Float,
    ): HackStepResult {
        if (state.isComplete) return HackStepResult(state)
        val expectedNode = state.activePhysicalNodeIndex

        if (triggerHeld && aimedPhysicalNode == expectedNode) {
            val dur = if (hasShardBoost) SHARD_BOOST_NODE_DURATION_SEC else BASE_NODE_DURATION_SEC
            val nextProg = (state.activeNodeProgress + dt / dur).coerceAtMost(1f)
            return if (nextProg >= 1f) {
                val nextDone = state.nodesCompleted + 1
                HackStepResult(
                    next = HackState(nodesCompleted = nextDone, activeNodeProgress = 0f),
                    nodeJustBreached = true,
                    allJustCompleted = nextDone >= NODE_SEQUENCE.size,
                )
            } else {
                HackStepResult(next = state.copy(activeNodeProgress = nextProg))
            }
        }

        val wrong = triggerHeld && aimedPhysicalNode in 0..2 && aimedPhysicalNode != expectedNode
        val decayed = (state.activeNodeProgress - dt * 1.6f).coerceAtLeast(0f)
        return HackStepResult(
            next = state.copy(activeNodeProgress = decayed),
            wrongNodeAttempted = wrong,
        )
    }
}

object SewageBucketSolver {
    const val DUMP_DURATION_SEC = 1.20f
    const val REFILL_DURATION_SEC = 1.00f
    const val VAC_TO_BUCKET_DIRT_RATIO = 0.85f
    const val BUCKET_FULL_THRESHOLD = 0.94f

    data class DumpState(
        val progress: Float = 0f,
        val latchedStartDirtiness: Float = 0f,
        val isLatched: Boolean = false,
    )

    data class DumpStepResult(
        val next: DumpState,
        val visualDirtiness: Float,
        val pouringNow: Boolean,
        val justFinished: Boolean,
    )

    /**
     * Latched sewage-dump step: once dumping starts with [currentBucketDirtiness] > 0.04f over the drain,
     * [isLatched] stays true until either completion (1.0 -> empty!) OR player releases trigger / leaves drain.
     * Prevents low-dirtiness buckets (5%..15%) from aborting mid-pour!
     */
    fun stepDump(
        state: DumpState,
        overDrainZone: Boolean,
        triggerHeld: Boolean,
        currentBucketDirtiness: Float,
        dt: Float,
    ): DumpStepResult {
        val canStartOrContinue = overDrainZone && (state.isLatched || currentBucketDirtiness > 0.04f)
        if (!canStartOrContinue || !triggerHeld) {
            val decayed = (state.progress - dt * 1.5f).coerceAtLeast(0f)
            val stillLatched = state.isLatched && decayed > 0.01f && overDrainZone
            val visDirt = if (stillLatched) state.latchedStartDirtiness * (1f - decayed) else currentBucketDirtiness
            return DumpStepResult(
                next = DumpState(decayed, if (stillLatched) state.latchedStartDirtiness else 0f, stillLatched),
                visualDirtiness = visDirt.coerceIn(0f, 1f),
                pouringNow = false,
                justFinished = false,
            )
        }

        val startDirt = if (state.isLatched) state.latchedStartDirtiness else currentBucketDirtiness
        val nextProg = (state.progress + dt / DUMP_DURATION_SEC).coerceAtMost(1f)
        return if (nextProg >= 1f) {
            DumpStepResult(
                next = DumpState(progress = 0f, latchedStartDirtiness = 0f, isLatched = false),
                visualDirtiness = 0f,
                pouringNow = true,
                justFinished = true,
            )
        } else {
            DumpStepResult(
                next = DumpState(progress = nextProg, latchedStartDirtiness = startDirt, isLatched = true),
                visualDirtiness = (startDirt * (1f - nextProg)).coerceIn(0.01f, 1f),
                pouringNow = true,
                justFinished = false,
            )
        }
    }
}

object BioPodLidSolver {
    const val OPEN_ANGLE_DEG = 76f
    const val POST_DROP_HOLD_OPEN_SEC = 0.44f
    const val OPEN_SPEED_DEG_PER_SEC = 155f
    const val CLOSE_SPEED_DEG_PER_SEC = 185f

    data class LidState(
        val openDeg: Float = 0f,
        val holdOpenTimerSec: Float = 0f,
        val pendingSealClunk: Boolean = false,
    )

    data class LidStepResult(
        val next: LidState,
        val justSealedShut: Boolean = false,
    )

    /** Call the instant a body bag is released into the open Bio-Pod cavity. */
    fun onBodyReleasedInside(current: LidState): LidState =
        current.copy(
            holdOpenTimerSec = POST_DROP_HOLD_OPEN_SEC,
            pendingSealClunk = true,
        )

    /** Steps lid open angle & post-drop delay so the body lands cleanly inside BEFORE the lid swings shut! */
    fun step(state: LidState, bodyNearPod: Boolean, dt: Float): LidStepResult {
        val nextHold = (state.holdOpenTimerSec - dt).coerceAtLeast(0f)
        val shouldStayOpen = bodyNearPod || nextHold > 0f
        val targetDeg = if (shouldStayOpen) OPEN_ANGLE_DEG else 0f
        val speed = if (shouldStayOpen) OPEN_SPEED_DEG_PER_SEC else CLOSE_SPEED_DEG_PER_SEC
        val nextDeg = if (abs(state.openDeg - targetDeg) <= 0.1f) {
            targetDeg
        } else if (state.openDeg < targetDeg) {
            (state.openDeg + speed * dt).coerceAtMost(targetDeg)
        } else {
            (state.openDeg - speed * dt).coerceAtLeast(targetDeg)
        }
        val justSealed = state.pendingSealClunk && !shouldStayOpen && nextDeg <= 0.2f
        return LidStepResult(
            next = LidState(
                openDeg = nextDeg,
                holdOpenTimerSec = nextHold,
                pendingSealClunk = if (justSealed) false else state.pendingSealClunk,
            ),
            justSealedShut = justSealed,
        )
    }
}

/**
 * Lazy Head-Follow + Spring Pop-In solver for spatial UI panels (Intro Briefing, Live Ops Tablet, Verdict).
 * - Places panel at ergonomic [IDEAL_DIST_M] (1.18m) eye-level directly in front of the player on open.
 * - Springs smoothly in over [POP_IN_DURATION_SEC] (0.24s) with crisp subtle overshoot (0.80 -> 1.03 -> 1.00).
 * - Stays rock-steady inside the [FOLLOW_TRIGGER_YAW_DEG] (24 deg) deadzone so laser button clicks never jitter.
 * - Smoothly glides back into the player's comfort cone whenever they turn >24 deg or walk away!
 */
object SpatialPopupFollowSolver {
    const val IDEAL_DIST_M = 1.30f
    const val EYE_OFFSET_Y_M = 0.02f
    const val MIN_PANEL_Y_M = 1.12f
    const val BASE_PANEL_SCALE = 1.20f
    const val POP_IN_DURATION_SEC = 0.24f
    const val FOLLOW_TRIGGER_YAW_DEG = 24f
    const val FOLLOW_SETTLE_YAW_DEG = 1.5f
    const val FOLLOW_MIN_DIST_M = 0.72f
    const val FOLLOW_MAX_DIST_M = 1.65f
    const val FOLLOW_MAX_DY_M = 0.32f
    const val FOLLOW_SMOOTH_RATE = 6.8f

    data class PopupState(
        val initialized: Boolean = false,
        val pos: Vec3f = Vec3f(0f, 1.52f, -IDEAL_DIST_M),
        val yawDeg: Float = 0f,
        val isFollowing: Boolean = false,
        val popInElapsedSec: Float = 0f,
    )

    data class PopupStepResult(
        val next: PopupState,
        val renderPos: Vec3f,
        val renderYawDeg: Float,
        val renderScale: Float,
    )

    private fun normalizeAngleDeg(deg: Float): Float {
        var a = deg % 360f
        if (a > 180f) a -= 360f
        if (a < -180f) a += 360f
        return a
    }

    private fun flatForward(fwdX: Float, fwdZ: Float): Pair<Float, Float> {
        val len = sqrt(fwdX * fwdX + fwdZ * fwdZ)
        return if (len < 1e-4f) 0f to -1f else (fwdX / len) to (fwdZ / len)
    }

    private fun idealPose(headPos: Vec3f, headFwdX: Float, headFwdZ: Float, verticalOffsetY: Float): Pair<Vec3f, Float> {
        val (fx, fz) = flatForward(headFwdX, headFwdZ)
        val p = Vec3f(
            headPos.x + fx * IDEAL_DIST_M,
            (headPos.y + verticalOffsetY).coerceAtLeast(MIN_PANEL_Y_M),
            headPos.z + fz * IDEAL_DIST_M,
        )
        val yawDeg = atan2(-fx.toDouble(), -fz.toDouble()).toFloat() * (180f / PI.toFloat())
        return p to yawDeg
    }

    /** Crisp eased pop-in scale multiplier (0.80 -> ~1.03 -> 1.00) and gentle +4.5cm upward rise. */
    fun computePopInCurve(elapsedSec: Float): Pair<Float, Float> {
        val t = (elapsedSec / POP_IN_DURATION_SEC).coerceIn(0f, 1f)
        if (t >= 1f) return 1.0f to 0f
        val inv = 1f - t
        val easeOut = 1f - inv * inv * inv
        val overshoot = sin(t * PI.toFloat()) * 0.042f * inv
        val scaleMul = 0.80f + 0.20f * easeOut + overshoot
        val riseOffsetY = -0.045f * inv * inv
        return scaleMul to riseOffsetY
    }

    fun snapToHead(headPos: Vec3f, headFwdX: Float, headFwdZ: Float, verticalOffsetY: Float = EYE_OFFSET_Y_M): PopupStepResult {
        val (goalPos, goalYaw) = idealPose(headPos, headFwdX, headFwdZ, verticalOffsetY)
        val st = PopupState(
            initialized = true,
            pos = goalPos,
            yawDeg = goalYaw,
            isFollowing = false,
            popInElapsedSec = 0f,
        )
        val (scaleMul, riseY) = computePopInCurve(0f)
        return PopupStepResult(
            next = st,
            renderPos = Vec3f(goalPos.x, goalPos.y + riseY, goalPos.z),
            renderYawDeg = goalYaw,
            renderScale = BASE_PANEL_SCALE * scaleMul,
        )
    }

    fun step(
        state: PopupState,
        headPos: Vec3f,
        headFwdX: Float,
        headFwdZ: Float,
        dt: Float,
        verticalOffsetY: Float = EYE_OFFSET_Y_M,
    ): PopupStepResult {
        if (!state.initialized) {
            return snapToHead(headPos, headFwdX, headFwdZ, verticalOffsetY)
        }
        val clampedDt = dt.coerceIn(0.001f, 0.05f)
        val (goalPos, goalYaw) = idealPose(headPos, headFwdX, headFwdZ, verticalOffsetY)

        // Measure current gaze offset toward the anchored panel
        val toPanelX = state.pos.x - headPos.x
        val toPanelZ = state.pos.z - headPos.z
        val distXZ = sqrt(toPanelX * toPanelX + toPanelZ * toPanelZ).coerceAtLeast(1e-3f)
        val panelBearingYaw = atan2(-toPanelX.toDouble(), -toPanelZ.toDouble()).toFloat() * (180f / PI.toFloat())
        val yawErrDeg = abs(normalizeAngleDeg(goalYaw - panelBearingYaw))
        val dyErr = abs((headPos.y + verticalOffsetY).coerceAtLeast(MIN_PANEL_Y_M) - state.pos.y)

        val shouldFollow = if (state.isFollowing) {
            yawErrDeg > FOLLOW_SETTLE_YAW_DEG ||
                abs(distXZ - IDEAL_DIST_M) > 0.03f ||
                dyErr > 0.025f
        } else {
            yawErrDeg > FOLLOW_TRIGGER_YAW_DEG ||
                distXZ < FOLLOW_MIN_DIST_M ||
                distXZ > FOLLOW_MAX_DIST_M ||
                dyErr > FOLLOW_MAX_DY_M
        }

        val nextPos: Vec3f
        val nextYaw: Float
        if (shouldFollow) {
            val alpha = 1f - exp(-FOLLOW_SMOOTH_RATE * clampedDt)
            nextPos = Vec3f(
                state.pos.x + (goalPos.x - state.pos.x) * alpha,
                state.pos.y + (goalPos.y - state.pos.y) * alpha,
                state.pos.z + (goalPos.z - state.pos.z) * alpha,
            )
            val dYaw = normalizeAngleDeg(goalYaw - state.yawDeg)
            nextYaw = normalizeAngleDeg(state.yawDeg + dYaw * alpha)
        } else {
            nextPos = state.pos
            nextYaw = state.yawDeg
        }

        val nextPopElapsed = (state.popInElapsedSec + clampedDt).coerceAtMost(POP_IN_DURATION_SEC)
        val (scaleMul, riseY) = computePopInCurve(nextPopElapsed)
        val nextState = PopupState(
            initialized = true,
            pos = nextPos,
            yawDeg = nextYaw,
            isFollowing = shouldFollow,
            popInElapsedSec = nextPopElapsed,
        )
        return PopupStepResult(
            next = nextState,
            renderPos = Vec3f(nextPos.x, nextPos.y + riseY, nextPos.z),
            renderYawDeg = nextYaw,
            renderScale = BASE_PANEL_SCALE * scaleMul,
        )
    }
}

/**
 * Pure deterministic solver for the 1st-person VR cinematic evacuation sequence
 * played between activating the Exit Switch and cutting to the NCPD CCTV feed.
 *
 * Timeline (4.35s total — pure 3D physical animation, ZERO blocking progress bar):
 *  - 0.00s..0.42s: Comfort blink-stages camera to Hero Exit Vantage, tools holster down, Bio-Pod/Compactor lids lock.
 *  - 0.22s..1.40s: REAL exit door / rolling shutter / twin 68F bronze elevator doors smoothly OPEN revealing exterior!
 *  - 1.05s..2.75s: Staggered inner-to-outer anti-gravity evacuation STRAIGHT OUT THROUGH THE OPEN DOORWAY:
 *                  Compactor (1.05..2.15s) -> Yellow Bucket (1.28..2.32s) -> Cryo Bio-Pod (1.52..2.68s) -> WorkLight (1.70..2.75s).
 *  - 2.65s..3.85s: 1st-person VR player glides smoothly forward across the open exit threshold (with comfort vignette).
 *  - 3.45s..4.35s: Exit door seals shut behind player + smooth cinematic fade (0 -> 0.98) -> cut to empty-room CCTV!
 */
object ExtractionSequenceSolver {
    const val TOTAL_DURATION_SEC = 4.35f
    const val DOOR_OPEN_START_SEC = 0.22f
    const val DOOR_OPEN_END_SEC = 1.40f
    const val WALKOUT_START_SEC = 2.65f
    const val WALKOUT_END_SEC = 3.85f
    const val FADE_START_SEC = 3.45f

    data class GearMotion(
        val visible: Boolean,
        val pos: Vec3f,
        val scale: Float,
        val activeLift: Boolean,
    )

    data class ExtractionFrame(
        val elapsedSec: Float,
        val toolHolsterDropM: Float,
        val toolScale: Float,
        val doorOpenFrac: Float,
        val walkOutProgress: Float,
        val comfortVignetteAlpha: Float,
        val fadeAlpha: Float,
        val bannerText: String,
        val readyForCctv: Boolean,
    )

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0).coerceAtLeast(1e-4f)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    fun evaluateGear(
        elapsedSec: Float,
        startSec: Float,
        endSec: Float,
        startPos: Vec3f,
        exitDoorPos: Vec3f,
        liftHeightM: Float,
    ): GearMotion {
        if (elapsedSec < startSec) {
            return GearMotion(visible = true, pos = startPos, scale = 1f, activeLift = false)
        }
        if (elapsedSec >= endSec) {
            return GearMotion(visible = false, pos = exitDoorPos, scale = 0.01f, activeLift = false)
        }
        val u = ((elapsedSec - startSec) / (endSec - startSec).coerceAtLeast(1e-4f)).coerceIn(0f, 1f)
        // First 24%: crisp vertical anti-gravity levitation off floor/tarp; then bank smoothly to X=0 and fly OUT through open door!
        val liftT = smoothstep(0f, 0.24f, u)
        val laneAlignT = smoothstep(0.14f, 0.62f, u)
        val forwardT = smoothstep(0.20f, 0.96f, u)
        val dissolveT = smoothstep(0.86f, 1.0f, u)
        val yArc = liftHeightM * liftT + 0.14f * sin((forwardT * PI).toDouble()).toFloat()
        val px = startPos.x + (exitDoorPos.x - startPos.x) * laneAlignT
        val py = startPos.y + (exitDoorPos.y - startPos.y) * forwardT + yArc
        val pz = startPos.z + (exitDoorPos.z - startPos.z) * forwardT
        val sc = (1f - 0.94f * dissolveT).coerceIn(0.04f, 1f)
        return GearMotion(visible = true, pos = Vec3f(px, py, pz), scale = sc, activeLift = true)
    }

    fun evaluateFrame(elapsedSec: Float): ExtractionFrame {
        val clamped = elapsedSec.coerceAtLeast(0f)
        val holsterT = smoothstep(0f, 0.42f, clamped)
        val doorOpenT = smoothstep(DOOR_OPEN_START_SEC, DOOR_OPEN_END_SEC, clamped)
        val doorCloseT = smoothstep(3.80f, TOTAL_DURATION_SEC, clamped)
        val doorFrac = (doorOpenT * (1f - 0.55f * doorCloseT)).coerceIn(0f, 1f)
        val walkT = smoothstep(WALKOUT_START_SEC, WALKOUT_END_SEC, clamped)
        val vigIn = smoothstep(WALKOUT_START_SEC - 0.18f, WALKOUT_START_SEC + 0.20f, clamped)
        val vigOut = 1f - smoothstep(WALKOUT_END_SEC, TOTAL_DURATION_SEC, clamped)
        val comfortVig = (vigIn * vigOut * 0.44f).coerceIn(0f, 0.48f)
        val fadeT = smoothstep(FADE_START_SEC, TOTAL_DURATION_SEC - 0.08f, clamped)
        val banner = when {
            clamped < 1.35f -> "撤离通道已开启 · 清场装备正在撤出..."
            clamped < 2.75f -> "冷链收尸舱与装备已登车 · 正在撤离现场..."
            else -> "已撤离现场 · 正在接入 NCPD 监控..."
        }
        return ExtractionFrame(
            elapsedSec = clamped,
            toolHolsterDropM = 0.28f * holsterT,
            toolScale = (1f - 0.95f * holsterT).coerceIn(0.05f, 1f),
            doorOpenFrac = doorFrac,
            walkOutProgress = walkT,
            comfortVignetteAlpha = comfortVig,
            fadeAlpha = fadeT * 0.98f,
            bannerText = banner,
            readyForCctv = clamped >= TOTAL_DURATION_SEC,
        )
    }
}
