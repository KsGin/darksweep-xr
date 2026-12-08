package com.pico.crimescenecleaner.state

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RushContractGeneratorTest {

    @Test
    fun dailyContractIsDeterministicForSameDayAndChangesAcrossDays() {
        val day1a = RushContractGenerator.generateDaily(20420L)
        val day1b = RushContractGenerator.generateDaily(20420L)
        val day2 = RushContractGenerator.generateDaily(20421L)

        assertEquals(day1a, day1b)
        assertTrue(day1a.isDaily)
        assertTrue(day1a.contractCode.startsWith("DAILY-"))
        assertNotEquals(day1a.seed, day2.seed)
        assertTrue(day1a.bonusSplatterUvs.size in 3..4)
    }

    @Test
    fun modifiersCorrectlyTransformEpisodeTimeFoamAndPayouts() {
        val ep1 = EpisodeCatalog.EPISODE_1_BAD_CALL

        val blitz = RushContractGenerator.generateRandom(101L, listOf(ep1.id), forcedModifier = RushModifier.BLITZ_SIREN)
        val blitzSpec = blitz.applyToEpisodeSpec(ep1)
        assertEquals((ep1.timeLimitSeconds * 0.75f).toInt(), blitzSpec.timeLimitSeconds)
        assertEquals((ep1.basePayUsd * 1.50f).toInt(), blitzSpec.basePayUsd)

        val cryo = RushContractGenerator.generateRandom(202L, listOf(ep1.id), forcedModifier = RushModifier.CRYO_CLOTS)
        val cryoSpec = cryo.applyToEpisodeSpec(ep1)
        assertTrue("CRYO_CLOTS must unlock Bio-Foam Gun even on Episode 1", cryoSpec.foamGunUnlocked)
        assertTrue("CRYO_CLOTS must enable stubborn clots", cryoSpec.hasStubbornClots)

        val blackout = RushContractGenerator.generateRandom(303L, listOf(ep1.id), forcedModifier = RushModifier.BLACKOUT_UV)
        assertTrue(blackout.modifier.iblDimDelta < -1.0f)
        assertEquals(1.60f, blackout.modifier.creditMultiplier, 1e-4f)
    }

    @Test
    fun clearingRushContractAwardsMultipliedCreditsAndIncrementsRushCount() {
        val ep1 = EpisodeCatalog.EPISODE_1_BAD_CALL
        val rush = RushContractGenerator.generateRandom(404L, listOf(ep1.id), forcedModifier = RushModifier.BLACKOUT_UV)
        val rushSpec = rush.applyToEpisodeSpec(ep1)
        val snap = GameStateSnapshot.forEpisodeIntro(rushSpec).copy(
            missionPhase = MissionPhase.COMPLETED_PASS,
            missionCompleted = true,
            shiftGrade = ShiftGrade.S,
            remainingSeconds = 110,
            mechanismCompleted = true,
        )
        val payout = InspectionEngine.computePayoutBreakdown(snap, rushSpec)
        val prof = CareerProfile()
        val normalUpd = prof.recordShiftPass(ep1.id, ShiftGrade.S, 180, 99, payout, isRushContract = false, bonusMultiplier = 1f)
        val rushUpd = prof.recordShiftPass(ep1.id, ShiftGrade.S, 180, 99, payout, isRushContract = true, bonusMultiplier = rush.modifier.creditMultiplier)

        assertTrue("Rush contract must grant significantly higher Black-Market Credits", rushUpd.creditsEarnedUsd > normalUpd.creditsEarnedUsd)
        assertEquals(1, rushUpd.updatedProfile.rushClears)
        assertEquals(0, normalUpd.updatedProfile.rushClears)
    }
}
