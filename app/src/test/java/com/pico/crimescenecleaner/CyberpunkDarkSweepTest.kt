package com.pico.crimescenecleaner

import com.pico.crimescenecleaner.cleaning.BloodMaskTile
import com.pico.crimescenecleaner.state.CampaignEnding
import com.pico.crimescenecleaner.state.CareerProfile
import com.pico.crimescenecleaner.state.CyberUpgrade
import com.pico.crimescenecleaner.state.EpisodeCatalog
import com.pico.crimescenecleaner.state.GameStateSnapshot
import com.pico.crimescenecleaner.state.InspectionEngine
import com.pico.crimescenecleaner.state.MissionPhase
import com.pico.crimescenecleaner.state.PressureTier
import com.pico.crimescenecleaner.state.ShiftGrade
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM unit tests verifying DarkSweep XR De-IP compliance and all 4 Cyberpunk differentiation systems:
 * 1. De-IP narrative/catalog cleanliness
 * 2. Cyber-Optic Ping state & readiness flags
 * 3. Netrunner Counter-Hack (+45s countdown spoof + S-rank digital wipe gate)
 * 4. Overcharge Plasma Flash-Purge (radial blood/wash/stubborn evaporation + Overcharge Capacitor upgrade)
 * 5. Risk/Reward Corporate Data Shards payout & Cyberware Deck funding
 */
class CyberpunkDarkSweepTest {

    @Test
    fun allEpisodesAndEndingsAreCompletelyDeIpCleaned() {
        val forbidden = listOf("大吉姆", "女儿", "手术", "致命来电", "Kovalsky", "Big Jim", "Bad Call")
        for (ep in EpisodeCatalog.allEpisodes) {
            val corpus = listOf(
                ep.id, ep.title, ep.clientName, ep.introHeadline,
                ep.introBackstory, ep.nextEpisodeTitle, ep.nextEpisodeHook,
            ).joinToString(" ")
            for (word in forbidden) {
                assertFalse("Found forbidden IP token '$word' in ${ep.id}", corpus.contains(word, ignoreCase = true))
            }
            assertEquals(45, ep.mechanismTimeBonusSec)
            assertEquals(2, ep.dataShardCount)
            assertEquals(800, ep.dataShardValueCr)
        }
        for (ending in CampaignEnding.entries) {
            val corpus = "${ending.title} ${ending.epilogue}"
            for (word in forbidden) {
                assertFalse("Found forbidden IP token '$word' in ${ending.name}", corpus.contains(word, ignoreCase = true))
            }
        }
        assertEquals("ep1_neon_loft", EpisodeCatalog.EPISODE_1_NEON_LOFT.id)
        assertEquals(EpisodeCatalog.EPISODE_1_NEON_LOFT.id, EpisodeCatalog.byId("ep1_bad_call").id)
    }

    @Test
    fun netrunnerCounterHackExtendsCountdownBy45sAndEscapesCriticalTier() {
        val ep1 = EpisodeCatalog.EPISODE_1_NEON_LOFT
        val critical = GameStateSnapshot.forEpisodeIntro(ep1).copy(
            missionPhase = MissionPhase.ACTIVE,
            timedModeEnabled = true,
            remainingSeconds = 12,
            pressureTier = PressureTier.CRITICAL_15S,
            mechanismCompleted = false,
        )
        val hacked = InspectionEngine.applyCounterHack(critical, ep1)
        assertTrue(hacked.mechanismCompleted)
        assertEquals(45, hacked.counterHackTimeAddedSec)
        assertEquals(57, hacked.remainingSeconds)
        assertEquals(PressureTier.WARNING_90S, hacked.pressureTier)

        // Idempotent if called twice
        val hackedTwice = InspectionEngine.applyCounterHack(hacked, ep1)
        assertEquals(57, hackedTwice.remainingSeconds)
    }

    @Test
    fun overchargeFlashPurgeVaporizesBloodWashWaterAndStubbornClotsInRadius() {
        val tile = BloodMaskTile("cyber_tile", 128, 128, isFloor = true)
        tile.stampDisc(0.5f, 0.5f, 0.25f)
        tile.stampStubbornClot(0.5f, 0.5f, 0.18f)
        assertTrue(tile.totalAlphaWeight > 0L)
        assertTrue(tile.totalStubbornWeight > 0L)

        val vaporized = tile.flashPurgeAt(0.5f, 0.5f, 0.35f)
        assertTrue("Expected significant plasma vaporization, got $vaporized", vaporized > 10000)
        assertEquals(0L, tile.totalAlphaWeight)
        assertEquals(0L, tile.totalStubbornWeight)
        assertEquals(0L, tile.totalWashWaterWeight)
    }

    @Test
    fun dataShardsAndOverchargeCapacitorIntegrateWithCyberwareDeck() {
        val ep1 = EpisodeCatalog.EPISODE_1_NEON_LOFT
        val passedWithShards = GameStateSnapshot.forEpisodeIntro(ep1).copy(
            missionPhase = MissionPhase.COMPLETED_PASS,
            missionCompleted = true,
            shiftGrade = ShiftGrade.S,
            remainingSeconds = 120,
            mechanismCompleted = true,
            dataShardsCollected = 2,
            dataShardBonusCr = 1600,
        )
        val payout = InspectionEngine.computePayoutBreakdown(passedWithShards, ep1)
        assertEquals(1600, payout.dataShardBonusUsd)
        assertEquals(payout.basePayUsd + payout.gradeBonusUsd + payout.speedBonusUsd + 1600, payout.totalEarnedUsd)

        val startProfile = CareerProfile(blackMarketCreditsUsd = 0)
        val res = startProfile.recordShiftPass(ep1.id, ShiftGrade.S, 180, 100, payout)
        assertTrue(res.updatedProfile.canAfford(CyberUpgrade.OVERCHARGE_CAPACITOR))
        val upgraded = res.updatedProfile.purchaseUpgrade(CyberUpgrade.OVERCHARGE_CAPACITOR)
        assertNotNull(upgraded)
        val mods = upgraded!!.computeModifiers()
        assertEquals(1.45f, mods.overchargeChargeMult, 0.001f)
        assertEquals(3.2f, mods.overchargeRadiusM, 0.001f)
    }

    @Test
    fun opticPingAndOverchargeReadinessFlagsTrackStateCleanly() {
        val idle = GameStateSnapshot()
        assertFalse(idle.isOpticPingActive)
        assertTrue(idle.isOpticPingReady)
        assertFalse(idle.isOverchargeReady)

        val activePing = idle.copy(opticPingRemainingSec = 2.5f, opticPingCooldownSec = 5.0f, overchargeProgress = 1.0f)
        assertTrue(activePing.isOpticPingActive)
        assertFalse(activePing.isOpticPingReady)
        assertTrue(activePing.isOverchargeReady)
    }
}
