package com.pico.crimescenecleaner.cleaning

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class ScrubMode {
    MOP,
    FOAM,
    WASHER,
}

data class ScrubOutcome(
    val cleanedAlphaUnits: Int,
    val dirtAbsorbed: Float,
    val smeared: Boolean,
    val dissolvedStubbornUnits: Int = 0,
    val blockedByStubborn: Boolean = false,
    val blockedByDryBlood: Boolean = false,
    val createdWashWaterUnits: Int = 0,
    val moppedWashWaterUnits: Int = 0,
)

/**
 * Pure-Kotlin 2D 3-stage forensic surface buffer for one cleanable floor/wall tile:
 * - Stage 1 (Ep 2 & 3): [stubbornLevel] coagulated/frozen dried blood crust -> MUST dissolve with [ScrubMode.FOAM] first!
 * - Stage 2 (All Episodes): [pixels] thick arterial blood -> [ScrubMode.WASHER] blasts it rapidly into diluted [washWaterLevel] puddles on floors!
 * - Stage 3 (All Episodes): [washWaterLevel] persistent pinkish floor wash-water -> [ScrubMode.MOP] absorbs effortlessly to 100%!
 * Plus evaporating clean-water sheen & frothy bio-foam suds ([residueLevel]) with zero extra GPU draw calls.
 */
class BloodMaskTile(
    val id: String,
    val width: Int = 256,
    val height: Int = 256,
    val isFloor: Boolean = true,
) {
    /** Standard liquid blood layer ARGB pixels. */
    val pixels: IntArray = IntArray(width * height)

    /** Composited ARGB pixels uploaded to GPU (wash-water + blood + stubborn crust + glossy sheen / bio-foam suds). */
    val displayPixels: IntArray = IntArray(width * height)

    /** Coagulated/frozen stubborn blood crust (0..255) requiring Bio-Foam Gun to dissolve before washing. */
    private val stubbornLevel: ByteArray = ByteArray(width * height)

    /** Persistent diluted pink wash-water puddles left by Pressure Washer on floors (requires Mop to dry). */
    private val washWaterLevel: ByteArray = ByteArray(width * height)

    /** Short-lived evaporating visual gloss (1=clean water sheen, 2=frothy bio-foam suds). */
    private val residueLevel: ByteArray = ByteArray(width * height)
    private val residueKind: ByteArray = ByteArray(width * height)
    private var decayAccum = 0f

    /** Running sum of standard blood alpha (0..255 per pixel). */
    var totalAlphaWeight: Long = 0L
        private set

    /** Running sum of stubborn clotted crust alpha (0..255 per pixel). */
    var totalStubbornWeight: Long = 0L
        private set

    /** Running sum of persistent floor wash-water alpha (0..255 per pixel). */
    var totalWashWaterWeight: Long = 0L
        private set

    /** Combined forensic dirt weight driving cleanliness % across all 3 cleaning stages. */
    val totalCombinedDirtWeight: Long
        get() = totalStubbornWeight + totalAlphaWeight + totalWashWaterWeight

    /** Count of pixels currently showing evaporating water sheen or bio-foam suds. */
    var residueActiveCount: Int = 0
        private set

    var dirtyForUpload: Boolean = false

    val hasAnyBlood: Boolean
        get() = totalAlphaWeight > 0L || totalStubbornWeight > 0L || totalWashWaterWeight > 0L

    val hasVisibleContent: Boolean
        get() = hasAnyBlood || residueActiveCount > 0

    fun sampleAlphaAt(u: Float, v: Float): Int {
        val px = (u * width).toInt().coerceIn(0, width - 1)
        val py = (v * height).toInt().coerceIn(0, height - 1)
        val idx = py * width + px
        val b = (pixels[idx] ushr 24) and 0xFF
        val s = stubbornLevel[idx].toInt() and 0xFF
        val w = washWaterLevel[idx].toInt() and 0xFF
        return max(b, max(s, w))
    }

    fun sampleStubbornAt(u: Float, v: Float): Int {
        val px = (u * width).toInt().coerceIn(0, width - 1)
        val py = (v * height).toInt().coerceIn(0, height - 1)
        return stubbornLevel[py * width + px].toInt() and 0xFF
    }

    fun sampleWashWaterAt(u: Float, v: Float): Int {
        val px = (u * width).toInt().coerceIn(0, width - 1)
        val py = (v * height).toInt().coerceIn(0, height - 1)
        return washWaterLevel[py * width + px].toInt() and 0xFF
    }

    /** Stamps a rotated RGBA pattern (e.g. boot tread footprint) into this tile. */
    fun stampPatternRotated(
        centerU: Float,
        centerV: Float,
        sizeUvX: Float,
        sizeUvY: Float,
        angleRad: Float,
        patternPixels: IntArray,
        patternW: Int,
        patternH: Int,
        alphaScale: Float = 0.72f,
    ) {
        val halfW = sizeUvX * width * 0.5f
        val halfH = sizeUvY * height * 0.5f
        val boundR = max(halfW, halfH) * 1.42f
        val cx = centerU * width
        val cy = centerV * height
        val x0 = max(0, floor(cx - boundR).toInt())
        val x1 = min(width - 1, ceil(cx + boundR).toInt())
        val y0 = max(0, floor(cy - boundR).toInt())
        val y1 = min(height - 1, ceil(cy + boundR).toInt())
        if (x0 > x1 || y0 > y1) return

        val cosA = kotlin.math.cos(-angleRad)
        val sinA = kotlin.math.sin(-angleRad)
        var stamped = false
        for (y in y0..y1) {
            val dy = y - cy
            for (x in x0..x1) {
                val dx = x - cx
                val rx = dx * cosA - dy * sinA
                val ry = dx * sinA + dy * cosA
                val u = (rx / (2f * halfW)) + 0.5f
                val v = (ry / (2f * halfH)) + 0.5f
                if (u < 0f || u >= 1f || v < 0f || v >= 1f) continue
                val sampled = sampleBilinear(patternPixels, patternW, patternH, u, v)
                val pAlpha = (sampled ushr 24) and 0xFF
                val alpha = (pAlpha * alphaScale).toInt().coerceIn(0, 255)
                if (alpha < 10) continue
                val pr = (sampled ushr 16) and 0xFF
                val pg = (sampled ushr 8) and 0xFF
                val pb = sampled and 0xFF
                val color = if (pr > 200 && pg > 200) {
                    packArgb(alpha, 96, 10, 13)
                } else {
                    packArgb(alpha, pr, pg, pb)
                }
                blendPixelMax(x, y, color, alpha)
                stamped = true
            }
        }
        if (stamped) dirtyForUpload = true
    }

    fun clear() {
        pixels.fill(0)
        displayPixels.fill(0)
        stubbornLevel.fill(0)
        washWaterLevel.fill(0)
        residueLevel.fill(0)
        residueKind.fill(0)
        totalAlphaWeight = 0L
        totalStubbornWeight = 0L
        totalWashWaterWeight = 0L
        residueActiveCount = 0
        decayAccum = 0f
        dirtyForUpload = true
    }

    /** Clears remaining invisible dirt specks while preserving any still-evaporating wet sheen/foam. */
    fun clearBloodOnly() {
        if (!hasAnyBlood) return
        pixels.fill(0)
        stubbornLevel.fill(0)
        washWaterLevel.fill(0)
        totalAlphaWeight = 0L
        totalStubbornWeight = 0L
        totalWashWaterWeight = 0L
        if (residueActiveCount == 0) {
            displayPixels.fill(0)
        } else {
            for (i in pixels.indices) {
                compositePixel(i)
            }
        }
        dirtyForUpload = true
    }

    /** Stamps a disc of wet/dried crimson blood directly into this tile. */
    fun stampDisc(
        centerU: Float,
        centerV: Float,
        radiusUv: Float,
        peakAlpha: Int = 232,
        feather: Float = 0.25f,
    ) {
        val cx = centerU * width
        val cy = centerV * height
        val rPx = max(1.5f, radiusUv * max(width, height))
        val x0 = max(0, floor(cx - rPx).toInt())
        val x1 = min(width - 1, ceil(cx + rPx).toInt())
        val y0 = max(0, floor(cy - rPx).toInt())
        val y1 = min(height - 1, ceil(cy + rPx).toInt())
        val r2 = rPx * rPx

        for (y in y0..y1) {
            val dy = y - cy
            for (x in x0..x1) {
                val dx = x - cx
                val d2 = dx * dx + dy * dy
                if (d2 > r2) continue
                val dNorm = sqrt(d2) / rPx
                val edge = if (dNorm > 1f - feather) ((1f - dNorm) / feather).coerceIn(0f, 1f) else 1f
                val alpha = (peakAlpha * edge).toInt().coerceIn(0, 255)
                if (alpha <= 0) continue
                val shade = bloodColorForNormalizedRadius(dNorm, alpha)
                blendPixelMax(x, y, shade, alpha)
            }
        }
        dirtyForUpload = true
    }

    /**
     * Stamps a dark, coagulated / frozen STUBBORN blood clot that resists Pressure Washer & Mop
     * until softened with the Bio-Foam Sprayer ([ScrubMode.FOAM]).
     */
    fun stampStubbornClot(
        centerU: Float,
        centerV: Float,
        radiusUv: Float,
        peakStubborn: Int = 236,
        underlyingBloodAlpha: Int = 224,
    ) {
        val cx = centerU * width
        val cy = centerV * height
        val rPx = max(2f, radiusUv * max(width, height))
        val x0 = max(0, floor(cx - rPx * 1.15f).toInt())
        val x1 = min(width - 1, ceil(cx + rPx * 1.15f).toInt())
        val y0 = max(0, floor(cy - rPx * 1.15f).toInt())
        val y1 = min(height - 1, ceil(cy + rPx * 1.15f).toInt())

        for (y in y0..y1) {
            val dy = y - cy
            for (x in x0..x1) {
                val dx = x - cx
                val hash = (((x * 374761393) xor (y * 668265263)) ushr 8) and 0xFF
                val organicWarp = 0.86f + (hash / 255f) * 0.28f
                val effR = rPx * organicWarp
                val d2 = dx * dx + dy * dy
                if (d2 > effR * effR) continue
                val dNorm = sqrt(d2) / effR
                val edge = if (dNorm > 0.68f) ((1f - dNorm) / 0.32f).coerceIn(0f, 1f) else 1f
                val bloodA = (underlyingBloodAlpha * edge).toInt().coerceIn(0, 255)
                val stubA = (peakStubborn * edge).toInt().coerceIn(0, 255)
                if (bloodA > 0) {
                    val shade = bloodColorForNormalizedRadius(dNorm, bloodA)
                    blendPixelMax(x, y, shade, bloodA)
                }
                if (stubA > 12) {
                    val idx = y * width + x
                    val prev = stubbornLevel[idx].toInt() and 0xFF
                    if (stubA > prev) {
                        totalStubbornWeight += (stubA - prev).toLong()
                        stubbornLevel[idx] = stubA.toByte()
                        compositePixel(idx)
                    }
                }
            }
        }
        dirtyForUpload = true
    }

    /**
     * Stamps an RGBA PNG stamp template (decoded into ARGB ints where alpha drives mask shape).
     */
    fun stampPattern(
        centerU: Float,
        centerV: Float,
        sizeUvX: Float,
        sizeUvY: Float,
        patternPixels: IntArray,
        patternW: Int,
        patternH: Int,
        alphaScale: Float = 1f,
        tintDeep: Boolean = false,
        stubbornScale: Float = 0f,
    ) {
        val halfW = sizeUvX * width * 0.5f
        val halfH = sizeUvY * height * 0.5f
        val cx = centerU * width
        val cy = centerV * height
        val x0 = max(0, floor(cx - halfW).toInt())
        val x1 = min(width - 1, ceil(cx + halfW).toInt())
        val y0 = max(0, floor(cy - halfH).toInt())
        val y1 = min(height - 1, ceil(cy + halfH).toInt())
        if (x0 > x1 || y0 > y1) return

        for (y in y0..y1) {
            val v = ((y - (cy - halfH)) / (2f * halfH)).coerceIn(0f, 0.999f)
            for (x in x0..x1) {
                val u = ((x - (cx - halfW)) / (2f * halfW)).coerceIn(0f, 0.999f)
                val sampled = sampleBilinear(patternPixels, patternW, patternH, u, v)
                val pAlpha = (sampled ushr 24) and 0xFF
                val alpha = (pAlpha * alphaScale).toInt().coerceIn(0, 255)
                if (alpha < 6) continue
                val pr = (sampled ushr 16) and 0xFF
                val pg = (sampled ushr 8) and 0xFF
                val pb = sampled and 0xFF
                val color = if (pr > 235 && pg > 235 && pb > 235) {
                    val distFromEdge = (alpha / 255f)
                    if (tintDeep) {
                        packArgb(alpha, (44 + 66 * distFromEdge).toInt(), 5, 8)
                    } else {
                        packArgb(alpha, (58 + 92 * distFromEdge).toInt(), 8, 12)
                    }
                } else {
                    val scale = if (tintDeep) 0.84f else 1.0f
                    packArgb(
                        alpha,
                        (pr * scale).toInt().coerceIn(14, 210),
                        (pg * scale).toInt().coerceIn(2, 130),
                        (pb * scale).toInt().coerceIn(3, 135),
                    )
                }
                blendPixelMax(x, y, color, alpha)
                if (stubbornScale > 0.05f && alpha >= 48) {
                    val stubA = (alpha * stubbornScale).toInt().coerceIn(0, 255)
                    val idx = y * width + x
                    val prev = stubbornLevel[idx].toInt() and 0xFF
                    if (stubA > prev) {
                        totalStubbornWeight += (stubA - prev).toLong()
                        stubbornLevel[idx] = stubA.toByte()
                        compositePixel(idx)
                    }
                }
            }
        }
        dirtyForUpload = true
    }

    /**
     * Scrubs at tile-local UV (0..1) following realistic 3-stage crime-scene cleaning synergy:
     * 1. [ScrubMode.FOAM]: Dissolves [stubbornLevel] coagulated crust & coats with frothy bio-foam suds.
     * 2. [ScrubMode.WASHER]: Blasts unlocked thick blood rapidly; on floors converts removed blood into
     *    diluted pink [washWaterLevel] puddles (which must be dried with the Mop!). Blocked by stubborn crust.
     * 3. [ScrubMode.MOP]: Rapidly soaks up floor [washWaterLevel] puddles (2.2x speed!) & finishes residual blood.
     *    Blocked by stubborn crust; smears faint crimson if [toolDirtiness] >= [SMEAR_THRESHOLD].
     */
    fun scrubAt(
        centerU: Float,
        centerV: Float,
        radiusUv: Float,
        cleanStrength: Float,
        toolDirtiness: Float,
        mode: ScrubMode = ScrubMode.MOP,
    ): ScrubOutcome {
        val cx = centerU * width
        val cy = centerV * height
        val rPx = max(2f, radiusUv * max(width, height))
        val x0 = max(0, floor(cx - rPx).toInt())
        val x1 = min(width - 1, ceil(cx + rPx).toInt())
        val y0 = max(0, floor(cy - rPx).toInt())
        val y1 = min(height - 1, ceil(cy + rPx).toInt())
        if (x0 > x1 || y0 > y1) return ScrubOutcome(0, 0f, false)

        if (mode == ScrubMode.MOP && toolDirtiness >= SMEAR_THRESHOLD) {
            // Saturated mop leaves diluted reddish streaks on the floor
            val smearCap = 82
            val r2 = rPx * rPx
            var modified = false
            for (y in y0..y1) {
                val dy = y - cy
                for (x in x0..x1) {
                    val dx = x - cx
                    val d2 = dx * dx + dy * dy
                    if (d2 > r2) continue
                    val idx = y * width + x
                    val cur = pixels[idx]
                    val curA = (cur ushr 24) and 0xFF
                    if (curA < smearCap) {
                        val falloff = 1f - sqrt(d2) / rPx
                        val targetA = max(curA, (smearCap * falloff * 0.75f).toInt())
                        if (targetA > curA) {
                            totalAlphaWeight += (targetA - curA)
                            pixels[idx] = packArgb(targetA, 128, 16, 18)
                            compositePixel(idx)
                            modified = true
                        }
                    }
                }
            }
            if (modified) dirtyForUpload = true
            return ScrubOutcome(0, 0f, smeared = true)
        }

        val effectiveness = (1f - (toolDirtiness / SMEAR_THRESHOLD) * 0.45f).coerceIn(0.4f, 1f)
        val r2 = rPx * rPx
        var removedBloodSum = 0
        var dissolvedStubbornSum = 0
        var stubbornBlockedPixels = 0
        var dryBloodBlockedPixels = 0
        var createdWashWaterSum = 0
        var moppedWashWaterSum = 0
        var depositedResidue = false

        for (y in y0..y1) {
            val dy = y - cy
            for (x in x0..x1) {
                val dx = x - cx
                val d2 = dx * dx + dy * dy
                if (d2 > r2) continue
                val idx = y * width + x
                val dNorm = sqrt(d2) / rPx
                val smooth = 1f - dNorm * dNorm * (3f - 2f * dNorm)
                val falloff = 0.25f + 0.75f * smooth

                var stub = stubbornLevel[idx].toInt() and 0xFF
                val argb = pixels[idx]
                val curA = (argb ushr 24) and 0xFF
                var washW = washWaterLevel[idx].toInt() and 0xFF
                var pixelChanged = false

                // 1. Stubborn Coagulated Crust Layer
                if (stub > 0) {
                    if (mode == ScrubMode.FOAM) {
                        val stubDelta = max(24, (255f * cleanStrength * 1.15f * falloff).toInt())
                        val newStub = if (stub - stubDelta <= 22) 0 else stub - stubDelta
                        val dissolved = stub - newStub
                        if (dissolved > 0) {
                            stubbornLevel[idx] = newStub.toByte()
                            totalStubbornWeight -= dissolved.toLong()
                            dissolvedStubbornSum += dissolved
                            stub = newStub
                            pixelChanged = true
                        }
                    } else {
                        // Washer & Mop cannot penetrate stubborn crust until dissolved by Bio-Foam Gun!
                        stubbornBlockedPixels++
                    }
                }

                // 2. Standard Dried/Thick Blood Layer (only scrubbable once stubborn crust is dissolved!)
                //    MANDATORY SPRAY-BEFORE-VAC RULE: Cyber Vac / Mop CANNOT vacuum dry thick blood (curA > 42)!
                //    Player MUST spray Pressure Washer first to dilute floor blood into wash-water puddles!
                if (curA > 0 && stub == 0) {
                    if (mode == ScrubMode.MOP && curA > DRY_BLOOD_VAC_BLOCK_THRESHOLD) {
                        dryBloodBlockedPixels++
                    } else {
                        val modeRate = when (mode) {
                            ScrubMode.WASHER -> 1.05f
                            ScrubMode.FOAM -> 0.22f
                            ScrubMode.MOP -> 0.45f
                        }
                        val delta = max(12, (255f * cleanStrength * effectiveness * modeRate * falloff).toInt())
                        val newA = if (mode == ScrubMode.FOAM) {
                            // Bio-Foam enzyme softens crust & surface slightly while leaving rich wet crimson for Washer -> Mop!
                            max(curA.coerceAtMost(195), curA - delta)
                        } else if (curA - delta <= 20) {
                            0
                        } else {
                            curA - delta
                        }
                        val removed = curA - newA
                        if (removed > 0) {
                            removedBloodSum += removed
                            totalAlphaWeight -= removed.toLong()
                            pixels[idx] = if (newA == 0) 0 else ((newA shl 24) or (argb and 0x00FFFFFF))
                            pixelChanged = true

                            // Real Pressure Washer -> Vac synergy: blasting floor blood creates diluted pink wash-water puddles!
                            if (mode == ScrubMode.WASHER && isFloor) {
                                val addWash = (removed * 0.52f).toInt().coerceAtLeast(0)
                                val targetWash = (washW + addWash).coerceAtMost(185)
                                if (targetWash > washW) {
                                    totalWashWaterWeight += (targetWash - washW).toLong()
                                    washWaterLevel[idx] = targetWash.toByte()
                                    createdWashWaterSum += (targetWash - washW)
                                    washW = targetWash
                                }
                            }
                        }
                    }
                }

                // 3. Persistent Diluted Floor Wash-Water Layer (Cyber Vac-X9 drinks it bone-dry at blazing 2.45x speed!)
                if (washW > 0 && mode == ScrubMode.MOP) {
                    val mopDelta = max(34, (255f * cleanStrength * effectiveness * 2.45f * falloff).toInt())
                    val newWash = if (washW - mopDelta <= 22) 0 else washW - mopDelta
                    val absorbed = washW - newWash
                    if (absorbed > 0) {
                        washWaterLevel[idx] = newWash.toByte()
                        totalWashWaterWeight -= absorbed.toLong()
                        moppedWashWaterSum += absorbed
                        pixelChanged = true
                    }
                }

                // 4. Short-lived evaporating visual gloss (1=water sheen, 2=bio-foam suds, 3=cyber UV-dry sterile shimmer!)
                if (mode == ScrubMode.WASHER && smooth > 0.08f) {
                    val targetWet = (68f * smooth + if (curA > 0) 24f else 0f).toInt().coerceIn(0, 110)
                    if (depositResidue(idx, kind = 1, targetLevel = targetWet)) {
                        depositedResidue = true
                        pixelChanged = true
                    }
                } else if (mode == ScrubMode.FOAM && smooth > 0.06f) {
                    val hash = ((x * 73856093) xor (y * 19349663)) and 0xFF
                    val bubbleMask = if (hash > 72) 1.0f else 0.45f
                    val targetFoam = ((156f * smooth + if (curA > 0 || stub > 0) 40f else 0f) * bubbleMask).toInt().coerceIn(0, 206)
                    if (depositResidue(idx, kind = 2, targetLevel = targetFoam)) {
                        depositedResidue = true
                        pixelChanged = true
                    }
                } else if (mode == ScrubMode.MOP && smooth > 0.14f) {
                    // Brief glowing emerald-cyan UV sterilization trail proving the surface is vacuumed bone-dry!
                    val targetUvDry = (84f * smooth).toInt().coerceIn(0, 96)
                    if (depositResidue(idx, kind = 3, targetLevel = targetUvDry)) {
                        depositedResidue = true
                        pixelChanged = true
                    }
                }

                if (pixelChanged) {
                    compositePixel(idx)
                }
            }
        }

        val totalCleanedUnits = removedBloodSum + dissolvedStubbornSum + moppedWashWaterSum
        if (totalCleanedUnits > 0 || createdWashWaterSum > 0 || depositedResidue) {
            dirtyForUpload = true
        }
        val resScale = (128f / width.toFloat()) * (128f / height.toFloat())
        // Cyber Vac absorbs sewage water into its tank so players actively engage the Bucket -> Bathroom Drain loop!
        val dirtSourceUnits = removedBloodSum + (moppedWashWaterSum * 0.85f).toInt()
        val dirtAbsorbed = dirtSourceUnits * DIRT_ABSORB_PER_ALPHA * resScale
        val blockedByStubborn = stubbornBlockedPixels >= 24
        val blockedByDryBlood = dryBloodBlockedPixels >= 18

        return ScrubOutcome(
            cleanedAlphaUnits = totalCleanedUnits,
            dirtAbsorbed = dirtAbsorbed,
            smeared = false,
            dissolvedStubbornUnits = dissolvedStubbornSum,
            blockedByStubborn = blockedByStubborn,
            blockedByDryBlood = blockedByDryBlood,
            createdWashWaterUnits = createdWashWaterSum,
            moppedWashWaterUnits = moppedWashWaterSum,
        )
    }

    /**
     * DarkSweep Overcharge Plasma Flash-Purge: instantaneously vaporizes blood, diluted wash-water,
     * and stubborn clots within [radiusUv] and stamps a brief neon-emerald UV sterilization shimmer.
     */
    fun flashPurgeAt(centerU: Float, centerV: Float, radiusUv: Float): Int {
        val cx = centerU * width
        val cy = centerV * height
        val rPx = max(2f, radiusUv * max(width, height))
        val x0 = max(0, floor(cx - rPx).toInt())
        val x1 = min(width - 1, ceil(cx + rPx).toInt())
        val y0 = max(0, floor(cy - rPx).toInt())
        val y1 = min(height - 1, ceil(cy + rPx).toInt())
        val r2 = rPx * rPx
        var totalVaporized = 0
        var modified = false

        for (y in y0..y1) {
            val dy = y - cy
            for (x in x0..x1) {
                val dx = x - cx
                val d2 = dx * dx + dy * dy
                if (d2 > r2) continue
                val idx = y * width + x
                val dNorm = sqrt(d2) / rPx
                val smooth = 1f - dNorm * dNorm * (3f - 2f * dNorm)

                var pixelChanged = false
                val stub = stubbornLevel[idx].toInt() and 0xFF
                if (stub > 0) {
                    stubbornLevel[idx] = 0
                    totalStubbornWeight = (totalStubbornWeight - stub.toLong()).coerceAtLeast(0L)
                    totalVaporized += stub
                    pixelChanged = true
                }
                val curA = (pixels[idx] ushr 24) and 0xFF
                if (curA > 0) {
                    pixels[idx] = 0
                    totalAlphaWeight = (totalAlphaWeight - curA.toLong()).coerceAtLeast(0L)
                    totalVaporized += curA
                    pixelChanged = true
                }
                val washW = washWaterLevel[idx].toInt() and 0xFF
                if (washW > 0) {
                    washWaterLevel[idx] = 0
                    totalWashWaterWeight = (totalWashWaterWeight - washW.toLong()).coerceAtLeast(0L)
                    totalVaporized += washW
                    pixelChanged = true
                }
                if (smooth > 0.12f) {
                    val uvFlash = (128f * smooth).toInt().coerceIn(0, 140)
                    if (depositResidue(idx, kind = 3, targetLevel = uvFlash)) {
                        pixelChanged = true
                    }
                }
                if (pixelChanged) {
                    compositePixel(idx)
                    modified = true
                }
            }
        }
        if (modified) dirtyForUpload = true
        return totalVaporized
    }

    /**
     * Smoothly evaporates short-lived water sheen & bio-foam suds over ~3.2–3.8 seconds.
     * Note: Persistent diluted floor [washWaterLevel] does NOT evaporate — it must be mopped dry!
     */
    fun tickResidueDecay(dtSeconds: Float): Boolean {
        if (residueActiveCount <= 0) return false
        decayAccum += dtSeconds
        if (decayAccum < 0.22f) return false
        val stepSec = decayAccum
        decayAccum = 0f

        val waterStep = max(12, (stepSec * 52f).toInt())
        val foamStep = max(10, (stepSec * 44f).toInt())
        val uvDryStep = max(18, (stepSec * 92f).toInt())
        var active = 0
        var changed = false

        for (i in residueLevel.indices) {
            val cur = residueLevel[i].toInt() and 0xFF
            if (cur == 0) continue
            val kind = residueKind[i].toInt()
            val dec = when (kind) {
                2 -> foamStep
                3 -> uvDryStep
                else -> waterStep
            }
            val next = (cur - dec).coerceAtLeast(0)
            residueLevel[i] = next.toByte()
            if (next == 0) {
                residueKind[i] = 0
            } else {
                active++
            }
            compositePixel(i)
            changed = true
        }
        residueActiveCount = active
        if (changed) dirtyForUpload = true
        return changed
    }

    private fun depositResidue(idx: Int, kind: Int, targetLevel: Int): Boolean {
        if (targetLevel <= 6) return false
        val prev = residueLevel[idx].toInt() and 0xFF
        val prevKind = residueKind[idx].toInt()
        if (targetLevel <= prev && prevKind == kind) return false
        if (prev == 0) residueActiveCount++
        val nextLevel = if (prevKind == 2 && kind == 1) {
            targetLevel.coerceIn(10, 115)
        } else {
            max(prev, targetLevel).coerceAtMost(255)
        }
        residueLevel[idx] = nextLevel.toByte()
        residueKind[idx] = kind.toByte()
        return true
    }

    private fun compositePixel(idx: Int) {
        val washW = washWaterLevel[idx].toInt() and 0xFF
        val blood = pixels[idx]
        val bA = (blood ushr 24) and 0xFF
        val stub = stubbornLevel[idx].toInt() and 0xFF
        val res = residueLevel[idx].toInt() and 0xFF

        if (washW == 0 && bA == 0 && stub == 0 && res == 0) {
            displayPixels[idx] = 0
            return
        }

        // Fast path: standard blood only (zero extra overhead)
        if (washW == 0 && stub == 0 && res == 0) {
            displayPixels[idx] = blood
            return
        }

        var outR = 0
        var outG = 0
        var outB = 0
        var outA = 0

        // Layer 1: High-visibility glossy crimson-rose floor wash-water puddle (unmistakable cue -> Cyber Vac-X9!)
        if (washW > 0) {
            outR = 202
            outG = 74
            outB = 96
            outA = (washW * 0.88f).toInt().coerceIn(34, 172)
        }

        // Layer 2: Thick crimson arterial blood
        if (bA > 0) {
            val bR = (blood ushr 16) and 0xFF
            val bG = (blood ushr 8) and 0xFF
            val bB = blood and 0xFF
            if (outA == 0) {
                outR = bR; outG = bG; outB = bB; outA = bA
            } else {
                val mix = (bA / 255f).coerceIn(0f, 1f)
                outR = (outR + (bR - outR) * mix).toInt()
                outG = (outG + (bG - outG) * mix).toInt()
                outB = (outB + (bB - outB) * mix).toInt()
                outA = max(outA, bA)
            }
        }

        // Layer 3: Stubborn coagulated / frozen cracked mahogany-rust crust (high-contrast scab -> readable even on Ep 3 black marble!)
        if (stub > 0) {
            val sMix = (stub / 255f).coerceIn(0f, 0.94f)
            val grain = (((idx * 2654435761L) ushr 24) and 0x1FL).toInt()
            val isEdgeRim = stub in 56..172
            val sR = if (isEdgeRim) 128 + grain else 72 + grain
            val sG = if (isEdgeRim) 42 + (grain / 2) else 22 + (grain / 3)
            val sB = if (isEdgeRim) 24 + (grain / 3) else 18 + (grain / 4)
            if (outA == 0) {
                outR = sR; outG = sG; outB = sB; outA = stub
            } else {
                outR = (outR + (sR - outR) * sMix).toInt()
                outG = (outG + (sG - outG) * sMix).toInt()
                outB = (outB + (sB - outB) * sMix).toInt()
                outA = max(outA, stub)
            }
        }

        // Layer 4: Evaporating glossy water sheen (1=icy white), effervescent bio-foam suds (2=vivid Acid Bio-Lime!), or cyber UV-dry shimmer (3=emerald)
        if (res > 0) {
            val kind = residueKind[idx].toInt()
            val rR: Int
            val rG: Int
            val rB: Int
            when (kind) {
                2 -> { rR = 178; rG = 255; rB = 132 }
                3 -> { rR = 68; rG = 248; rB = 204 }
                else -> {
                    rR = if (bA > 20 || washW > 20) 196 else 196
                    rG = if (bA > 20 || washW > 20) 142 else 224
                    rB = if (bA > 20 || washW > 20) 158 else 242
                }
            }
            if (outA == 0) {
                outR = rR; outG = rG; outB = rB; outA = res
            } else {
                val mix = (res / 255f).coerceIn(0f, 0.74f)
                outR = (outR + (rR - outR) * mix).toInt()
                outG = (outG + (rG - outG) * mix).toInt()
                outB = (outB + (rB - outB) * mix).toInt()
                outA = max(outA, res)
            }
        }

        displayPixels[idx] = packArgb(
            outA.coerceIn(0, 255),
            outR.coerceIn(0, 255),
            outG.coerceIn(0, 255),
            outB.coerceIn(0, 255),
        )
    }

    private fun sampleBilinear(src: IntArray, sw: Int, sh: Int, u: Float, v: Float): Int {
        val fx = (u * (sw - 1)).coerceIn(0f, (sw - 1).toFloat())
        val fy = (v * (sh - 1)).coerceIn(0f, (sh - 1).toFloat())
        val x0 = floor(fx).toInt()
        val y0 = floor(fy).toInt()
        val x1 = min(sw - 1, x0 + 1)
        val y1 = min(sh - 1, y0 + 1)
        val tx = fx - x0
        val ty = fy - y0

        val c00 = src[y0 * sw + x0]
        val c10 = src[y0 * sw + x1]
        val c01 = src[y1 * sw + x0]
        val c11 = src[y1 * sw + x1]

        fun bilerp(shift: Int): Int {
            val v00 = (c00 ushr shift) and 0xFF
            val v10 = (c10 ushr shift) and 0xFF
            val v01 = (c01 ushr shift) and 0xFF
            val v11 = (c11 ushr shift) and 0xFF
            val top = v00 + (v10 - v00) * tx
            val bot = v01 + (v11 - v01) * tx
            return (top + (bot - top) * ty).toInt().coerceIn(0, 255)
        }
        return packArgb(bilerp(24), bilerp(16), bilerp(8), bilerp(0))
    }

    private fun blendPixelMax(x: Int, y: Int, newColor: Int, newAlpha: Int) {
        val idx = y * width + x
        val old = pixels[idx]
        val oldAlpha = (old ushr 24) and 0xFF
        if (newAlpha > oldAlpha) {
            totalAlphaWeight += (newAlpha - oldAlpha).toLong()
            pixels[idx] = newColor
            compositePixel(idx)
        }
    }

    private fun bloodColorForNormalizedRadius(dNorm: Float, alpha: Int): Int {
        val rim = dNorm.coerceIn(0f, 1f)
        val r = (138f - rim * 62f).toInt().coerceIn(30, 180)
        val g = (10f - rim * 5f).toInt().coerceIn(3, 24)
        val b = (14f - rim * 6f).toInt().coerceIn(4, 28)
        return packArgb(alpha, r, g, b)
    }

    companion object {
        const val SMEAR_THRESHOLD = 0.92f
        const val DRY_BLOOD_VAC_BLOCK_THRESHOLD = 42
        const val DIRT_ABSORB_PER_ALPHA = 0.0000010f

        fun packArgb(a: Int, r: Int, g: Int, b: Int): Int =
            ((a and 0xFF) shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)
    }
}
