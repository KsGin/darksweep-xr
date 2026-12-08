package com.pico.crimescenecleaner.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.crimescenecleaner.locomotion.LocomotionMode
import com.pico.crimescenecleaner.state.CyberUpgrade
import com.pico.crimescenecleaner.state.EpisodeCatalog
import com.pico.crimescenecleaner.state.EpisodeSpec
import com.pico.crimescenecleaner.state.GameStateSnapshot
import com.pico.crimescenecleaner.state.InspectionEngine
import com.pico.crimescenecleaner.state.InspectionFailReason
import com.pico.crimescenecleaner.state.MissionPhase
import com.pico.crimescenecleaner.state.PressureTier
import com.pico.crimescenecleaner.state.ShiftGrade
import com.pico.crimescenecleaner.state.ToolType
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.Switch
import com.pico.spatial.ui.design.Text

private enum class CommandTab(val code: String, val label: String) {
    CONTRACTS("01", "暗网契约"),
    OPS("02", "现场态势"),
    ARMORY("03", "义体工坊"),
    SETTINGS("04", "战术设置"),
}

/**
 * Game-First Widescreen Tactical Command Console (960x600dp, 16:10 VR HUD) for DarkSweep XR.
 * Structured 4-tab diegetic holographic terminal with zero dead space and unified cyberdeck geometry:
 *   [01 暗网契约] Split-screen Contract Dossier Board (left mission cards + right visual brief & launch CTA)
 *   [02 现场态势 / 结案报告] Split-screen Radial Telemetry Deck or NCPD Octagonal Forensic Verdict Dossier
 *   [03 义体工坊] 2-column Black-Market Cyberware Armory Grid
 *   [04 战术设置] Dedicated VR Comfort, Locomotion, Audio, Rules & Controller Quick-Reference
 */
@Composable
fun BriefingTabletUi(
    state: GameStateSnapshot,
    episodeSpec: EpisodeSpec = EpisodeCatalog.byId(state.episodeId),
    qaForcedTab: String? = null,
    onSelectEpisode: (String) -> Unit,
    onStartOrResume: () -> Unit,
    onSelectTool: (ToolType) -> Unit,
    onToggleUv: () -> Unit,
    onToggleLocomotionMode: (LocomotionMode) -> Unit,
    onToggleComfortVignette: (Boolean) -> Unit,
    onToggleSnapTurn: (Boolean) -> Unit,
    onToggleMute: (Boolean) -> Unit,
    onToggleTimedMode: (Boolean) -> Unit,
    onCompleteShift: () -> Unit,
    onResetShift: (Boolean) -> Unit,
    onToggleOnboarding: (Boolean) -> Unit = {},
    onToggleRushMode: (Boolean) -> Unit = {},
    onRerollRush: () -> Unit = {},
    onPurchaseUpgrade: (CyberUpgrade) -> Unit = {},
) {
    val defaultTab = when {
        state.missionPhase == MissionPhase.INTRO_BRIEFING -> CommandTab.CONTRACTS
        else -> CommandTab.OPS
    }
    var activeTab by rememberSaveable { mutableStateOf(defaultTab) }

    LaunchedEffect(state.missionPhase, qaForcedTab) {
        activeTab = when (qaForcedTab?.lowercase()) {
            "contracts" -> CommandTab.CONTRACTS
            "ops" -> CommandTab.OPS
            "armory" -> CommandTab.ARMORY
            "settings" -> CommandTab.SETTINGS
            else -> when (state.missionPhase) {
                MissionPhase.INTRO_BRIEFING -> CommandTab.CONTRACTS
                else -> CommandTab.OPS
            }
        }
    }

    val statusAccent = when (state.missionPhase) {
        MissionPhase.INTRO_BRIEFING -> DarkSweepPalette.Amber
        MissionPhase.EXTRACTING_GEAR -> DarkSweepPalette.Emerald
        MissionPhase.COMPLETED_FAIL, MissionPhase.BUSTED_TIMEOUT -> DarkSweepPalette.Crimson
        MissionPhase.COMPLETED_PASS -> DarkSweepPalette.Emerald
        else -> when (state.pressureTier) {
            PressureTier.CRITICAL_15S, PressureTier.EXPIRED -> DarkSweepPalette.Crimson
            PressureTier.SIREN_45S -> DarkSweepPalette.Amber
            else -> if (state.readyForSafeExtraction) DarkSweepPalette.Emerald else DarkSweepPalette.Cyan
        }
    }

    CyberdeckFrame(
        accent = statusAccent,
        modifier = Modifier.fillMaxSize(),
        cornerRadius = 14.dp,
        bracketLength = 16.dp,
        showGrid = true,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 22.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 1. TOP COMMAND BAR: Wordmark + 4 Game Tabs + Credits Wallet
            CommandTopBar(
                state = state,
                statusAccent = statusAccent,
                activeTab = activeTab,
                onSelectTab = { activeTab = it },
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(DarkSweepPalette.Hairline),
            )

            // 2. MAIN WIDESCREEN BODY
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                when (activeTab) {
                    CommandTab.CONTRACTS -> ContractBoardTab(
                        state = state,
                        spec = episodeSpec,
                        onSelectEpisode = onSelectEpisode,
                        onStartShift = onStartOrResume,
                        onToggleRushMode = onToggleRushMode,
                        onRerollRush = onRerollRush,
                    )
                    CommandTab.OPS -> if (state.missionCompleted) {
                        VerdictDossierTab(
                            state = state,
                            spec = episodeSpec,
                            onSelectEpisode = onSelectEpisode,
                            onResetShift = onResetShift,
                            onResumeInspect = onStartOrResume,
                            onRerollRush = onRerollRush,
                            onOpenArmory = { activeTab = CommandTab.ARMORY },
                        )
                    } else if (state.missionPhase == MissionPhase.INTRO_BRIEFING) {
                        ContractBoardTab(
                            state = state,
                            spec = episodeSpec,
                            onSelectEpisode = onSelectEpisode,
                            onStartShift = onStartOrResume,
                            onToggleRushMode = onToggleRushMode,
                            onRerollRush = onRerollRush,
                        )
                    } else {
                        LiveOpsCommandTab(
                            state = state,
                            spec = episodeSpec,
                            onStartOrResume = onStartOrResume,
                            onSelectTool = onSelectTool,
                            onToggleUv = onToggleUv,
                            onCompleteShift = onCompleteShift,
                        )
                    }
                    CommandTab.ARMORY -> CyberwareArmoryTab(
                        state = state,
                        onPurchaseUpgrade = onPurchaseUpgrade,
                        onBack = { activeTab = defaultTab },
                    )
                    CommandTab.SETTINGS -> TacticalSettingsTab(
                        state = state,
                        spec = episodeSpec,
                        onToggleLocomotionMode = onToggleLocomotionMode,
                        onToggleComfortVignette = onToggleComfortVignette,
                        onToggleSnapTurn = onToggleSnapTurn,
                        onToggleMute = onToggleMute,
                        onToggleTimedMode = onToggleTimedMode,
                        onToggleOnboarding = onToggleOnboarding,
                        onResetShift = onResetShift,
                        onResume = onStartOrResume,
                    )
                }
            }
        }
    }
}

@Composable
private fun CommandTopBar(
    state: GameStateSnapshot,
    statusAccent: Color,
    activeTab: CommandTab,
    onSelectTab: (CommandTab) -> Unit,
) {
    val spec = EpisodeCatalog.byId(state.episodeId)
    val postExitExtraSec = if (state.missionPhase == MissionPhase.COMPLETED_PASS || state.missionPhase == MissionPhase.COMPLETED_FAIL) 15 * 60 else 0
    val clockStr = InspectionEngine.formatWorldClockHHMM(spec.caseStartMinuteOfDay, state.elapsedSeconds + postExitExtraSec)
    val cleanCaseId = spec.caseNumber.substringBefore("·").trim()

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Left Brand + Single Clean In-World Clock & Case ID (zero duplicate timestamps!)
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(28.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(statusAccent),
            )
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = "DARKSWEEP // OS",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Black,
                    fontFamily = FontFamily.Monospace,
                    color = DarkSweepPalette.TextPrimary,
                )
                Text(
                    text = "$clockStr  ·  $cleanCaseId",
                    fontSize = 13.sp,
                    fontFamily = FontFamily.Monospace,
                    color = DarkSweepPalette.TextSecondary,
                )
            }
        }

        // Center 4-Tab Game Navigation Strip
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(DarkSweepPalette.SurfaceCard)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            CommandTab.entries.forEach { tab ->
                val isOpsDisabled = tab == CommandTab.OPS && state.missionPhase == MissionPhase.INTRO_BRIEFING
                val selected = activeTab == tab
                val label = if (tab == CommandTab.OPS && state.missionCompleted) "结案报告" else tab.label
                Button(
                    modifier = Modifier.height(40.dp),
                    enabled = !isOpsDisabled,
                    onClick = { onSelectTab(tab) },
                    shape = RoundedCornerShape(7.dp),
                    colors = tacticalButtonColors(
                        container = if (selected) statusAccent.copy(alpha = 0.24f) else Color.Transparent,
                        content = when {
                            selected -> statusAccent
                            isOpsDisabled -> DarkSweepPalette.TextMuted.copy(alpha = 0.80f)
                            else -> DarkSweepPalette.TextSecondary
                        },
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = "${tab.code} $label",
                        fontSize = 15.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                        color = when {
                            selected -> statusAccent
                            isOpsDisabled -> DarkSweepPalette.TextMuted.copy(alpha = 0.80f)
                            else -> DarkSweepPalette.TextSecondary
                        },
                    )
                }
            }
        }

        // Right Black-Market Credits Badge
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(DarkSweepPalette.SurfaceCardAlt)
                .padding(horizontal = 13.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "CR",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = DarkSweepPalette.TextSecondary,
            )
            Text(
                text = "${state.blackMarketCreditsUsd}",
                fontSize = 19.sp,
                fontWeight = FontWeight.Black,
                fontFamily = FontFamily.Monospace,
                color = DarkSweepPalette.Amber,
            )
        }
    }
}

// ==============================================================================
// TAB 01: DARKNET CONTRACT BOARD (Split-Screen Game Mission Dossier!)
// ==============================================================================
@Composable
private fun ContractBoardTab(
    state: GameStateSnapshot,
    spec: EpisodeSpec,
    onSelectEpisode: (String) -> Unit,
    onStartShift: () -> Unit,
    onToggleRushMode: (Boolean) -> Unit,
    onRerollRush: () -> Unit,
) {
    val isRush = state.rushContractBadge != null

    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // LEFT RAIL (37%): 4 Contract Dossier Cards + Random Rush High-Stakes Card
        Column(
            modifier = Modifier
                .weight(0.37f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "ACTIVE CONTRACTS // 契约列表",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = DarkSweepPalette.TextSecondary,
            )
            EpisodeCatalog.allEpisodes.forEach { ep ->
                val selected = !isRush && ep.id == spec.id
                val diffPips = "▪".repeat(ep.episodeNumber) + "▫".repeat((4 - ep.episodeNumber).coerceAtLeast(0))
                val shortName = ep.shortTabLabel.substringAfter("·", ep.shortTabLabel)
                Button(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    onClick = { onSelectEpisode(ep.id) },
                    shape = RoundedCornerShape(10.dp),
                    colors = tacticalButtonColors(
                        container = if (selected) DarkSweepPalette.SurfaceButtonActive else DarkSweepPalette.SurfaceCard,
                        content = if (selected) DarkSweepPalette.Amber else DarkSweepPalette.TextPrimary,
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(28.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(if (selected) DarkSweepPalette.Amber else DarkSweepPalette.TextMuted.copy(alpha = 0.35f)),
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "0${ep.episodeNumber} · $shortName",
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) DarkSweepPalette.Amber else DarkSweepPalette.TextPrimary,
                                    maxLines = 1,
                                )
                                Text(
                                    text = "${ep.mapSizeLabel.substringBefore(" ·")}  $diffPips",
                                    fontSize = 13.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = DarkSweepPalette.TextSecondary,
                                    maxLines = 1,
                                )
                            }
                        }
                        Text(
                            text = "${ep.basePayUsd}",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            color = if (selected) DarkSweepPalette.Emerald else DarkSweepPalette.TextSecondary,
                        )
                    }
                }
            }

            // High-Stakes Random Rush Card
            Button(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                onClick = { if (isRush) onRerollRush() else onToggleRushMode(true) },
                shape = RoundedCornerShape(10.dp),
                colors = tacticalButtonColors(
                    container = if (isRush) DarkSweepPalette.SurfaceEmeraldDeep else DarkSweepPalette.SurfaceInfo,
                    content = if (isRush) DarkSweepPalette.Emerald else DarkSweepPalette.Cyan,
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (isRush) "⚡ 换一笔随机急单" else "⚡ 暗网随机急单",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isRush) DarkSweepPalette.Emerald else DarkSweepPalette.Cyan,
                    )
                    Text(
                        text = "高倍赏金",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = DarkSweepPalette.Amber,
                    )
                }
            }
        }

        // RIGHT PANE (63%): Selected Mission Visual Dossier + Stat Chips + Keybinds + Launch CTA
        Column(
            modifier = Modifier
                .weight(0.63f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Hero Briefing Header Card (tight top-to-bottom rhythm + full 3-line backstory without truncation!)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(DarkSweepPalette.SurfaceCard)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TacticalStatusPill(label = spec.clientName, accent = DarkSweepPalette.Amber)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (state.timedModeEnabled) "限时 ${InspectionEngine.formatCountdown(state.remainingSeconds)}" else "自由模式",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                color = DarkSweepPalette.Cyan,
                            )
                            Text(
                                text = "+${spec.basePayUsd} CR",
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Black,
                                fontFamily = FontFamily.Monospace,
                                color = DarkSweepPalette.Emerald,
                            )
                        }
                    }

                    Text(
                        text = spec.title,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Black,
                        color = DarkSweepPalette.TextPrimary,
                    )

                    if (state.rushContractBadge != null || state.episodeBestBadge != null) {
                        Text(
                            text = state.rushContractBadge ?: "历史最佳：${state.episodeBestBadge}",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = DarkSweepPalette.Cyan,
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(DarkSweepPalette.Hairline),
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = spec.introHeadline,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = DarkSweepPalette.Amber,
                        lineHeight = 23.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = spec.introBackstory,
                        fontSize = 14.sp,
                        color = DarkSweepPalette.TextSecondary,
                        lineHeight = 20.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // 4 High-Contrast Visual Objective Telemetry Chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DossierStatChip("遗体转移", "${spec.bodyCount} 具", "封入玄关冷链箱", DarkSweepPalette.TextPrimary, Modifier.weight(1f))
                DossierStatChip("关键证物", "${spec.evidenceCount} 件", "全收零遗漏", DarkSweepPalette.Amber, Modifier.weight(1f))
                DossierStatChip(
                    "血迹底线",
                    "≥${spec.inspectionRules.minBloodCleanedPercent}%",
                    if (spec.hasStubbornClots) "需泡沫枪溶解" else "水枪+吸污仪",
                    DarkSweepPalette.Crimson,
                    Modifier.weight(1f),
                )
                DossierStatChip("监控 / 芯片", "+${spec.mechanismTimeBonusSec}s", "${spec.dataShardCount} 枚芯片", DarkSweepPalette.Cyan, Modifier.weight(1f))
            }

            // Keybind Glyph Bar + Giant High-Impact Launch CTA
            KeybindBarRow()

            Button(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                onClick = onStartShift,
                shape = RoundedCornerShape(10.dp),
                colors = tacticalButtonColors(
                    container = DarkSweepPalette.EmeraldCta,
                    content = DarkSweepPalette.EmeraldOnCta,
                ),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 4.dp),
            ) {
                Text(
                    text = if (state.missionPhase == MissionPhase.INTRO_BRIEFING) {
                        if (state.timedModeEnabled) {
                            "▶  接受契约 · 进入清理现场  [${InspectionEngine.formatCountdown(state.remainingSeconds)}]"
                        } else {
                            "▶  接受契约 · 自由探索模式"
                        }
                    } else {
                        "▶  返回当前清理现场"
                    },
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Black,
                    color = DarkSweepPalette.EmeraldOnCta,
                )
            }
        }
    }
}

// ==============================================================================
// TAB 02A: LIVE OPS COMMAND DECK (Active Gameplay Split-Screen!)
// ==============================================================================
@Composable
private fun LiveOpsCommandTab(
    state: GameStateSnapshot,
    spec: EpisodeSpec,
    onStartOrResume: () -> Unit,
    onSelectTool: (ToolType) -> Unit,
    onToggleUv: () -> Unit,
    onCompleteShift: () -> Unit,
) {
    val unlockedTools = ToolType.availableFor(state.foamGunUnlocked)
    val bloodThreshold = spec.inspectionRules.minBloodCleanedPercent
    val timerColor = when {
        !state.timedModeEnabled -> DarkSweepPalette.Cyan
        state.pressureTier == PressureTier.CRITICAL_15S || state.pressureTier == PressureTier.EXPIRED -> DarkSweepPalette.Crimson
        state.pressureTier == PressureTier.SIREN_45S -> DarkSweepPalette.Amber
        else -> DarkSweepPalette.Emerald
    }
    val ringColor = if (state.readyForSafeExtraction) DarkSweepPalette.Emerald else timerColor

    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // LEFT (36%): Hero Circular Completion Instrument + Digital Countdown + Active Directive
        Column(
            modifier = Modifier
                .weight(0.36f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(12.dp))
                .background(DarkSweepPalette.SurfaceCard)
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TacticalStatusPill(
                    label = if (state.readyForSafeExtraction) "已达撤离标准" else "现场清理作业中",
                    accent = ringColor,
                )
                Text(
                    text = state.episodeTitle,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = DarkSweepPalette.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }

            RadialProgressRing(
                progress = state.overallPercent / 100f,
                accent = ringColor,
                centerPrimary = "${state.overallPercent}%",
                centerSub = "总体清除率",
                diameter = 154.dp,
                strokeWidth = 11.dp,
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(DarkSweepPalette.SurfaceRow)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = if (state.timedModeEnabled) InspectionEngine.formatCountdown(state.remainingSeconds) else "FREE OPS",
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Black,
                    fontFamily = FontFamily.Monospace,
                    color = timerColor,
                )
                Text(
                    text = "▸ ${state.currentObjectiveTitle}",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = DarkSweepPalette.Amber,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }

        // RIGHT (64%): Balanced Live Telemetry Matrix + Equipment Strip + Action Bar
        Column(
            modifier = Modifier
                .weight(0.64f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Live Objective Progress Matrix (weight(1f) keeps spacing crisp with zero dead gaps!)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(DarkSweepPalette.SurfaceCard)
                    .padding(horizontal = 16.dp, vertical = 13.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                LiveMetricRow(
                    title = "血迹清除（底线 ≥${bloodThreshold}%）",
                    valueText = "${state.bloodCleanedPercent}%",
                    progress = state.bloodCleanedPercent / 100f,
                    accent = if (state.bloodCleanedPercent >= bloodThreshold) DarkSweepPalette.Emerald else DarkSweepPalette.Crimson,
                    thresholdRatio = bloodThreshold / 100f,
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(modifier = Modifier.weight(1f)) {
                        LiveMetricRow(
                            title = "遗体转移",
                            valueText = "${state.bodiesExtracted} / ${state.bodiesTotal}",
                            progress = state.bodiesExtracted.toFloat() / state.bodiesTotal.coerceAtLeast(1),
                            accent = if (state.allBodiesExtracted) DarkSweepPalette.Emerald else DarkSweepPalette.Amber,
                        )
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        LiveMetricRow(
                            title = "关键证物",
                            valueText = "${state.evidenceCollected} / ${state.evidenceTotal}",
                            progress = state.evidenceCollected.toFloat() / state.evidenceTotal.coerceAtLeast(1),
                            accent = if (state.evidenceCollected >= state.evidenceTotal) DarkSweepPalette.Emerald else DarkSweepPalette.Amber,
                        )
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(modifier = Modifier.weight(1f)) {
                        LiveMetricRow(
                            title = "暗网芯片（+${spec.dataShardValueCr} CR）",
                            valueText = "${state.dataShardsCollected} / ${state.dataShardsTotal}",
                            progress = state.dataShardsCollected.toFloat() / state.dataShardsTotal.coerceAtLeast(1),
                            accent = DarkSweepPalette.Amber,
                        )
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        LiveMetricRow(
                            title = "过载闪蒸能量",
                            valueText = "${(state.overchargeProgress * 100f).toInt()}%",
                            progress = state.overchargeProgress,
                            accent = if (state.isOverchargeReady) DarkSweepPalette.Cyan else DarkSweepPalette.SkyBlue,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(DarkSweepPalette.SurfaceRow)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    TacticalKeyValueRow(
                        label = "监控终端：${state.mechanismLabel}",
                        value = if (state.mechanismCompleted) "✓ 已覆写 (+${state.counterHackTimeAddedSec}s)" else "待黑入 (+${spec.mechanismTimeBonusSec}s)",
                        valueColor = if (state.mechanismCompleted) DarkSweepPalette.Emerald else DarkSweepPalette.Cyan,
                    )
                }
            }

            // Equipment Quick-Loadout Strip
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "TACTICAL LOADOUT // 作业装备",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = DarkSweepPalette.TextSecondary,
                    )
                    Button(
                        modifier = Modifier.height(36.dp),
                        onClick = onToggleUv,
                        shape = RoundedCornerShape(8.dp),
                        colors = tacticalButtonColors(
                            container = if (state.cleanerSenseActive) DarkSweepPalette.SurfaceViolet else DarkSweepPalette.SurfaceButton,
                            content = if (state.cleanerSenseActive) DarkSweepPalette.Violet else DarkSweepPalette.TextPrimary,
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = if (state.cleanerSenseActive) "义眼扫描：开启" else "义眼扫描 [X]",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (state.cleanerSenseActive) DarkSweepPalette.Violet else DarkSweepPalette.TextPrimary,
                        )
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    unlockedTools.forEach { tool ->
                        val active = state.activeTool == tool
                        val toolAccent = when (tool) {
                            ToolType.WASHER -> DarkSweepPalette.Cyan
                            ToolType.FOAM_GUN -> DarkSweepPalette.Lime
                            ToolType.MOP -> DarkSweepPalette.SkyBlue
                            ToolType.GRAV_PICKER -> DarkSweepPalette.Amber
                        }
                        Button(
                            modifier = Modifier.weight(1f).height(50.dp),
                            onClick = { onSelectTool(tool) },
                            shape = RoundedCornerShape(10.dp),
                            colors = tacticalButtonColors(
                                container = if (active) toolAccent.copy(alpha = 0.24f) else DarkSweepPalette.SurfaceButton,
                                content = if (active) toolAccent else DarkSweepPalette.TextSecondary,
                            ),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = tool.shortTag,
                                fontSize = 16.sp,
                                fontWeight = if (active) FontWeight.Black else FontWeight.SemiBold,
                                color = if (active) toolAccent else DarkSweepPalette.TextSecondary,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            // Bottom High-Impact Action Bar
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    modifier = Modifier.weight(1.15f).height(54.dp),
                    onClick = onCompleteShift,
                    shape = RoundedCornerShape(10.dp),
                    colors = tacticalButtonColors(
                        container = if (state.readyForSafeExtraction) DarkSweepPalette.EmeraldCta else DarkSweepPalette.SurfaceWarning,
                        content = if (state.readyForSafeExtraction) DarkSweepPalette.EmeraldOnCta else DarkSweepPalette.Amber,
                    ),
                ) {
                    Text(
                        text = if (state.readyForSafeExtraction) "✓  撤离并触发 NCPD 验收" else "强行提前撤离",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Black,
                        color = if (state.readyForSafeExtraction) DarkSweepPalette.EmeraldOnCta else DarkSweepPalette.Amber,
                    )
                }
                Button(
                    modifier = Modifier.weight(0.85f).height(54.dp),
                    onClick = onStartOrResume,
                    shape = RoundedCornerShape(10.dp),
                    colors = tacticalButtonColors(DarkSweepPalette.SurfaceButtonActive, DarkSweepPalette.TextPrimary),
                ) {
                    Text("▶  返回现场", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = DarkSweepPalette.TextPrimary)
                }
            }
        }
    }
}

// ==============================================================================
// TAB 02B: NCPD FORENSIC VERDICT & SETTLEMENT (Zero Dead Space + Crisp Medallion!)
// ==============================================================================
@Composable
private fun VerdictDossierTab(
    state: GameStateSnapshot,
    spec: EpisodeSpec,
    onSelectEpisode: (String) -> Unit,
    onResetShift: (Boolean) -> Unit,
    onResumeInspect: () -> Unit,
    onRerollRush: () -> Unit,
    onOpenArmory: () -> Unit,
) {
    val passed = state.missionPassed
    val rules = spec.inspectionRules
    val payout = InspectionEngine.computePayoutBreakdown(state, spec)
    val nextSpec = if (state.rushContractBadge == null) spec.nextEpisodeId?.let { EpisodeCatalog.byId(it) } else null
    val heroAccent = if (passed) DarkSweepPalette.Emerald else DarkSweepPalette.Crimson
    val medallionAccent = when (state.shiftGrade) {
        ShiftGrade.S -> DarkSweepPalette.Amber
        ShiftGrade.A -> DarkSweepPalette.Emerald
        ShiftGrade.B -> DarkSweepPalette.Cyan
        ShiftGrade.C -> DarkSweepPalette.SkyBlue
        ShiftGrade.F -> DarkSweepPalette.Crimson
    }
    val medallionCode = when (state.shiftGrade) {
        ShiftGrade.S -> "GHOST"
        ShiftGrade.A -> "CLEAN"
        ShiftGrade.B -> "CLEARED"
        ShiftGrade.C -> "PASSED"
        ShiftGrade.F -> "WANTED"
    }

    val bodyOk = state.allBodiesExtracted
    val evidOk = state.evidenceCollected >= state.evidenceTotal
    val bloodOk = state.bloodCleanedPercent >= rules.minBloodCleanedPercent
    val corePassedCount = (if (bodyOk) 1 else 0) + (if (evidOk) 1 else 0) + (if (bloodOk) 1 else 0)

    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // LEFT (37%): Balanced Verdict Seal Card (Header -> Double-Bezel Octagon -> Verdict Pill -> Outcome/Debt Card)
        Column(
            modifier = Modifier
                .weight(0.37f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(12.dp))
                .background(if (passed) DarkSweepPalette.SurfaceSuccess else DarkSweepPalette.SurfaceDanger)
                .padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // 1. Top Case Verdict Header
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                TacticalStatusPill(
                    label = if (passed) "NCPD CLEARED" else "NCPD LOCKDOWN",
                    accent = heroAccent,
                )
                Text(
                    text = if (passed) "巡检放行 · 结案" else "行动暴露 · 锁定",
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Black,
                    color = DarkSweepPalette.TextPrimary,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = "${state.episodeTitle}  ·  ${formatSeconds(state.elapsedSeconds)}",
                    fontSize = 13.sp,
                    fontFamily = FontFamily.Monospace,
                    color = DarkSweepPalette.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }

            // 2. Center Hero Octagonal Rank Stamp + Clean Centered Chinese Verdict Pill BELOW (zero text overflow!)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RankMedallionStamp(
                    gradeLetter = state.shiftGrade.letter,
                    verdictLabel = medallionCode,
                    accent = medallionAccent,
                    sizeDp = 148.dp,
                )
                Text(
                    text = state.shiftGrade.verdict,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = medallionAccent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }

            // 3. Bottom Structured Outcome & Buyout Debt Sub-Card (rich on BOTH pass and fail!)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(DarkSweepPalette.SurfaceCard)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (passed) {
                    val bonusTotal = payout.gradeBonusUsd + payout.speedBonusUsd + payout.dataShardBonusUsd
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text("本单赏金入账", fontSize = 13.sp, color = DarkSweepPalette.TextSecondary)
                            Text(
                                text = "基础 ${payout.basePayUsd} + 加成 $bonusTotal",
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                color = DarkSweepPalette.TextMuted,
                            )
                        }
                        Text(
                            text = "+${payout.totalEarnedUsd} CR",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Black,
                            fontFamily = FontFamily.Monospace,
                            color = DarkSweepPalette.Amber,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(DarkSweepPalette.Hairline),
                    )
                } else {
                    Text(
                        text = "检出致命破绽",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = DarkSweepPalette.Crimson,
                    )
                    Text(
                        text = state.failSummary ?: "警用无人机在现场检出未处理破绽",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = DarkSweepPalette.TextPrimary,
                        lineHeight = 19.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(DarkSweepPalette.Hairline),
                    )
                }
                val savingsDisplay = if (passed) payout.newSavingsUsd else payout.priorSavingsUsd
                val debtCleared = savingsDisplay >= payout.surgeryGoalUsd
                val savingsRatio = (savingsDisplay.toFloat() / payout.surgeryGoalUsd.coerceAtLeast(1)).coerceIn(0f, 1f)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("义体违约买断", fontSize = 12.sp, color = DarkSweepPalette.TextSecondary)
                    Text(
                        text = if (debtCleared) "✓ 已买断 (${savingsDisplay} CR)" else "$savingsDisplay / ${payout.surgeryGoalUsd} CR",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = if (debtCleared || passed) DarkSweepPalette.Emerald else DarkSweepPalette.TextSecondary,
                    )
                }
                SegmentedTelemetryBar(
                    progress = savingsRatio,
                    fillColor = if (debtCleared || passed) DarkSweepPalette.Emerald else DarkSweepPalette.Amber,
                    segments = 14,
                    height = 7.dp,
                )
            }
        }

        // RIGHT (63%): Structured Forensic Checklist Matrix + Debrief Card + Full-Width Action Bar (ZERO dead gaps!)
        Column(
            modifier = Modifier
                .weight(0.63f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 1. Forensic Checklist Matrix (weight(1f) + evenly expanded core rows — ZERO dead space under header!)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(DarkSweepPalette.SurfaceCard)
                    .padding(horizontal = 15.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "FORENSIC INSPECTION // NCPD 勘查清单",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = DarkSweepPalette.TextSecondary,
                    )
                    TacticalStatusPill(
                        label = "$corePassedCount / 3 必达项通过",
                        accent = if (corePassedCount == 3) DarkSweepPalette.Emerald else DarkSweepPalette.Crimson,
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(DarkSweepPalette.Hairline),
                )

                // 3 Primary Hard-Gate Forensic Rows expanding cleanly to fill available height
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ForensicCheckRow(
                        label = "遗体转移",
                        valueText = "${state.bodiesExtracted} / ${state.bodiesTotal}",
                        progress = state.bodiesExtracted.toFloat() / state.bodiesTotal.coerceAtLeast(1),
                        passed = bodyOk,
                        modifier = Modifier.weight(1f),
                    )
                    ForensicCheckRow(
                        label = "关键证物",
                        valueText = "${state.evidenceCollected} / ${state.evidenceTotal}",
                        progress = state.evidenceCollected.toFloat() / state.evidenceTotal.coerceAtLeast(1),
                        passed = evidOk,
                        modifier = Modifier.weight(1f),
                    )
                    ForensicCheckRow(
                        label = "血迹清除",
                        valueText = "${state.bloodCleanedPercent}%  (≥${rules.minBloodCleanedPercent}%)",
                        progress = state.bloodCleanedPercent / 100f,
                        passed = bloodOk,
                        thresholdRatio = rules.minBloodCleanedPercent / 100f,
                        modifier = Modifier.weight(1f),
                    )
                }

                // 2-Column Bonus & Scene Restoration Sub-Tiles
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(DarkSweepPalette.SurfaceRow)
                            .padding(horizontal = 11.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "监控终端覆写",
                            fontSize = 12.sp,
                            color = DarkSweepPalette.TextSecondary,
                            maxLines = 1,
                        )
                        Text(
                            text = if (state.mechanismCompleted) "✓ 已覆写 · +${spec.mechanismBonusUsd} CR" else "○ 未覆写（最高 A 级）",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (state.mechanismCompleted) DarkSweepPalette.Emerald else DarkSweepPalette.Amber,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(DarkSweepPalette.SurfaceRow)
                            .padding(horizontal = 11.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "暗网芯片 & 现场复原",
                            fontSize = 12.sp,
                            color = DarkSweepPalette.TextSecondary,
                            maxLines = 1,
                        )
                        Text(
                            text = "芯片 ${state.dataShardsCollected}/${state.dataShardsTotal} · 家具 ${state.furnitureRestored}/${state.furnitureTotal} · 垃圾 ${state.trashCollected}/${state.trashTotal}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            color = DarkSweepPalette.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // 2. Tactical Debrief / Retry Hint Card
            val debriefText = if (passed) {
                val ending = state.unlockedEnding
                if (ending != null) "【${ending.title}】${ending.epilogue}" else spec.nextEpisodeHook
            } else {
                when (state.failReason) {
                    InspectionFailReason.CAUGHT_ON_SITE_TIMEOUT -> "警笛响起后请尽快返回玄关按【EXIT】撤离，或在设置中切自由模式熟悉路线。"
                    InspectionFailReason.BODY_FOUND -> "使用【反重力拾取器】按侧键牵引全部 ${state.bodiesTotal} 具裹尸袋，放入玄关【暗网冷链箱】封箱。"
                    InspectionFailReason.EVIDENCE_FOUND -> "按左手 X 激活义眼扫描高亮提示，收齐现场全部 ${state.evidenceTotal} 件关键证物。"
                    InspectionFailReason.BLOOD_EXCEEDED_THRESHOLD -> if (state.foamGunUnlocked) "先用【泡沫枪】溶解顽固凝血，再用【水枪】冲散并用【吸污仪】吸干至 ≥${rules.minBloodCleanedPercent}%。" else "先用【水枪】冲散厚血泊，再用【脉冲吸污仪】彻底吸干至 ≥${rules.minBloodCleanedPercent}%。"
                    InspectionFailReason.NONE -> "完成遗体转移、关键证物回收且血迹清除达 ≥${rules.minBloodCleanedPercent}% 后再触发撤离。"
                }
            }
            TacticalSectionCard(
                background = DarkSweepPalette.SurfaceCardAlt,
                accentBarColor = if (passed) DarkSweepPalette.Cyan else DarkSweepPalette.Amber,
                horizontalPadding = 13.dp,
                verticalPadding = 10.dp,
            ) {
                Text(
                    text = if (passed) "NEXT INTEL // 后续情报" else "TACTICAL ADVICE // 复盘建议",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = if (passed) DarkSweepPalette.Cyan else DarkSweepPalette.Amber,
                )
                Text(
                    text = debriefText,
                    fontSize = 14.sp,
                    color = DarkSweepPalette.TextPrimary,
                    lineHeight = 20.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // 3. Full-Width Unified Tactical Action Bar (explicit RoundedCornerShape(10.dp) on every button!)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (passed && (nextSpec != null || state.rushContractBadge != null)) {
                    Button(
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        onClick = { if (state.rushContractBadge != null) onRerollRush() else nextSpec?.let { onSelectEpisode(it.id) } },
                        shape = RoundedCornerShape(10.dp),
                        colors = tacticalButtonColors(DarkSweepPalette.EmeraldCta, DarkSweepPalette.EmeraldOnCta),
                    ) {
                        Text(
                            text = if (state.rushContractBadge != null) "▶  接取下一笔随机急单" else "▶  进入下一单：${nextSpec!!.shortTabLabel}",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Black,
                            color = DarkSweepPalette.EmeraldOnCta,
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val isRetryPrimary = !(passed && (nextSpec != null || state.rushContractBadge != null))
                    Button(
                        modifier = Modifier
                            .weight(if (isRetryPrimary) 1.35f else 1f)
                            .height(50.dp),
                        onClick = { onResetShift(false) },
                        shape = RoundedCornerShape(10.dp),
                        colors = tacticalButtonColors(
                            container = if (isRetryPrimary) DarkSweepPalette.EmeraldCta else DarkSweepPalette.SurfaceButton,
                            content = if (isRetryPrimary) DarkSweepPalette.EmeraldOnCta else DarkSweepPalette.TextPrimary,
                        ),
                    ) {
                        Text(
                            text = if (passed) "重玩本关" else "▶  立即重试",
                            fontSize = 16.sp,
                            fontWeight = if (isRetryPrimary) FontWeight.Black else FontWeight.Bold,
                            color = if (isRetryPrimary) DarkSweepPalette.EmeraldOnCta else DarkSweepPalette.TextPrimary,
                        )
                    }
                    if (passed) {
                        Button(
                            modifier = Modifier.weight(1f).height(50.dp),
                            onClick = onResumeInspect,
                            shape = RoundedCornerShape(10.dp),
                            colors = tacticalButtonColors(DarkSweepPalette.SurfaceButton, DarkSweepPalette.Cyan),
                        ) {
                            Text("巡视现场", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = DarkSweepPalette.Cyan)
                        }
                    }
                    Button(
                        modifier = Modifier.weight(1f).height(50.dp),
                        onClick = onOpenArmory,
                        shape = RoundedCornerShape(10.dp),
                        colors = tacticalButtonColors(DarkSweepPalette.SurfaceButton, DarkSweepPalette.Amber),
                    ) {
                        Text("义体工坊", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = DarkSweepPalette.Amber)
                    }
                    Button(
                        modifier = Modifier.weight(0.95f).height(50.dp),
                        onClick = { onResetShift(true) },
                        shape = RoundedCornerShape(10.dp),
                        colors = tacticalButtonColors(DarkSweepPalette.SurfaceButton, DarkSweepPalette.TextSecondary),
                    ) {
                        Text("契约板", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = DarkSweepPalette.TextSecondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun ForensicCheckRow(
    label: String,
    valueText: String,
    progress: Float,
    passed: Boolean,
    modifier: Modifier = Modifier,
    thresholdRatio: Float? = null,
) {
    val accent = if (passed) DarkSweepPalette.Emerald else DarkSweepPalette.Crimson
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(DarkSweepPalette.SurfaceRow)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (passed) "✓" else "✕",
                fontSize = 13.sp,
                fontWeight = FontWeight.Black,
                color = accent,
            )
        }
        Text(
            text = label,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = DarkSweepPalette.TextPrimary,
            modifier = Modifier.width(74.dp),
            maxLines = 1,
        )
        SegmentedTelemetryBar(
            progress = progress,
            fillColor = accent,
            segments = 14,
            height = 8.dp,
            thresholdRatio = thresholdRatio,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = valueText,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            color = accent,
            textAlign = TextAlign.End,
            modifier = Modifier.width(126.dp),
            maxLines = 1,
        )
    }
}

// ==============================================================================
// TAB 03: BLACK-MARKET CYBERWARE ARMORY (2-Column Tactical Upgrade Grid!)
// ==============================================================================
@Composable
private fun CyberwareArmoryTab(
    state: GameStateSnapshot,
    onPurchaseUpgrade: (CyberUpgrade) -> Unit,
    onBack: () -> Unit,
) {
    val entries = CyberUpgrade.entries
    val ownedCount = entries.count { it in state.ownedUpgrades }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Armory Status Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(DarkSweepPalette.SurfaceInfo)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text("BLACK-MARKET CYBERWARE // 义体改装工坊", fontSize = 16.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Monospace, color = DarkSweepPalette.Cyan)
                Text("消耗黑市信用点 · 不影响买断债 · 所有关卡永久生效", fontSize = 13.sp, color = DarkSweepPalette.TextSecondary)
            }
            Text(
                text = "已同步 $ownedCount/${entries.size}   ·   余额 ${state.blackMarketCreditsUsd} CR",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = DarkSweepPalette.Amber,
            )
        }

        // 2-Column Upgrade Card Matrix
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            entries.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    pair.forEach { upg ->
                        val owned = upg in state.ownedUpgrades
                        val affordable = !owned && state.blackMarketCreditsUsd >= upg.costUsd
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (owned) DarkSweepPalette.SurfaceSuccess else DarkSweepPalette.SurfaceCard)
                                .padding(horizontal = 13.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .fillMaxHeight(0.75f)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(if (owned) DarkSweepPalette.Emerald else if (affordable) DarkSweepPalette.Amber else DarkSweepPalette.TextMuted.copy(alpha = 0.35f)),
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = upg.title,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (owned) DarkSweepPalette.Emerald else DarkSweepPalette.TextPrimary,
                                    maxLines = 1,
                                )
                                Text(
                                    text = upg.effectDesc,
                                    fontSize = 14.sp,
                                    color = DarkSweepPalette.TextSecondary,
                                    maxLines = 2,
                                    lineHeight = 19.sp,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Button(
                                modifier = Modifier.height(44.dp),
                                onClick = { if (affordable) onPurchaseUpgrade(upg) },
                                enabled = affordable,
                                shape = RoundedCornerShape(8.dp),
                                colors = tacticalButtonColors(
                                    container = when {
                                        owned -> DarkSweepPalette.EmeraldTint
                                        affordable -> DarkSweepPalette.SurfaceButtonActive
                                        else -> DarkSweepPalette.SurfaceButtonDisabled
                                    },
                                    content = when {
                                        owned -> DarkSweepPalette.Emerald
                                        affordable -> DarkSweepPalette.Amber
                                        else -> DarkSweepPalette.TextMuted
                                    },
                                ),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = if (owned) "✓ 已装" else "${upg.costUsd} CR",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    color = when {
                                        owned -> DarkSweepPalette.Emerald
                                        affordable -> DarkSweepPalette.Amber
                                        else -> DarkSweepPalette.TextMuted
                                    },
                                )
                            }
                        }
                    }
                    if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                }
            }
        }

        Button(
            modifier = Modifier.fillMaxWidth().height(50.dp),
            onClick = onBack,
            shape = RoundedCornerShape(10.dp),
            colors = tacticalButtonColors(DarkSweepPalette.SurfaceButtonActive, DarkSweepPalette.Cyan),
        ) {
            Text("返回战术总览", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = DarkSweepPalette.Cyan)
        }
    }
}

// ==============================================================================
// TAB 04: DEDICATED VR COMFORT, AUDIO & MISSION RULES SETTINGS
// ==============================================================================
@Composable
private fun TacticalSettingsTab(
    state: GameStateSnapshot,
    spec: EpisodeSpec,
    onToggleLocomotionMode: (LocomotionMode) -> Unit,
    onToggleComfortVignette: (Boolean) -> Unit,
    onToggleSnapTurn: (Boolean) -> Unit,
    onToggleMute: (Boolean) -> Unit,
    onToggleTimedMode: (Boolean) -> Unit,
    onToggleOnboarding: (Boolean) -> Unit,
    onResetShift: (Boolean) -> Unit,
    onResume: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Left Column: VR Locomotion & Comfort (evenly weighted toggle cards right beneath header!)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(12.dp))
                    .background(DarkSweepPalette.SurfaceCard)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("VR LOCOMOTION // 移动与防晕", fontSize = 14.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = DarkSweepPalette.Cyan)
                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(DarkSweepPalette.Hairline))
                Column(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SettingsToggleRow(
                        title = "抛物线瞬移模式",
                        subtitle = "关闭则切换左摇杆平滑行走",
                        checked = state.locomotionMode == LocomotionMode.TELEPORT,
                        modifier = Modifier.weight(1f),
                    ) { onToggleLocomotionMode(if (it) LocomotionMode.TELEPORT else LocomotionMode.COMFORT_SMOOTH) }
                    SettingsToggleRow(
                        title = "移动防晕动态暗角",
                        subtitle = "平滑行走时自动收缩周边视野",
                        checked = state.comfortVignetteEnabled,
                        modifier = Modifier.weight(1f),
                        onCheckedChange = onToggleComfortVignette,
                    )
                    SettingsToggleRow(
                        title = "右摇杆平滑连续转向",
                        subtitle = "关闭则使用 30° 防晕分段转向",
                        checked = !state.snapTurnEnabled,
                        modifier = Modifier.weight(1f),
                    ) { onToggleSnapTurn(!it) }
                }
            }

            // Right Column: Rules, Onboarding & Audio
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(12.dp))
                    .background(DarkSweepPalette.SurfaceCard)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("MISSION RULES & AUDIO // 行动与音频", fontSize = 14.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = DarkSweepPalette.Amber)
                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(DarkSweepPalette.Hairline))
                Column(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SettingsToggleRow(
                        title = "限时警笛压力模式",
                        subtitle = "关闭可不限时自由探索与练习",
                        checked = state.timedModeEnabled,
                        modifier = Modifier.weight(1f),
                        onCheckedChange = onToggleTimedMode,
                    )
                    SettingsToggleRow(
                        title = "新手语音与引导提示",
                        subtitle = "显示上沿步骤指引（当前：第${spec.episodeNumber}关）",
                        checked = state.onboardingEnabled,
                        modifier = Modifier.weight(1f),
                        onCheckedChange = onToggleOnboarding,
                    )
                    SettingsToggleRow(
                        title = "全局静音",
                        subtitle = "关闭环境声、工具音效与语音播报",
                        checked = state.audioMuted,
                        modifier = Modifier.weight(1f),
                        onCheckedChange = onToggleMute,
                    )
                }
            }
        }

        KeybindBarRow()

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                modifier = Modifier.weight(0.9f).height(50.dp),
                onClick = { onResetShift(false) },
                shape = RoundedCornerShape(10.dp),
                colors = tacticalButtonColors(DarkSweepPalette.SurfaceDanger, DarkSweepPalette.Crimson),
            ) {
                Text("重置当前关卡", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = DarkSweepPalette.Crimson)
            }
            Button(
                modifier = Modifier.weight(1.4f).height(50.dp),
                onClick = onResume,
                shape = RoundedCornerShape(10.dp),
                colors = tacticalButtonColors(DarkSweepPalette.SurfaceButtonActive, DarkSweepPalette.TextPrimary),
            ) {
                Text("保存并返回现场", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = DarkSweepPalette.TextPrimary)
            }
        }
    }
}

// ==============================================================================
// SHARED TACTICAL SUBCOMPONENTS
// ==============================================================================
@Composable
private fun KeybindBarRow() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(DarkSweepPalette.SurfaceCardAlt)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KeybindGlyph("侧键", "快抓/牵引")
        KeybindGlyph("扳机", "作业/交互")
        KeybindGlyph("A / B", "切工具")
        KeybindGlyph("X", "义眼扫描")
        KeybindGlyph("Y", "终端开关")
    }
}

@Composable
private fun DossierStatChip(
    label: String,
    bigValue: String,
    sub: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(DarkSweepPalette.SurfaceCard)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(text = label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = DarkSweepPalette.TextSecondary, maxLines = 1)
        Text(text = bigValue, fontSize = 22.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Monospace, color = accent, maxLines = 1)
        Text(text = sub, fontSize = 12.sp, color = DarkSweepPalette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun KeybindGlyph(key: String, action: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(5.dp))
                .background(DarkSweepPalette.SurfaceElevated)
                .padding(horizontal = 8.dp, vertical = 3.dp),
        ) {
            Text(text = key, fontSize = 12.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Monospace, color = DarkSweepPalette.Cyan)
        }
        Text(text = action, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = DarkSweepPalette.TextPrimary)
    }
}

@Composable
private fun LiveMetricRow(
    title: String,
    valueText: String,
    progress: Float,
    accent: Color,
    thresholdRatio: Float? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(text = title, fontSize = 14.sp, color = DarkSweepPalette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(text = valueText, fontSize = 15.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = accent)
        }
        SegmentedTelemetryBar(
            progress = progress,
            fillColor = accent,
            segments = 14,
            height = 8.dp,
            thresholdRatio = thresholdRatio,
        )
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(DarkSweepPalette.SurfaceRow)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = DarkSweepPalette.TextPrimary)
            Text(text = subtitle, fontSize = 13.sp, color = DarkSweepPalette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun formatSeconds(totalSec: Int): String {
    val m = (totalSec / 60).coerceAtLeast(0)
    val s = (totalSec % 60).coerceAtLeast(0)
    return "%02d:%02d".format(m, s)
}
