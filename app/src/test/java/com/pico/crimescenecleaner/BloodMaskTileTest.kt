package com.pico.crimescenecleaner

import com.pico.crimescenecleaner.cleaning.BloodMaskTile
import com.pico.crimescenecleaner.cleaning.BloodSurfaceMath
import com.pico.crimescenecleaner.cleaning.ScrubMode
import com.pico.crimescenecleaner.core.CleanableSurfaceSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BloodMaskTileTest {

    @Test
    fun stampAndScrubEnforcesSprayBeforeVacAndReducesBloodToZero() {
        val tile = BloodMaskTile("test_floor", 64, 64)
        assertEquals(0L, tile.totalAlphaWeight)
        assertFalse(tile.hasAnyBlood)

        tile.stampDisc(centerU = 0.5f, centerV = 0.5f, radiusUv = 0.25f, peakAlpha = 220)
        val initialWeight = tile.totalAlphaWeight
        assertTrue(initialWeight > 0L)
        assertTrue(tile.hasAnyBlood)

        // 1. Cyber Vac / Mop MUST be blocked on thick dry blood (cannot skip spraying water!)
        val dryVacAttempt = tile.scrubAt(centerU = 0.5f, centerV = 0.5f, radiusUv = 0.32f, cleanStrength = 0.85f, toolDirtiness = 0f, mode = ScrubMode.MOP)
        assertTrue("MOP/Vac MUST report blockedByDryBlood on thick dry arterial blood!", dryVacAttempt.blockedByDryBlood)
        assertTrue("Thick dry blood weight must remain mostly intact without Pressure Washer!", tile.totalAlphaWeight > (initialWeight * 8L) / 10L)

        // 2. Pressure Washer blasts thick floor blood into diluted wash-water puddles
        repeat(6) {
            val w = tile.scrubAt(centerU = 0.5f, centerV = 0.5f, radiusUv = 0.32f, cleanStrength = 0.85f, toolDirtiness = 0f, mode = ScrubMode.WASHER)
            assertFalse(w.smeared)
        }
        assertEquals(0L, tile.totalAlphaWeight)
        assertTrue("Washer on floor must leave diluted wash-water puddles for Vac!", tile.totalWashWaterWeight > 0L)

        // 3. Cyber Vac / Mop rapidly absorbs diluted wash-water puddles to 0!
        var dirt = 0f
        repeat(8) {
            val res = tile.scrubAt(centerU = 0.5f, centerV = 0.5f, radiusUv = 0.32f, cleanStrength = 0.65f, toolDirtiness = dirt, mode = ScrubMode.MOP)
            assertFalse(res.smeared)
            dirt = (dirt + res.dirtAbsorbed * 0.1f).coerceIn(0f, 0.5f)
        }
        assertEquals(0L, tile.totalAlphaWeight)
        assertEquals(0L, tile.totalWashWaterWeight)
        assertFalse(tile.hasAnyBlood)
    }

    @Test
    fun saturatedMopSmearsInsteadOfCleaning() {
        val tile = BloodMaskTile("smear_test", 64, 64)
        tile.stampDisc(0.25f, 0.25f, 0.15f, peakAlpha = 200)
        val weightBefore = tile.totalAlphaWeight

        // Scrub an initially clean corner with saturated mop >= 0.92f -> smears blood streaks
        val outcome = tile.scrubAt(
            centerU = 0.75f,
            centerV = 0.75f,
            radiusUv = 0.15f,
            cleanStrength = 0.8f,
            toolDirtiness = BloodMaskTile.SMEAR_THRESHOLD,
        )
        assertTrue(outcome.smeared)
        assertEquals(0, outcome.cleanedAlphaUnits)
        assertTrue(tile.totalAlphaWeight > weightBefore)
    }

    @Test
    fun worldPointMapsAccuratelyToFloorAndWallTiles() {
        val floorSpec = CleanableSurfaceSpec(
            id = "floor",
            isFloor = true,
            minX = -2f,
            maxX = 2f,
            yBottom = 0.004f,
            yTop = 0.004f,
            minZ = -2f,
            maxZ = 2f,
            cols = 4,
            rows = 4,
        )
        val hitTopLeft = BloodSurfaceMath.mapWorldPointToTile(floorSpec, -1.5f, 0.01f, -1.5f)
        assertNotNull(hitTopLeft)
        assertEquals(0, hitTopLeft!!.tileIndex)
        assertEquals(0.5f, hitTopLeft.localU, 0.02f)
        assertEquals(0.5f, hitTopLeft.localV, 0.02f)

        val hitBottomRight = BloodSurfaceMath.mapWorldPointToTile(floorSpec, 1.5f, 0.01f, 1.5f)
        assertNotNull(hitBottomRight)
        assertEquals(15, hitBottomRight!!.tileIndex)
    }

    @Test
    fun bootPrintStampCanBeSampledAndScrubbedClean() {
        val tile = BloodMaskTile("boot_test", 64, 64)
        val stamp = IntArray(16 * 16) { BloodMaskTile.packArgb(220, 255, 255, 255) }
        tile.stampPatternRotated(0.5f, 0.5f, 0.25f, 0.35f, 0.35f, stamp, 16, 16, alphaScale = 0.8f)

        assertTrue(tile.hasAnyBlood)
        assertTrue(tile.sampleAlphaAt(0.5f, 0.5f) > 100)

        repeat(4) {
            tile.scrubAt(0.5f, 0.5f, 0.45f, cleanStrength = 0.85f, toolDirtiness = 0f, mode = ScrubMode.WASHER)
        }
        repeat(6) {
            tile.scrubAt(0.5f, 0.5f, 0.45f, cleanStrength = 0.7f, toolDirtiness = 0f, mode = ScrubMode.MOP)
        }
        assertEquals(0L, tile.totalAlphaWeight)
        assertEquals(0L, tile.totalWashWaterWeight)
        assertEquals(0, tile.sampleAlphaAt(0.5f, 0.5f))
    }

    @Test
    fun highRes256TilePreservesForensicRgbAndScalesDirtProperly() {
        val tile = BloodMaskTile("hd_floor", 256, 256)
        val stamp = IntArray(32 * 32) { BloodMaskTile.packArgb(230, 118, 12, 16) }
        tile.stampPattern(0.5f, 0.5f, 0.25f, 0.25f, stamp, 32, 32, alphaScale = 1f, tintDeep = false)
        assertTrue(tile.hasAnyBlood)
        val centerPixel = tile.pixels[128 * 256 + 128]
        val r = (centerPixel ushr 16) and 0xFF
        val g = (centerPixel ushr 8) and 0xFF
        assertEquals(118, r)
        assertEquals(12, g)

        // Spray first to create wash-water, then vacuum to confirm realistic dirt absorption scaling!
        tile.scrubAt(0.5f, 0.5f, 0.16f, cleanStrength = 0.85f, toolDirtiness = 0f, mode = ScrubMode.WASHER)
        val scrub = tile.scrubAt(0.5f, 0.5f, 0.16f, cleanStrength = 0.45f, toolDirtiness = 0f, mode = ScrubMode.MOP)
        assertTrue(scrub.cleanedAlphaUnits > 0)
        assertTrue("Expected realistic dirt absorption, got ${scrub.dirtAbsorbed}", scrub.dirtAbsorbed in 0.01f..0.45f)
    }

    @Test
    fun washerAndFoamDepositLayeredResidueWithoutInflatingBloodAndEvaporateDry() {
        val tile = BloodMaskTile("residue_test", 64, 64)
        tile.stampDisc(0.5f, 0.5f, 0.18f, peakAlpha = 220)

        // 1. Bio-foam cleans blood and deposits frothy cyan-white suds in displayPixels without inflating blood weight
        val foamOut = tile.scrubAt(0.5f, 0.5f, 0.28f, cleanStrength = 1.0f, toolDirtiness = 0f, mode = ScrubMode.FOAM)
        assertTrue(foamOut.cleanedAlphaUnits > 0)
        tile.clearBloodOnly()
        assertEquals(0L, tile.totalAlphaWeight)
        assertFalse(tile.hasAnyBlood)
        assertTrue("Bio-foam suds should remain visible right after blood finishes!", tile.hasVisibleContent)
        assertTrue(tile.residueActiveCount > 0)
        val centerIdx = 32 * 64 + 32
        val foamDisplay = tile.displayPixels[centerIdx]
        val foamAlpha = (foamDisplay ushr 24) and 0xFF
        val foamGreen = (foamDisplay ushr 8) and 0xFF
        assertTrue("Expected bright frothy acid-lime bio-foam alpha, got $foamAlpha", foamAlpha > 40)
        assertTrue("Expected vivid acid bio-lime foam tint, got G=$foamGreen", foamGreen >= 240)

        // 2. High-pressure washer rinsing over foam transitions suds into smoother glossy water sheen
        tile.scrubAt(0.5f, 0.5f, 0.25f, cleanStrength = 0.8f, toolDirtiness = 0f, mode = ScrubMode.WASHER)
        assertEquals(0L, tile.totalAlphaWeight)
        val waterDisplay = tile.displayPixels[centerIdx]
        val waterAlpha = (waterDisplay ushr 24) and 0xFF
        assertTrue("Expected translucent water sheen alpha in 15..115, got $waterAlpha", waterAlpha in 15..115)

        // 3. Smooth evaporation dries completely within ~4.5 seconds -> 0 GPU draw calls
        repeat(55) {
            tile.tickResidueDecay(0.10f)
        }
        assertEquals(0, tile.residueActiveCount)
        assertFalse(tile.hasVisibleContent)
        assertEquals(0, tile.displayPixels[centerIdx])
    }
}
