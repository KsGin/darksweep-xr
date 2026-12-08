package com.pico.crimescenecleaner

import com.pico.crimescenecleaner.core.Vec3f
import com.pico.crimescenecleaner.effects.DroneBeamColor
import com.pico.crimescenecleaner.effects.PoliceDroneDirector
import com.pico.crimescenecleaner.state.DroneCheckZone
import com.pico.crimescenecleaner.state.EpisodeCatalog
import com.pico.crimescenecleaner.state.GameStateSnapshot
import com.pico.crimescenecleaner.state.InspectionEngine
import com.pico.crimescenecleaner.state.InspectionFailReason
import com.pico.crimescenecleaner.state.MissionPhase
import com.pico.crimescenecleaner.state.NarrativeDirector
import com.pico.crimescenecleaner.state.PressureTier
import com.pico.crimescenecleaner.state.ShiftGrade
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 13 JVM unit test suite verifying multi-episode specs, countdown pressure tiers,
 * Police Recon Drone hard-redline / soft-grade inspection verdicts, timeout BUSTED handling,
 * and full PoliceDroneDirector flight choreography.
 */
class EpisodeInspectionTest {

    private val ep1 = EpisodeCatalog.EPISODE_1_BAD_CALL

    @Test
    fun countdownPressureTiersEscalateAndRespectPracticeMode() {
        assertEquals(PressureTier.CALM, InspectionEngine.evaluatePressureTier(360, true, ep1))
        assertEquals(PressureTier.WARNING_90S, InspectionEngine.evaluatePressureTier(90, true, ep1))
        assertEquals(PressureTier.SIREN_45S, InspectionEngine.evaluatePressureTier(45, true, ep1))
        assertEquals(PressureTier.CRITICAL_15S, InspectionEngine.evaluatePressureTier(15, true, ep1))
        assertEquals(PressureTier.EXPIRED, InspectionEngine.evaluatePressureTier(0, true, ep1))
        // Untimed practice mode MUST stay CALM even if remainingSeconds hits 0
        assertEquals(PressureTier.CALM, InspectionEngine.evaluatePressureTier(0, false, ep1))
        assertEquals("06:00", InspectionEngine.formatCountdown(360))
        assertEquals("00:09", InspectionEngine.formatCountdown(9))
    }

    @Test
    fun droneInspectionCatchesHardRedlinesInPriorityOrder() {
        // 1. Unextracted body fails immediately even if blood is 100% and evidence is 4/4
        val bodyMissed = GameStateSnapshot(
            bloodCleanedPercent = 100,
            evidenceCollected = 4,
            bodyExtracted = false,
            trashCollected = 6,
            furnitureRestored = 4,
        )
        val vBody = InspectionEngine.evaluateInspection(bodyMissed, ep1, unextractedBodyPos = Vec3f(-0.36f, 0f, -1.08f))
        assertFalse(vBody.passed)
        assertEquals(InspectionFailReason.BODY_FOUND, vBody.failReason)
        assertEquals(ShiftGrade.F, vBody.grade)
        assertEquals(DroneCheckZone.LIVING_BLOOD, vBody.failWaypointZone)

        // 2. Missed evidence fails at EVIDENCE_SWEEP with exact evidence label
        val evidMissed = bodyMissed.copy(bodyExtracted = true, evidenceCollected = 3)
        val vEvid = InspectionEngine.evaluateInspection(evidMissed, ep1, missedEvidenceLabel = "染血主厨刀")
        assertFalse(vEvid.passed)
        assertEquals(InspectionFailReason.EVIDENCE_FOUND, vEvid.failReason)
        assertEquals(DroneCheckZone.EVIDENCE_SWEEP, vEvid.failWaypointZone)
        assertTrue(vEvid.failSummary.contains("染血主厨刀"))

        // 3. Blood below 85% fails and matches room zone (Bathroom if dirtiest tile X >= 2.15)
        val bloodLow = evidMissed.copy(evidenceCollected = 4, bloodCleanedPercent = 72)
        val vBlood = InspectionEngine.evaluateInspection(bloodLow, ep1, dirtiestBloodPos = Vec3f(3.30f, 0.01f, -0.50f))
        assertFalse(vBlood.passed)
        assertEquals(InspectionFailReason.BLOOD_EXCEEDED_THRESHOLD, vBlood.failReason)
        assertEquals(DroneCheckZone.BATHROOM_SWEEP, vBlood.failWaypointZone)
    }

    @Test
    fun droneInspectionPassesSafeEarlyExitWithGradeAndFlavorReport() {
        // Risky early exit: 86% blood + body + 4/4 evidence, but 0/4 furniture & 2/6 trash -> Grade B pass!
        val riskyPass = GameStateSnapshot(
            bloodCleanedPercent = 86,
            bodyExtracted = true,
            evidenceCollected = 4,
            trashCollected = 2,
            furnitureRestored = 0,
        )
        assertTrue(riskyPass.readyForSafeExtraction)
        val vB = InspectionEngine.evaluateInspection(riskyPass, ep1)
        assertTrue(vB.passed)
        assertEquals(ShiftGrade.B, vB.grade)
        assertTrue(vB.policeReportNote.contains("入室盗窃"))

        // Physically spotless WITHOUT wiping security terminal -> capped at Grade A with digital log warning!
        val physicalOnly = riskyPass.copy(bloodCleanedPercent = 100, trashCollected = 6, furnitureRestored = 4, mechanismCompleted = false)
        val vCapA = InspectionEngine.evaluateInspection(physicalOnly, ep1)
        assertTrue(vCapA.passed)
        assertEquals(ShiftGrade.A, vCapA.grade)
        assertTrue(vCapA.policeReportNote.contains("数字日志"))

        // Perfect 100% scene + digital security wipe -> Grade S ZeroTrace spotless report!
        val spotless = physicalOnly.copy(mechanismCompleted = true)
        val vS = InspectionEngine.evaluateInspection(spotless, ep1)
        assertTrue(vS.passed)
        assertEquals(ShiftGrade.S, vS.grade)
        assertTrue(vS.policeReportNote.contains("误报"))
    }

    @Test
    fun policeDroneDirectorCompletesPassFailAndTimeoutBustedSequences() {
        // 1. Full PASS sweep must emit scan pings, reach CLEAR_GREEN + chime, and finish cleanly
        val dirPass = PoliceDroneDirector()
        val vPass = InspectionEngine.evaluateInspection(
            GameStateSnapshot(bloodCleanedPercent = 100, bodyExtracted = true, evidenceCollected = 4, trashCollected = 6, furnitureRestored = 4),
            ep1,
        )
        dirPass.startInspection(ep1, vPass)
        var sawScanRed = false
        var sawClearGreen = false
        var sawClearChime = false
        var finished = false
        repeat(900) {
            val f = dirPass.step(0.033f)
            if (f.beamColor == DroneBeamColor.SCAN_RED) sawScanRed = true
            if (f.beamColor == DroneBeamColor.CLEAR_GREEN) sawClearGreen = true
            if (f.playClearChime) sawClearChime = true
            if (f.finished) {
                finished = true
                return@repeat
            }
        }
        assertTrue("Pass inspection should scan in red", sawScanRed)
        assertTrue("Pass inspection should turn CLEAR_GREEN", sawClearGreen)
        assertTrue("Pass inspection should play clear chime", sawClearChime)
        assertTrue("Pass inspection should finish within 30s", finished)

        // 2. Violation FAIL sweep must trigger ALARM_STROBE + klaxon and finish cleanly
        val dirFail = PoliceDroneDirector()
        val vFail = InspectionEngine.evaluateInspection(GameStateSnapshot(bodyExtracted = false), ep1)
        dirFail.startInspection(ep1, vFail)
        var sawAlarmBeam = false
        var sawAlarmKlaxon = false
        var failFinished = false
        repeat(900) {
            val f = dirFail.step(0.033f)
            if (f.beamColor == DroneBeamColor.ALARM_STROBE) sawAlarmBeam = true
            if (f.playAlarmKlaxon) sawAlarmKlaxon = true
            if (f.finished) {
                failFinished = true
                return@repeat
            }
        }
        assertTrue("Violation inspection should trigger ALARM_STROBE", sawAlarmBeam)
        assertTrue("Violation inspection should trigger alarm klaxon", sawAlarmKlaxon)
        assertTrue("Violation inspection should finish cleanly", failFinished)

        // 3. Timeout BUSTED charge finishes within 5s with alarm klaxon & ALARM_STROBE
        val dirBust = PoliceDroneDirector()
        val vBust = InspectionEngine.createTimeoutBustedVerdict(ep1)
        dirBust.startTimeoutBusted(ep1, Vec3f(0f, 1f, 0.5f), 0f, -1f, vBust)
        var bustFinished = false
        var bustAlarm = false
        repeat(300) {
            val f = dirBust.step(0.033f)
            if (f.playAlarmKlaxon) bustAlarm = true
            if (f.finished) {
                bustFinished = true
                return@repeat
            }
        }
        assertTrue(bustAlarm)
        assertTrue(bustFinished)
    }

    @Test
    fun narrativeDirectorFiresCountdownUrgencyAndFailureCues() {
        val dir = NarrativeDirector()
        val urgentState = GameStateSnapshot(
            timedModeEnabled = true,
            remainingSeconds = 12,
            pressureTier = PressureTier.CRITICAL_15S,
            missionPhase = MissionPhase.ACTIVE,
        )
        // Drain intro if elapsed >= 0.65 -> step 0.1f so only pressure_15s is eligible first
        val cue15 = dir.update(0.1f, urgentState, canDisplayNow = true)
        assertNotNull(cue15)
        assertEquals("pressure_15s", cue15!!.id)
        assertTrue(cue15.hapticBuzz)

        val failState = urgentState.copy(
            missionPhase = MissionPhase.COMPLETED_FAIL,
            missionCompleted = true,
            failReason = InspectionFailReason.CAUGHT_ON_SITE_TIMEOUT,
        )
        val failCue = dir.update(5.5f, failState, canDisplayNow = true)
        assertNotNull(failCue)
        assertEquals("shift_failed", failCue!!.id)
    }
}
