package com.pico.crimescenecleaner.state

import kotlin.math.roundToInt

enum class ShiftGrade(val letter: String, val verdict: String) {
    S("S", "滴水不漏 · 顶级清道夫"),
    A("A", "专业收尾 · 干净利落"),
    B("B", "惊险过关 · 略有破绽"),
    C("C", "草率收场 · 风险极高"),
    F("F", "行动失败 · 警方立案通缉"),
}

/**
 * Computes DarkSweep XR weighted completion score and mission grade.
 * Weights: Blood 40% + Body 20% + Evidence 15% + Trash 15% + Furniture 10%.
 */
object MissionEvaluator {

    fun computeOverallPercent(state: GameStateSnapshot): Int {
        val bloodPart = (state.bloodCleanedPercent.coerceIn(0, 100) / 100f) * 40f
        val bodyPart = if (state.bodiesTotal > 0) {
            val done = if (state.allBodiesExtracted) state.bodiesTotal else state.bodiesExtracted.coerceIn(0, state.bodiesTotal)
            (done.toFloat() / state.bodiesTotal) * 20f
        } else 20f
        val evidPart = if (state.evidenceTotal > 0) {
            (state.evidenceCollected.coerceIn(0, state.evidenceTotal).toFloat() / state.evidenceTotal) * 15f
        } else 15f
        val trashPart = if (state.trashTotal > 0) {
            (state.trashCollected.coerceIn(0, state.trashTotal).toFloat() / state.trashTotal) * 15f
        } else 15f
        val furnPart = if (state.furnitureTotal > 0) {
            (state.furnitureRestored.coerceIn(0, state.furnitureTotal).toFloat() / state.furnitureTotal) * 10f
        } else 10f

        return (bloodPart + bodyPart + evidPart + trashPart + furnPart).roundToInt().coerceIn(0, 100)
    }

    fun computeGrade(state: GameStateSnapshot): ShiftGrade {
        val overall = computeOverallPercent(state)
        return when {
            overall >= 96 && state.allBodiesExtracted && state.evidenceCollected >= state.evidenceTotal -> ShiftGrade.S
            overall >= 85 -> ShiftGrade.A
            overall >= 70 -> ShiftGrade.B
            else -> ShiftGrade.C
        }
    }

    fun canFinishShift(state: GameStateSnapshot): Boolean {
        return computeOverallPercent(state) >= 90 ||
            (state.bloodCleanedPercent >= 90 && state.allBodiesExtracted && state.evidenceCollected >= state.evidenceTotal)
    }
}
