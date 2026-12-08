package com.pico.crimescenecleaner.state

import com.pico.crimescenecleaner.core.SceneMode
import com.pico.crimescenecleaner.locomotion.LocomotionMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class ToolType(val displayName: String, val shortTag: String, val usageTip: String) {
    FOAM_GUN("生物泡沫枪", "泡沫枪", "按住扳机喷洒生物酶泡沫，溶解低温/干涸顽固血块"),
    WASHER("高压水枪", "水枪", "高压冲散厚血泊（地面会留亮粉血水，再用吸污仪吸干）"),
    MOP("脉冲吸污仪", "吸污仪", "大口径等离子负压吸干地面血水+紫外烘干 · 满仓瞄准黄桶按扳机排污"),
    GRAV_PICKER("反重力拾取器", "拾取器", "远程收取证物/垃圾 · 按住侧键牵引家具/裹尸袋/水桶");

    companion object {
        fun availableFor(foamGunUnlocked: Boolean): List<ToolType> =
            if (foamGunUnlocked) listOf(FOAM_GUN, WASHER, MOP, GRAV_PICKER)
            else listOf(WASHER, MOP, GRAV_PICKER)
    }
}

data class GameStateSnapshot(
    val sceneMode: SceneMode = SceneMode.VR_STAGE,
    val episodeId: String = EpisodeCatalog.defaultEpisode.id,
    val episodeTitle: String = EpisodeCatalog.defaultEpisode.title,
    val episodeLocation: String = EpisodeCatalog.defaultEpisode.locationLabel,
    val shiftStarted: Boolean = true,
    val tabletVisible: Boolean = false,
    val activeTool: ToolType = ToolType.WASHER,
    val foamGunUnlocked: Boolean = false,
    val bloodCleanedPercent: Int = 0,
    val bloodTotalWeight: Int = 0,
    val bloodRemainingWeight: Int = 0,
    val stubbornBloodRemaining: Boolean = false,
    val washWaterRemaining: Boolean = false,
    val trashCollected: Int = 0,
    val trashTotal: Int = 6,
    val evidenceCollected: Int = 0,
    val evidenceTotal: Int = 4,
    val furnitureRestored: Int = 0,
    val furnitureTotal: Int = 4,
    val bodyExtracted: Boolean = false,
    val bodiesExtracted: Int = if (bodyExtracted) 1 else 0,
    val bodiesTotal: Int = 1,
    val carryingBody: Boolean = false,
    val holdingFurnitureLabel: String? = null,
    val mopDirtiness: Float = 0f,
    val washerPressure: Float = 1f,
    val foamCanister: Float = 1f,
    val bucketDirtiness: Float = 0f,
    val bucketHasWater: Boolean = true,
    val bootBloodiness: Float = 0f,
    val bagFillCount: Int = 0,
    val bagCapacity: Int = 6,
    val uvLightOn: Boolean = false,
    val cleanerSenseActive: Boolean = false,
    val locomotionMode: LocomotionMode = LocomotionMode.COMFORT_SMOOTH,
    val comfortVignetteEnabled: Boolean = true,
    val snapTurnEnabled: Boolean = true,
    val audioMuted: Boolean = false,
    val hideSystemHands: Boolean = true,
    val timedModeEnabled: Boolean = true,
    val timeLimitSeconds: Int = EpisodeCatalog.defaultEpisode.timeLimitSeconds,
    val elapsedSeconds: Int = 0,
    val remainingSeconds: Int = EpisodeCatalog.defaultEpisode.timeLimitSeconds,
    val pressureTier: PressureTier = PressureTier.CALM,
    val missionPhase: MissionPhase = MissionPhase.ACTIVE,
    val overallPercent: Int = 0,
    val missionCompleted: Boolean = false,
    val shiftGrade: ShiftGrade = ShiftGrade.C,
    val failReason: InspectionFailReason = InspectionFailReason.NONE,
    val failSummary: String? = null,
    val policeReportNote: String? = null,
    val inspectionBanner: String? = null,
    val hoveredPrompt: String? = null,
    val statusToast: String? = "清理行动开始 · 倒计时结束前去玄关大门按【EXIT】撤离！",
    val campaignSavingsUsd: Int = EpisodeCatalog.defaultEpisode.priorSavingsUsd,
    val blackMarketCreditsUsd: Int = CareerProfile.INITIAL_CREDITS_USD,
    val ownedUpgrades: Set<CyberUpgrade> = emptySet(),
    val episodeBestBadge: String? = null,
    val lastCreditsEarnedUsd: Int = 0,
    val isNewBestTime: Boolean = false,
    val isNewBestGrade: Boolean = false,
    val unlockedEnding: CampaignEnding? = null,
    val mechanismLabel: String = EpisodeCatalog.defaultEpisode.mechanismLabel,
    val mechanismCompleted: Boolean = false,
    val counterHackTimeAddedSec: Int = 0,
    val opticPingRemainingSec: Float = 0f,
    val opticPingCooldownSec: Float = 0f,
    val overchargeProgress: Float = 0f,
    val overchargePurgeCount: Int = 0,
    val dataShardsCollected: Int = 0,
    val dataShardsTotal: Int = EpisodeCatalog.defaultEpisode.dataShardCount,
    val dataShardBonusCr: Int = 0,
    val onboardingEnabled: Boolean = false,
    val onboardingStep: OnboardingStep = OnboardingStep.COMPLETED,
    val rushContractBadge: String? = null,
    val rushContractsCleared: Int = 0,
) {
    val isOpticPingActive: Boolean
        get() = opticPingRemainingSec > 0f

    val isOpticPingReady: Boolean
        get() = opticPingCooldownSec <= 0f

    val isOverchargeReady: Boolean
        get() = overchargeProgress >= 0.999f
    val activeToolDirtiness: Float
        get() = when (activeTool) {
            ToolType.MOP -> mopDirtiness
            else -> 0f
        }

    val allBodiesExtracted: Boolean
        get() = bodiesExtracted >= bodiesTotal || (bodiesTotal <= 1 && bodyExtracted)

    val missionPassed: Boolean
        get() = missionPhase == MissionPhase.COMPLETED_PASS

    val readyForSafeExtraction: Boolean
        get() {
            val rules = EpisodeCatalog.byId(episodeId).inspectionRules
            return (!rules.requireBodyExtracted || allBodiesExtracted) &&
                (!rules.requireAllEvidence || evidenceCollected >= evidenceTotal) &&
                bloodCleanedPercent >= rules.minBloodCleanedPercent
        }

    val currentObjectiveTitle: String
        get() = when {
            missionPhase == MissionPhase.INTRO_BRIEFING -> "☎ 深夜来电 · 查看行动档案并点击【接单开始】"
            missionPhase == MissionPhase.EXTRACTING_GEAR -> "撤离协议：冷链收尸舱与装备正在回收撤出..."
            missionPhase == MissionPhase.DRONE_INSPECTION -> inspectionBanner ?: "警用无人机正在进场红光扫描验收..."
            missionPhase == MissionPhase.BUSTED_TIMEOUT -> "🚨 倒计时归零！被警方无人机当场抓获！"
            missionPhase == MissionPhase.COMPLETED_PASS -> "✓ 警方验收通过！评级 ${shiftGrade.letter}"
            missionPhase == MissionPhase.COMPLETED_FAIL -> "✕ 行动失败 · ${failSummary ?: "被警方锁定"}"
            carryingBody -> "牵引裹尸袋 → 玄关【冷链收尸箱】 ($bodiesExtracted/$bodiesTotal)"
            holdingFurnitureLabel != null -> "移向青色原位虚影（靠近自动摆正）· 变绿松手归位"
            bagFillCount >= bagCapacity -> "收纳仓已满 → 玄关【垃圾压缩箱】按住扳机投放"
            evidenceCollected < evidenceTotal -> "切【拾取器】收集证物 ($evidenceCollected/$evidenceTotal)"
            !allBodiesExtracted -> "切【拾取器】牵引裹尸袋封入玄关【冷链箱】 ($bodiesExtracted/$bodiesTotal)"
            stubbornBloodRemaining && foamGunUnlocked -> "切【生物泡沫枪】喷洒溶解深色顽固血块 ($bloodCleanedPercent%)"
            bloodCleanedPercent < 100 && washWaterRemaining && !stubbornBloodRemaining ->
                if (readyForSafeExtraction) "切【吸污仪】一键吸干残余血水 ($bloodCleanedPercent%) · 已可随时撤离！"
                else "切【脉冲吸污仪】大口径吸干地面血水 ($bloodCleanedPercent%)"
            bloodCleanedPercent < 100 ->
                if (readyForSafeExtraction) "冲净并吸干残余血迹 ($bloodCleanedPercent%) · 已可随时撤离！"
                else "先用【水枪】冲散厚血迹，再用【脉冲吸污仪】吸干烘干 ($bloodCleanedPercent%)"
            trashCollected < trashTotal -> if (bagFillCount > 0) "对准玄关【垃圾压缩箱】按住扳机投放 ($bagFillCount) 或去撤离" else "切【拾取器】收纳垃圾 ($trashCollected/$trashTotal) · 已可撤离"
            furnitureRestored < furnitureTotal -> "切【拾取器】复原家具 ($furnitureRestored/$furnitureTotal) · 靠近虚影自动摆正"
            else -> "✓ 全部完成！去玄关大门按【撤离开关】接受无人机验收"
        }

    companion object {
        /** Starts an episode cleanly at the paused pre-shift Noir Incoming Call & Dossier screen. */
        fun forEpisodeIntro(
            spec: EpisodeSpec = EpisodeCatalog.defaultEpisode,
            campaignSavingsUsd: Int = spec.priorSavingsUsd,
            profile: CareerProfile? = null,
            rushContract: RushContract? = null,
        ): GameStateSnapshot =
            GameStateSnapshot(
                episodeId = spec.id,
                episodeTitle = spec.title,
                episodeLocation = spec.locationLabel,
                shiftStarted = false,
                tabletVisible = true,
                activeTool = if (spec.foamGunUnlocked) ToolType.FOAM_GUN else ToolType.WASHER,
                foamGunUnlocked = spec.foamGunUnlocked,
                stubbornBloodRemaining = spec.hasStubbornClots,
                trashTotal = spec.trashCount,
                evidenceTotal = spec.evidenceCount,
                furnitureTotal = spec.furnitureCount,
                bodiesTotal = spec.bodyCount,
                bodyExtracted = false,
                bodiesExtracted = 0,
                timeLimitSeconds = spec.timeLimitSeconds,
                remainingSeconds = spec.timeLimitSeconds,
                pressureTier = PressureTier.CALM,
                missionPhase = MissionPhase.INTRO_BRIEFING,
                campaignSavingsUsd = maxOf(campaignSavingsUsd, profile?.surgerySavingsUsd ?: 0),
                blackMarketCreditsUsd = profile?.blackMarketCreditsUsd ?: CareerProfile.INITIAL_CREDITS_USD,
                ownedUpgrades = profile?.ownedUpgrades ?: emptySet(),
                episodeBestBadge = profile?.formatEpisodeBadge(spec.id),
                mechanismLabel = spec.mechanismLabel,
                mechanismCompleted = false,
                counterHackTimeAddedSec = 0,
                opticPingRemainingSec = 0f,
                opticPingCooldownSec = 0f,
                overchargeProgress = 0f,
                overchargePurgeCount = 0,
                dataShardsCollected = 0,
                dataShardsTotal = spec.dataShardCount,
                dataShardBonusCr = 0,
                onboardingEnabled = rushContract == null && spec.id == EpisodeCatalog.EPISODE_1_NEON_LOFT.id && (profile?.onboardingCompleted != true),
                onboardingStep = if (rushContract == null && spec.id == EpisodeCatalog.EPISODE_1_NEON_LOFT.id && (profile?.onboardingCompleted != true)) {
                    OnboardingStep.USE_UV_SCAN
                } else {
                    OnboardingStep.COMPLETED
                },
                rushContractBadge = rushContract?.badgeText,
                rushContractsCleared = profile?.rushClears ?: 0,
                statusToast = if (rushContract != null) {
                    "⚡ 暗网突发急单 ${rushContract.contractCode}：${rushContract.modifier.title}"
                } else {
                    "☎ 「黑镜」暗网急电：请查看 ${spec.title} 契约简报，点击【接单切入现场】启动倒计时。"
                },
            )
    }
}

class GameStateStore(initial: GameStateSnapshot = GameStateSnapshot()) {
    private val _state = MutableStateFlow(initial)
    val state: StateFlow<GameStateSnapshot> = _state.asStateFlow()

    val current: GameStateSnapshot
        get() = _state.value

    fun update(transform: (GameStateSnapshot) -> GameStateSnapshot) {
        _state.update { old ->
            val rawNext = transform(old)
            // Keep bodyExtracted and bodiesExtracted strictly synchronized across 1/2/3-body episodes!
            val syncedBodies = if (rawNext.bodiesTotal <= 1) {
                if (rawNext.bodyExtracted || rawNext.bodiesExtracted >= 1) 1 else 0
            } else {
                rawNext.bodiesExtracted.coerceIn(0, rawNext.bodiesTotal)
            }
            val next = rawNext.copy(
                bodiesExtracted = syncedBodies,
                bodyExtracted = syncedBodies >= rawNext.bodiesTotal,
            )
            val computedGrade = if (next.missionPhase == MissionPhase.COMPLETED_FAIL || next.missionPhase == MissionPhase.BUSTED_TIMEOUT) {
                ShiftGrade.F
            } else {
                MissionEvaluator.computeGrade(next)
            }
            next.copy(
                overallPercent = MissionEvaluator.computeOverallPercent(next),
                shiftGrade = computedGrade,
            )
        }
    }
}
