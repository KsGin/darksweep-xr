package com.pico.crimescenecleaner.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.Text

/**
 * Game-First Diegetic Tactical HUD Design System for DarkSweep XR (暗网清道夫 XR).
 * Built around high-contrast Neo-Noir cyberdeck optics: smooth curved-corner viewfinder brackets,
 * subtle holographic grid/scanline backdrops, segmented tactical energy bars, circular radial
 * completion rings, and double-bezel octagonal verdict stamps — 100% SpatialUI compliant.
 */
object DarkSweepPalette {
    val ObsidianBase = Color(0xFF060A11).copy(alpha = 0.965f) // design-style: fixed-figma-color darksweep-hud
    val DeckOverlay = Color(0xFF080D16).copy(alpha = 0.97f) // design-style: fixed-figma-color darksweep-hud
    val SurfaceCard = Color(0xFF0F1826).copy(alpha = 0.88f) // design-style: fixed-figma-color darksweep-hud
    val SurfaceCardAlt = Color(0xFF142032).copy(alpha = 0.90f) // design-style: fixed-figma-color darksweep-hud
    val SurfaceRow = Color(0xFF162438).copy(alpha = 0.82f) // design-style: fixed-figma-color darksweep-hud
    val SurfaceElevated = Color(0xFF1A2A40).copy(alpha = 0.94f) // design-style: fixed-figma-color darksweep-hud
    val SurfaceButton = Color(0xFF17263A) // design-style: fixed-figma-color darksweep-hud
    val SurfaceButtonActive = Color(0xFF1E3A56) // design-style: fixed-figma-color darksweep-hud
    val SurfaceButtonDisabled = Color(0xFF0E1622) // design-style: fixed-figma-color darksweep-hud
    val SurfaceSuccess = Color(0xFF0A241B).copy(alpha = 0.90f) // design-style: fixed-figma-color darksweep-hud
    val SurfaceDanger = Color(0xFF2B0F16).copy(alpha = 0.90f) // design-style: fixed-figma-color darksweep-hud
    val SurfaceInfo = Color(0xFF0B1F32).copy(alpha = 0.88f) // design-style: fixed-figma-color darksweep-hud
    val SurfaceWarning = Color(0xFF33200B).copy(alpha = 0.88f) // design-style: fixed-figma-color darksweep-hud
    val SurfaceViolet = Color(0xFF27173E).copy(alpha = 0.88f) // design-style: fixed-figma-color darksweep-hud
    val SurfaceCyanDeep = Color(0xFF0C3147).copy(alpha = 0.88f) // design-style: fixed-figma-color darksweep-hud
    val SurfaceEmeraldDeep = Color(0xFF0E3326).copy(alpha = 0.88f) // design-style: fixed-figma-color darksweep-hud
    val GaugeTrack = Color(0xFF1C2B40) // design-style: fixed-figma-color darksweep-hud
    val Hairline = Color(0xFF94A3B8).copy(alpha = 0.16f) // design-style: fixed-figma-color darksweep-hud
    val Scanline = Color(0xFF38BDF8).copy(alpha = 0.032f) // design-style: fixed-figma-color darksweep-hud
    val GridLine = Color(0xFF94A3B8).copy(alpha = 0.045f) // design-style: fixed-figma-color darksweep-hud
    val ThresholdMark = Color(0xFFFFFFFF).copy(alpha = 0.92f) // design-style: fixed-figma-color darksweep-hud

    val TextPrimary = Color(0xFFF4F7FB) // design-style: fixed-figma-color darksweep-hud
    val TextSecondary = Color(0xFFA2B4CA) // design-style: fixed-figma-color darksweep-hud
    val TextMuted = Color(0xFF64768E) // design-style: fixed-figma-color darksweep-hud

    val Cyan = Color(0xFF38BDF8) // design-style: fixed-figma-color darksweep-hud
    val SkyBlue = Color(0xFF60A5FA) // design-style: fixed-figma-color darksweep-hud
    val Emerald = Color(0xFF34D399) // design-style: fixed-figma-color darksweep-hud
    val EmeraldCta = Color(0xFF10B981) // design-style: fixed-figma-color darksweep-hud
    val EmeraldOnCta = Color(0xFF03150E) // design-style: fixed-figma-color darksweep-hud
    val EmeraldTint = Color(0xFF34D399).copy(alpha = 0.16f) // design-style: fixed-figma-color darksweep-hud
    val Amber = Color(0xFFFBBF24) // design-style: fixed-figma-color darksweep-hud
    val AmberHot = Color(0xFFF59E0B) // design-style: fixed-figma-color darksweep-hud
    val Crimson = Color(0xFFF87171) // design-style: fixed-figma-color darksweep-hud
    val Violet = Color(0xFFC084FC) // design-style: fixed-figma-color darksweep-hud
    val Lime = Color(0xFFA3E635) // design-style: fixed-figma-color darksweep-hud
}

@Composable
fun tacticalButtonColors(
    container: Color = DarkSweepPalette.SurfaceButton,
    content: Color = DarkSweepPalette.TextPrimary,
) = ButtonDefaults.buttonColors(
    containerColor = container,
    contentColor = content,
)

/**
 * Diegetic Cyberdeck Shell with Canvas-drawn curved viewfinder corner accents that match
 * the rounded clip geometry cleanly (zero corner clipping!), subtle inner hairline outline,
 * micro-grid / scanline texture, and top/bottom telemetry trim rails.
 */
@Composable
fun CyberdeckFrame(
    accent: Color,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 14.dp,
    bracketLength: Dp = 16.dp,
    showGrid: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(DarkSweepPalette.ObsidianBase)
            .drawBehind {
                val w = size.width
                val h = size.height
                val crPx = cornerRadius.toPx()

                // Subtle tactical micro-grid + scanlines (pure Canvas HUD texture, zero clutter)
                if (showGrid) {
                    val step = 36.dp.toPx()
                    var x = step
                    while (x < w) {
                        drawLine(DarkSweepPalette.GridLine, Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
                        x += step
                    }
                    var y = step
                    while (y < h) {
                        drawLine(DarkSweepPalette.GridLine, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
                        y += step
                    }
                    val scanStep = 8.dp.toPx()
                    var sy = scanStep
                    while (sy < h) {
                        drawLine(DarkSweepPalette.Scanline, Offset(0f, sy), Offset(w, sy), strokeWidth = 1f)
                        sy += scanStep
                    }
                }

                // Subtle inner contour hairline framing the entire panel cleanly against bright 3D scenes
                val inset = 2.dp.toPx()
                val innerR = (crPx - inset).coerceAtLeast(4f)
                drawRoundRect(
                    color = accent.copy(alpha = 0.22f),
                    topLeft = Offset(inset, inset),
                    size = Size(w - inset * 2f, h - inset * 2f),
                    cornerRadius = CornerRadius(innerR, innerR),
                    style = Stroke(width = 1.dp.toPx()),
                )

                // Top & bottom subtle center telemetry glow bars
                val railInset = (crPx + bracketLength.toPx() + 18.dp.toPx()).coerceAtMost(w * 0.28f)
                drawLine(
                    color = accent.copy(alpha = 0.65f),
                    start = Offset(railInset, inset),
                    end = Offset(w - railInset, inset),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = accent.copy(alpha = 0.28f),
                    start = Offset(w * 0.30f, h - inset),
                    end = Offset(w * 0.70f, h - inset),
                    strokeWidth = 1.5.dp.toPx(),
                    cap = StrokeCap.Round,
                )

                // Smooth curved corner viewfinder brackets following the exact rounded outer arc (zero clipping!)
                val bArm = bracketLength.toPx()
                val sw = 2.4.dp.toPx()
                val bCol = accent.copy(alpha = 0.92f)
                val arcR = innerR
                val stroke = Stroke(width = sw, cap = StrokeCap.Round)

                // Top-Left curved bracket
                val tl = Path().apply {
                    moveTo(inset, inset + arcR + bArm)
                    lineTo(inset, inset + arcR)
                    arcTo(Rect(inset, inset, inset + arcR * 2f, inset + arcR * 2f), 180f, 90f, false)
                    lineTo(inset + arcR + bArm, inset)
                }
                drawPath(tl, color = bCol, style = stroke)

                // Top-Right curved bracket
                val tr = Path().apply {
                    moveTo(w - inset - arcR - bArm, inset)
                    lineTo(w - inset - arcR, inset)
                    arcTo(Rect(w - inset - arcR * 2f, inset, w - inset, inset + arcR * 2f), 270f, 90f, false)
                    lineTo(w - inset, inset + arcR + bArm)
                }
                drawPath(tr, color = bCol, style = stroke)

                // Bottom-Right curved bracket
                val br = Path().apply {
                    moveTo(w - inset, h - inset - arcR - bArm)
                    lineTo(w - inset, h - inset - arcR)
                    arcTo(Rect(w - inset - arcR * 2f, h - inset - arcR * 2f, w - inset, h - inset), 0f, 90f, false)
                    lineTo(w - inset - arcR - bArm, h - inset)
                }
                drawPath(br, color = bCol, style = stroke)

                // Bottom-Left curved bracket
                val bl = Path().apply {
                    moveTo(inset + arcR + bArm, h - inset)
                    lineTo(inset + arcR, h - inset)
                    arcTo(Rect(inset, h - inset - arcR * 2f, inset + arcR * 2f, h - inset), 90f, 90f, false)
                    lineTo(inset, h - inset - arcR - bArm)
                }
                drawPath(bl, color = bCol, style = stroke)
            },
        content = content,
    )
}

/**
 * Circular Radial Progress Instrument drawn cleanly via Canvas (Diegetic VR Game HUD).
 */
@Composable
fun RadialProgressRing(
    progress: Float,
    accent: Color,
    centerPrimary: String,
    centerSub: String,
    modifier: Modifier = Modifier,
    diameter: Dp = 108.dp,
    strokeWidth: Dp = 8.dp,
) {
    val clamped = progress.coerceIn(0f, 1f)
    Box(
        modifier = Modifier
            .size(diameter)
            .then(modifier),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val sw = strokeWidth.toPx()
            val inset = sw * 0.65f
            val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
            val topLeft = Offset(inset, inset)
            drawArc(
                color = DarkSweepPalette.GaugeTrack,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = sw, cap = StrokeCap.Butt),
            )
            if (clamped > 0.005f) {
                drawArc(
                    color = accent.copy(alpha = 0.24f),
                    startAngle = -90f,
                    sweepAngle = 360f * clamped,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = sw * 1.85f, cap = StrokeCap.Round),
                )
                drawArc(
                    color = accent,
                    startAngle = -90f,
                    sweepAngle = 360f * clamped,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = sw, cap = StrokeCap.Round),
                )
            }
            val innerInset = sw * 1.75f
            drawArc(
                color = accent.copy(alpha = 0.18f),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(innerInset, innerInset),
                size = Size(size.width - innerInset * 2f, size.height - innerInset * 2f),
                style = Stroke(width = 1.dp.toPx()),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = centerPrimary,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = accent,
                maxLines = 1,
                textAlign = TextAlign.Center,
            )
            Text(
                text = centerSub,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = DarkSweepPalette.TextSecondary,
                maxLines = 1,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * Segmented Tactical Energy Cell Bar (replaces plain progress bars with discrete cyberdeck cells).
 */
@Composable
fun SegmentedTelemetryBar(
    progress: Float,
    fillColor: Color,
    modifier: Modifier = Modifier,
    segments: Int = 14,
    height: Dp = 8.dp,
    thresholdRatio: Float? = null,
) {
    val clamped = progress.coerceIn(0f, 1f)
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height),
    ) {
        val gap = 3.dp.toPx()
        val segW = ((size.width - gap * (segments - 1)) / segments).coerceAtLeast(2f)
        val filledFloat = clamped * segments
        for (i in 0 until segments) {
            val x = i * (segW + gap)
            val cellFill = (filledFloat - i).coerceIn(0f, 1f)
            drawRect(
                color = DarkSweepPalette.GaugeTrack,
                topLeft = Offset(x, 0f),
                size = Size(segW, size.height),
            )
            if (cellFill > 0.05f) {
                drawRect(
                    color = fillColor.copy(alpha = 0.48f + 0.52f * cellFill),
                    topLeft = Offset(x, 0f),
                    size = Size(segW * cellFill, size.height),
                )
            }
        }
        if (thresholdRatio != null) {
            val tx = (thresholdRatio.coerceIn(0.05f, 0.96f) * size.width)
            drawLine(
                color = DarkSweepPalette.ThresholdMark,
                start = Offset(tx, -2.dp.toPx()),
                end = Offset(tx, size.height + 2.dp.toPx()),
                strokeWidth = 2.dp.toPx(),
            )
        }
    }
}

/**
 * Double-Bezel Chamfered Octagonal Rank Medallion Stamp for Mission Verdict (S / A / B / C / F).
 * Renders ONLY the iconic rank letter + short 1-line centered code tag inside the octagon so
 * multi-word Chinese verdict captions NEVER wrap or collide with the chamfered border!
 */
@Composable
fun RankMedallionStamp(
    gradeLetter: String,
    verdictLabel: String,
    accent: Color,
    modifier: Modifier = Modifier,
    sizeDp: Dp = 148.dp,
) {
    Box(
        modifier = Modifier
            .size(sizeDp)
            .then(modifier),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            fun octPath(pad: Float): Path {
                val aw = w - pad * 2f
                val ah = h - pad * 2f
                val cut = aw * 0.25f
                return Path().apply {
                    moveTo(pad + cut, pad)
                    lineTo(pad + aw - cut, pad)
                    lineTo(pad + aw, pad + cut)
                    lineTo(pad + aw, pad + ah - cut)
                    lineTo(pad + aw - cut, pad + ah)
                    lineTo(pad + cut, pad + ah)
                    lineTo(pad, pad + ah - cut)
                    lineTo(pad, pad + cut)
                    close()
                }
            }
            val outer = octPath(3.dp.toPx())
            val inner = octPath(11.dp.toPx())
            // Soft outer neon halo + tinted fill + crisp bezel stroke + technical inner reticle
            drawPath(outer, color = accent.copy(alpha = 0.14f))
            drawPath(outer, color = accent.copy(alpha = 0.24f), style = Stroke(width = 7.dp.toPx()))
            drawPath(outer, color = accent.copy(alpha = 0.94f), style = Stroke(width = 2.4.dp.toPx()))
            drawPath(inner, color = accent.copy(alpha = 0.26f), style = Stroke(width = 1.dp.toPx()))
            // 4 short cardinal compass ticks
            val tickLen = 5.dp.toPx()
            val tCol = accent.copy(alpha = 0.65f)
            val tSw = 1.5.dp.toPx()
            drawLine(tCol, Offset(w * 0.5f, 3.dp.toPx()), Offset(w * 0.5f, 3.dp.toPx() + tickLen), tSw)
            drawLine(tCol, Offset(w * 0.5f, h - 3.dp.toPx() - tickLen), Offset(w * 0.5f, h - 3.dp.toPx()), tSw)
            drawLine(tCol, Offset(3.dp.toPx(), h * 0.5f), Offset(3.dp.toPx() + tickLen, h * 0.5f), tSw)
            drawLine(tCol, Offset(w - 3.dp.toPx() - tickLen, h * 0.5f), Offset(w - 3.dp.toPx(), h * 0.5f), tSw)
        }
        Column(
            modifier = Modifier.padding(horizontal = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = gradeLetter,
                fontSize = 54.sp,
                lineHeight = 56.sp,
                fontWeight = FontWeight.Black,
                fontFamily = FontFamily.Monospace,
                color = accent,
                maxLines = 1,
                textAlign = TextAlign.Center,
            )
            Text(
                text = verdictLabel,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 1.5.sp,
                color = DarkSweepPalette.TextPrimary.copy(alpha = 0.88f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
fun TacticalSectionCard(
    modifier: Modifier = Modifier,
    background: Color = DarkSweepPalette.SurfaceCard,
    accentBarColor: Color? = null,
    cornerRadius: Dp = 10.dp,
    horizontalPadding: Dp = 14.dp,
    verticalPadding: Dp = 10.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(cornerRadius))
            .background(background),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (accentBarColor != null) {
            Box(
                modifier = Modifier
                    .padding(start = 6.dp, top = 8.dp, bottom = 8.dp)
                    .width(3.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(2.dp))
                    .background(accentBarColor),
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = horizontalPadding, vertical = verticalPadding),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            content = content,
        )
    }
}

@Composable
fun TacticalGaugeBar(
    progress: Float,
    fillColor: Color,
    modifier: Modifier = Modifier,
    trackColor: Color = DarkSweepPalette.GaugeTrack,
    height: Dp = 7.dp,
    thresholdRatio: Float? = null,
) {
    SegmentedTelemetryBar(
        progress = progress,
        fillColor = fillColor,
        modifier = modifier,
        segments = 16,
        height = height,
        thresholdRatio = thresholdRatio,
    )
}

@Composable
fun TacticalStatusPill(
    label: String,
    accent: Color,
    modifier: Modifier = Modifier,
    dot: Boolean = true,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(accent.copy(alpha = 0.16f))
            .padding(horizontal = 9.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(accent),
            )
        }
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun TacticalKeyValueRow(
    label: String,
    value: String,
    valueColor: Color = DarkSweepPalette.TextPrimary,
    labelColor: Color = DarkSweepPalette.TextSecondary,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            fontSize = 15.sp,
            color = labelColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
