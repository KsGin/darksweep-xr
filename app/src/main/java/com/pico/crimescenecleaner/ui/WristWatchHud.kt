package com.pico.crimescenecleaner.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.crimescenecleaner.state.EpisodeCatalog
import com.pico.crimescenecleaner.state.GameStateSnapshot
import com.pico.crimescenecleaner.state.InspectionEngine
import com.pico.crimescenecleaner.state.MissionPhase
import com.pico.crimescenecleaner.state.PressureTier
import com.pico.crimescenecleaner.state.ToolType
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.Text
import kotlin.math.ceil

/**
 * Diegetic Forearm Cyberdeck HUD (480x220dp) for DarkSweep XR.
 * Designed for 0.2-second glance readability during VR combat/cleaning:
 *  - Left: Circular Radial Completion Ring + bold monospace countdown clock
 *  - Right: 4 high-contrast Objective Counter Tiles + dual segmented energy-cell gauges
 *  - Bottom: Slim 4-hotkey tactical trigger strip
 */
@Composable
fun WristWatchHud(
    state: GameStateSnapshot,
    onCycleTool: () -> Unit = {},
    onToggleUv: () -> Unit = {},
    onTriggerOvercharge: () -> Unit = {},
    onStepForward: () -> Unit = {},
    onTurnLeft: () -> Unit = {},
    onTurnRight: () -> Unit = {},
    onToggleTablet: () -> Unit = {},
) {
    val accentColor = when {
        state.readyForSafeExtraction -> DarkSweepPalette.Emerald
        state.pressureTier == PressureTier.CRITICAL_15S || state.pressureTier == PressureTier.EXPIRED -> DarkSweepPalette.Crimson
        state.pressureTier == PressureTier.SIREN_45S -> DarkSweepPalette.Amber
        else -> DarkSweepPalette.Cyan
    }
    val epSpec = EpisodeCatalog.byId(state.episodeId)
    val bloodThreshold = epSpec.inspectionRules.minBloodCleanedPercent
    val bodyOk = state.allBodiesExtracted
    val evidOk = state.evidenceCollected >= state.evidenceTotal
    val bloodOk = state.bloodCleanedPercent >= bloodThreshold
    val ocPct = (state.overchargeProgress * 100f).toInt().coerceIn(0, 100)

    val (modeLabel, modeAccent) = when {
        state.missionPhase == MissionPhase.EXTRACTING_GEAR -> "装备撤离" to DarkSweepPalette.Emerald
        state.missionPhase == MissionPhase.DRONE_INSPECTION -> "无人机扫描" to DarkSweepPalette.Crimson
        state.missionPhase == MissionPhase.BUSTED_TIMEOUT -> "行动锁定" to DarkSweepPalette.Crimson
        state.isOverchargeReady -> "闪蒸就绪" to DarkSweepPalette.Cyan
        state.bootBloodiness > 0.15f -> "鞋底沾血" to DarkSweepPalette.Crimson
        state.isOpticPingActive || state.cleanerSenseActive -> "义眼激活" to DarkSweepPalette.Violet
        state.uvLightOn -> "紫外扫描" to DarkSweepPalette.Amber
        else -> state.activeTool.shortTag to when (state.activeTool) {
            ToolType.WASHER -> DarkSweepPalette.Cyan
            ToolType.FOAM_GUN -> DarkSweepPalette.Lime
            ToolType.MOP -> DarkSweepPalette.SkyBlue
            ToolType.GRAV_PICKER -> DarkSweepPalette.Amber
        }
    }

    CyberdeckFrame(
        accent = accentColor,
        modifier = Modifier.fillMaxSize(),
        cornerRadius = 14.dp,
        bracketLength = 12.dp,
        showGrid = true,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 15.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Top Split Instrument Cluster: Left Radial Ring + Countdown | Right 4 Objective Modules + Gauges
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // LEFT INSTRUMENT: Radial Progress Ring + Big Digital Countdown
                Column(
                    modifier = Modifier
                        .width(120.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(10.dp))
                        .background(DarkSweepPalette.SurfaceCard)
                        .padding(vertical = 6.dp, horizontal = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    RadialProgressRing(
                        progress = state.overallPercent / 100f,
                        accent = accentColor,
                        centerPrimary = "${state.overallPercent}%",
                        centerSub = if (state.readyForSafeExtraction) "可撤离" else "清除度",
                        diameter = 86.dp,
                        strokeWidth = 7.dp,
                    )
                    Text(
                        text = if (state.timedModeEnabled) InspectionEngine.formatCountdown(state.remainingSeconds) else "FREE OPS",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Black,
                        fontFamily = FontFamily.Monospace,
                        color = accentColor,
                        maxLines = 1,
                    )
                }

                // RIGHT TELEMETRY: Status Header + 4 Instant-Glance Counters + Dual Segmented Bars
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    // Directive + Live Mode Pill
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "▸ ${state.currentObjectiveTitle}",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = DarkSweepPalette.Amber,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 6.dp),
                        )
                        TacticalStatusPill(label = modeLabel, accent = modeAccent)
                    }

                    // 4 Iconic Counter Tiles (Instant 0.2s Readability)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        WristObjCounter("遗体", "${state.bodiesExtracted}/${state.bodiesTotal}", bodyOk, Modifier.weight(1f))
                        WristObjCounter("证物", "${state.evidenceCollected}/${state.evidenceTotal}", evidOk, Modifier.weight(1f))
                        WristObjCounter("芯片", "${state.dataShardsCollected}/${state.dataShardsTotal}", state.dataShardsCollected >= state.dataShardsTotal, Modifier.weight(1f))
                        WristObjCounter("终端", if (state.mechanismCompleted) "已黑" else "待黑", state.mechanismCompleted, Modifier.weight(1f))
                    }

                    // Dual Segmented Energy Cell Gauges (Blood + Active Tool)
                    val (toolMetricName, toolMetricVal, toolBarRatio, toolBarColor) = when (state.activeTool) {
                        ToolType.FOAM_GUN -> QuadMetric("泡沫", "${(state.foamCanister * 100).toInt()}%", state.foamCanister, DarkSweepPalette.Lime)
                        ToolType.WASHER -> QuadMetric("水压", "${(state.washerPressure * 100).toInt()}%", state.washerPressure, DarkSweepPalette.Cyan)
                        ToolType.MOP -> QuadMetric("吸污", "${(state.mopDirtiness * 100).toInt()}%", state.activeToolDirtiness, if (state.activeToolDirtiness >= 0.85f) DarkSweepPalette.Crimson else DarkSweepPalette.SkyBlue)
                        ToolType.GRAV_PICKER -> QuadMetric("收纳", "${state.bagFillCount}/${state.bagCapacity}", state.bagFillCount.toFloat() / state.bagCapacity.coerceAtLeast(1), DarkSweepPalette.Amber)
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("血迹", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = DarkSweepPalette.TextSecondary)
                            SegmentedTelemetryBar(
                                progress = state.bloodCleanedPercent / 100f,
                                fillColor = if (bloodOk) DarkSweepPalette.Emerald else DarkSweepPalette.Crimson,
                                segments = 12,
                                height = 8.dp,
                                thresholdRatio = bloodThreshold / 100f,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "${state.bloodCleanedPercent}%",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                color = if (bloodOk) DarkSweepPalette.Emerald else DarkSweepPalette.TextPrimary,
                                modifier = Modifier.width(40.dp),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(toolMetricName, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = DarkSweepPalette.TextSecondary)
                            SegmentedTelemetryBar(
                                progress = toolBarRatio,
                                fillColor = toolBarColor,
                                segments = 12,
                                height = 8.dp,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = toolMetricVal,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                color = toolBarColor,
                                modifier = Modifier.width(40.dp),
                            )
                        }
                    }
                }
            }

            // Bottom Slim 4-Hotkey Tactical Dock
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val pingLabel = when {
                    state.isOpticPingActive -> "扫描中"
                    !state.isOpticPingReady -> "冷却${ceil(state.opticPingCooldownSec.toDouble()).toInt()}s"
                    else -> "义眼 [X]"
                }
                WristActionButton(
                    label = "装备 [A]",
                    modifier = Modifier.weight(1f),
                    containerColor = DarkSweepPalette.SurfaceButton,
                    contentColor = DarkSweepPalette.TextPrimary,
                    onClick = onCycleTool,
                )
                WristActionButton(
                    label = pingLabel,
                    modifier = Modifier.weight(1f),
                    containerColor = if (state.isOpticPingActive) DarkSweepPalette.SurfaceViolet else DarkSweepPalette.SurfaceButton,
                    contentColor = if (state.isOpticPingActive) DarkSweepPalette.Violet else DarkSweepPalette.TextPrimary,
                    onClick = onToggleUv,
                )
                WristActionButton(
                    label = if (state.isOverchargeReady) "⚡ 闪蒸就绪" else "过载 $ocPct%",
                    modifier = Modifier.weight(1.12f),
                    containerColor = if (state.isOverchargeReady) DarkSweepPalette.SurfaceCyanDeep else DarkSweepPalette.SurfaceButton,
                    contentColor = if (state.isOverchargeReady) DarkSweepPalette.Cyan else DarkSweepPalette.TextSecondary,
                    onClick = onTriggerOvercharge,
                )
                WristActionButton(
                    label = "终端 [Y]",
                    modifier = Modifier.weight(0.92f),
                    containerColor = DarkSweepPalette.SurfaceElevated,
                    contentColor = DarkSweepPalette.Amber,
                    onClick = onToggleTablet,
                )
            }
        }
    }
}

private data class QuadMetric(
    val title: String,
    val valueText: String,
    val ratio: Float,
    val accent: Color,
)

@Composable
private fun WristObjCounter(
    label: String,
    value: String,
    done: Boolean,
    modifier: Modifier = Modifier,
) {
    val accent = if (done) DarkSweepPalette.Emerald else DarkSweepPalette.Amber
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(7.dp))
            .background(if (done) DarkSweepPalette.SurfaceSuccess else DarkSweepPalette.SurfaceCard)
            .padding(horizontal = 6.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            color = DarkSweepPalette.TextSecondary,
            maxLines = 1,
        )
        Text(
            text = value,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            color = if (done) DarkSweepPalette.Emerald else DarkSweepPalette.TextPrimary,
            maxLines = 1,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(accent.copy(alpha = if (done) 0.90f else 0.35f)),
        )
    }
}

@Composable
private fun WristActionButton(
    label: String,
    modifier: Modifier = Modifier,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = Modifier.height(36.dp).then(modifier),
        shape = RoundedCornerShape(7.dp),
        colors = tacticalButtonColors(containerColor, contentColor),
        contentPadding = PaddingValues(horizontal = 5.dp, vertical = 2.dp),
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
