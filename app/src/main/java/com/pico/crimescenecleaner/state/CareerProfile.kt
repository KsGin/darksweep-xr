package com.pico.crimescenecleaner.state

import android.content.Context
import android.content.SharedPreferences

/**
 * Purchasable Cyberware Deck upgrades funded by mission bonuses & Data Shards (without touching the freedom buyout fund).
 */
enum class CyberUpgrade(
    val id: String,
    val title: String,
    val shortTitle: String,
    val costUsd: Int,
    val effectDesc: String,
    val icon: String,
) {
    FOAM_WIDE_NOZZLE(
        id = "foam_wide_nozzle",
        title = "广角生物泡沫喷头",
        shortTitle = "广角泡沫",
        costUsd = 1200,
        effectDesc = "泡沫溶血半径 +45% · 顽固凝血块溶解提速 50%",
        icon = "🧪",
    ),
    WASHER_TURBO_JET(
        id = "washer_turbo_jet",
        title = "超压脉冲水枪套件",
        shortTitle = "超压水枪",
        costUsd = 1500,
        effectDesc = "水柱冲刷半径 +38% · 有效射程 +0.9m",
        icon = "💦",
    ),
    VAC_TURBO_TANK(
        id = "vac_turbo_tank",
        title = "Cyber Vac-X9 扩容涡轮",
        shortTitle = "双倍吸污",
        costUsd = 1400,
        effectDesc = "吸污仓容量翻倍 · 吸干速率 +45%",
        icon = "🌀",
    ),
    GRAV_MAGNET_SWEEP(
        id = "grav_magnet_sweep",
        title = "反重力范围磁吸模块",
        shortTitle = "磁吸群收",
        costUsd = 1600,
        effectDesc = "收取垃圾时自动磁吸半径 1.25m 内散落垃圾",
        icon = "🧲",
    ),
    TACTICAL_BOOT_COVERS(
        id = "tactical_boot_covers",
        title = "防血迹纳米战术鞋套",
        shortTitle = "无痕鞋套",
        costUsd = 1000,
        effectDesc = "踩过湿润血泊零二次血脚印，全场无痕移动",
        icon = "🥾",
    ),
    OVERCHARGE_CAPACITOR(
        id = "overcharge_capacitor",
        title = "等离子过载电容核心",
        shortTitle = "过载电容",
        costUsd = 1500,
        effectDesc = "过载充能提速 +45% · 等离子闪蒸脉冲半径扩大至 3.2m",
        icon = "⚡",
    );

    companion object {
        fun byId(id: String): CyberUpgrade? = entries.firstOrNull { it.id == id }
    }
}

/** Runtime multipliers derived cleanly from [CareerProfile.ownedUpgrades]. */
data class ToolUpgradeModifiers(
    val foamRadiusMult: Float = 1f,
    val foamStrengthMult: Float = 1f,
    val washerRadiusMult: Float = 1f,
    val washerStrengthMult: Float = 1f,
    val washerRangeBonusM: Float = 0f,
    val vacRadiusMult: Float = 1f,
    val vacStrengthMult: Float = 1f,
    val vacDirtBuildMult: Float = 1f,
    val gravMagnetRadiusM: Float = 0f,
    val preventBloodyBoots: Boolean = false,
    val overchargeChargeMult: Float = 1f,
    val overchargeRadiusM: Float = 2.4f,
)

/** Per-episode persisted personal bests for speedruns and S-rank chasing. */
data class EpisodeRecord(
    val bestGrade: ShiftGrade? = null,
    val bestTimeSec: Int? = null,
    val clears: Int = 0,
    val bestOverallPercent: Int = 0,
) {
    fun gradeRank(): Int = when (bestGrade) {
        ShiftGrade.S -> 4
        ShiftGrade.A -> 3
        ShiftGrade.B -> 2
        ShiftGrade.C -> 1
        else -> 0
    }
}

/** Multi-ending campaign resolution shown upon finale completion or meeting the 18,000 CR buyout goal. */
enum class CampaignEnding(
    val title: String,
    val badge: String,
    val epilogue: String,
) {
    PERFECT_CLEAN_SLATE(
        title = "幽灵零痕 · 传奇清道夫",
        badge = "★ 传奇真结局",
        epilogue = "全主线物理+数据双零痕 S 级通关，18,000 CR 义体违约债全额买断！NCPD 与暗网档案里查无此人，你彻底挣脱巨企枷锁重获自由。",
    ),
    SURGERY_SAVED(
        title = "违约债清零 · 身份洗白",
        badge = "✓ 圆满结局",
        epilogue = "18,000 CR 义体买断金全额到账！你烧毁了暗网加密芯片，在黎明霓虹雨中彻底抹除过往身份。",
    ),
    ON_THE_RUN(
        title = "风声吃紧 · 暗影潜伏",
        badge = "⚠ 隐秘结局",
        epilogue = "虽已脱离现场，但残留痕迹较多且买断金仍有缺口。可前往【义体工坊】强化装备并回收加密芯片，争取全 S 评级。",
    ),
}

/** Result of recording a completed shift into [CareerProfile]. */
data class ShiftRecordUpdate(
    val updatedProfile: CareerProfile,
    val creditsEarnedUsd: Int,
    val isNewBestTime: Boolean,
    val isNewBestGrade: Boolean,
    val unlockedEnding: CampaignEnding?,
)

/**
 * Pure-Kotlin persistent career progression model (100% JVM unit-testable).
 */
data class CareerProfile(
    val blackMarketCreditsUsd: Int = INITIAL_CREDITS_USD,
    val surgerySavingsUsd: Int = EpisodeCatalog.defaultEpisode.priorSavingsUsd,
    val ownedUpgrades: Set<CyberUpgrade> = emptySet(),
    val records: Map<String, EpisodeRecord> = emptyMap(),
    val onboardingCompleted: Boolean = false,
    val rushClears: Int = 0,
) {
    fun computeModifiers(): ToolUpgradeModifiers = ToolUpgradeModifiers(
        foamRadiusMult = if (CyberUpgrade.FOAM_WIDE_NOZZLE in ownedUpgrades) 1.45f else 1f,
        foamStrengthMult = if (CyberUpgrade.FOAM_WIDE_NOZZLE in ownedUpgrades) 1.50f else 1f,
        washerRadiusMult = if (CyberUpgrade.WASHER_TURBO_JET in ownedUpgrades) 1.38f else 1f,
        washerStrengthMult = if (CyberUpgrade.WASHER_TURBO_JET in ownedUpgrades) 1.30f else 1f,
        washerRangeBonusM = if (CyberUpgrade.WASHER_TURBO_JET in ownedUpgrades) 0.90f else 0f,
        vacRadiusMult = if (CyberUpgrade.VAC_TURBO_TANK in ownedUpgrades) 1.25f else 1f,
        vacStrengthMult = if (CyberUpgrade.VAC_TURBO_TANK in ownedUpgrades) 1.45f else 1f,
        vacDirtBuildMult = if (CyberUpgrade.VAC_TURBO_TANK in ownedUpgrades) 0.50f else 1f,
        gravMagnetRadiusM = if (CyberUpgrade.GRAV_MAGNET_SWEEP in ownedUpgrades) 1.25f else 0f,
        preventBloodyBoots = CyberUpgrade.TACTICAL_BOOT_COVERS in ownedUpgrades,
        overchargeChargeMult = if (CyberUpgrade.OVERCHARGE_CAPACITOR in ownedUpgrades) 1.45f else 1f,
        overchargeRadiusM = if (CyberUpgrade.OVERCHARGE_CAPACITOR in ownedUpgrades) 3.2f else 2.4f,
    )

    fun canAfford(upgrade: CyberUpgrade): Boolean =
        upgrade !in ownedUpgrades && blackMarketCreditsUsd >= upgrade.costUsd

    fun purchaseUpgrade(upgrade: CyberUpgrade): CareerProfile? {
        if (!canAfford(upgrade)) return null
        return copy(
            blackMarketCreditsUsd = blackMarketCreditsUsd - upgrade.costUsd,
            ownedUpgrades = ownedUpgrades + upgrade,
        )
    }

    fun recordShiftPass(
        episodeId: String,
        grade: ShiftGrade,
        elapsedSec: Int,
        overallPercent: Int,
        payout: ShiftPayoutBreakdown,
        isRushContract: Boolean = false,
        bonusMultiplier: Float = 1f,
    ): ShiftRecordUpdate {
        val prev = records[episodeId] ?: EpisodeRecord()
        val newRank = gradeRankOf(grade)
        val isNewBestGrade = newRank > prev.gradeRank()
        val bestGrade = if (isNewBestGrade) grade else prev.bestGrade
        val safeElapsed = elapsedSec.coerceAtLeast(1)
        val isNewBestTime = prev.bestTimeSec == null || safeElapsed < prev.bestTimeSec
        val bestTime = if (isNewBestTime) safeElapsed else prev.bestTimeSec

        val nextRec = EpisodeRecord(
            bestGrade = bestGrade,
            bestTimeSec = bestTime,
            clears = prev.clears + 1,
            bestOverallPercent = maxOf(prev.bestOverallPercent, overallPercent.coerceIn(0, 100)),
        )
        // Earn 100% of grade/speed/shard bonuses + 35% of base contract pay as spendable Cyberware Deck CR
        val rawCredits = payout.gradeBonusUsd + payout.speedBonusUsd + payout.dataShardBonusUsd + (payout.basePayUsd * 0.35f).toInt()
        val creditsEarned = (rawCredits * bonusMultiplier).toInt().coerceAtLeast(300)

        val nextRecords = records + (episodeId to nextRec)
        val nextSavings = maxOf(surgerySavingsUsd, payout.newSavingsUsd)
        val updated = copy(
            blackMarketCreditsUsd = (blackMarketCreditsUsd + creditsEarned).coerceAtMost(999_999),
            surgerySavingsUsd = nextSavings,
            records = nextRecords,
            onboardingCompleted = true,
            rushClears = if (isRushContract) rushClears + 1 else rushClears,
        )
        val finaleUnlocked = episodeId == EpisodeCatalog.allEpisodes.last().id || nextSavings >= SURGERY_GOAL_USD
        val ending = if (finaleUnlocked) updated.evaluateCampaignEnding() else null
        return ShiftRecordUpdate(
            updatedProfile = updated,
            creditsEarnedUsd = creditsEarned,
            isNewBestTime = isNewBestTime,
            isNewBestGrade = isNewBestGrade,
            unlockedEnding = ending,
        )
    }

    fun evaluateCampaignEnding(): CampaignEnding {
        val mainIds = EpisodeCatalog.allEpisodes.map { it.id }
        val allMainS = mainIds.all { records[it]?.bestGrade == ShiftGrade.S }
        return when {
            allMainS && surgerySavingsUsd >= SURGERY_GOAL_USD -> CampaignEnding.PERFECT_CLEAN_SLATE
            surgerySavingsUsd >= SURGERY_GOAL_USD -> CampaignEnding.SURGERY_SAVED
            else -> CampaignEnding.ON_THE_RUN
        }
    }

    fun formatEpisodeBadge(episodeId: String): String? {
        val rec = records[episodeId] ?: return null
        val g = rec.bestGrade?.letter ?: return null
        val t = rec.bestTimeSec?.let { InspectionEngine.formatCountdown(it) } ?: "--:--"
        return "最佳 $g · $t"
    }

    companion object {
        const val INITIAL_CREDITS_USD = 1500
        const val SURGERY_GOAL_USD = 18000

        private fun gradeRankOf(grade: ShiftGrade): Int = when (grade) {
            ShiftGrade.S -> 4
            ShiftGrade.A -> 3
            ShiftGrade.B -> 2
            ShiftGrade.C -> 1
            ShiftGrade.F -> 0
        }

        /** Deterministic text serialization for crash-proof SharedPreferences storage. */
        fun serialize(profile: CareerProfile): String {
            val upgStr = profile.ownedUpgrades.joinToString(",") { it.id }
            val recStr = profile.records.entries.joinToString(";") { (epId, r) ->
                val g = r.bestGrade?.name ?: ""
                val t = r.bestTimeSec?.toString() ?: ""
                "$epId=$g,$t,${r.clears},${r.bestOverallPercent}"
            }
            return listOf(
                "v=1",
                "credits=${profile.blackMarketCreditsUsd}",
                "savings=${profile.surgerySavingsUsd}",
                "upgrades=$upgStr",
                "records=$recStr",
                "onboard=${if (profile.onboardingCompleted) 1 else 0}",
                "rush=${profile.rushClears}",
            ).joinToString("|")
        }

        fun deserialize(raw: String?): CareerProfile {
            if (raw.isNullOrBlank()) return CareerProfile()
            val kv = raw.split("|").mapNotNull { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) null else part.substring(0, idx) to part.substring(idx + 1)
            }.toMap()
            val credits = kv["credits"]?.toIntOrNull() ?: INITIAL_CREDITS_USD
            val savings = kv["savings"]?.toIntOrNull() ?: EpisodeCatalog.defaultEpisode.priorSavingsUsd
            val upgrades = kv["upgrades"]
                ?.split(",")
                ?.mapNotNull { CyberUpgrade.byId(it.trim()) }
                ?.toSet()
                ?: emptySet()
            val records = mutableMapOf<String, EpisodeRecord>()
            kv["records"]?.split(";")?.forEach { entry ->
                val eq = entry.indexOf('=')
                if (eq > 0) {
                    val epId = entry.substring(0, eq).trim()
                    val fields = entry.substring(eq + 1).split(",")
                    val grade = fields.getOrNull(0)?.takeIf { it.isNotBlank() }?.let { g ->
                        runCatching { ShiftGrade.valueOf(g) }.getOrNull()
                    }
                    val bestSec = fields.getOrNull(1)?.toIntOrNull()
                    val clears = fields.getOrNull(2)?.toIntOrNull() ?: 0
                    val bestPct = fields.getOrNull(3)?.toIntOrNull() ?: 0
                    if (epId.isNotEmpty()) {
                        records[epId] = EpisodeRecord(grade, bestSec, clears, bestPct)
                    }
                }
            }
            val onboard = kv["onboard"] == "1"
            val rush = kv["rush"]?.toIntOrNull() ?: 0
            return CareerProfile(
                blackMarketCreditsUsd = credits.coerceAtLeast(0),
                surgerySavingsUsd = savings.coerceAtLeast(EpisodeCatalog.defaultEpisode.priorSavingsUsd),
                ownedUpgrades = upgrades,
                records = records,
                onboardingCompleted = onboard,
                rushClears = rush.coerceAtLeast(0),
            )
        }
    }
}

/** SharedPreferences-backed persistent storage for [CareerProfile]. */
class CareerProfileRepository(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): CareerProfile =
        runCatching { CareerProfile.deserialize(prefs.getString(KEY_PROFILE, null)) }
            .getOrDefault(CareerProfile())

    fun save(profile: CareerProfile) {
        runCatching {
            prefs.edit().putString(KEY_PROFILE, CareerProfile.serialize(profile)).apply()
        }
    }

    companion object {
        private const val PREFS_NAME = "crime_scene_cleaner_career_v1"
        private const val KEY_PROFILE = "profile_blob"
    }
}
