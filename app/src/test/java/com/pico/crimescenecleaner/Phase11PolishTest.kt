package com.pico.crimescenecleaner

import com.pico.crimescenecleaner.effects.StormDirector
import com.pico.crimescenecleaner.effects.ToolEquipSpring
import com.pico.crimescenecleaner.state.NarrativeDirector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class Phase11PolishTest {

    @Test
    fun stormDirectorScrollsRainSeamlesslyAndTriggersDelayedThunderAfterLightning() {
        val storm = StormDirector()
        var sawLightning = false
        var sawThunder = false
        var flashTime = -1f
        var thunderTime = -1f
        var t = 0f

        repeat(400) {
            val out = storm.step(0.05f)
            t += 0.05f
            assertTrue("Rain offset must stay strictly within masked window bounds, got ${out.rainOffsetY}", out.rainOffsetY in -0.09f..0.17f)
            if (out.lightningFlash > 0.5f && !sawLightning) {
                sawLightning = true
                flashTime = t
            }
            if (out.triggerThunderAudio && !sawThunder) {
                sawThunder = true
                thunderTime = t
            }
        }

        assertTrue("Expected periodic noir lightning flash within 20s", sawLightning)
        assertTrue("Expected delayed rolling thunder audio after flash", sawThunder)
        val lag = thunderTime - flashTime
        assertTrue("Expected realistic thunder lag ~0.70..1.05s, got $lag", lag in 0.65f..1.05f)

        storm.reset()
        val fresh = storm.step(0.05f)
        assertEquals(0f, fresh.lightningFlash, 0.001f)
        assertFalse(fresh.triggerThunderAudio)
    }

    @Test
    fun toolEquipSpringRaisesFromHipOvershootsAndSettlesToZero() {
        val spring = ToolEquipSpring()
        assertFalse(spring.isAnimating)

        spring.triggerDraw()
        assertTrue(spring.isAnimating)

        val first = spring.step(0.01f)
        assertTrue("Initial draw should start below neutral hand position", first.offsetY < -0.04f)
        assertTrue("Initial draw should tilt upward from hip", first.pitchDeg < -10f)

        var sawOvershoot = false
        repeat(25) {
            val cur = spring.step(0.01f)
            if (cur.offsetY > 0.002f) sawOvershoot = true
        }
        assertTrue("Expected subtle tactile upward overshoot before settling", sawOvershoot)
        assertFalse(spring.isAnimating)

        val settled = spring.step(0.016f)
        assertEquals(0f, abs(settled.offsetY), 0.0001f)
        assertEquals(0f, abs(settled.pitchDeg), 0.0001f)
    }

    @Test
    fun allFourForensicEvidenceItemsHaveNoirClueCaptions() {
        for (id in listOf("knife", "phone", "ledger", "casings")) {
            val caption = NarrativeDirector.forensicClueCaption(id)
            assertNotNull("Expected clue caption for $id", caption)
            assertTrue(caption!!.startsWith("线索·"))
        }
        assertNull(NarrativeDirector.forensicClueCaption("bucket"))
    }
}
