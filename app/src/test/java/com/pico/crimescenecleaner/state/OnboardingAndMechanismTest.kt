package com.pico.crimescenecleaner.state

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingAndMechanismTest {

    @Test
    fun onboardingAdvancesCleanlyThroughAllSixStepsOnEpisode1() {
        val ep1 = EpisodeCatalog.EPISODE_1_BAD_CALL
        val base = GameStateSnapshot.forEpisodeIntro(ep1, profile = CareerProfile(onboardingCompleted = false))
            .copy(missionPhase = MissionPhase.ACTIVE)

        assertTrue(base.onboardingEnabled)
        assertEquals(OnboardingStep.USE_UV_SCAN, base.onboardingStep)

        val s1 = OnboardingGuide.evaluateStep(true, OnboardingStep.USE_UV_SCAN, base, false, false, false)
        assertEquals(OnboardingStep.USE_UV_SCAN, s1)

        val s2 = OnboardingGuide.evaluateStep(true, s1, base, usedUvOnce = true, washedBloodOnce = false, vackedBloodOnce = false)
        assertEquals(OnboardingStep.WASH_BLOOD, s2)

        val s3 = OnboardingGuide.evaluateStep(true, s2, base, usedUvOnce = true, washedBloodOnce = true, vackedBloodOnce = false)
        assertEquals(OnboardingStep.VAC_DRY, s3)

        val s4 = OnboardingGuide.evaluateStep(true, s3, base, usedUvOnce = true, washedBloodOnce = true, vackedBloodOnce = true)
        assertEquals(OnboardingStep.PICK_EVIDENCE, s4)

        val s5 = OnboardingGuide.evaluateStep(true, s4, base.copy(evidenceCollected = 1), true, true, true)
        assertEquals(OnboardingStep.EXTRACT_BODY, s5)

        val s6 = OnboardingGuide.evaluateStep(true, s5, base.copy(bodiesExtracted = ep1.bodyCount), true, true, true)
        assertEquals(OnboardingStep.TRIGGER_EXIT, s6)

        val done = OnboardingGuide.evaluateStep(
            enabled = true,
            currentStep = s6,
            state = base.copy(missionPhase = MissionPhase.DRONE_INSPECTION, missionCompleted = false),
            usedUvOnce = true,
            washedBloodOnce = true,
            vackedBloodOnce = true,
        )
        assertEquals(OnboardingStep.COMPLETED, done)
    }

    @Test
    fun onboardingDisabledOrNonEpisode1ImmediatelyCompletes() {
        val ep2 = EpisodeCatalog.EPISODE_2_DOCK_COLD_STORAGE
        val ep2State = GameStateSnapshot.forEpisodeIntro(ep2, profile = CareerProfile(onboardingCompleted = false))
            .copy(missionPhase = MissionPhase.ACTIVE)
        assertEquals(
            OnboardingStep.COMPLETED,
            OnboardingGuide.evaluateStep(true, OnboardingStep.USE_UV_SCAN, ep2State, false, false, false),
        )
        assertEquals(
            OnboardingStep.COMPLETED,
            OnboardingGuide.evaluateStep(false, OnboardingStep.USE_UV_SCAN, ep2State, false, false, false),
        )
    }

    @Test
    fun mechanismCompletionAddsExactEpisodeBonusToPayout() {
        for (spec in EpisodeCatalog.allEpisodes) {
            assertTrue("Mechanism bonus should be > 0 for ${spec.id}", spec.mechanismBonusUsd > 0)
            val snapBase = GameStateSnapshot.forEpisodeIntro(spec).copy(
                missionPhase = MissionPhase.COMPLETED_PASS,
                missionCompleted = true,
                shiftGrade = ShiftGrade.S,
                remainingSeconds = 120,
                mechanismCompleted = false,
            )
            val withoutMech = InspectionEngine.computePayoutBreakdown(snapBase, spec)
            val withMech = InspectionEngine.computePayoutBreakdown(snapBase.copy(mechanismCompleted = true), spec)
            assertEquals(spec.mechanismBonusUsd, withMech.gradeBonusUsd - withoutMech.gradeBonusUsd)
            assertEquals(spec.mechanismBonusUsd, withMech.totalEarnedUsd - withoutMech.totalEarnedUsd)
        }
    }
}
