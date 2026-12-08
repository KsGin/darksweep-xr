package com.pico.crimescenecleaner.state

import kotlin.math.abs
import kotlin.random.Random

/** High-stakes challenge modifiers for Endless Random Rush & Daily Contract Mode. */
enum class RushModifier(
    val id: String,
    val badge: String,
    val title: String,
    val description: String,
    val timeMultiplier: Float,
    val creditMultiplier: Float,
    val forceStubbornClots: Boolean,
    val iblDimDelta: Float,
) {
    BLITZ_SIREN(
        id = "blitz_siren",
        badge = "⚡ 极速警情",
        title = "极速警情 · 限时压缩 25%",
        description = "巡逻车提前封锁！限时缩减 25%，通关黑市改装金 1.5×！",
        timeMultiplier = 0.75f,
        creditMultiplier = 1.50f,
        forceStubbornClots = false,
        iblDimDelta = 0f,
    ),
    CRYO_CLOTS(
        id = "cryo_clots",
        badge = "🧊 极寒凝血",
        title = "极寒凝血 · 全场追加顽固血块",
        description = "现场血泊大幅凝结！强制解锁泡沫枪应对额外凝血块，黑市金 1.4×！",
        timeMultiplier = 0.92f,
        creditMultiplier = 1.40f,
        forceStubbornClots = true,
        iblDimDelta = -0.35f,
    ),
    BLACKOUT_UV(
        id = "blackout_uv",
        badge = "🕶 暗夜断电",
        title = "暗夜断电 · 紫外潜行夜战",
        description = "全屋停电昏暗！主打战术手电与紫外感应排查，黑市金 1.6×！",
        timeMultiplier = 0.90f,
        creditMultiplier = 1.60f,
        forceStubbornClots = false,
        iblDimDelta = -1.30f,
    ),
}

data class RushContract(
    val seed: Long,
    val contractCode: String,
    val baseEpisodeId: String,
    val modifier: RushModifier,
    val isDaily: Boolean,
    /** Normalized [0.18..0.82] (u, v) extra splatter positions stamped inside floor surfaces. */
    val bonusSplatterUvs: List<Pair<Float, Float>>,
) {
    val badgeText: String
        get() = "${if (isDaily) "📅 每日悬赏" else "⚡ 随机急单"} · ${modifier.badge} (${modifier.creditMultiplier}×)"

    /** Returns an EpisodeSpec customized with this rush contract's time limit, stubborn clots & pay multiplier. */
    fun applyToEpisodeSpec(base: EpisodeSpec): EpisodeSpec {
        val scaledTime = (base.timeLimitSeconds * modifier.timeMultiplier).toInt().coerceAtLeast(150)
        val scaledBasePay = (base.basePayUsd * modifier.creditMultiplier).toInt()
        val scaledMechBonus = (base.mechanismBonusUsd * modifier.creditMultiplier).toInt()
        val rushTitle = "${if (isDaily) "每日悬赏" else "随机急单"} · ${base.title.substringAfter("·").trim().ifEmpty { base.title }}"
        return base.copy(
            caseNumber = contractCode,
            title = rushTitle,
            introHeadline = "「${modifier.title}」",
            introBackstory = "${modifier.description}\n原场地：${base.locationLabel}（额外追加 ${bonusSplatterUvs.size} 处突发喷溅血迹）",
            timeLimitSeconds = scaledTime,
            foamGunUnlocked = base.foamGunUnlocked || modifier.forceStubbornClots,
            hasStubbornClots = base.hasStubbornClots || modifier.forceStubbornClots,
            basePayUsd = scaledBasePay,
            mechanismBonusUsd = scaledMechBonus,
        )
    }
}

object RushContractGenerator {
    fun generateDaily(
        epochDay: Long,
        availableEpisodeIds: List<String> = EpisodeCatalog.allEpisodes.map { it.id },
    ): RushContract {
        val seed = epochDay * 7919L + 20261202L
        val code = "DAILY-${abs(epochDay % 10000L).toString().padStart(4, '0')}"
        return buildFromSeed(seed = seed, code = code, isDaily = true, availableEpisodeIds = availableEpisodeIds)
    }

    fun generateRandom(
        seed: Long,
        availableEpisodeIds: List<String> = EpisodeCatalog.allEpisodes.map { it.id },
        forcedModifier: RushModifier? = null,
    ): RushContract {
        val tag = abs(seed % 9000L + 1000L)
        val code = "RUSH-$tag"
        return buildFromSeed(
            seed = seed,
            code = code,
            isDaily = false,
            availableEpisodeIds = availableEpisodeIds,
            forcedModifier = forcedModifier,
        )
    }

    private fun buildFromSeed(
        seed: Long,
        code: String,
        isDaily: Boolean,
        availableEpisodeIds: List<String>,
        forcedModifier: RushModifier? = null,
    ): RushContract {
        val safeIds = availableEpisodeIds.ifEmpty { listOf(EpisodeCatalog.defaultEpisode.id) }
        val rng = Random(seed)
        val epId = safeIds[rng.nextInt(safeIds.size)]
        val modifiers = RushModifier.entries
        val mod = forcedModifier ?: modifiers[rng.nextInt(modifiers.size)]
        val extraCount = if (mod.forceStubbornClots) 4 else 3
        val uvs = List(extraCount) {
            val u = 0.22f + rng.nextFloat() * 0.56f
            val v = 0.22f + rng.nextFloat() * 0.56f
            u to v
        }
        return RushContract(
            seed = seed,
            contractCode = code,
            baseEpisodeId = epId,
            modifier = mod,
            isDaily = isDaily,
            bonusSplatterUvs = uvs,
        )
    }
}
