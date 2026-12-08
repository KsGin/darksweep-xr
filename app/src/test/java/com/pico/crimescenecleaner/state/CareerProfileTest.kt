package com.pico.crimescenecleaner.state

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CareerProfileTest {

    @Test
    fun purchaseUpgradeDeductsCreditsAndActivatesModifiers() {
        val start = CareerProfile(blackMarketCreditsUsd = 1500)
        assertTrue(start.canAfford(CyberUpgrade.FOAM_WIDE_NOZZLE))
        assertFalse(start.canAfford(CyberUpgrade.GRAV_MAGNET_SWEEP))

        val afterBuy = start.purchaseUpgrade(CyberUpgrade.FOAM_WIDE_NOZZLE)
        assertNotNull(afterBuy)
        assertEquals(300, afterBuy!!.blackMarketCreditsUsd)
        assertTrue(CyberUpgrade.FOAM_WIDE_NOZZLE in afterBuy.ownedUpgrades)
        assertNull(afterBuy.purchaseUpgrade(CyberUpgrade.FOAM_WIDE_NOZZLE)) // cannot double-buy

        val mods = afterBuy.computeModifiers()
        assertEquals(1.45f, mods.foamRadiusMult, 1e-4f)
        assertEquals(1.50f, mods.foamStrengthMult, 1e-4f)
        assertEquals(1.0f, mods.washerRadiusMult, 1e-4f)
    }

    @Test
    fun serializeRoundTripPreservesCreditsUpgradesRecordsAndFlags() {
        val original = CareerProfile(
            blackMarketCreditsUsd = 4820,
            surgerySavingsUsd = 18500,
            ownedUpgrades = setOf(CyberUpgrade.WASHER_TURBO_JET, CyberUpgrade.TACTICAL_BOOT_COVERS),
            records = mapOf(
                EpisodeCatalog.EPISODE_1_BAD_CALL.id to EpisodeRecord(ShiftGrade.S, 142, 3, 100),
                EpisodeCatalog.EPISODE_2_DOCK_COLD_STORAGE.id to EpisodeRecord(ShiftGrade.A, 285, 1, 91),
            ),
            onboardingCompleted = true,
            rushClears = 2,
        )
        val blob = CareerProfile.serialize(original)
        val restored = CareerProfile.deserialize(blob)
        assertEquals(original, restored)
    }

    @Test
    fun multiEndingEvaluatesPerfectCleanSlateWhenAllMainEpisodesAreSAndGoalMet() {
        var profile = CareerProfile(blackMarketCreditsUsd = 1500, surgerySavingsUsd = 6200)
        EpisodeCatalog.allEpisodes.forEachIndexed { idx, ep ->
            val payout = ShiftPayoutBreakdown(
                basePayUsd = ep.basePayUsd,
                gradeBonusUsd = 2000,
                speedBonusUsd = 900,
                totalEarnedUsd = ep.basePayUsd + 2900,
                priorSavingsUsd = profile.surgerySavingsUsd,
                newSavingsUsd = profile.surgerySavingsUsd + ep.basePayUsd + 2900,
                surgeryGoalUsd = 18000,
            )
            val upd = profile.recordShiftPass(
                episodeId = ep.id,
                grade = ShiftGrade.S,
                elapsedSec = 120 + idx * 40,
                overallPercent = 100,
                payout = payout,
            )
            assertTrue(upd.isNewBestTime)
            assertTrue(upd.isNewBestGrade)
            assertTrue(upd.creditsEarnedUsd > 2500)
            profile = upd.updatedProfile
        }
        assertEquals(CampaignEnding.PERFECT_CLEAN_SLATE, profile.evaluateCampaignEnding())
        assertEquals("最佳 S · 02:00", profile.formatEpisodeBadge(EpisodeCatalog.EPISODE_1_BAD_CALL.id))
    }

    @Test
    fun allFiveUpgradesActivateExpectedGameplayModifiers() {
        val maxed = CareerProfile(ownedUpgrades = CyberUpgrade.entries.toSet())
        val mods = maxed.computeModifiers()
        assertTrue(mods.foamRadiusMult > 1.4f)
        assertTrue(mods.washerRangeBonusM >= 0.85f)
        assertTrue(mods.vacDirtBuildMult <= 0.55f)
        assertTrue(mods.gravMagnetRadiusM >= 1.2f)
        assertTrue(mods.preventBloodyBoots)
    }
}
