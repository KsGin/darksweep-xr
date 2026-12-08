package com.pico.crimescenecleaner.ui

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.pico.crimescenecleaner.core.EpisodeAnchorFactory
import com.pico.crimescenecleaner.ecs.ActiveSessionHolder
import com.pico.crimescenecleaner.ecs.CrimeSceneCoordinator
import com.pico.crimescenecleaner.ecs.CrimeSceneGameSystem
import com.pico.crimescenecleaner.scene.ApartmentSceneBuilder
import com.pico.crimescenecleaner.state.CareerProfileRepository
import com.pico.crimescenecleaner.state.CyberUpgrade
import com.pico.crimescenecleaner.state.EpisodeCatalog
import com.pico.crimescenecleaner.state.GameStateSnapshot
import com.pico.crimescenecleaner.state.GameStateStore
import com.pico.crimescenecleaner.state.RushContract
import com.pico.crimescenecleaner.state.RushContractGenerator
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.LookAtComponent
import com.pico.spatial.core.ecs.LookAtForwardDirection
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.attachmentPanelComponent
import com.pico.spatial.ui.foundation.content.panelSize
import com.pico.spatial.ui.foundation.dsl.registerSystem
import com.pico.spatial.ui.foundation.dsl.unregisterSystem
import com.pico.spatial.ui.platform.LocalHandControllerHaptic
import com.pico.spatial.ui.platform.LocalStageUpperLimbRenderModelManager
import com.pico.spatial.ui.platform.ability.UpperLimbRenderMode

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun CrimeSceneStage() {
    val context = LocalContext.current
    val haptic = LocalHandControllerHaptic.current
    val upperLimbManager = LocalStageUpperLimbRenderModelManager.current

    LaunchedEffect(Unit) {
        val activity = context.findActivity()
        if (activity != null &&
            ContextCompat.checkSelfPermission(activity, "com.picovr.permission.HAND_TRACKING") !=
            PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                activity,
                arrayOf("com.picovr.permission.HAND_TRACKING"),
                1001,
            )
        }
    }

    val careerRepo = remember(context) { CareerProfileRepository(context) }
    var careerProfile by remember(careerRepo) { mutableStateOf(careerRepo.load()) }
    var selectedEpisodeId by remember { mutableStateOf(EpisodeCatalog.defaultEpisode.id) }
    var activeRushContract by remember { mutableStateOf<RushContract?>(null) }
    var rushSeedCounter by remember { mutableStateOf(0L) }
    var campaignSavingsUsd by remember { mutableStateOf(careerProfile.surgerySavingsUsd) }
    var pendingQaMode by remember { mutableStateOf<String?>(null) }
    var pendingQaTool by remember { mutableStateOf<String?>(null) }
    var qaForcedTab by remember { mutableStateOf<String?>(null) }

    DisposableEffect(context) {
        val handleQaIntent: (Intent?) -> Unit = handle@{ intent ->
            if (intent == null) return@handle
            val targetEp = intent.getStringExtra("episode")
            val mode = intent.getStringExtra("mode") ?: "autoplay"
            val toolTag = intent.getStringExtra("tool")
            qaForcedTab = intent.getStringExtra("tab")
            if (mode == "rush") {
                val daily = RushContractGenerator.generateRandom(
                    seed = System.currentTimeMillis() + rushSeedCounter++,
                    availableEpisodeIds = if (!targetEp.isNullOrBlank()) listOf(EpisodeCatalog.byId(targetEp).id) else EpisodeCatalog.allEpisodes.map { it.id },
                )
                Log.i("CrimeSceneCleaner", "[QA_BROADCAST] Launching Rush Contract ${daily.contractCode} on ${daily.baseEpisodeId} (${daily.modifier.id})")
                pendingQaMode = "autoplay"
                pendingQaTool = null
                activeRushContract = daily
                selectedEpisodeId = daily.baseEpisodeId
                return@handle
            }
            if (activeRushContract != null) activeRushContract = null
            if (!targetEp.isNullOrBlank() && targetEp != selectedEpisodeId) {
                Log.i("CrimeSceneCleaner", "[QA_BROADCAST] Switching episode $selectedEpisodeId -> $targetEp (mode=$mode tool=$toolTag)")
                pendingQaMode = mode
                pendingQaTool = toolTag
                selectedEpisodeId = EpisodeCatalog.byId(targetEp).id
            } else {
                when (mode) {
                    "drone_showcase" -> ActiveSessionHolder.current?.requestQaDroneShowcase()
                    "intro_only" -> ActiveSessionHolder.current?.resetShift(showIntro = true)
                    "active_ops" -> ActiveSessionHolder.current?.requestQaActiveOps()
                    "verdict_fail" -> ActiveSessionHolder.current?.requestQaVerdictPreview(passed = false)
                    "verdict_pass" -> ActiveSessionHolder.current?.requestQaVerdictPreview(passed = true)
                    "tool_showcase" -> ActiveSessionHolder.current?.requestQaToolShowcase(toolTag ?: "washer")
                    "walk_pose" -> ActiveSessionHolder.current?.requestQaWalkPose(toolTag ?: "0,0,0")
                    "real_extract" -> ActiveSessionHolder.current?.requestQaRealExtract(holdAtSec = 0f)
                    "real_extract_mid" -> ActiveSessionHolder.current?.requestQaRealExtract(holdAtSec = 1.92f)
                    else -> ActiveSessionHolder.current?.requestLiveAutoPlaytest()
                }
            }
        }
        com.pico.crimescenecleaner.platform.QaIntentBus.listener = handleQaIntent
        val qaReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action != "com.pico.crimescenecleaner.QA_AUTOPLAY") return
                handleQaIntent(intent)
            }
        }
        runCatching {
            ContextCompat.registerReceiver(
                context,
                qaReceiver,
                IntentFilter("com.pico.crimescenecleaner.QA_AUTOPLAY"),
                ContextCompat.RECEIVER_EXPORTED,
            )
        }
        onDispose {
            com.pico.crimescenecleaner.platform.QaIntentBus.listener = null
            runCatching { context.unregisterReceiver(qaReceiver) }
        }
    }

    val stageKey = "${selectedEpisodeId}_${activeRushContract?.seed ?: 0L}"
    key(stageKey) {
        val rushNow = activeRushContract
        val episodeSpec = remember(stageKey) {
            val base = EpisodeCatalog.byId(selectedEpisodeId)
            rushNow?.applyToEpisodeSpec(base) ?: base
        }
        val anchors = remember(selectedEpisodeId) { EpisodeAnchorFactory.forEpisode(selectedEpisodeId) }
        val stateStore = remember(stageKey) {
            GameStateStore(
                GameStateSnapshot.forEpisodeIntro(
                    spec = episodeSpec,
                    campaignSavingsUsd = maxOf(campaignSavingsUsd, episodeSpec.priorSavingsUsd),
                    profile = careerProfile,
                    rushContract = rushNow,
                )
            )
        }
        val coordinator = remember(stateStore, anchors, episodeSpec) {
            CrimeSceneCoordinator(stateStore, anchors, episodeSpec).apply {
                upgradeModifiers = careerProfile.computeModifiers()
            }
        }
        coordinator.haptic = haptic

        var wristVisible by remember { mutableStateOf(false) }
        var tabletVisible by remember { mutableStateOf(stateStore.current.tabletVisible) }
        var hoveredPrompt by remember { mutableStateOf<String?>(null) }

        // IMPORTANT (PICO OS 6 PXR-HWUI): Only collect stateStore inside each attachmentPanelComponent while its
        // host Entity is enabled — drawing into a disabled UniRender surface >10 times causes a 1000ms release timeout!
        val wristPanel = attachmentPanelComponent(size = panelSize(520.dp, 240.dp)) {
            if (wristVisible) {
                val st by stateStore.state.collectAsState()
                WristWatchHud(
                    state = st,
                    onCycleTool = { coordinator.cycleTool(1) },
                    onToggleUv = { coordinator.toggleUvMode() },
                    onTriggerOvercharge = { coordinator.triggerOverchargePurge() },
                    onStepForward = { coordinator.stepForwardFromHud() },
                    onTurnLeft = { coordinator.turnYawFromHud(30f) },
                    onTurnRight = { coordinator.turnYawFromHud(-30f) },
                    onToggleTablet = { coordinator.toggleTablet() },
                )
            }
        }
        val tabletPanel = attachmentPanelComponent(size = panelSize(960.dp, 600.dp)) {
            if (tabletVisible) {
                val st by stateStore.state.collectAsState()
                BriefingTabletUi(
                    state = st,
                    episodeSpec = episodeSpec,
                    qaForcedTab = qaForcedTab,
                    onSelectEpisode = { nextId ->
                        activeRushContract = null
                        selectedEpisodeId = EpisodeCatalog.byId(nextId).id
                    },
                    onStartOrResume = { coordinator.startShift() },
                    onSelectTool = { coordinator.selectTool(it) },
                    onToggleUv = { coordinator.toggleUvMode() },
                    onToggleLocomotionMode = { coordinator.setLocomotionMode(it) },
                    onToggleComfortVignette = { coordinator.setComfortVignetteEnabled(it) },
                    onToggleSnapTurn = { coordinator.setSnapTurn(it) },
                    onToggleMute = { coordinator.setAudioMuted(it) },
                    onToggleTimedMode = { coordinator.setTimedMode(it) },
                    onCompleteShift = { coordinator.completeShiftNow() },
                    onResetShift = { showIntro -> coordinator.resetShift(showIntro) },
                    onToggleOnboarding = { enabled ->
                        coordinator.setOnboardingEnabled(enabled)
                        if (!enabled && !careerProfile.onboardingCompleted) {
                            careerProfile = careerProfile.copy(onboardingCompleted = true)
                            careerRepo.save(careerProfile)
                        }
                    },
                    onToggleRushMode = { enableRush ->
                        if (enableRush) {
                            val epochDay = System.currentTimeMillis() / 86_400_000L
                            val contract = if (activeRushContract == null) {
                                RushContractGenerator.generateDaily(epochDay)
                            } else {
                                RushContractGenerator.generateRandom(System.currentTimeMillis() + (++rushSeedCounter))
                            }
                            activeRushContract = contract
                            selectedEpisodeId = contract.baseEpisodeId
                        } else {
                            activeRushContract = null
                        }
                    },
                    onRerollRush = {
                        val next = RushContractGenerator.generateRandom(System.currentTimeMillis() + (++rushSeedCounter))
                        activeRushContract = next
                        selectedEpisodeId = next.baseEpisodeId
                    },
                    onPurchaseUpgrade = { upgrade: CyberUpgrade ->
                        val nextProfile = careerProfile.purchaseUpgrade(upgrade)
                        if (nextProfile != null) {
                            careerProfile = nextProfile
                            careerRepo.save(nextProfile)
                            coordinator.syncCareerProfile(nextProfile)
                            coordinator.sceneAssets?.audioEngine?.playCashPayout()
                            stateStore.update {
                                it.copy(statusToast = "✓ 义体工坊已装配：${upgrade.title}！")
                            }
                        }
                    },
                )
            }
        }
        val worldPromptPanel = attachmentPanelComponent(size = panelSize(780.dp, 156.dp)) {
            val text = hoveredPrompt
            if (!text.isNullOrBlank()) {
                if (text.startsWith("CCTV|")) {
                    // Format: CCTV|<camLabel>|<speedBadge>|<clockHHMMSS>|<statusLine>|<progress0to1>|<recBlink0or1>
                    val parts = text.split("|")
                    val camLabel = parts.getOrElse(1) { "CAM-01 · 监控画面" }
                    val speedBadge = parts.getOrElse(2) { "▶ 1× LIVE" }
                    val clockStr = parts.getOrElse(3) { "02:32:00" }
                    val statusLine = parts.getOrElse(4) { "警用勘查无人机正在扫描现场..." }
                    val progress = parts.getOrNull(5)?.toFloatOrNull()?.coerceIn(0f, 1f) ?: 0f
                    val recBright = parts.getOrNull(6) != "0"
                    val isFastFwd = speedBadge.contains("快进") || (speedBadge.contains("×") && !speedBadge.contains("1×"))
                    val isAlarm = statusLine.startsWith("🚨")
                    val isClear = statusLine.startsWith("✓")
                    val borderCol = when {
                        isAlarm -> DarkSweepPalette.Crimson
                        isClear -> DarkSweepPalette.Emerald
                        isFastFwd -> DarkSweepPalette.Amber
                        else -> DarkSweepPalette.Cyan
                    }
                    val statusCol = when {
                        isAlarm -> DarkSweepPalette.Crimson
                        isClear -> DarkSweepPalette.Emerald
                        isFastFwd -> DarkSweepPalette.Amber
                        else -> DarkSweepPalette.TextPrimary
                    }
                    CyberdeckFrame(
                        accent = borderCol,
                        modifier = Modifier.fillMaxSize(),
                        cornerRadius = 12.dp,
                        bracketLength = 14.dp,
                        showGrid = false,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 22.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = if (recBright) "● REC" else "○ REC",
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Black,
                                        color = if (recBright) DarkSweepPalette.Crimson else DarkSweepPalette.Crimson.copy(alpha = 0.45f),
                                    )
                                    Text(
                                        text = camLabel,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = DarkSweepPalette.TextPrimary,
                                    )
                                }
                                Text(
                                    text = "$speedBadge   $clockStr",
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Black,
                                    color = if (isFastFwd) DarkSweepPalette.Amber else DarkSweepPalette.Cyan,
                                )
                            }
                            if (isFastFwd) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    SegmentedTelemetryBar(
                                        progress = progress.coerceIn(0.04f, 1f),
                                        fillColor = DarkSweepPalette.Amber,
                                        segments = 20,
                                        height = 8.dp,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    val minsPassed = (progress * 15f).toInt().coerceIn(0, 15)
                                    Text(
                                        text = "+${minsPassed} / +15 MIN",
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = DarkSweepPalette.Amber,
                                    )
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(1.dp)
                                        .background(DarkSweepPalette.Hairline),
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = statusLine,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = statusCol,
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = "NCPD-FEED · 扳机切机位",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = DarkSweepPalette.TextSecondary,
                                )
                            }
                        }
                    }
                } else {
                    val accent = when {
                        text.startsWith("🚨") || text.startsWith("⚠") -> DarkSweepPalette.Crimson
                        text.startsWith("🔴") -> DarkSweepPalette.Crimson
                        text.contains("强制撤离确认") || text.contains("顺序错误") || text.contains("吸污仓已满") || text.contains("污水已满") -> DarkSweepPalette.Crimson
                        text.startsWith("🎓") -> DarkSweepPalette.Cyan
                        text.startsWith("☎") -> DarkSweepPalette.Amber
                        text.startsWith("📻") -> DarkSweepPalette.Cyan
                        text.contains("已对齐") || text.contains("✓") -> DarkSweepPalette.Emerald
                        else -> DarkSweepPalette.Amber
                    }
                    // Strip noisy leading emoji and extract structured tag badge + crisp tactical body line
                    val cleaned = text
                        .replace(Regex("^[🎓🚨⚠🔴☎📻💎⚡✓]+\\s*"), "")
                        .trim()
                    val splitIdx = cleaned.indexOf('：').takeIf { it in 2..14 }
                    val tagText = when {
                        splitIdx != null -> cleaned.substring(0, splitIdx).replace("新手引导", "引导")
                        text.startsWith("🚨") || text.startsWith("⚠") -> "警报"
                        text.startsWith("☎") -> "来电"
                        text.startsWith("📻") -> "电台"
                        text.contains("✓") -> "完成"
                        else -> "交互"
                    }
                    val bodyText = if (splitIdx != null) cleaned.substring(splitIdx + 1).trim() else cleaned

                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CyberdeckFrame(
                            accent = accent,
                            modifier = Modifier.wrapContentWidth(),
                            cornerRadius = 10.dp,
                            bracketLength = 10.dp,
                            showGrid = false,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 14.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TacticalStatusPill(label = tagText, accent = accent, dot = true)
                                Text(
                                    text = bodyText,
                                    fontSize = 22.sp,
                                    lineHeight = 28.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = DarkSweepPalette.TextPrimary,
                                    maxLines = 2,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        DisposableEffect(coordinator, upperLimbManager) {
            coordinator.onPromptTextChange = { hoveredPrompt = it }
            coordinator.onWristVisibleChange = { wristVisible = it }
            coordinator.onTabletVisibleChange = { tabletVisible = it }
            coordinator.onCampaignSavingsUpdated = { nextUsd ->
                if (nextUsd > campaignSavingsUsd) campaignSavingsUsd = nextUsd
            }
            coordinator.onShiftPassedRecorded = { grade, elapsedSec, overallPct, payout ->
                val upd = careerProfile.recordShiftPass(
                    episodeId = episodeSpec.id,
                    grade = grade,
                    elapsedSec = elapsedSec,
                    overallPercent = overallPct,
                    payout = payout,
                    isRushContract = rushNow != null,
                    bonusMultiplier = rushNow?.modifier?.creditMultiplier ?: 1f,
                )
                careerProfile = upd.updatedProfile
                campaignSavingsUsd = maxOf(campaignSavingsUsd, upd.updatedProfile.surgerySavingsUsd)
                careerRepo.save(upd.updatedProfile)
                upd
            }
            coordinator.onOnboardingCompleted = {
                if (!careerProfile.onboardingCompleted) {
                    val nextProf = careerProfile.copy(onboardingCompleted = true)
                    careerProfile = nextProf
                    careerRepo.save(nextProf)
                }
            }
            coordinator.syncCareerProfile(careerProfile)
            coordinator.onTrackingModeChanged = { usingHands ->
                runCatching {
                    upperLimbManager.setUpperLimbRenderMode(
                        if (usingHands) UpperLimbRenderMode.Default else UpperLimbRenderMode.Hidden
                    )
                }
            }
            // Start hidden until active 1st-person bare-hand tracking requests upper-limb display (prevents stray hand silhouette in CCTV!)
            runCatching { upperLimbManager.setUpperLimbRenderMode(UpperLimbRenderMode.Hidden) }
            registerSystem<CrimeSceneGameSystem>()
            onDispose {
                unregisterSystem<CrimeSceneGameSystem>()
                coordinator.onPromptTextChange = null
                coordinator.onWristVisibleChange = null
                coordinator.onTabletVisibleChange = null
                coordinator.onCampaignSavingsUpdated = null
                coordinator.onShiftPassedRecorded = null
                coordinator.onOnboardingCompleted = null
                coordinator.onTrackingModeChanged = null
                coordinator.dispose()
                runCatching { upperLimbManager.setUpperLimbRenderMode(UpperLimbRenderMode.Default) }
            }
        }

        SpatialView(
            modifier = Modifier.fillMaxSize(),
            initial = { content, _ ->
                try {
                    Log.i("CrimeSceneCleaner", "SpatialView initial: building ${episodeSpec.id} (${episodeSpec.title}) VR scene...")
                    val built = ApartmentSceneBuilder.build(context, anchors, episodeSpec, rushNow)

                    val initialSnap = stateStore.current
                    val wristEntity = Entity().apply {
                        setName("WristWatchHudEntity")
                        components.set(wristPanel)
                        enabled = false
                        components.get<TransformComponent>()?.apply {
                            position = Vector3(-0.32f, 1.54f, -0.86f)
                            scaleVector = Vector3(0.54f, 0.54f, 0.54f)
                        }
                    }
                    val tabletEntity = Entity().apply {
                        setName("BriefingPhoneEntity")
                        components.set(tabletPanel)
                        enabled = initialSnap.tabletVisible
                        components.get<TransformComponent>()?.apply {
                            position = Vector3(0.0f, 1.52f, -1.18f)
                            scaleVector = if (initialSnap.tabletVisible) Vector3(1.24f, 1.24f, 1.24f) else Vector3(0.0001f, 0.0001f, 0.0001f)
                        }
                    }
                    val promptEntity = Entity().apply {
                        setName("WorldPromptEntity")
                        components.set(worldPromptPanel)
                        enabled = false
                        components.set(
                            LookAtComponent().apply {
                                setViewerAsTarget()
                                alignLocalUpToWorldUp = true
                                lookAtForwardDirection = LookAtForwardDirection.POSITIVE_Z
                            }
                        )
                        components.get<TransformComponent>()?.apply {
                            position = Vector3(anchors.bucketSpawn.x, 0.65f, anchors.bucketSpawn.z)
                            scaleVector = Vector3(0.84f, 0.84f, 0.84f)
                        }
                    }

                    built.sceneRoot.addChild(wristEntity)
                    built.sceneRoot.addChild(tabletEntity)
                    built.worldRoot.addChild(promptEntity)

                    coordinator.wristHudEntity = wristEntity
                    coordinator.tabletEntity = tabletEntity
                    coordinator.worldPromptEntity = promptEntity
                    coordinator.attachScene(built)

                    content.addEntity(built.sceneRoot)

                    val queuedQa = pendingQaMode
                    val queuedTool = pendingQaTool
                    if (queuedQa != null) {
                        pendingQaMode = null
                        pendingQaTool = null
                        when (queuedQa) {
                            "drone_showcase" -> coordinator.requestQaDroneShowcase()
                            "intro_only" -> Unit
                            "active_ops" -> coordinator.requestQaActiveOps()
                            "tool_showcase" -> coordinator.requestQaToolShowcase(queuedTool ?: "washer")
                            "walk_pose" -> coordinator.requestQaWalkPose(queuedTool ?: "0,0,0")
                            "real_extract" -> coordinator.requestQaRealExtract(holdAtSec = 0f)
                            "real_extract_mid" -> coordinator.requestQaRealExtract(holdAtSec = 1.92f)
                            else -> coordinator.requestLiveAutoPlaytest()
                        }
                    }
                    Log.i("CrimeSceneCleaner", "SpatialView initial complete (ep=${episodeSpec.id} mode=${initialSnap.sceneMode}).")
                } catch (t: Throwable) {
                    Log.e("CrimeSceneCleaner", "SpatialView initial failed", t)
                    throw t
                }
            },
        )
    }
}
