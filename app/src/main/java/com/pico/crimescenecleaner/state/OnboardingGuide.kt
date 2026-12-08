package com.pico.crimescenecleaner.state

/**
 * Lightweight 30-second interactive spatial onboarding progression for first-time players on Episode 1.
 * Advances automatically as real actions happen — never blocks movement or traps experienced players.
 */
enum class OnboardingStep(
    val index: Int,
    val badge: String,
    val prompt: String,
) {
    USE_UV_SCAN(1, "新手引导 1/6", "按左手【X 键】释放义眼脉冲扫描，全屋透视高亮血迹、证物、芯片与监控终端！"),
    WASH_BLOOD(2, "新手引导 2/6", "右手瞄准客厅血泊，按住【右扳机】用高压水枪冲散厚血！"),
    VAC_DRY(3, "新手引导 3/6", "按右手【A/B】切【脉冲吸污仪】，按住扳机吸干地面亮粉血水！"),
    PICK_EVIDENCE(4, "新手引导 4/6", "切【反重力拾取器】，瞄准发光证物（凶器/手机）按扳机收缴！"),
    EXTRACT_BODY(5, "新手引导 5/6", "用【拾取器】按住扳机/侧键牵引裹尸袋，放入玄关【暗网冷链箱】松手封箱！"),
    TRIGGER_EXIT(6, "新手引导 6/6", "核心清理已达标，前往玄关触发【EXIT】门锁撤离现场。"),
    COMPLETED(7, "引导完成", ""),
}

object OnboardingGuide {
    /** Evaluates current onboarding step from live gameplay telemetry (pure & deterministic). */
    fun evaluateStep(
        enabled: Boolean,
        currentStep: OnboardingStep,
        state: GameStateSnapshot,
        usedUvOnce: Boolean,
        washedBloodOnce: Boolean,
        vackedBloodOnce: Boolean,
    ): OnboardingStep {
        if (!enabled || currentStep == OnboardingStep.COMPLETED) return OnboardingStep.COMPLETED
        if (state.episodeId != EpisodeCatalog.EPISODE_1_BAD_CALL.id) return OnboardingStep.COMPLETED
        if (state.missionPhase == MissionPhase.DRONE_INSPECTION || state.missionCompleted) {
            return if (currentStep == OnboardingStep.TRIGGER_EXIT) OnboardingStep.COMPLETED else currentStep
        }
        if (state.missionPhase != MissionPhase.ACTIVE) return currentStep

        return when (currentStep) {
            OnboardingStep.USE_UV_SCAN ->
                if (usedUvOnce || state.cleanerSenseActive || state.uvLightOn) OnboardingStep.WASH_BLOOD else currentStep
            OnboardingStep.WASH_BLOOD ->
                if (washedBloodOnce || state.bloodCleanedPercent >= 12 || state.washWaterRemaining) OnboardingStep.VAC_DRY else currentStep
            OnboardingStep.VAC_DRY ->
                if (vackedBloodOnce || state.bloodCleanedPercent >= 35) OnboardingStep.PICK_EVIDENCE else currentStep
            OnboardingStep.PICK_EVIDENCE ->
                if (state.evidenceCollected >= 1) OnboardingStep.EXTRACT_BODY else currentStep
            OnboardingStep.EXTRACT_BODY ->
                if (state.allBodiesExtracted) OnboardingStep.TRIGGER_EXIT else currentStep
            OnboardingStep.TRIGGER_EXIT ->
                if (state.missionCompleted) OnboardingStep.COMPLETED else currentStep
            OnboardingStep.COMPLETED -> OnboardingStep.COMPLETED
        }
    }
}
