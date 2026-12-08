package com.pico.crimescenecleaner.effects

import com.pico.crimescenecleaner.core.Vec3f
import com.pico.crimescenecleaner.state.DronePatrolWaypoint
import com.pico.crimescenecleaner.state.EpisodeSpec
import com.pico.crimescenecleaner.state.InspectionVerdict
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

enum class DroneBeamColor {
    OFF,
    SCAN_RED,
    ALARM_STROBE,
    CLEAR_GREEN,
}

data class DroneFramePose(
    val visible: Boolean,
    val pos: Vec3f,
    val yawDeg: Float,
    val pitchDeg: Float,
    val rollDeg: Float,
    val rotorSpinDeg: Float,
    val beamColor: DroneBeamColor,
    val beamLengthM: Float,
    val beamSweepPitchDeg: Float,
    val beamSweepRollDeg: Float,
    val redStrobeOn: Boolean,
    val blueStrobeOn: Boolean,
    val hudBanner: String?,
    val playScanPing: Boolean,
    val playAlarmKlaxon: Boolean,
    val playClearChime: Boolean,
    val finished: Boolean,
    val keepVisibleOnFinish: Boolean = false,
    val isTimeLapse: Boolean = false,
    val timeLapseProgress: Float = 1f,
    val simulatedExtraSeconds: Int = 0,
    val timeSpeedMultiplier: Float = 1f,
    val playTimeTick: Boolean = false,
    val justSnappedToLive: Boolean = false,
    val scanTargetPos: Vec3f = Vec3f(pos.x, 0.018f, pos.z),
    val scanTargetIsWall: Boolean = false,
    val scanTargetWallYawDeg: Float = 0f,
)

/**
 * Pure-Kotlin 90Hz flight, CCTV time-lapse & forensic scan choreographer for the NCPD Recon Drone.
 * Drives both normal post-exit CCTV surveillance inspections (fast-forward time-lapse -> PASS/FAIL patrol)
 * and in-room first-person timeout BUSTED charges.
 */
class PoliceDroneDirector {

    private enum class Mode {
        IDLE,
        PATROL_INSPECTION,
        BUSTED_CHARGE,
    }

    private enum class SubStage {
        TIME_LAPSE,
        FLY_TO_WAYPOINT,
        DWELL_SCAN,
        LOCK_VIOLATION,
        CLEAR_CONFIRM,
        DEPART,
        DONE,
    }

    private var mode: Mode = Mode.IDLE
    private var subStage: SubStage = SubStage.DONE
    private var spec: EpisodeSpec? = null
    private var verdict: InspectionVerdict? = null

    private var wpIndex: Int = 0
    private var stageTimer: Float = 0f
    private var totalTimer: Float = 0f
    private var rotorDeg: Float = 0f
    private var scanPingAccum: Float = 0f
    private var timeTickAccum: Float = 0f
    private var realtimeAfterLapseSec: Float = 0f

    private var segStartPos: Vec3f = Vec3f(0f, 2.2f, 3.2f)
    private var segEndPos: Vec3f = Vec3f(0f, 2.2f, 3.2f)
    private var segDuration: Float = 1.0f
    private var currentPos: Vec3f = Vec3f(0f, 2.2f, 3.2f)
    private var currentYawDeg: Float = 0f

    private var bustedPlayerFacePos: Vec3f = Vec3f(0f, 1.55f, 1.5f)
    private var bustedHoverPos: Vec3f = Vec3f(0f, 1.72f, 0.45f)

    private var alarmFired: Boolean = false
    private var clearFired: Boolean = false

    val isActive: Boolean
        get() = mode != Mode.IDLE && subStage != SubStage.DONE

    fun reset() {
        mode = Mode.IDLE
        subStage = SubStage.DONE
        spec = null
        verdict = null
        wpIndex = 0
        stageTimer = 0f
        totalTimer = 0f
        scanPingAccum = 0f
        timeTickAccum = 0f
        realtimeAfterLapseSec = 0f
        alarmFired = false
        clearFired = false
    }

    /** Begins the cinematic post-exit CCTV fast-forward time-lapse followed by the Police Recon Drone patrol. */
    fun startInspection(episodeSpec: EpisodeSpec, inspectionVerdict: InspectionVerdict) {
        reset()
        spec = episodeSpec
        verdict = inspectionVerdict
        mode = Mode.PATROL_INSPECTION
        currentPos = episodeSpec.droneEntryPos
        segStartPos = episodeSpec.droneEntryPos
        val firstWp = episodeSpec.dronePatrolWaypoints.firstOrNull()
        if (firstWp == null) {
            subStage = SubStage.DONE
            return
        }
        wpIndex = 0
        stageTimer = 0f
        subStage = SubStage.TIME_LAPSE
    }

    /** Begins the immediate timeout arrest charge straight toward the player's eyes! */
    fun startTimeoutBusted(
        episodeSpec: EpisodeSpec,
        playerWorldPos: Vec3f,
        facingFwdX: Float,
        facingFwdZ: Float,
        bustedVerdict: InspectionVerdict,
    ) {
        reset()
        spec = episodeSpec
        verdict = bustedVerdict
        mode = Mode.BUSTED_CHARGE
        bustedPlayerFacePos = Vec3f(playerWorldPos.x, 1.55f, playerWorldPos.z)
        // Spawn drone 2.5m ahead or from entry door, charging right to 1.15m in front of player!
        bustedHoverPos = Vec3f(
            (playerWorldPos.x + facingFwdX * 1.15f).coerceIn(-2.8f, 4.4f),
            1.76f,
            (playerWorldPos.z + facingFwdZ * 1.15f).coerceIn(-2.8f, 3.3f),
        )
        val spawnPos = Vec3f(
            (playerWorldPos.x + facingFwdX * 2.85f).coerceIn(-2.8f, 4.4f),
            2.35f,
            (playerWorldPos.z + facingFwdZ * 2.85f).coerceIn(-2.8f, 3.4f),
        )
        currentPos = spawnPos
        beginSegmentTo(bustedHoverPos, speedMps = 2.65f, minDur = 0.72f, maxDur = 1.15f)
        subStage = SubStage.FLY_TO_WAYPOINT
    }

    fun step(dt: Float): DroneFramePose {
        val safeDt = dt.coerceIn(0f, 0.08f)
        if (mode == Mode.IDLE || subStage == SubStage.DONE) {
            val keepVis = mode != Mode.IDLE && verdict?.passed == false
            return DroneFramePose(
                visible = keepVis,
                pos = currentPos,
                yawDeg = currentYawDeg,
                pitchDeg = 0f,
                rollDeg = 0f,
                rotorSpinDeg = rotorDeg,
                beamColor = if (keepVis) DroneBeamColor.ALARM_STROBE else DroneBeamColor.OFF,
                beamLengthM = 1.6f,
                beamSweepPitchDeg = 0f,
                beamSweepRollDeg = 0f,
                redStrobeOn = keepVis,
                blueStrobeOn = false,
                hudBanner = null,
                playScanPing = false,
                playAlarmKlaxon = false,
                playClearChime = false,
                finished = mode != Mode.IDLE,
                keepVisibleOnFinish = keepVis,
            )
        }

        totalTimer += safeDt
        stageTimer += safeDt
        rotorDeg = (rotorDeg + safeDt * 1950f) % 360f
        val strobePhase = ((totalTimer * 7.5f).toInt() % 2) == 0
        val redStrobe = strobePhase
        val blueStrobe = !strobePhase

        return when (mode) {
            Mode.BUSTED_CHARGE -> stepBusted(safeDt, redStrobe, blueStrobe)
            Mode.PATROL_INSPECTION -> stepPatrol(safeDt, redStrobe, blueStrobe)
            Mode.IDLE -> error("unreachable")
        }
    }

    private fun stepBusted(dt: Float, redStrobe: Boolean, blueStrobe: Boolean): DroneFramePose {
        var playAlarm = false
        var playPing = false
        val bobY = sin(totalTimer * 5.2f) * 0.025f
        val yawToFace = yawToward(currentPos, bustedPlayerFacePos)
        currentYawDeg = yawToFace

        when (subStage) {
            SubStage.FLY_TO_WAYPOINT -> {
                val t = (stageTimer / segDuration).coerceIn(0f, 1f)
                val s = smoothstep(t)
                currentPos = lerpVec(segStartPos, segEndPos, s)
                if (!alarmFired) {
                    alarmFired = true
                    playAlarm = true
                }
                if (t >= 1f) {
                    subStage = SubStage.LOCK_VIOLATION
                    stageTimer = 0f
                }
            }
            SubStage.LOCK_VIOLATION -> {
                currentPos = Vec3f(bustedHoverPos.x, bustedHoverPos.y + bobY, bustedHoverPos.z)
                scanPingAccum += dt
                if (scanPingAccum >= 0.45f) {
                    scanPingAccum = 0f
                    playPing = true
                }
                if (stageTimer >= 2.35f) {
                    subStage = SubStage.DONE
                }
            }
            else -> subStage = SubStage.DONE
        }

        return DroneFramePose(
            visible = true,
            pos = currentPos,
            yawDeg = currentYawDeg,
            pitchDeg = if (subStage == SubStage.FLY_TO_WAYPOINT) -14f else -5f,
            rollDeg = sin(totalTimer * 9f) * 2.5f,
            rotorSpinDeg = rotorDeg,
            beamColor = DroneBeamColor.ALARM_STROBE,
            beamLengthM = 1.65f,
            beamSweepPitchDeg = 32f, // Angled directly into player's eyes!
            beamSweepRollDeg = sin(totalTimer * 18f) * 4f,
            redStrobeOn = redStrobe,
            blueStrobeOn = blueStrobe,
            hudBanner = "🚨 时间耗尽！警用无人机破门突入——当场抓获！",
            playScanPing = playPing,
            playAlarmKlaxon = playAlarm,
            playClearChime = false,
            finished = subStage == SubStage.DONE,
            keepVisibleOnFinish = true,
        )
    }

    private fun stepPatrol(dt: Float, redStrobe: Boolean, blueStrobe: Boolean): DroneFramePose {
        val ep = spec ?: return finishNow()
        val v = verdict ?: return finishNow()
        val wps = ep.dronePatrolWaypoints
        val activeWp: DronePatrolWaypoint? = wps.getOrNull(wpIndex)
        val bobY = sin(totalTimer * 3.8f) * 0.032f

        var playPing = false
        var playAlarm = false
        var playClear = false
        var beamColor = DroneBeamColor.SCAN_RED
        var beamSweepPitch = sin(totalTimer * 2.8f) * 16f
        var beamSweepRoll = 0f
        var beamLen = 2.05f
        var pitchTilt = 0f
        var rollTilt = sin(totalTimer * 2.5f) * 2.8f
        var banner: String? = activeWp?.scanLabel
        var scanTarget = Vec3f(currentPos.x, 0.018f, currentPos.z)
        var scanIsWall = false
        var scanWallYaw = 0f

        when (subStage) {
            SubStage.TIME_LAPSE -> {
                val p = (stageTimer / TIME_LAPSE_DURATION_SEC).coerceIn(0f, 1f)
                val eased = smoothstep(p)
                val simSec = (eased * TIME_LAPSE_SIMULATED_SECONDS).toInt()
                timeTickAccum += dt
                var tickNow = false
                if (timeTickAccum >= 0.34f) {
                    timeTickAccum = 0f
                    tickNow = true
                }
                val snappedNow = p >= 1f
                if (snappedNow) {
                    val firstWp = wps.firstOrNull()
                    if (firstWp != null) {
                        currentPos = ep.droneEntryPos
                        beginSegmentTo(firstWp.pos, speedMps = 2.05f)
                        subStage = SubStage.FLY_TO_WAYPOINT
                    } else {
                        subStage = SubStage.DONE
                    }
                }
                val minsPassed = simSec / 60
                return DroneFramePose(
                    visible = false,
                    pos = ep.droneEntryPos,
                    yawDeg = 0f,
                    pitchDeg = 0f,
                    rollDeg = 0f,
                    rotorSpinDeg = 0f,
                    beamColor = DroneBeamColor.OFF,
                    beamLengthM = 1.6f,
                    beamSweepPitchDeg = 0f,
                    beamSweepRollDeg = 0f,
                    redStrobeOn = false,
                    blueStrobeOn = false,
                    hudBanner = "玩家已撤离 · 监控快进 +${minsPassed} 分钟，等待 NCPD 警用无人机抵达...",
                    playScanPing = false,
                    playAlarmKlaxon = false,
                    playClearChime = false,
                    finished = false,
                    keepVisibleOnFinish = false,
                    isTimeLapse = true,
                    timeLapseProgress = p,
                    simulatedExtraSeconds = simSec,
                    timeSpeedMultiplier = 18f,
                    playTimeTick = tickNow,
                    justSnappedToLive = snappedNow,
                )
            }

            SubStage.FLY_TO_WAYPOINT -> {
                realtimeAfterLapseSec += dt
                val t = (stageTimer / segDuration).coerceIn(0f, 1f)
                val s = smoothstep(t)
                val nextPos = lerpVec(segStartPos, segEndPos, s)
                currentPos = Vec3f(nextPos.x, nextPos.y + bobY * 0.5f, nextPos.z)
                currentYawDeg = yawToward(segStartPos, segEndPos)
                pitchTilt = -9f * sin(t * PI.toFloat())
                val lookAhead = activeWp?.lookAt ?: Vec3f(nextPos.x, 0.018f, nextPos.z)
                val approachingWall = activeWp?.isWallScan == true && t > 0.55f
                if (approachingWall) {
                    val aim = computeBeamAim(currentPos, lookAhead, pitchTilt)
                    currentYawDeg = aim.yawDeg
                    beamSweepPitch = aim.beamPitchDeg
                    beamLen = aim.beamLenM
                    scanTarget = lookAhead
                    scanIsWall = true
                    scanWallYaw = activeWp?.wallNormalYawDeg ?: 0f
                } else {
                    beamSweepPitch = 20f
                    beamSweepRoll = 0f
                    beamLen = (currentPos.y / cos(20f * PI.toFloat() / 180f)).coerceIn(1.2f, 2.6f)
                    val yawRad = currentYawDeg * PI.toFloat() / 180f
                    val fwdShift = currentPos.y * 0.36f
                    scanTarget = Vec3f(currentPos.x - sin(yawRad) * fwdShift, 0.018f, currentPos.z - cos(yawRad) * fwdShift)
                }
                if (t >= 1f) {
                    subStage = SubStage.DWELL_SCAN
                    stageTimer = 0f
                    scanPingAccum = 0.55f // trigger first scan beep immediately on arrival
                }
            }

            SubStage.DWELL_SCAN -> {
                realtimeAfterLapseSec += dt
                val wp = activeWp ?: return finishNow()
                currentPos = Vec3f(wp.pos.x, wp.pos.y + bobY, wp.pos.z)
                pitchTilt = 0f
                rollTilt = 0f
                if (wp.isWallScan) {
                    // Actively sweep the laser cone & vertical wall reticle horizontally + vertically right across the wall!
                    val sweepX = sin(stageTimer * 2.5f) * 0.68f
                    val sweepY = cos(stageTimer * 1.9f) * 0.24f
                    val wallSpot = Vec3f(
                        wp.lookAt.x + sweepX,
                        (wp.lookAt.y + sweepY).coerceIn(0.82f, 2.28f),
                        wp.lookAt.z,
                    )
                    val aim = computeBeamAim(currentPos, wallSpot, dronePitchDeg = 0f)
                    currentYawDeg = aim.yawDeg
                    beamSweepPitch = aim.beamPitchDeg
                    beamSweepRoll = 0f
                    beamLen = aim.beamLenM
                    scanTarget = wallSpot
                    scanIsWall = true
                    scanWallYaw = wp.wallNormalYawDeg
                } else {
                    // Actively sweep floor / doorway / table target with exact 3D beam length & floor reticle!
                    val sweepX = sin(stageTimer * 2.3f) * 0.55f
                    val sweepZ = cos(stageTimer * 1.8f) * 0.42f
                    val floorSpot = Vec3f(
                        wp.lookAt.x + sweepX,
                        wp.lookAt.y.coerceAtLeast(0.018f),
                        wp.lookAt.z + sweepZ,
                    )
                    val aim = computeBeamAim(currentPos, floorSpot, dronePitchDeg = 0f)
                    currentYawDeg = aim.yawDeg
                    beamSweepPitch = aim.beamPitchDeg
                    beamSweepRoll = 0f
                    beamLen = aim.beamLenM
                    scanTarget = Vec3f(floorSpot.x, 0.018f, floorSpot.z)
                    scanIsWall = false
                }
                scanPingAccum += dt
                if (scanPingAccum >= 0.65f) {
                    scanPingAccum = 0f
                    playPing = true
                }
                // Check if THIS waypoint catches the player's hard violation!
                val triggersViolationHere = !v.passed &&
                    (v.failWaypointZone == wp.zone || (wpIndex == wps.lastIndex && v.failWaypointZone != null))
                if (triggersViolationHere && stageTimer >= wp.dwellSec * 0.62f) {
                    val failSpot = v.failTargetWorld ?: wp.lookAt
                    val failIsWall = failSpot.y >= 0.65f
                    val lockHover = if (failIsWall) {
                        Vec3f(
                            failSpot.x.coerceIn(-6.0f, 6.0f),
                            (failSpot.y + 0.35f).coerceIn(1.65f, 2.35f),
                            (failSpot.z + 1.55f).coerceIn(-4.2f, 4.6f),
                        )
                    } else {
                        Vec3f(
                            failSpot.x.coerceIn(-6.2f, 6.2f),
                            (failSpot.y + 1.35f).coerceIn(1.55f, 2.35f),
                            failSpot.z.coerceIn(-4.4f, 4.6f),
                        )
                    }
                    beginSegmentTo(lockHover, speedMps = 2.4f, minDur = 0.45f, maxDur = 0.95f)
                    subStage = SubStage.LOCK_VIOLATION
                    stageTimer = 0f
                    if (!alarmFired) {
                        alarmFired = true
                        playAlarm = true
                    }
                } else if (stageTimer >= wp.dwellSec) {
                    if (wpIndex + 1 < wps.size) {
                        wpIndex++
                        beginSegmentTo(wps[wpIndex].pos, speedMps = 2.05f)
                        subStage = SubStage.FLY_TO_WAYPOINT
                    } else {
                        // All waypoints scanned clean -> hover prominently in the CCTV camera's center frame for GREEN CLEAR reveal!
                        val cctvYawRad = ep.cctvLookYawDeg * PI.toFloat() / 180f
                        val camFwdX = -sin(cctvYawRad)
                        val camFwdZ = -cos(cctvYawRad)
                        val verdictHover = Vec3f(
                            ep.cctvCameraPos.x + camFwdX * 2.25f,
                            (ep.cctvCameraPos.y - 0.48f).coerceIn(1.75f, 2.40f),
                            ep.cctvCameraPos.z + camFwdZ * 2.25f,
                        )
                        beginSegmentTo(verdictHover, speedMps = 2.15f, minDur = 0.55f, maxDur = 1.10f)
                        subStage = SubStage.CLEAR_CONFIRM
                        stageTimer = 0f
                        if (!clearFired) {
                            clearFired = true
                            playClear = true
                        }
                    }
                }
            }

            SubStage.LOCK_VIOLATION -> {
                realtimeAfterLapseSec += dt
                val failSpot = v.failTargetWorld ?: currentPos
                val failIsWall = failSpot.y >= 0.65f
                val t = (stageTimer / segDuration).coerceIn(0f, 1f)
                val basePos = lerpVec(segStartPos, segEndPos, smoothstep(t))
                currentPos = Vec3f(basePos.x, basePos.y + bobY * 0.5f, basePos.z)
                rollTilt = 0f
                val aim = computeBeamAim(currentPos, failSpot, dronePitchDeg = 0f)
                currentYawDeg = aim.yawDeg
                beamColor = DroneBeamColor.ALARM_STROBE
                beamLen = aim.beamLenM
                beamSweepPitch = aim.beamPitchDeg + sin(totalTimer * 16f) * 2.0f
                beamSweepRoll = cos(totalTimer * 16f) * 2.0f
                scanTarget = if (failIsWall) failSpot else Vec3f(failSpot.x, 0.018f, failSpot.z)
                scanIsWall = failIsWall
                scanWallYaw = 0f
                banner = "🚨 警报！${v.failSummary}"
                scanPingAccum += dt
                if (scanPingAccum >= 0.48f) {
                    scanPingAccum = 0f
                    playPing = true
                }
                if (stageTimer >= segDuration + 2.45f) {
                    subStage = SubStage.DONE
                }
            }

            SubStage.CLEAR_CONFIRM -> {
                realtimeAfterLapseSec += dt
                val t = (stageTimer / segDuration).coerceIn(0f, 1f)
                val basePos = lerpVec(segStartPos, segEndPos, smoothstep(t))
                currentPos = Vec3f(basePos.x, basePos.y + bobY, basePos.z)
                // Turn directly toward the fixed CCTV camera lens as the eye turns emerald green!
                currentYawDeg = yawToward(currentPos, ep.cctvCameraPos)
                pitchTilt = if (t >= 1f) sin((stageTimer - segDuration) * 5.2f) * 4.5f else -6f
                beamColor = DroneBeamColor.CLEAR_GREEN
                beamLen = 1.85f
                beamSweepPitch = sin(stageTimer * 3.8f) * 7f
                beamSweepRoll = 0f
                banner = "✓ NCPD 无人机核验通过 · STATUS: CLEAR（评级 ${v.grade.letter}）"
                if (stageTimer >= segDuration + 1.85f) {
                    beginSegmentTo(ep.droneExitPos, speedMps = 2.20f, minDur = 0.75f, maxDur = 1.35f)
                    subStage = SubStage.DEPART
                }
            }

            SubStage.DEPART -> {
                realtimeAfterLapseSec += dt
                val t = (stageTimer / segDuration).coerceIn(0f, 1f)
                currentPos = lerpVec(segStartPos, segEndPos, smoothstep(t))
                currentYawDeg = yawToward(segStartPos, segEndPos)
                pitchTilt = -10f
                beamColor = DroneBeamColor.CLEAR_GREEN
                beamSweepPitch = 0f
                beamSweepRoll = 0f
                banner = "📻 警方频道：${ep.title}未发现刑事异常，定性误报，警队撤离..."
                if (t >= 1f) {
                    subStage = SubStage.DONE
                }
            }

            SubStage.DONE -> Unit
        }

        val keepVisible = !v.passed
        val simExtraSec = TIME_LAPSE_SIMULATED_SECONDS + realtimeAfterLapseSec.toInt()
        return DroneFramePose(
            visible = subStage != SubStage.DONE || keepVisible,
            pos = currentPos,
            yawDeg = currentYawDeg,
            pitchDeg = pitchTilt,
            rollDeg = rollTilt,
            rotorSpinDeg = rotorDeg,
            beamColor = beamColor,
            beamLengthM = beamLen,
            beamSweepPitchDeg = beamSweepPitch,
            beamSweepRollDeg = beamSweepRoll,
            redStrobeOn = if (subStage == SubStage.CLEAR_CONFIRM || subStage == SubStage.DEPART) false else redStrobe,
            blueStrobeOn = if (subStage == SubStage.CLEAR_CONFIRM || subStage == SubStage.DEPART) false else blueStrobe,
            hudBanner = banner,
            playScanPing = playPing,
            playAlarmKlaxon = playAlarm,
            playClearChime = playClear,
            finished = subStage == SubStage.DONE,
            keepVisibleOnFinish = keepVisible,
            isTimeLapse = false,
            timeLapseProgress = 1f,
            simulatedExtraSeconds = simExtraSec,
            timeSpeedMultiplier = 1f,
            playTimeTick = false,
            scanTargetPos = scanTarget,
            scanTargetIsWall = scanIsWall,
            scanTargetWallYawDeg = scanWallYaw,
        )
    }

    private data class BeamAimSolution(
        val yawDeg: Float,
        val beamPitchDeg: Float,
        val beamLenM: Float,
    )

    /**
     * Exact 3D cone aim solver from the drone's under-chin laser emitter `(0, -0.105, -0.072)`
     * to any floor OR vertical wall point. Positive pitch tilts local `-Y` cone forward toward `-Z`.
     */
    private fun computeBeamAim(dronePos: Vec3f, targetPos: Vec3f, dronePitchDeg: Float): BeamAimSolution {
        val yaw = yawToward(dronePos, targetPos)
        val yawRad = yaw * PI.toFloat() / 180f
        val emitX = dronePos.x - sin(yawRad) * 0.072f
        val emitY = dronePos.y - 0.105f
        val emitZ = dronePos.z - cos(yawRad) * 0.072f
        val dx = targetPos.x - emitX
        val dy = targetPos.y - emitY
        val dz = targetPos.z - emitZ
        val horizDist = sqrt(dx * dx + dz * dz)
        val dropDown = -dy
        val rawPitchDeg = (atan2(horizDist.toDouble(), dropDown.toDouble()) * 180.0 / PI).toFloat()
        val beamPitch = (rawPitchDeg - dronePitchDeg).coerceIn(0f, 108f)
        val dist3d = sqrt(horizDist * horizDist + dy * dy).coerceIn(0.45f, 3.25f)
        return BeamAimSolution(yaw, beamPitch, dist3d)
    }

    private fun finishNow(): DroneFramePose {
        subStage = SubStage.DONE
        return DroneFramePose(
            visible = false,
            pos = currentPos,
            yawDeg = currentYawDeg,
            pitchDeg = 0f,
            rollDeg = 0f,
            rotorSpinDeg = rotorDeg,
            beamColor = DroneBeamColor.OFF,
            beamLengthM = 1.6f,
            beamSweepPitchDeg = 0f,
            beamSweepRollDeg = 0f,
            redStrobeOn = false,
            blueStrobeOn = false,
            hudBanner = null,
            playScanPing = false,
            playAlarmKlaxon = false,
            playClearChime = false,
            finished = true,
        )
    }

    private fun beginSegmentTo(
        dest: Vec3f,
        speedMps: Float,
        minDur: Float = 0.75f,
        maxDur: Float = 1.85f,
    ) {
        segStartPos = currentPos
        segEndPos = dest
        val dx = dest.x - segStartPos.x
        val dy = dest.y - segStartPos.y
        val dz = dest.z - segStartPos.z
        val dist = sqrt(dx * dx + dy * dy + dz * dz)
        segDuration = (dist / speedMps).coerceIn(minDur, maxDur)
        stageTimer = 0f
    }

    private fun lerpVec(a: Vec3f, b: Vec3f, t: Float): Vec3f = Vec3f(
        a.x + (b.x - a.x) * t,
        a.y + (b.y - a.y) * t,
        a.z + (b.z - a.z) * t,
    )

    private fun smoothstep(t: Float): Float = t * t * (3f - 2f * t)

    private fun yawToward(from: Vec3f, to: Vec3f): Float {
        val dx = to.x - from.x
        val dz = to.z - from.z
        if (dx * dx + dz * dz < 1e-5f) return currentYawDeg
        return (atan2(-dx.toDouble(), -dz.toDouble()) * 180.0 / PI).toFloat()
    }

    companion object {
        const val TIME_LAPSE_DURATION_SEC = 3.4f
        const val TIME_LAPSE_SIMULATED_SECONDS = 15 * 60 // +15 minutes fast-forward!
    }
}
