package com.pico.crimescenecleaner.state

import com.pico.crimescenecleaner.core.Vec3f

/** High-level mission lifecycle phase shared across all episodes. */
enum class MissionPhase {
    /** Pre-shift noir incoming call & encrypted case dossier (countdown paused until player accepts). */
    INTRO_BRIEFING,
    /** Active cleaning & prop handling while countdown pressure ticks. */
    ACTIVE,
    /** Player engaged exit lock; cleaner gear (Bio-Pod, Compactor, Bucket, Tools) physically evacuates before CCTV cut. */
    EXTRACTING_GEAR,
    /** Player exited before timeout; Police Forensic Recon Drone is scanning the room. */
    DRONE_INSPECTION,
    /** Countdown hit 00:00 while player was still inside; drone bursts in and arrests player. */
    BUSTED_TIMEOUT,
    /** Drone cleared the scene -> Victory & Grade S/A/B police report. */
    COMPLETED_PASS,
    /** Caught on site or drone discovered a hard violation -> Mission Failed screen. */
    COMPLETED_FAIL,
}

/** Itemized payday & cyberware freedom-buyout progression calculated upon mission completion. */
data class ShiftPayoutBreakdown(
    val basePayUsd: Int,
    val gradeBonusUsd: Int,
    val speedBonusUsd: Int,
    val dataShardBonusUsd: Int = 0,
    val totalEarnedUsd: Int,
    val priorSavingsUsd: Int,
    val newSavingsUsd: Int,
    val surgeryGoalUsd: Int,
) {
    val surgeryProgressRatio: Float
        get() = (newSavingsUsd.toFloat() / surgeryGoalUsd.coerceAtLeast(1)).coerceIn(0f, 1f)
    val surgeryProgressPercent: Int
        get() = (surgeryProgressRatio * 100f).toInt().coerceIn(0, 100)
}

/** Progressive countdown urgency tier driving audio, strobes, radio cues, and watch colors. */
enum class PressureTier {
    CALM,
    WARNING_90S,
    SIREN_45S,
    CRITICAL_15S,
    EXPIRED,
}

/** Specific forensic or tactical reason a shift failed. */
enum class InspectionFailReason {
    NONE,
    CAUGHT_ON_SITE_TIMEOUT,
    BODY_FOUND,
    EVIDENCE_FOUND,
    BLOOD_EXCEEDED_THRESHOLD,
}

/** Deterministic outcome of the Police Forensic Recon Drone inspection (or timeout arrest). */
data class InspectionVerdict(
    val passed: Boolean,
    val failReason: InspectionFailReason,
    val failWaypointZone: DroneCheckZone?,
    val failTargetWorld: Vec3f?,
    val failSummary: String,
    val policeReportNote: String,
    val grade: ShiftGrade,
)

/**
 * Pure-Kotlin episode countdown pressure and police drone inspection judge.
 * Completely independent of Android/ECS so every edge case is JVM unit-tested across episodes.
 */
object InspectionEngine {

    fun evaluatePressureTier(
        remainingSeconds: Int,
        timedModeEnabled: Boolean,
        spec: EpisodeSpec,
    ): PressureTier {
        if (!timedModeEnabled) return PressureTier.CALM
        return when {
            remainingSeconds <= 0 -> PressureTier.EXPIRED
            remainingSeconds <= spec.warningCriticalSec -> PressureTier.CRITICAL_15S
            remainingSeconds <= spec.warningAlertSec -> PressureTier.SIREN_45S
            remainingSeconds <= spec.warningLowSec -> PressureTier.WARNING_90S
            else -> PressureTier.CALM
        }
    }

    fun formatCountdown(seconds: Int): String {
        val clamped = seconds.coerceAtLeast(0)
        val mins = clamped / 60
        val secs = clamped % 60
        return "%02d:%02d".format(mins, secs)
    }

    /**
     * Netrunner Counter-Hack: wiping the episode's security/comms terminal injects a spoofed police dispatch,
     * immediately extending the NCPD drone countdown by [EpisodeSpec.mechanismTimeBonusSec] (+45s) and clearing digital trails.
     */
    fun applyCounterHack(state: GameStateSnapshot, spec: EpisodeSpec): GameStateSnapshot {
        if (state.mechanismCompleted) return state
        val addedSec = if (state.timedModeEnabled) spec.mechanismTimeBonusSec else 0
        val nextRem = if (state.timedModeEnabled) state.remainingSeconds + addedSec else state.remainingSeconds
        val nextTier = evaluatePressureTier(nextRem, state.timedModeEnabled, spec)
        val timeNote = if (addedSec > 0) " · 警讯干扰 +${addedSec}s" else ""
        return state.copy(
            mechanismCompleted = true,
            counterHackTimeAddedSec = addedSec,
            remainingSeconds = nextRem,
            pressureTier = nextTier,
            statusToast = "⚡ 数据抹除成功：${spec.mechanismLabel}$timeNote · +${spec.mechanismBonusUsd} CR",
        )
    }

    /**
     * Evaluates whether the crime scene passes the Police Recon Drone sweep once the player exits.
     * Hard red-lines (Body Bag, Evidence, Min Blood %) trigger an immediate drone violation lock-on;
     * Soft items (Trash, Furniture, Remaining Blood 85-100%, Digital Security Wipe) shape Grade (S/A/B) & police report narrative.
     */
    fun evaluateInspection(
        state: GameStateSnapshot,
        spec: EpisodeSpec,
        unextractedBodyPos: Vec3f? = null,
        missedEvidencePos: Vec3f? = null,
        missedEvidenceLabel: String? = null,
        dirtiestBloodPos: Vec3f? = null,
    ): InspectionVerdict {
        val rules = spec.inspectionRules

        if (rules.requireBodyExtracted && !state.allBodiesExtracted) {
            val remainBodies = (state.bodiesTotal - state.bodiesExtracted).coerceAtLeast(1)
            val bodyNote = if (state.bodiesTotal > 1) "（仍有 $remainBodies/${state.bodiesTotal} 具未撤离）" else ""
            return InspectionVerdict(
                passed = false,
                failReason = InspectionFailReason.BODY_FOUND,
                failWaypointZone = DroneCheckZone.LIVING_BLOOD,
                failTargetWorld = unextractedBodyPos ?: Vec3f(-0.36f, 0.25f, -1.08f),
                failSummary = "警用无人机在室内扫描到未转移的裹尸袋$bodyNote！",
                policeReportNote = "【NCPD 紧急通报】${spec.locationLabel}内发现遇害者遗体，现场已全面封锁并立案通缉。",
                grade = ShiftGrade.F,
            )
        }

        if (rules.requireAllEvidence && state.evidenceCollected < state.evidenceTotal) {
            val missingCount = (state.evidenceTotal - state.evidenceCollected).coerceAtLeast(1)
            val detailName = missedEvidenceLabel?.let { "（$it）" } ?: ""
            return InspectionVerdict(
                passed = false,
                failReason = InspectionFailReason.EVIDENCE_FOUND,
                failWaypointZone = DroneCheckZone.EVIDENCE_SWEEP,
                failTargetWorld = missedEvidencePos ?: Vec3f(0.32f, 0.15f, -0.22f),
                failSummary = "无人机光学镜头锁定了遗漏的关键证物$detailName（缺 $missingCount 件）！",
                policeReportNote = "【NCPD 刑侦报告】高光谱镜头捕获遗留凶案证物$detailName，DNA/指纹比对已启动。",
                grade = ShiftGrade.F,
            )
        }

        if (state.bloodCleanedPercent < rules.minBloodCleanedPercent) {
            val targetPos = dirtiestBloodPos ?: Vec3f(-0.20f, 0.05f, -0.45f)
            val zone = if (targetPos.x >= 2.15f) DroneCheckZone.BATHROOM_SWEEP else DroneCheckZone.LIVING_BLOOD
            return InspectionVerdict(
                passed = false,
                failReason = InspectionFailReason.BLOOD_EXCEEDED_THRESHOLD,
                failWaypointZone = zone,
                failTargetWorld = targetPos,
                failSummary = "鲁米诺红光检出超标血迹残留（当前清理 ${state.bloodCleanedPercent}%，验收及格线 ${rules.minBloodCleanedPercent}%）！",
                policeReportNote = "【NCPD 鉴证报告】红外/鲁米诺扫描发现明显大面积血迹反应，判定存在暴力案发现场。",
                grade = ShiftGrade.F,
            )
        }

        // All hard red-lines passed -> compute final grade & flavor police report!
        // True DarkSweep S-Rank ("ZeroTrace") requires BOTH physical perfection AND digital security terminal wipe!
        val overall = MissionEvaluator.computeOverallPercent(state)
        val missedDigitalWipeForS = overall >= rules.minOverallForS && !state.mechanismCompleted
        val grade = when {
            overall >= rules.minOverallForS && state.mechanismCompleted -> ShiftGrade.S
            overall >= rules.minOverallForA -> ShiftGrade.A
            else -> ShiftGrade.B
        }

        val missedFurn = (state.furnitureTotal - state.furnitureRestored).coerceAtLeast(0)
        val missedTrash = (state.trashTotal - state.trashCollected).coerceAtLeast(0)
        val reportNote = when {
            grade == ShiftGrade.S ->
                "【NCPD 结案报告】物理痕量与监控数字日志双重归零，判定为匿名恶作剧误报，警队已撤离！"
            missedDigitalWipeForS ->
                "【NCPD 结案报告】现场物理痕量清零，但后台留有未抹除的${spec.mechanismLabel}数字日志，已转网安科备案——未达 S 级零痕！"
            missedFurn > 0 ->
                "【NCPD 结案报告】未检出血迹与命案证据；现场 $missedFurn 件家具凌乱，按普通入室盗窃结案——惊险过关！"
            missedTrash > 0 ->
                "【NCPD 结案报告】发现 $missedTrash 处生活垃圾残留，但无暴力或血迹线索，无人机确认无异常离场。"
            else ->
                "【NCPD 结案报告】生物与光学扫描全部低于报警阈值，现场评级无异常，警用无人机已撤离。"
        }

        return InspectionVerdict(
            passed = true,
            failReason = InspectionFailReason.NONE,
            failWaypointZone = null,
            failTargetWorld = null,
            failSummary = "警用无人机验收通过！STATUS: CLEAR",
            policeReportNote = reportNote,
            grade = grade,
        )
    }

    fun createTimeoutBustedVerdict(spec: EpisodeSpec): InspectionVerdict {
        return InspectionVerdict(
            passed = false,
            failReason = InspectionFailReason.CAUGHT_ON_SITE_TIMEOUT,
            failWaypointZone = null,
            failTargetWorld = null,
            failSummary = "行动超时（${formatCountdown(spec.timeLimitSeconds)}）！警方巡检无人机破门突入将你当场抓获！",
            policeReportNote = "【NCPD 现场逮捕】嫌犯在警戒倒计时归零后仍滞留 ${spec.locationLabel}，已被无人机光学锁定并抓捕。",
            grade = ShiftGrade.F,
        )
    }

    /** Computes contractor payout & cyberware buyout progression for the ending settlement screen. */
    fun computePayoutBreakdown(state: GameStateSnapshot, spec: EpisodeSpec): ShiftPayoutBreakdown {
        val prior = maxOf(spec.priorSavingsUsd, state.campaignSavingsUsd)
        if (!state.missionPassed) {
            return ShiftPayoutBreakdown(
                basePayUsd = 0,
                gradeBonusUsd = 0,
                speedBonusUsd = 0,
                dataShardBonusUsd = 0,
                totalEarnedUsd = 0,
                priorSavingsUsd = prior,
                newSavingsUsd = prior,
                surgeryGoalUsd = spec.surgeryGoalUsd,
            )
        }
        val gradeBonus = when (state.shiftGrade) {
            ShiftGrade.S -> 2000
            ShiftGrade.A -> 1000
            ShiftGrade.B -> 350
            else -> 0
        } + if (state.mechanismCompleted) spec.mechanismBonusUsd else 0
        val speedBonus = if (state.timedModeEnabled) {
            (state.remainingSeconds * 5).coerceIn(0, 1500)
        } else {
            0
        }
        val shardBonus = state.dataShardBonusCr.coerceAtLeast(0)
        val total = spec.basePayUsd + gradeBonus + speedBonus + shardBonus
        return ShiftPayoutBreakdown(
            basePayUsd = spec.basePayUsd,
            gradeBonusUsd = gradeBonus,
            speedBonusUsd = speedBonus,
            dataShardBonusUsd = shardBonus,
            totalEarnedUsd = total,
            priorSavingsUsd = prior,
            newSavingsUsd = (prior + total).coerceAtMost(spec.surgeryGoalUsd * 2),
            surgeryGoalUsd = spec.surgeryGoalUsd,
        )
    }

    /** Formats a live 24h security-camera / phone world clock (HH:MM:SS) from [startMinuteOfDay] + [elapsedSeconds]. */
    fun formatWorldClockHHMMSS(startMinuteOfDay: Int, elapsedSeconds: Int): String {
        val total = Math.floorMod(startMinuteOfDay * 60 + elapsedSeconds.coerceAtLeast(0), 24 * 3600)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return "%02d:%02d:%02d".format(h, m, s)
    }

    /** Formats a compact 24h status-bar clock (HH:MM) from [startMinuteOfDay] + [elapsedSeconds]. */
    fun formatWorldClockHHMM(startMinuteOfDay: Int, elapsedSeconds: Int): String {
        val total = Math.floorMod(startMinuteOfDay * 60 + elapsedSeconds.coerceAtLeast(0), 24 * 3600)
        val h = total / 3600
        val m = (total % 3600) / 60
        return "%02d:%02d".format(h, m)
    }
}
