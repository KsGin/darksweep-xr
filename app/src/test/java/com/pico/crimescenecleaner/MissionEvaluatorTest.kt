package com.pico.crimescenecleaner

import com.pico.crimescenecleaner.state.GameStateSnapshot
import com.pico.crimescenecleaner.state.MissionEvaluator
import com.pico.crimescenecleaner.state.ShiftGrade
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MissionEvaluatorTest {

    @Test
    fun weightsAndGradesComputeCorrectly() {
        val empty = GameStateSnapshot()
        assertEquals(0, MissionEvaluator.computeOverallPercent(empty))
        assertEquals(ShiftGrade.C, MissionEvaluator.computeGrade(empty))
        assertFalse(MissionEvaluator.canFinishShift(empty))

        val spotless = GameStateSnapshot(
            bloodCleanedPercent = 100,
            bodyExtracted = true,
            evidenceCollected = 4,
            evidenceTotal = 4,
            trashCollected = 6,
            trashTotal = 6,
            furnitureRestored = 4,
            furnitureTotal = 4,
        )
        assertEquals(100, MissionEvaluator.computeOverallPercent(spotless))
        assertEquals(ShiftGrade.S, MissionEvaluator.computeGrade(spotless))
        assertTrue(MissionEvaluator.canFinishShift(spotless))
    }

    @Test
    fun partialCompletionMapsToGradeBAndEarlyFinishRule() {
        // 90% blood (36) + body (20) + evidence 4/4 (15) = 71% -> Grade B + canFinishShift
        val partial = GameStateSnapshot(
            bloodCleanedPercent = 90,
            bodyExtracted = true,
            evidenceCollected = 4,
            evidenceTotal = 4,
            trashCollected = 0,
            trashTotal = 6,
            furnitureRestored = 0,
            furnitureTotal = 4,
        )
        assertEquals(71, MissionEvaluator.computeOverallPercent(partial))
        assertEquals(ShiftGrade.B, MissionEvaluator.computeGrade(partial))
        assertTrue(MissionEvaluator.canFinishShift(partial))

        // 86% overall without full S threshold -> Grade A
        val highPartial = partial.copy(trashCollected = 6)
        assertEquals(86, MissionEvaluator.computeOverallPercent(highPartial))
        assertEquals(ShiftGrade.A, MissionEvaluator.computeGrade(highPartial))
    }
}
