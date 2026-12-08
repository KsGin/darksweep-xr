package com.pico.crimescenecleaner.state

import java.util.ArrayDeque

enum class NarrativeAudioCue {
    NONE,
    PHONE_RING,
    RADIO_DISPATCH,
}

data class NarrativeCue(
    val id: String,
    val text: String,
    val durationSec: Float,
    val audioCue: NarrativeAudioCue,
    val hapticBuzz: Boolean = false,
)

/**
 * Pure-Kotlin cyberpunk narrative pacing director for DarkSweep XR.
 * Fires non-blocking incoming darknet calls & encrypted fixer radio beats timed cleanly around
 * live gameplay progress without ever interrupting active prop interaction prompts.
 */
class NarrativeDirector {
    private var elapsedSec: Float = 0f
    private var cooldownSec: Float = 0f
    private val firedIds = HashSet<String>()
    private val pendingQueue = ArrayDeque<NarrativeCue>()

    fun reset() {
        elapsedSec = 0f
        cooldownSec = 0f
        firedIds.clear()
        pendingQueue.clear()
    }

    /**
     * Advances narrative clock, enqueues newly satisfied story beats once each,
     * and pops at most one cue per tick when the display slot is ready.
     */
    fun update(
        dtSeconds: Float,
        state: GameStateSnapshot,
        canDisplayNow: Boolean = true,
    ): NarrativeCue? {
        if (state.missionPhase == MissionPhase.INTRO_BRIEFING) return null
        if (dtSeconds > 0f) {
            elapsedSec += dtSeconds
            cooldownSec = (cooldownSec - dtSeconds).coerceAtLeast(0f)
        }

        // 1. Opening late-night incoming darknet call & encrypted dispatch briefing (episode-aware!)
        if (elapsedSec >= 0.65f && !state.missionCompleted) {
            val callText = when (state.episodeId) {
                EpisodeCatalog.EPISODE_2_DOCK_COLD_STORAGE.id ->
                    "☎ 暗网急电·黑镜：「7号港冷链黑仓交易崩了！先用【生物泡沫枪】溶顽固血块，黑掉监控还能拖延警讯 45 秒！」"
                EpisodeCatalog.EPISODE_3_PENTHOUSE_CLUB.id ->
                    "☎ 暗网急电·黑镜：「68F 云顶会所失控！3 具目标加 8 件证物，覆写金库终端顺手捞走巨企数据芯片！」"
                EpisodeCatalog.EPISODE_4_MIDNIGHT_SUBWAY.id ->
                    "☎ 暗网急电·黑镜：「九号线末班车遭伏击！首班车前把双车厢血迹、证物和驾驶舱黑匣子全清空！」"
                else ->
                    "☎ 暗网急电·黑镜：「义体买断债还差最后一笔吧？404 断联公寓刚出大事，警用无人机 6 分钟后破门。」"
            }
            enqueueOnce(
                NarrativeCue(
                    id = "intro_call",
                    text = callText,
                    durationSec = 4.6f,
                    audioCue = NarrativeAudioCue.PHONE_RING,
                    hapticBuzz = true,
                )
            )
        }
        if (elapsedSec >= 5.9f && !state.missionCompleted && state.overallPercent < 40) {
            val briefText = if (state.foamGunUnlocked) {
                "📻 调度频道：「三段清洗：先【泡沫枪】溶顽固血块 →【水枪】冲厚血 →【脉冲吸污仪】一键吸干血水！」"
            } else {
                "📻 调度频道：「先【水枪】冲散厚血泊，再用【脉冲吸污仪】涡流吸干血水，切【拾取器】收证物搬遗体。」"
            }
            enqueueOnce(
                NarrativeCue(
                    id = "intro_brief",
                    text = briefText,
                    durationSec = 4.8f,
                    audioCue = NarrativeAudioCue.RADIO_DISPATCH,
                )
            )
        }

        // 2. Reactive milestone dispatch beats
        if (state.evidenceCollected >= 1 && state.evidenceCollected < state.evidenceTotal && !state.missionCompleted) {
            enqueueOnce(
                NarrativeCue(
                    id = "first_evidence",
                    text = "📻 调度频道：「第一件证物到手。别漏掉地板上的弹壳、沾血匕首和账本。」",
                    durationSec = 3.8f,
                    audioCue = NarrativeAudioCue.RADIO_DISPATCH,
                )
            )
        }
        if (state.evidenceCollected >= state.evidenceTotal && state.evidenceTotal > 0 && !state.missionCompleted) {
            enqueueOnce(
                NarrativeCue(
                    id = "all_evidence",
                    text = "📻 调度频道：「证物清零，漂亮。现在去处理现场最扎眼的血迹和遗体。」",
                    durationSec = 3.8f,
                    audioCue = NarrativeAudioCue.RADIO_DISPATCH,
                )
            )
        }
        if (state.bodyExtracted && !state.missionCompleted) {
            enqueueOnce(
                NarrativeCue(
                    id = "body_extracted",
                    text = "📻 调度频道：「裹尸袋已到位。小心脚下，别在玄关踩出新鲜血脚印。」",
                    durationSec = 3.8f,
                    audioCue = NarrativeAudioCue.RADIO_DISPATCH,
                )
            )
        }
        if (state.bloodCleanedPercent in 50..99 && !state.missionCompleted) {
            enqueueOnce(
                NarrativeCue(
                    id = "blood_half",
                    text = "📻 调度频道：「血迹清过半了！墙面和深色血泊用高压水枪冲散，残余血水切【脉冲吸污仪】秒吸干。」",
                    durationSec = 3.8f,
                    audioCue = NarrativeAudioCue.RADIO_DISPATCH,
                )
            )
        }
        if (state.bloodCleanedPercent >= 100 && !state.missionCompleted) {
            enqueueOnce(
                NarrativeCue(
                    id = "blood_clear",
                    text = "📻 调度频道：「血迹彻底归零！检查散落垃圾并把翻倒的家具摆回绿色虚影。」",
                    durationSec = 4.0f,
                    audioCue = NarrativeAudioCue.RADIO_DISPATCH,
                )
            )
        }
        if (state.overallPercent in 85..99 && !state.missionCompleted) {
            enqueueOnce(
                NarrativeCue(
                    id = "almost_done",
                    text = "📻 暗网调度：「收尾阶段！按左手 X 释放义眼脉冲扫描全屋，顺手黑掉监控终端拿 S 级零痕！」",
                    durationSec = 3.8f,
                    audioCue = NarrativeAudioCue.RADIO_DISPATCH,
                )
            )
        }
        if (state.isOverchargeReady && !state.missionCompleted) {
            enqueueOnce(
                NarrativeCue(
                    id = "overcharge_ready",
                    text = "⚡ 义体提示：「等离子过载槽已满 100%！按【左手侧键】释放大范围闪蒸清扫脉冲！」",
                    durationSec = 3.8f,
                    audioCue = NarrativeAudioCue.RADIO_DISPATCH,
                    hapticBuzz = true,
                )
            )
        }
        if (state.mechanismCompleted && state.counterHackTimeAddedSec > 0 && !state.missionCompleted) {
            enqueueOnce(
                NarrativeCue(
                    id = "counter_hack_done",
                    text = "📻 黑镜：「干得漂亮！虚假警讯已注入 NCPD 中继，无人机到达倒计时顺延 +${state.counterHackTimeAddedSec} 秒！」",
                    durationSec = 4.0f,
                    audioCue = NarrativeAudioCue.RADIO_DISPATCH,
                )
            )
        }

        // 3. Countdown pressure escalation radio cues (data-driven across episodes!)
        if (state.timedModeEnabled && state.missionPhase == MissionPhase.ACTIVE) {
            when (state.pressureTier) {
                PressureTier.WARNING_90S -> enqueueOnce(
                    NarrativeCue(
                        id = "pressure_90s",
                        text = "📻 黑镜：「巡逻单位已进入街区，剩余不足 90 秒。尚未覆写安保终端的话，立刻入侵可争取 +45 秒。」",
                        durationSec = 4.2f,
                        audioCue = NarrativeAudioCue.RADIO_DISPATCH,
                        hapticBuzz = true,
                    )
                )
                PressureTier.SIREN_45S -> enqueueOnce(
                    NarrativeCue(
                        id = "pressure_45s",
                        text = "📻 黑镜：「警笛已抵达楼下，仅剩 45 秒。立即返回玄关触发【EXIT】门锁撤离。」",
                        durationSec = 4.2f,
                        audioCue = NarrativeAudioCue.RADIO_DISPATCH,
                        hapticBuzz = true,
                    )
                )
                PressureTier.CRITICAL_15S -> enqueueOnce(
                    NarrativeCue(
                        id = "pressure_15s",
                        text = "☎ 紧急警告：「最后 15 秒！警用无人机马上破门！快冲去玄关按【EXIT】！」",
                        durationSec = 4.2f,
                        audioCue = NarrativeAudioCue.PHONE_RING,
                        hapticBuzz = true,
                    )
                )
                else -> Unit
            }
        }

        val isPassed = state.missionPhase == MissionPhase.COMPLETED_PASS ||
            (state.missionCompleted && state.missionPhase != MissionPhase.COMPLETED_FAIL && state.missionPhase != MissionPhase.BUSTED_TIMEOUT)
        if (isPassed) {
            val grade = state.shiftGrade.letter
            val closing = when (grade) {
                "S" -> "📻 黑镜：「无人机验收双零痕 · 评级 S！滴水不漏，暗网信用点已加密到账。」"
                "A" -> "📻 黑镜：「无人机确认无异常 · 评级 A！下次记得同步抹除安保终端拿 S 级！」"
                else -> "📻 黑镜：「评级 $grade —— 勉强通过警用扫描。下次请彻底清除边角残留并回收加密芯片。」"
            }
            enqueueOnce(
                NarrativeCue(
                    id = "shift_complete",
                    text = closing,
                    durationSec = 5.2f,
                    audioCue = NarrativeAudioCue.RADIO_DISPATCH,
                )
            )
        } else if (state.missionPhase == MissionPhase.COMPLETED_FAIL) {
            val failText = if (state.failReason == InspectionFailReason.CAUGHT_ON_SITE_TIMEOUT) {
                "📻 黑镜：「撤离超时，警用封锁线已合拢。重开后优先入侵安保终端争取 +45 秒。」"
            } else {
                "📻 黑镜：「警用无人机扫出了致命破绽！现场被封锁了，用义眼扫描查漏重来！」"
            }
            enqueueOnce(
                NarrativeCue(
                    id = "shift_failed",
                    text = failText,
                    durationSec = 5.2f,
                    audioCue = NarrativeAudioCue.RADIO_DISPATCH,
                )
            )
        }

        if (!canDisplayNow || cooldownSec > 0f || pendingQueue.isEmpty()) return null
        val next = pendingQueue.removeFirst()
        cooldownSec = (next.durationSec + 0.55f).coerceAtLeast(1.8f)
        return next
    }

    private fun enqueueOnce(cue: NarrativeCue) {
        if (firedIds.add(cue.id)) {
            pendingQueue.addLast(cue)
        }
    }

    fun hasFired(id: String): Boolean = firedIds.contains(id)

    companion object {
        /** Returns a 1-line noir forensic clue caption when inspecting/bagging any episode's evidence item. */
        fun forensicClueCaption(propId: String): String? = when (propId) {
            "knife" -> "线索·沾血主厨刀：刃口有格斗崩口，刀柄指纹已被匆忙擦拭"
            "phone" -> "线索·碎屏加密机：11条「黑镜」未接暗网信号，最后基站锁定 404 公寓"
            "ledger" -> "线索·地下黑账本：烫金封皮浸透血渍，夹着今夜走私货单"
            "casings" -> "线索·9毫米弹壳：三枚近距离击发空壳，疑似消音手枪留痕"
            "saw" -> "线索·工业冻肉锯：不锈钢锯齿沾满凝固血块，冷库凶器实锤"
            "radio" -> "线索·加密对讲机：停留在 7 号码头暗线频段，残留最后求救杂音"
            "revolver" -> "线索·镀金左轮：帮派二把手贴身配枪，弹巢已打空五发"
            "hdd" -> "线索·监控硬盘盒：录下了云顶会所走廊与扑克室全部枪战画面"
            else -> null
        }
    }
}
