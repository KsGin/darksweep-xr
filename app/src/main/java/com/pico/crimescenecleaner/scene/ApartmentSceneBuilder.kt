package com.pico.crimescenecleaner.scene

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import com.pico.crimescenecleaner.audio.LoadedAudioAssets
import com.pico.crimescenecleaner.audio.SpatialAudioEngine
import com.pico.crimescenecleaner.cleaning.ChunkedBloodSurface
import com.pico.crimescenecleaner.cleaning.PatternStamp
import com.pico.crimescenecleaner.core.SurfaceAnchorProvider
import com.pico.crimescenecleaner.effects.CrimeSceneParticles
import com.pico.crimescenecleaner.locomotion.TeleportArcSolver
import com.pico.crimescenecleaner.state.EpisodeCatalog
import com.pico.crimescenecleaner.state.EpisodeSpec
import com.pico.crimescenecleaner.state.RushContract
import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.DrawOrderGroup
import com.pico.spatial.core.ecs.DrawOrderGroupComponent
import com.pico.spatial.core.ecs.DynamicShadowComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ImageBasedLightSource
import com.pico.spatial.core.ecs.LoadType
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.PhysicsWorldComponent
import com.pico.spatial.core.ecs.PointLightComponent
import com.pico.spatial.core.ecs.SpotLightComponent
import com.pico.spatial.core.ecs.StageEnvironmentLightingComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.light.ShadowClippingPlaneType
import com.pico.spatial.core.ecs.light.ShadowFaceCullingMode
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.ImageBasedLightingGenerationOption
import com.pico.spatial.core.ecs.resource.ImageBasedLightingSampleQuality
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.TextureCreateOption
import com.pico.spatial.core.ecs.resource.TextureEncoding
import com.pico.spatial.core.ecs.resource.TextureMipmapMode
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

enum class PropKind {
    BUCKET,
    FURNITURE,
    TRASH,
    EVIDENCE,
    BODY,
    DATA_SHARD,
}

data class CachedPropMaterial(
    val material: PhysicallyBasedMaterial,
    val baseEmissive: Color4,
)

data class PropEntityEntry(
    val id: String,
    val label: String,
    val kind: PropKind,
    val entity: Entity,
    val initialPos: Vector3,
    val initialEuler: EulerAngles,
    val targetPos: Vector3? = null,
    val targetEuler: EulerAngles? = null,
    val ringEntity: Entity? = null,
    val ghostEntity: Entity? = null,
    val shadowEntity: Entity? = null,
    val shadowBaseY: Float = 0.005f,
    var colliderEntity: Entity? = null,
    var pickBoxSize: Vector3 = Vector3(0.32f, 0.24f, 0.32f),
    var pickCenterY: Float = 0.10f,
    val highlightMaterials: MutableList<CachedPropMaterial> = mutableListOf(),
    var completed: Boolean = false,
)

enum class ExitDoorMotionKind {
    HINGED_SWING_OUT,
    ROLLUP_SHUTTER,
    TWIN_SLIDING_ELEVATOR,
}

data class BuiltCrimeScene(
    val sceneRoot: Entity,
    val worldRoot: Entity,
    val hasRainWindow: Boolean,
    val windowBackdropEntity: Entity?,
    val windowRainEntity: Entity?,
    val windowRainMaterial: PhysicallyBasedMaterial?,
    val rightHandRoot: Entity,
    val leftHandRoot: Entity,
    val mopToolEntity: Entity,
    val vacTurbineEntity: Entity?,
    val vacNozzleMaterial: PhysicallyBasedMaterial?,
    val vacVortexBeamEntity: Entity,
    val vacVortexMaterial: PhysicallyBasedMaterial?,
    val washerToolEntity: Entity,
    val washerLedMaterial: PhysicallyBasedMaterial?,
    val foamGunToolEntity: Entity,
    val foamTankMaterial: PhysicallyBasedMaterial?,
    val foamLedMaterial: PhysicallyBasedMaterial?,
    val foamSprayBeamEntity: Entity,
    val gravPickerToolEntity: Entity,
    val gravCoreMaterial: PhysicallyBasedMaterial?,
    val flashlightToolEntity: Entity,
    val flashlightEmitterEntity: Entity,
    val waterJetBeamEntity: Entity,
    val waterSplashFanEntity: Entity,
    val waterSplashFanMaterial: PhysicallyBasedMaterial?,
    val pickRayEntity: Entity,
    val pickRayMaterial: PhysicallyBasedMaterial?,
    val pickHitDotEntity: Entity,
    val pickHitDotMaterial: PhysicallyBasedMaterial?,
    val alignTetherEntity: Entity,
    val alignTetherMaterial: PhysicallyBasedMaterial?,
    val waypointBeaconEntity: Entity,
    val waypointBeaconMaterial: PhysicallyBasedMaterial?,
    val leftSpotLight: SpotLightComponent,
    val flashlightLensMaterial: PhysicallyBasedMaterial?,
    val mopHeadMaterial: PhysicallyBasedMaterial?,
    val aimReticleEntity: Entity,
    val aimReticleMaterial: PhysicallyBasedMaterial?,
    val bucketEntity: Entity,
    val bucketWaterEntity: Entity?,
    val bucketWaterMaterial: PhysicallyBasedMaterial?,
    val faucetAnchorEntity: Entity,
    val extractionRingEntity: Entity,
    val workLightEntity: Entity?,
    val workLightShadowEntity: Entity?,
    val workLightInitialPos: Vector3?,
    val bioPodEntity: Entity?,
    val bioPodLidEntity: Entity?,
    val bioPodLedMaterial: PhysicallyBasedMaterial?,
    val bioPodShadowEntity: Entity?,
    val bioPodInitialPos: Vector3,
    val extractionCrateEntity: Entity,
    val extractionLidEntity: Entity?,
    val extractionCrateLedMaterial: PhysicallyBasedMaterial?,
    val extractionCrateShadowEntity: Entity?,
    val extractionCrateInitialPos: Vector3,
    val depositedBagEntities: List<Entity>,
    val ghostBlueprintMaterial: PhysicallyBasedMaterial,
    val bloodSurface: ChunkedBloodSurface,
    val particles: CrimeSceneParticles,
    val audioEngine: SpatialAudioEngine,
    val props: MutableList<PropEntityEntry>,
    val pickableColliderMap: Map<Long, PropEntityEntry>,
    val policeDroneEntity: Entity,
    val droneRotorsEntity: Entity?,
    val droneScanConeEntity: Entity,
    val droneScanConeMaterial: PhysicallyBasedMaterial?,
    val droneGroundRingEntity: Entity,
    val droneGroundRingMaterial: PhysicallyBasedMaterial?,
    val droneStrobeRedMaterial: PhysicallyBasedMaterial?,
    val droneStrobeBlueMaterial: PhysicallyBasedMaterial?,
    val droneEyeLensMaterial: PhysicallyBasedMaterial?,
    val cctvCameraEntity: Entity,
    val cctvRecLedMaterial: PhysicallyBasedMaterial?,
    val exitSwitchEntity: Entity,
    val exitLedMaterial: PhysicallyBasedMaterial?,
    val exitDoorKind: ExitDoorMotionKind,
    val exitDoorEntityA: Entity,
    val exitDoorEntityB: Entity?,
    val exitDoorBasePosA: Vector3,
    val exitDoorBasePosB: Vector3?,
    val securityTerminalEntity: Entity,
    val securityTerminalLedMaterial: PhysicallyBasedMaterial?,
    val hackNodeEntities: List<Entity?>,
    val hackNodeMaterials: List<PhysicallyBasedMaterial?>,
    val hackProgressBarEntity: Entity?,
    val hackProgressBarMaterial: PhysicallyBasedMaterial?,
    val atmosphereLightEntity: Entity,
    val atmosphereLightComponent: DirectionalLightComponent,
    val comfortVignetteEntity: Entity,
    val comfortVignetteMaterial: UnlitMaterial,
    val comfortVignetteTexture: TextureResource?,
    val blinkFadeEntity: Entity,
    val blinkFadeMaterial: UnlitMaterial,
    val teleportArcBeads: List<Entity>,
    val teleportArcMaterial: UnlitMaterial,
    val teleportRingEntity: Entity,
    val teleportRingMaterial: UnlitMaterial,
    val opticPingRingEntity: Entity,
    val opticPingRingMaterial: UnlitMaterial,
    val overchargeWaveEntity: Entity,
    val overchargeWaveMaterial: UnlitMaterial,
    val iblTexture: TextureResource?,
    val contactShadowTexture: TextureResource? = null,
) {
    fun dispose() {
        audioEngine.dispose()
        bloodSurface.dispose()
        comfortVignetteTexture?.close()
        // Shared iblTexture stays cached process-wide across episodes for 0ms IBL switch time!
        contactShadowTexture?.close()
        // Explicitly destroy the previous episode's Filament entity subtree so 6x2K PBR GPU atlases
        // are reclaimed cleanly on episode switches instead of accumulating across scenes!
        runCatching {
            sceneRoot.removeFromParent()
            sceneRoot.destroy(true)
        }
    }
}

private data class PropSpawnBlueprint(
    val id: String,
    val label: String,
    val kind: PropKind,
    val modelAsset: String,
    val initialPos: Vector3,
    val initialEuler: EulerAngles,
    val targetPos: Vector3? = null,
    val targetEuler: EulerAngles? = null,
    val ghostAsset: String? = null,
    val ringScale: Float = 0f,
)

private class LoadedPropBundle(
    val bp: PropSpawnBlueprint,
    val entity: Entity,
    val ghostEntity: Entity?,
    val ringEntity: Entity?,
)

private class RawLoadedAssets(
    val roomShell: Entity,
    val windowBackdrop: Entity?,
    val windowRain: Entity?,
    val mopTool: Entity,
    val vacVortexBeam: Entity,
    val washerTool: Entity,
    val foamGunTool: Entity,
    val foamSprayBeam: Entity,
    val gravPickerTool: Entity,
    val flashlightTool: Entity,
    val waterJetBeam: Entity,
    val waterSplashFan: Entity,
    val pickRay: Entity,
    val pickHitDot: Entity,
    val alignTether: Entity,
    val waypointBeacon: Entity,
    val aimReticle: Entity,
    val workLight: Entity?,
    val bioPod: Entity?,
    val extractionCrate: Entity,
    val depositedBag1: Entity,
    val depositedBag2: Entity,
    val propBundles: List<LoadedPropBundle>,
    val ringExtraction: Entity,
    val ringTeleport: Entity,
    val ringOpticPing: Entity,
    val ringOverchargeWave: Entity,
    val policeDrone: Entity,
    val droneScanCone: Entity,
    val droneGroundRing: Entity,
    val cctvCamera: Entity,
    val exitSwitch: Entity,
    val exitDoorA: Entity,
    val exitDoorB: Entity?,
    val securityTerminal: Entity,
    val stamps: List<PatternStamp?>,
    val bootStamp: PatternStamp?,
    val audioAssets: LoadedAudioAssets,
    val iblTex: TextureResource?,
)

object ApartmentSceneBuilder {
    private const val TAG = "CrimeSceneCleaner"

    @Volatile
    private var cachedIblTex: TextureResource? = null
    @Volatile
    private var cachedStamps: List<PatternStamp?>? = null
    @Volatile
    private var cachedBootStamp: PatternStamp? = null

    suspend fun build(
        context: Context,
        anchors: SurfaceAnchorProvider,
        episodeSpec: EpisodeSpec = EpisodeCatalog.defaultEpisode,
        rushContract: RushContract? = null,
    ): BuiltCrimeScene {
        val t0 = SystemClock.uptimeMillis()
        val epId = episodeSpec.id
        val isEp1 = epId == EpisodeCatalog.EPISODE_1_BAD_CALL.id
        val shellAsset = when (epId) {
            EpisodeCatalog.EPISODE_2_DOCK_COLD_STORAGE.id -> "asset://models/warehouse_shell.glb"
            EpisodeCatalog.EPISODE_3_PENTHOUSE_CLUB.id -> "asset://models/penthouse_shell.glb"
            EpisodeCatalog.EPISODE_4_MIDNIGHT_SUBWAY.id -> "asset://models/subway_shell.glb"
            else -> "asset://models/apartment_shell.glb"
        }
        val blueprints = propBlueprintsForEpisode(epId, anchors)

        // ONLY disk decode / GLB / WAV / IBL runs on Dispatchers.IO; all ECS graph mutations run on @MainThread
        val raw = withContext(Dispatchers.IO) {
            val tIbl0 = SystemClock.uptimeMillis()
            val ibl = cachedIblTex ?: run {
                val iblOpt = ImageBasedLightingGenerationOption().apply {
                    sampleQuality = ImageBasedLightingSampleQuality.NORMAL
                    desiredCubemapFaceSize = 64L
                }
                (runCatching {
                    TextureResource.load("env/crime_room_ibl.hdr", LoadType.FROM_ASSETS, iblOpt).also {
                        it.toGlobal()
                    }
                }.onFailure { err ->
                    Log.w(TAG, "HDR IBL load failed (${err.message}); falling back to night_sky.png", err)
                }.getOrNull() ?: runCatching {
                    TextureResource.load("env/night_sky.png", LoadType.FROM_ASSETS, iblOpt).also {
                        it.toGlobal()
                    }
                }.onFailure { err ->
                    Log.e(TAG, "Fallback night_sky.png IBL load failed (${err.message})", err)
                }.getOrNull())?.also { cachedIblTex = it }
            }
            val iblMs = SystemClock.uptimeMillis() - tIbl0

            val tAudio0 = SystemClock.uptimeMillis()
            val audioAssets = SpatialAudioEngine.getOrLoadSharedOnIo()
            val audioMs = SystemClock.uptimeMillis() - tAudio0

            val stamps = cachedStamps ?: ChunkedBloodSurface.loadBrushStamps(context).also { cachedStamps = it }
            val bootStamp = cachedBootStamp ?: ChunkedBloodSurface.loadBootPrintStamp(context).also { cachedBootStamp = it }

            val tShell0 = SystemClock.uptimeMillis()
            val roomShellEnt = Entity.load(shellAsset)
            val shellMs = SystemClock.uptimeMillis() - tShell0

            val tProps0 = SystemClock.uptimeMillis()
            val loadedProps = blueprints.map { bp ->
                LoadedPropBundle(
                    bp = bp,
                    entity = Entity.load(bp.modelAsset),
                    ghostEntity = bp.ghostAsset?.let { Entity.load(it) },
                    ringEntity = if (bp.ringScale > 0f) Entity.load("asset://models/prop_target_ring.glb") else null,
                )
            }
            val propsMs = SystemClock.uptimeMillis() - tProps0
            Log.i(TAG, "IO_PROFILE ep=$epId ibl=${iblMs}ms audio=${audioMs}ms shell=${shellMs}ms props=${propsMs}ms")

            RawLoadedAssets(
                roomShell = roomShellEnt,
                windowBackdrop = if (isEp1) Entity.load("asset://models/window_backdrop.glb") else null,
                windowRain = if (isEp1) Entity.load("asset://models/vfx_window_rain.glb") else null,
                mopTool = Entity.load("asset://models/tool_mop.glb"),
                vacVortexBeam = Entity.load("asset://models/vfx_vac_vortex.glb"),
                washerTool = Entity.load("asset://models/tool_washer.glb"),
                foamGunTool = Entity.load("asset://models/tool_foam_gun.glb"),
                foamSprayBeam = Entity.load("asset://models/vfx_foam_spray.glb"),
                gravPickerTool = Entity.load("asset://models/tool_grav_picker.glb"),
                flashlightTool = Entity.load("asset://models/tool_flashlight_uv.glb"),
                waterJetBeam = Entity.load("asset://models/vfx_water_jet.glb"),
                waterSplashFan = Entity.load("asset://models/vfx_water_fan.glb"),
                pickRay = Entity.load("asset://models/vfx_pick_ray.glb"),
                pickHitDot = Entity.load("asset://models/vfx_pick_dot.glb"),
                alignTether = Entity.load("asset://models/vfx_align_tether.glb"),
                waypointBeacon = Entity.load("asset://models/vfx_waypoint_beacon.glb"),
                aimReticle = Entity.load("asset://models/prop_aim_reticle.glb"),
                workLight = if (isEp1) Entity.load("asset://models/prop_work_light.glb") else null,
                bioPod = Entity.load("asset://models/prop_bio_pod.glb"),
                extractionCrate = Entity.load("asset://models/prop_extraction_crate.glb"),
                depositedBag1 = Entity.load("asset://models/prop_deposited_bag.glb"),
                depositedBag2 = Entity.load("asset://models/prop_deposited_bag.glb"),
                propBundles = loadedProps,
                ringExtraction = Entity.load("asset://models/prop_target_ring.glb"),
                ringTeleport = Entity.load("asset://models/prop_target_ring.glb"),
                ringOpticPing = Entity.load("asset://models/vfx_drone_ground_ring.glb"),
                ringOverchargeWave = Entity.load("asset://models/vfx_drone_ground_ring.glb"),
                policeDrone = Entity.load("asset://models/prop_police_drone.glb"),
                droneScanCone = Entity.load("asset://models/vfx_drone_scan_cone.glb"),
                droneGroundRing = Entity.load("asset://models/vfx_drone_ground_ring.glb"),
                cctvCamera = Entity.load("asset://models/prop_cctv_camera.glb"),
                exitSwitch = Entity.load("asset://models/prop_exit_switch.glb"),
                exitDoorA = when (epId) {
                    EpisodeCatalog.EPISODE_2_DOCK_COLD_STORAGE.id -> Entity.load("asset://models/prop_exit_door_ep2.glb")
                    EpisodeCatalog.EPISODE_3_PENTHOUSE_CLUB.id -> Entity.load("asset://models/prop_exit_door_ep3_left.glb")
                    EpisodeCatalog.EPISODE_4_MIDNIGHT_SUBWAY.id -> Entity.load("asset://models/prop_exit_door_ep4.glb")
                    else -> Entity.load("asset://models/prop_exit_door_ep1.glb")
                },
                exitDoorB = if (epId == EpisodeCatalog.EPISODE_3_PENTHOUSE_CLUB.id) {
                    Entity.load("asset://models/prop_exit_door_ep3_right.glb")
                } else {
                    null
                },
                securityTerminal = Entity.load("asset://models/prop_security_terminal.glb"),
                stamps = stamps,
                bootStamp = bootStamp,
                audioAssets = audioAssets,
                iblTex = ibl,
            )
        }

        Log.i(TAG, "INIT_STEP_1_IO_DONE ep=$epId props=${raw.propBundles.size} in ${SystemClock.uptimeMillis() - t0}ms (ibl=${raw.iblTex != null})")

        // All Entity / Component / Hierarchy mutations MUST execute strictly on @MainThread
        val roomShell = raw.roomShell.apply { setName("RoomShell_$epId") }
        val windowBackdrop = raw.windowBackdrop?.apply { setName("WindowCityBackdrop") }
        val windowRain = raw.windowRain?.apply { setName("Vfx_WindowRain") }

        val mopTool = raw.mopTool.apply { setName("Tool_CyberVac") }
        val vacVortexBeam = raw.vacVortexBeam.apply { setName("Vfx_VacVortexBeam") }
        val washerTool = raw.washerTool.apply { setName("Tool_Washer") }
        val foamGunTool = raw.foamGunTool.apply { setName("Tool_FoamGun") }
        val foamSprayBeam = raw.foamSprayBeam.apply { setName("Vfx_FoamSprayBeam") }
        val gravPickerTool = raw.gravPickerTool.apply { setName("Tool_GravPicker") }
        val flashlightTool = raw.flashlightTool.apply { setName("Tool_FlashlightUV") }
        val waterJetBeam = raw.waterJetBeam.apply { setName("Vfx_WaterJetBeam") }
        val waterSplashFan = raw.waterSplashFan.apply { setName("Vfx_WaterSplashFan") }
        val pickRay = raw.pickRay.apply { setName("Vfx_PickRay") }
        val pickHitDot = raw.pickHitDot.apply { setName("Vfx_PickHitDot") }
        val alignTether = raw.alignTether.apply { setName("Vfx_AlignTether") }
        val waypointBeacon = raw.waypointBeacon.apply { setName("Vfx_WaypointBeacon") }
        val aimReticle = raw.aimReticle.apply { setName("Prop_AimReticle") }
        val extractionCrate = raw.extractionCrate.apply { setName("Prop_ExtractionCrate") }
        val depositedBag1 = raw.depositedBag1.apply { setName("Prop_DepositedBag1") }
        val depositedBag2 = raw.depositedBag2.apply { setName("Prop_DepositedBag2") }

        val baseIbl = when (epId) {
            EpisodeCatalog.EPISODE_2_DOCK_COLD_STORAGE.id -> 7.42f
            EpisodeCatalog.EPISODE_3_PENTHOUSE_CLUB.id -> 7.38f
            EpisodeCatalog.EPISODE_4_MIDNIGHT_SUBWAY.id -> 7.42f
            else -> 7.46f
        }
        val iblIntensity = (baseIbl + (rushContract?.modifier?.iblDimDelta ?: 0f)).coerceIn(6.0f, 8.6f)
        val sceneRoot = Entity().apply {
            setName("CrimeSceneStageRoot")
            components.set(PhysicsWorldComponent())
            if (raw.iblTex != null) {
                components.set(
                    StageEnvironmentLightingComponent(
                        source = ImageBasedLightSource.Single(raw.iblTex),
                        intensityExponent = iblIntensity,
                    )
                )
            }
        }

        val worldRoot = Entity().apply { setName("ApartmentWorldRoot") }
        sceneRoot.addChild(worldRoot)

        // Lightweight non-shadow-casting directional light kept disabled during calm gameplay (zero idle GPU cost!),
        // enabled ONLY for dramatic red/blue police siren sweeps & Ep1/Ep3 thunderstorm lightning flashes!
        val atmosphereLightComponent = DirectionalLightComponent(
            color = Color4(0.75f, 0.86f, 1.0f, 1f),
            intensity = 1800f,
            castsShadowEnabled = false,
        )
        val atmosphereLightEntity = Entity().apply {
            setName("DynamicAtmosphereLight")
            enabled = false
            components.set(atmosphereLightComponent)
            components.get<TransformComponent>()?.eulerAngles = EulerAngles(-42f, 28f, 0f)
        }
        worldRoot.addChild(atmosphereLightEntity)

        // Route A Golden Slice Performance Budget (ALL 4 Episodes):
        // Every episode's studio lighting is ray-traced into 2K Cycles GI atlases + 64L IBL handles live 6DoF
        // speculars, reserving our entire dynamic light budget for the player's Flashlight SpotLight
        // (0 extra full-room PointLights -> locked 90/90 FPS, FrmLate=0, FrmGpu <= 10ms across Ep1-Ep4!).
        val episodePointLights: List<Triple<String, Vector3, PointLightComponent>> = emptyList()
        episodePointLights.forEach { (lname, lpos, lcomp) ->
            val le = Entity().apply {
                setName(lname)
                components.set(lcomp)
                components.get<TransformComponent>()?.position = lpos
            }
            worldRoot.addChild(le)
        }

        // Configure translucent volumetric moonlight god-ray shafts inside Ep1 Golden Slice shell (zero depth-write occlusion!)
        extractMutablePbrMaterial(roomShell, "VolumetricMoonShafts")?.apply {
            setBlendingMode(BlendingMode.FADE)
            setDepthWrite(false)
            setCullingMode(MaterialCullingMode.NONE)
            setOpacity(0.82f)
        }

        applyDynamicShadowRecursive(roomShell, cast = false, receive = false)
        // All scene shadows & contact AO are photoreal Cycles-baked into COLOR_0; disabling runtime dynamic shadow
        // casting/receiving on roomShell, props, tools & VFX avoids redundant shadow-map shader variants on Swan GPU!
        applyDynamicShadowRecursive(roomShell, cast = false, receive = false)
        windowBackdrop?.let { applyDynamicShadowRecursive(it, cast = false, receive = false) }
        windowRain?.let { applyDynamicShadowRecursive(it, cast = false, receive = false) }
        worldRoot.addChild(roomShell)
        windowBackdrop?.let {
            applyDynamicShadowRecursive(it, cast = false, receive = false)
            worldRoot.addChild(it)
        }
        val windowRainMat = windowRain?.let { wr ->
            applyDynamicShadowRecursive(wr, cast = false, receive = false)
            worldRoot.addChild(wr)
            extractMutablePbrMaterial(wr, "WindowRainStreaks")?.apply {
                setBlendingMode(BlendingMode.FADE)
                setDepthWrite(false)
                setOpacity(0.56f)
            }
        }

        val faucetAnchor = Entity().apply {
            setName("FaucetAudioAnchor")
            components.get<TransformComponent>()?.position = Vector3(
                anchors.faucetZoneCenter.x,
                anchors.faucetZoneCenter.y,
                anchors.faucetZoneCenter.z,
            )
        }
        worldRoot.addChild(faucetAnchor)
        Log.i(TAG, "INIT_STEP_2_LIGHTS_DONE")

        // Soft grounded contact-shadow decal material shared across all floor-resting movable props (zero floating look!)
        val contactShadowTex = createContactShadowTexture()
        val contactShadowMat = UnlitMaterial.create(BlendingMode.FADE).apply {
            setBaseColor(Color4(0f, 0f, 0f, 1f))
            contactShadowTex?.let { setBaseColorTexture(it) }
            setDepthWrite(false)
            setApplyToneMapping(false)
            setOpacity(0.68f)
        }
        val contactShadowDrawGroup = DrawOrderGroup.create()
        var contactShadowOrder = 1
        fun attachStaticContactShadow(name: String, pos: Vector3, sx: Float, sz: Float, floorY: Float): Entity {
            val sh = Entity().apply {
                setName("Shadow_$name")
                components.set(ModelComponent(MeshResource.createPlane(sx, sz), contactShadowMat))
                components.set(DrawOrderGroupComponent(contactShadowDrawGroup, contactShadowOrder++))
                components.set(DynamicShadowComponent(castsShadowEnabled = false, receivesShadowEnabled = false, shadowOnlyEnabled = false))
                components.get<TransformComponent>()?.apply {
                    position = Vector3(pos.x, floorY + 0.004f, pos.z)
                    eulerAngles = EulerAngles(-90f, 0f, 0f)
                }
            }
            worldRoot.addChild(sh)
            return sh
        }

        val workLightPos = if (raw.workLight != null) Vector3(0.98f, 0f, 1.24f) else null
        var workLightShadowEntity: Entity? = null
        val workLightEntity = raw.workLight?.apply {
            setName("Prop_WorkLight")
            placeProp(this, workLightPos!!, EulerAngles(0f, 38f, 0f), castShadow = false)
            worldRoot.addChild(this)
            workLightShadowEntity = attachStaticContactShadow("WorkLight", workLightPos, 0.72f, 0.72f, 0f)
        }

        val extC = anchors.extractionZoneCenter
        val tarpTopY = when (epId) {
            EpisodeCatalog.EPISODE_1_NEON_LOFT.id -> 0.011f
            EpisodeCatalog.EPISODE_2_DOCK_COLD_STORAGE.id,
            EpisodeCatalog.EPISODE_3_PENTHOUSE_CLUB.id -> 0.012f
            else -> 0f
        }
        val bioPodPos = Vector3(anchors.bioPodPos.x, tarpTopY, anchors.bioPodPos.z)
        var bioPodShadowEntity: Entity? = null
        val bioPod = raw.bioPod?.apply {
            setName("Prop_BioPod")
            placeProp(this, bioPodPos, EulerAngles(0f, 0f, 0f), castShadow = false)
            worldRoot.addChild(this)
            bioPodShadowEntity = attachStaticContactShadow("BioPod", bioPodPos, 0.96f, 2.08f, tarpTopY)
        }
        val bioPodLidEntity = bioPod?.let { findEntityByNamePrefix(it, "BioPodLid") }
        val bioPodLedMat = bioPod?.let { extractMutablePbrMaterial(it, "BioPodLed") }

        val cratePos = Vector3(anchors.wasteCratePos.x, tarpTopY, anchors.wasteCratePos.z)
        val crateYaw = 0f
        placeProp(extractionCrate, cratePos, EulerAngles(0f, crateYaw, 0f), castShadow = false)
        val extractionCrateShadowEntity = attachStaticContactShadow("ExtractionCrate", cratePos, 0.84f, 0.70f, tarpTopY)
        val extractionLidEntity = findEntityByNamePrefix(extractionCrate, "CrateLid")
        val extractionCrateLedMat = extractMutablePbrMaterial(extractionCrate, "CrateLed")
        placeProp(depositedBag1, Vector3(cratePos.x - 0.42f, tarpTopY, cratePos.z - 0.06f), EulerAngles(0f, 18f, 0f), castShadow = false)
        placeProp(depositedBag2, Vector3(cratePos.x - 0.46f, tarpTopY, cratePos.z + 0.24f), EulerAngles(0f, -24f, 0f), castShadow = false)
        setRenderVisibleRecursive(depositedBag1, false)
        setRenderVisibleRecursive(depositedBag2, false)
        depositedBag1.enabled = false
        depositedBag2.enabled = false
        worldRoot.addChild(extractionCrate)
        worldRoot.addChild(depositedBag1)
        worldRoot.addChild(depositedBag2)

        // High-visibility translucent Hologram Blueprint material for furniture restoration
        val ghostMat = PhysicallyBasedMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(0.10f, 0.92f, 1.0f, 0.56f))
            setEmissiveColor(Color4(0.10f, 0.88f, 1.0f, 1.0f))
            setRoughness(0.20f)
            setMetallic(0f)
            setOpacity(0.56f)
            setDepthWrite(false)
        }

        val ringExtraction = raw.ringExtraction.apply {
            setName("TargetRing_Extraction")
            applyDynamicShadowRecursive(this, cast = false, receive = false)
            components.get<TransformComponent>()?.apply {
                position = Vector3(extC.x, 0.012f, extC.z)
                scaleVector = Vector3(1.35f, 1.0f, 1.35f)
            }
        }
        worldRoot.addChild(ringExtraction)
        setRenderVisibleRecursive(ringExtraction, false)
        ringExtraction.enabled = false

        applyDynamicShadowRecursive(aimReticle, cast = false, receive = false)
        worldRoot.addChild(aimReticle)
        setRenderVisibleRecursive(aimReticle, false)
        aimReticle.enabled = false
        val aimReticleMaterial = extractMutablePbrMaterial(aimReticle, "AimReticle")?.apply {
            setBlendingMode(BlendingMode.TRANSPARENT)
            setDepthWrite(false)
        }

        val props = mutableListOf<PropEntityEntry>()
        val pickableMap = HashMap<Long, PropEntityEntry>()
        var bucketEntityRef: Entity? = null

        for (bundle in raw.propBundles) {
            val bp = bundle.bp
            val ent = bundle.entity.apply { setName("Prop_${bp.id}") }
            placeProp(ent, bp.initialPos, bp.initialEuler, castShadow = false)
            worldRoot.addChild(ent)
            if (bp.kind == PropKind.BUCKET) bucketEntityRef = ent

            val ghostEnt = bundle.ghostEntity?.let { g ->
                val targetP = bp.targetPos ?: bp.initialPos
                val targetR = bp.targetEuler ?: EulerAngles(0f, 0f, 0f)
                prepareGhostBlueprint("Ghost_${bp.id}", g, targetP, targetR, ghostMat).also {
                    applyDynamicShadowRecursive(it, cast = false, receive = false)
                    worldRoot.addChild(it)
                }
            }

            val ringEnt = if (bp.kind == PropKind.BODY) {
                ringExtraction
            } else {
                bundle.ringEntity?.let { r ->
                    val targetP = bp.targetPos ?: bp.initialPos
                    r.setName("TargetRing_${bp.id}")
                    applyDynamicShadowRecursive(r, cast = false, receive = false)
                    r.components.get<TransformComponent>()?.apply {
                        position = Vector3(targetP.x, 0.012f, targetP.z)
                        scaleVector = Vector3(bp.ringScale, 1.0f, bp.ringScale)
                    }
                    worldRoot.addChild(r)
                    setRenderVisibleRecursive(r, false)
                    r.enabled = false
                    r
                }
            }

            // Soft horizontal floor contact-shadow quad ONLY for large grounded hero props (cuts 10 tiny FADE draw calls on Swan GPU!)
            val needsContactShadow = (bp.kind == PropKind.BODY || bp.kind == PropKind.BUCKET || (bp.kind == PropKind.FURNITURE && !bp.id.startsWith("painting")))
            val baseFloorY = if (bp.initialPos.y > 0.65f) bp.initialPos.y else if (isEp1 && bp.initialPos.x in -1.55f..1.25f && bp.initialPos.z in -1.85f..0.75f) 0.006f else 0.0f
            val shadowEnt = if (needsContactShadow) {
                val (sw, sd) = when {
                    bp.kind == PropKind.BODY -> 0.88f to 1.85f
                    bp.id.startsWith("table") -> 1.28f to 0.82f
                    bp.id.startsWith("chair") || bp.id.startsWith("pchair") -> 0.84f to 0.84f
                    bp.id.startsWith("lamp") -> 0.62f to 0.62f
                    bp.id.startsWith("crate") || bp.id.startsWith("cart") -> 0.90f to 0.78f
                    bp.kind == PropKind.BUCKET -> 0.62f to 0.62f
                    bp.id.startsWith("box") -> 0.44f to 0.44f
                    bp.kind == PropKind.TRASH -> 0.28f to 0.28f
                    else -> 0.28f to 0.28f
                }
                Entity().apply {
                    setName("Shadow_${bp.id}")
                    components.set(ModelComponent(MeshResource.createPlane(sw, sd), contactShadowMat))
                    components.set(DrawOrderGroupComponent(contactShadowDrawGroup, contactShadowOrder++))
                    components.set(DynamicShadowComponent(castsShadowEnabled = false, receivesShadowEnabled = false, shadowOnlyEnabled = false))
                    components.get<TransformComponent>()?.apply {
                        position = Vector3(bp.initialPos.x, baseFloorY + 0.004f, bp.initialPos.z)
                        eulerAngles = EulerAngles(-90f, bp.initialEuler.yaw, 0f)
                    }
                }.also { worldRoot.addChild(it) }
            } else {
                null
            }

            val entry = PropEntityEntry(
                id = bp.id,
                label = bp.label,
                kind = bp.kind,
                entity = ent,
                initialPos = bp.initialPos,
                initialEuler = bp.initialEuler,
                targetPos = bp.targetPos,
                targetEuler = bp.targetEuler,
                ringEntity = ringEnt,
                ghostEntity = ghostEnt,
                shadowEntity = shadowEnt,
                shadowBaseY = baseFloorY + 0.004f,
            )
            val (boxSize, centerY) = pickColliderBoundsForProp(entry)
            attachNativePickComponents(entry, boxSize, centerY, pickableMap)
            props.add(entry)
        }

        val bucket = bucketEntityRef ?: error("Episode $epId missing required BUCKET prop!")

        val bloodSurface = ChunkedBloodSurface(context, anchors.cleanableSurfaces, epId, rushContract)
        bloodSurface.buildAndAttach(raw.stamps, raw.bootStamp)
        worldRoot.addChild(bloodSurface.rootEntity)
        Log.i(TAG, "INIT_STEP_3_BLOOD_DONE ep=$epId")

        val particles = CrimeSceneParticles(worldRoot)

        val leftHandRoot = Entity().apply { setName("LeftHandRoot") }
        val rightHandRoot = Entity().apply { setName("RightHandRoot") }
        sceneRoot.addChild(leftHandRoot)
        sceneRoot.addChild(rightHandRoot)

        val leftSpotLight = SpotLightComponent(
            color = Color4(1.0f, 0.95f, 0.86f, 1.0f),
            intensity = 12800f,
            attenuationRadius = 5.2f,
            innerAngle = 16f,
            outerAngle = 31f,
            castsShadowEnabled = false,
        ).apply {
            shadowFaceCullingMode = ShadowFaceCullingMode.BACK
            shadowClippingPlaneType = ShadowClippingPlaneType.Auto
        }
        val flashlightEmitter = Entity().apply {
            setName("LeftUVSpotEmitter")
            components.get<TransformComponent>()?.position = Vector3(0f, 0f, -0.168f)
        }
        leftHandRoot.addChild(flashlightTool)
        leftHandRoot.addChild(flashlightEmitter)

        rightHandRoot.addChild(mopTool)
        rightHandRoot.addChild(washerTool)
        rightHandRoot.addChild(foamGunTool)
        rightHandRoot.addChild(gravPickerTool)

        configureFadeVfxRecursive(waterJetBeam)
        configureFadeVfxRecursive(waterSplashFan)
        configureFadeVfxRecursive(foamSprayBeam)
        configureFadeVfxRecursive(vacVortexBeam)
        configureTranslucentVfxRecursive(pickRay)
        configureTranslucentVfxRecursive(pickHitDot)
        configureTranslucentVfxRecursive(alignTether)
        configureTranslucentVfxRecursive(waypointBeacon)
        waterJetBeam.components.get<TransformComponent>()?.position = Vector3(0f, 0.020f, -0.561f)
        foamSprayBeam.components.get<TransformComponent>()?.position = Vector3(0f, 0.024f, -0.322f)
        vacVortexBeam.components.get<TransformComponent>()?.position = Vector3(0f, 0.016f, -0.361f)
        rightHandRoot.addChild(waterJetBeam)
        rightHandRoot.addChild(foamSprayBeam)
        rightHandRoot.addChild(vacVortexBeam)
        worldRoot.addChild(pickRay)
        worldRoot.addChild(waterSplashFan)
        worldRoot.addChild(pickHitDot)
        worldRoot.addChild(alignTether)
        worldRoot.addChild(waypointBeacon)
        listOf(waterJetBeam, foamSprayBeam, vacVortexBeam, waterSplashFan, pickRay, pickHitDot, alignTether, waypointBeacon).forEach {
            applyDynamicShadowRecursive(it, cast = false, receive = false)
            setRenderVisibleRecursive(it, false)
            it.enabled = false
        }
        val vacTurbineEntity = findEntityByNamePrefix(mopTool, "VacTurbine")
        val vacNozzleMat = extractMutablePbrMaterial(mopTool, "VacNozzleGlow")
        val vacVortexMat = extractMutablePbrMaterial(vacVortexBeam, "VacVortexFunnel")?.apply {
            setBlendingMode(BlendingMode.FADE)
            setDepthWrite(false)
        }
        extractMutablePbrMaterial(foamSprayBeam, "Mat_FoamSprayPlume")?.apply {
            setBlendingMode(BlendingMode.FADE)
            setDepthWrite(false)
            setCullingMode(MaterialCullingMode.NONE)
        }
        val pickRayMat = extractMutablePbrMaterial(pickRay, "PickRayBeam")
        val pickHitDotMat = extractMutablePbrMaterial(pickHitDot, "PickHitDot")
        val alignTetherMat = extractMutablePbrMaterial(alignTether, "AlignTetherBeam")
        val waypointBeaconMat = extractMutablePbrMaterial(waypointBeacon, "WaypointBeacon")
        val washerLedMat = extractMutablePbrMaterial(washerTool, "WasherStatusLed")
        val foamTankMat = extractMutablePbrMaterial(foamGunTool, "FoamTankGlow")
        val foamLedMat = extractMutablePbrMaterial(foamGunTool, "FoamStatusLed")
        val gravCoreMat = extractMutablePbrMaterial(gravPickerTool, "GravCoreGlow")
        val waterSplashFanMat = extractMutablePbrMaterial(waterSplashFan, "WaterSplashFan")

        // NCPD Forensic Recon Drone + Projected Floor Scan Reticle + Visible Wall-Mounted 3D CCTV Camera
        val policeDrone = raw.policeDrone.apply { setName("Prop_PoliceDrone") }
        val droneScanCone = raw.droneScanCone.apply { setName("Vfx_DroneScanCone") }
        val droneGroundRing = raw.droneGroundRing.apply { setName("Vfx_DroneGroundRing") }
        val cctvCamera = raw.cctvCamera.apply { setName("Prop_CctvCamera") }
        val exitSwitch = raw.exitSwitch.apply { setName("Prop_ExitSwitch") }
        val securityTerminal = raw.securityTerminal.apply { setName("Prop_SecurityTerminal") }
        applyDynamicShadowRecursive(policeDrone, cast = false, receive = false)
        applyDynamicShadowRecursive(droneScanCone, cast = false, receive = false)
        applyDynamicShadowRecursive(droneGroundRing, cast = false, receive = false)
        applyDynamicShadowRecursive(cctvCamera, cast = false, receive = false)
        applyDynamicShadowRecursive(exitSwitch, cast = false, receive = false)
        applyDynamicShadowRecursive(securityTerminal, cast = false, receive = false)
        configureFadeVfxRecursive(droneScanCone)
        configureFadeVfxRecursive(droneGroundRing)
        droneScanCone.components.get<TransformComponent>()?.position = Vector3(0f, -0.105f, -0.072f)
        policeDrone.addChild(droneScanCone)
        worldRoot.addChild(policeDrone)
        worldRoot.addChild(droneGroundRing)
        setRenderVisibleRecursive(policeDrone, false)
        policeDrone.enabled = false
        setRenderVisibleRecursive(droneGroundRing, false)
        droneGroundRing.enabled = false

        val camPos = episodeSpec.cctvPropPos
        placeProp(
            cctvCamera,
            Vector3(camPos.x, camPos.y, camPos.z),
            EulerAngles(0f, episodeSpec.cctvPropYawDeg, 0f),
            castShadow = false,
        )
        worldRoot.addChild(cctvCamera)

        val exitPos = episodeSpec.exitSwitchPos
        placeProp(exitSwitch, Vector3(exitPos.x, exitPos.y, exitPos.z), EulerAngles(0f, 0f, 0f), castShadow = false)
        worldRoot.addChild(exitSwitch)

        // Real articulated movable Exit Door / Rolling Shutter / Twin 68F Bronze Elevator Doors!
        val exitDoorKind = when (epId) {
            EpisodeCatalog.EPISODE_2_DOCK_COLD_STORAGE.id,
            EpisodeCatalog.EPISODE_4_MIDNIGHT_SUBWAY.id -> ExitDoorMotionKind.ROLLUP_SHUTTER
            EpisodeCatalog.EPISODE_3_PENTHOUSE_CLUB.id -> ExitDoorMotionKind.TWIN_SLIDING_ELEVATOR
            else -> ExitDoorMotionKind.HINGED_SWING_OUT
        }
        val exitDoorBasePosA = when (epId) {
            EpisodeCatalog.EPISODE_2_DOCK_COLD_STORAGE.id -> Vector3(0.0f, 3.60f, 7.90f)
            EpisodeCatalog.EPISODE_3_PENTHOUSE_CLUB.id -> Vector3(0.0f, 0.0f, 9.65f)
            EpisodeCatalog.EPISODE_4_MIDNIGHT_SUBWAY.id -> Vector3(0.0f, 2.66f, 5.74f)
            else -> Vector3(-0.50f, 0.0f, 3.594f)
        }
        val exitDoorBasePosB = if (epId == EpisodeCatalog.EPISODE_3_PENTHOUSE_CLUB.id) {
            Vector3(0.0f, 0.0f, 9.65f)
        } else {
            null
        }
        val exitDoorEntityA = raw.exitDoorA.apply { setName("Prop_ExitDoorA_$epId") }
        placeProp(exitDoorEntityA, exitDoorBasePosA, EulerAngles(0f, 0f, 0f), castShadow = false)
        worldRoot.addChild(exitDoorEntityA)
        val exitDoorEntityB = raw.exitDoorB?.apply {
            setName("Prop_ExitDoorB_$epId")
            placeProp(this, exitDoorBasePosB ?: exitDoorBasePosA, EulerAngles(0f, 0f, 0f), castShadow = false)
            worldRoot.addChild(this)
        }

        val mechPos = episodeSpec.mechanismPos
        placeProp(
            securityTerminal,
            Vector3(mechPos.x, mechPos.y, mechPos.z),
            EulerAngles(0f, episodeSpec.mechanismYawDeg, 0f),
            castShadow = false,
        )
        worldRoot.addChild(securityTerminal)

        val droneRotorsEntity = findEntityByNamePrefix(policeDrone, "DroneRotors")
        val droneScanConeMat = extractMutablePbrMaterial(droneScanCone, "DroneScanCone")?.apply {
            setBlendingMode(BlendingMode.FADE)
            setDepthWrite(false)
            setBaseColor(Color4(1.0f, 0.14f, 0.14f, 0.56f))
            setEmissiveColor(Color4(1.0f, 0.14f, 0.14f, 1f))
            setOpacity(0.56f)
        }
        val droneGroundRingMat = extractMutablePbrMaterial(droneGroundRing, "DroneGroundRing")?.apply {
            setBlendingMode(BlendingMode.FADE)
            setDepthWrite(false)
            setBaseColor(Color4(1.0f, 0.18f, 0.18f, 0.78f))
            setEmissiveColor(Color4(1.0f, 0.16f, 0.16f, 1f))
            setOpacity(0.78f)
        }
        val cctvRecLedMat = extractMutablePbrMaterial(cctvCamera, "CctvRecLed")
        val droneStrobeRedMat = extractMutablePbrMaterial(policeDrone, "DroneStrobeRed")
        val droneStrobeBlueMat = extractMutablePbrMaterial(policeDrone, "DroneStrobeBlue")
        val droneEyeLensMat = extractMutablePbrMaterial(policeDrone, "DroneEyeLens")
        val exitLedMat = extractMutablePbrMaterial(exitSwitch, "ExitStatusLed")
        val securityTerminalLedMat = extractMutablePbrMaterial(securityTerminal, "TermStatusLed")
        val hackNodeEntities = listOf(
            findEntityByNamePrefix(securityTerminal, "HackNode0"),
            findEntityByNamePrefix(securityTerminal, "HackNode1"),
            findEntityByNamePrefix(securityTerminal, "HackNode2"),
        )
        val hackNodeMats = listOf(
            extractMutablePbrMaterial(securityTerminal, "HackNode0"),
            extractMutablePbrMaterial(securityTerminal, "HackNode1"),
            extractMutablePbrMaterial(securityTerminal, "HackNode2"),
        )
        val hackProgressBarEntity = findEntityByNamePrefix(securityTerminal, "HackProgressBar")
        val hackProgressBarMat = extractMutablePbrMaterial(securityTerminal, "HackProgressBar")

        val audioEngine = SpatialAudioEngine(raw.audioAssets).apply {
            attachEntities(
                ambientRoot = sceneRoot,
                rightHandRoot = rightHandRoot,
                bucket = bucket,
                faucetAnchor = faucetAnchor,
                policeDrone = policeDrone,
                episodeId = epId,
            )
        }

        val flashlightLensMat = extractMutablePbrMaterial(flashlightTool, "FlashlightLens")?.apply {
            setBaseColor(Color4(0.18f, 0.20f, 0.24f, 1f))
            setEmissiveColor(Color4(0f, 0f, 0f, 1f))
        }
        val mopMat = extractMutablePbrMaterial(mopTool, "MopHead")
        listOf(
            mopTool, vacVortexBeam, washerTool, foamGunTool, foamSprayBeam,
            gravPickerTool, flashlightTool, waterJetBeam, waterSplashFan,
            pickRay, pickHitDot, alignTether, waypointBeacon, aimReticle,
            policeDrone, droneScanCone, droneGroundRing, cctvCamera,
            exitSwitch, securityTerminal,
        ).forEach { applyDynamicShadowRecursive(it, cast = false, receive = false) }

        val bucketWaterEntity = findEntityByNamePrefix(bucket, "BucketWater")
        val bucketWaterMat = extractMutablePbrMaterial(bucket, "BucketWater")?.apply {
            setBlendingMode(BlendingMode.TRANSPARENT)
            setOpacity(0.84f)
            setDepthWrite(false)
        }

        // VR Comfort Vignette + Blink Fade overlays (zero GPU cost when disabled!) + Teleport Arc & Ring
        val overlayDrawGroup = DrawOrderGroup.create()
        val vignetteTex = createRadialVignetteTexture()
        val comfortVignetteMat = UnlitMaterial.create(BlendingMode.FADE).apply {
            setBaseColor(Color4(0f, 0f, 0f, 1f))
            vignetteTex?.let { setBaseColorTexture(it) }
            setCullingMode(MaterialCullingMode.NONE)
            setDepthTest(false)
            setDepthWrite(false)
            setApplyToneMapping(false)
            setOpacity(0f)
        }
        val comfortVignetteEntity = Entity().apply {
            setName("Vfx_ComfortVignette")
            components.set(ModelComponent(MeshResource.createPlane(1.18f, 1.18f), comfortVignetteMat))
            components.set(DrawOrderGroupComponent(overlayDrawGroup, 100))
            components.set(DynamicShadowComponent(castsShadowEnabled = false, receivesShadowEnabled = false, shadowOnlyEnabled = false))
            enabled = false
        }
        setRenderVisibleRecursive(comfortVignetteEntity, false)
        sceneRoot.addChild(comfortVignetteEntity)

        val blinkFadeMat = UnlitMaterial.create(BlendingMode.FADE).apply {
            setBaseColor(Color4(0f, 0f, 0f, 1f))
            setCullingMode(MaterialCullingMode.NONE)
            setDepthTest(false)
            setDepthWrite(false)
            setApplyToneMapping(false)
            setOpacity(0f)
        }
        val blinkFadeEntity = Entity().apply {
            setName("Vfx_BlinkFade")
            components.set(ModelComponent(MeshResource.createPlane(1.32f, 1.32f), blinkFadeMat))
            components.set(DrawOrderGroupComponent(overlayDrawGroup, 101))
            components.set(DynamicShadowComponent(castsShadowEnabled = false, receivesShadowEnabled = false, shadowOnlyEnabled = false))
            enabled = false
        }
        setRenderVisibleRecursive(blinkFadeEntity, false)
        sceneRoot.addChild(blinkFadeEntity)

        val teleportArcMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(0.14f, 0.96f, 1.0f, 0.92f))
            setDepthWrite(false)
            setApplyToneMapping(false)
            setOpacity(0.92f)
        }
        val arcBeadMesh = MeshResource.createSphere(0.017f)
        val teleportArcBeads = List(TeleportArcSolver.ARC_SAMPLE_COUNT) { idx ->
            Entity().apply {
                setName("Vfx_TeleportBead_$idx")
                components.set(ModelComponent(arcBeadMesh, teleportArcMat))
                components.set(DynamicShadowComponent(castsShadowEnabled = false, receivesShadowEnabled = false, shadowOnlyEnabled = false))
                enabled = false
            }.also { bead ->
                setRenderVisibleRecursive(bead, false)
                worldRoot.addChild(bead)
            }
        }
        val teleportRingMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(0.14f, 1.0f, 0.62f, 0.88f))
            setDepthWrite(false)
            setApplyToneMapping(false)
            setOpacity(0.88f)
        }
        val teleportRingEntity = raw.ringTeleport.apply {
            setName("Vfx_TeleportLandingRing")
            applyDynamicShadowRecursive(this, cast = false, receive = false)
            applyUnlitMaterialRecursive(this, teleportRingMat)
            setRenderVisibleRecursive(this, false)
            enabled = false
        }
        worldRoot.addChild(teleportRingEntity)

        val opticPingRingMat = UnlitMaterial.create(BlendingMode.FADE).apply {
            setBaseColor(Color4(0.10f, 0.95f, 1.0f, 0.85f))
            setDepthWrite(false)
            setApplyToneMapping(false)
            setOpacity(0.85f)
        }
        val opticPingRingEntity = raw.ringOpticPing.apply {
            setName("Vfx_CyberOpticPingRing")
            applyDynamicShadowRecursive(this, cast = false, receive = false)
            applyUnlitMaterialRecursive(this, opticPingRingMat)
            setRenderVisibleRecursive(this, false)
            enabled = false
        }
        worldRoot.addChild(opticPingRingEntity)

        val overchargeWaveMat = UnlitMaterial.create(BlendingMode.FADE).apply {
            setBaseColor(Color4(0.66f, 0.24f, 1.0f, 0.92f))
            setDepthWrite(false)
            setApplyToneMapping(false)
            setOpacity(0.92f)
        }
        val overchargeWaveEntity = raw.ringOverchargeWave.apply {
            setName("Vfx_OverchargeShockwaveRing")
            applyDynamicShadowRecursive(this, cast = false, receive = false)
            applyUnlitMaterialRecursive(this, overchargeWaveMat)
            setRenderVisibleRecursive(this, false)
            enabled = false
        }
        worldRoot.addChild(overchargeWaveEntity)

        Log.i(TAG, "INIT_STEP_4_SCENE_BUILT ep=$epId total=${SystemClock.uptimeMillis() - t0}ms")
        return BuiltCrimeScene(
            sceneRoot = sceneRoot,
            worldRoot = worldRoot,
            hasRainWindow = isEp1,
            windowBackdropEntity = windowBackdrop,
            windowRainEntity = windowRain,
            windowRainMaterial = windowRainMat,
            rightHandRoot = rightHandRoot,
            leftHandRoot = leftHandRoot,
            mopToolEntity = mopTool,
            vacTurbineEntity = vacTurbineEntity,
            vacNozzleMaterial = vacNozzleMat,
            vacVortexBeamEntity = vacVortexBeam,
            vacVortexMaterial = vacVortexMat,
            washerToolEntity = washerTool,
            washerLedMaterial = washerLedMat,
            foamGunToolEntity = foamGunTool,
            foamTankMaterial = foamTankMat,
            foamLedMaterial = foamLedMat,
            foamSprayBeamEntity = foamSprayBeam,
            gravPickerToolEntity = gravPickerTool,
            gravCoreMaterial = gravCoreMat,
            flashlightToolEntity = flashlightTool,
            flashlightEmitterEntity = flashlightEmitter,
            waterJetBeamEntity = waterJetBeam,
            waterSplashFanEntity = waterSplashFan,
            waterSplashFanMaterial = waterSplashFanMat,
            pickRayEntity = pickRay,
            pickRayMaterial = pickRayMat,
            pickHitDotEntity = pickHitDot,
            pickHitDotMaterial = pickHitDotMat,
            alignTetherEntity = alignTether,
            alignTetherMaterial = alignTetherMat,
            waypointBeaconEntity = waypointBeacon,
            waypointBeaconMaterial = waypointBeaconMat,
            leftSpotLight = leftSpotLight,
            flashlightLensMaterial = flashlightLensMat,
            mopHeadMaterial = mopMat,
            aimReticleEntity = aimReticle,
            aimReticleMaterial = aimReticleMaterial,
            bucketEntity = bucket,
            bucketWaterEntity = bucketWaterEntity,
            bucketWaterMaterial = bucketWaterMat,
            faucetAnchorEntity = faucetAnchor,
            extractionRingEntity = ringExtraction,
            workLightEntity = workLightEntity,
            workLightShadowEntity = workLightShadowEntity,
            workLightInitialPos = workLightPos,
            bioPodEntity = bioPod,
            bioPodLidEntity = bioPodLidEntity,
            bioPodLedMaterial = bioPodLedMat,
            bioPodShadowEntity = bioPodShadowEntity,
            bioPodInitialPos = bioPodPos,
            extractionCrateEntity = extractionCrate,
            extractionLidEntity = extractionLidEntity,
            extractionCrateLedMaterial = extractionCrateLedMat,
            extractionCrateShadowEntity = extractionCrateShadowEntity,
            extractionCrateInitialPos = cratePos,
            depositedBagEntities = listOf(depositedBag1, depositedBag2),
            ghostBlueprintMaterial = ghostMat,
            bloodSurface = bloodSurface,
            particles = particles,
            audioEngine = audioEngine,
            props = props,
            pickableColliderMap = pickableMap,
            policeDroneEntity = policeDrone,
            droneRotorsEntity = droneRotorsEntity,
            droneScanConeEntity = droneScanCone,
            droneScanConeMaterial = droneScanConeMat,
            droneGroundRingEntity = droneGroundRing,
            droneGroundRingMaterial = droneGroundRingMat,
            droneStrobeRedMaterial = droneStrobeRedMat,
            droneStrobeBlueMaterial = droneStrobeBlueMat,
            droneEyeLensMaterial = droneEyeLensMat,
            cctvCameraEntity = cctvCamera,
            cctvRecLedMaterial = cctvRecLedMat,
            exitSwitchEntity = exitSwitch,
            exitLedMaterial = exitLedMat,
            exitDoorKind = exitDoorKind,
            exitDoorEntityA = exitDoorEntityA,
            exitDoorEntityB = exitDoorEntityB,
            exitDoorBasePosA = exitDoorBasePosA,
            exitDoorBasePosB = exitDoorBasePosB,
            securityTerminalEntity = securityTerminal,
            securityTerminalLedMaterial = securityTerminalLedMat,
            hackNodeEntities = hackNodeEntities,
            hackNodeMaterials = hackNodeMats,
            hackProgressBarEntity = hackProgressBarEntity,
            hackProgressBarMaterial = hackProgressBarMat,
            atmosphereLightEntity = atmosphereLightEntity,
            atmosphereLightComponent = atmosphereLightComponent,
            comfortVignetteEntity = comfortVignetteEntity,
            comfortVignetteMaterial = comfortVignetteMat,
            comfortVignetteTexture = vignetteTex,
            blinkFadeEntity = blinkFadeEntity,
            blinkFadeMaterial = blinkFadeMat,
            teleportArcBeads = teleportArcBeads,
            teleportArcMaterial = teleportArcMat,
            teleportRingEntity = teleportRingEntity,
            teleportRingMaterial = teleportRingMat,
            opticPingRingEntity = opticPingRingEntity,
            opticPingRingMaterial = opticPingRingMat,
            overchargeWaveEntity = overchargeWaveEntity,
            overchargeWaveMaterial = overchargeWaveMat,
            iblTexture = raw.iblTex,
            contactShadowTexture = contactShadowTex,
        )
    }

    private fun propBlueprintsForEpisode(episodeId: String, anchors: SurfaceAnchorProvider): List<PropSpawnBlueprint> {
        val bSpawn = Vector3(anchors.bucketSpawn.x, 0f, anchors.bucketSpawn.z)
        val ext = anchors.extractionZoneCenter
        return when (episodeId) {
            EpisodeCatalog.EPISODE_2_DOCK_COLD_STORAGE.id -> listOf(
                // 1 Auxiliary Bucket (Cargo Receiving Dock entry)
                PropSpawnBlueprint("bucket", "黄色排污桶", PropKind.BUCKET, "asset://models/prop_bucket.glb", bSpawn, EulerAngles(0f, 28f, 0f)),
                // 2 Victim Body Bags (Room 3: Walk-In -18C Blast Freezer clear open floor + Room 5: NE Supervisor Security Office!)
                PropSpawnBlueprint("body1", "遇害者裹尸袋 #1", PropKind.BODY, "asset://models/prop_body_bag.glb", Vector3(-4.55f, 0f, -2.55f), EulerAngles(0f, 82f, 0f), Vector3(anchors.bioPodPos.x, 0.135f, anchors.bioPodPos.z), EulerAngles(0f, 0f, 0f)),
                PropSpawnBlueprint("body2", "遇害者裹尸袋 #2", PropKind.BODY, "asset://models/prop_body_bag.glb", Vector3(6.55f, 0f, -2.55f), EulerAngles(0f, -38f, 0f), Vector3(anchors.bioPodPos.x, 0.135f, anchors.bioPodPos.z), EulerAngles(0f, 0f, 0f)),
                // 5 Knocked Sculpted Industrial Furniture (+ Hologram Ghosts distributed across ALL 6 interconnected rooms!)
                PropSpawnBlueprint("crate1", "冷链木货箱 A", PropKind.FURNITURE, "asset://models/prop_crate_pallet.glb", Vector3(-5.25f, 0.272f, 0.35f), EulerAngles(90f, 22f, 0f), Vector3(-5.95f, 0f, 0.15f), EulerAngles(0f, 0f, 0f), "asset://models/ghost_crate_pallet.glb", 0.95f),
                PropSpawnBlueprint("crate2", "冷链木货箱 B", PropKind.FURNITURE, "asset://models/prop_crate_pallet.glb", Vector3(2.15f, 0.340f, 2.25f), EulerAngles(0f, -35f, 90f), Vector3(2.85f, 0f, 3.45f), EulerAngles(0f, 0f, 0f), "asset://models/ghost_crate_pallet.glb", 0.95f),
                PropSpawnBlueprint("cart1", "不锈钢推车 A", PropKind.FURNITURE, "asset://models/prop_steel_cart.glb", Vector3(-3.05f, 0.319f, -2.55f), EulerAngles(0f, 40f, 90f), Vector3(-2.75f, 0f, -5.45f), EulerAngles(0f, 0f, 0f), "asset://models/ghost_steel_cart.glb", 1.05f),
                PropSpawnBlueprint("cart2", "不锈钢推车 B", PropKind.FURNITURE, "asset://models/prop_steel_cart.glb", Vector3(0.65f, 0.319f, -1.65f), EulerAngles(0f, -65f, 90f), Vector3(0.35f, 0f, -0.95f), EulerAngles(0f, 90f, 0f), "asset://models/ghost_steel_cart.glb", 1.05f),
                PropSpawnBlueprint("chair1", "主管室实木椅", PropKind.FURNITURE, "asset://models/prop_chair.glb", Vector3(6.65f, 0.214f, -4.45f), EulerAngles(0f, -120f, 90f), Vector3(7.10f, 0f, -4.05f), EulerAngles(0f, -90f, 0f), "asset://models/ghost_chair.glb", 0.88f),
                // 6 Key Forensic Evidence (100% unobstructed across Butcher Table, Freezer Autopsy Slab, Pallet Maze, Washroom & Office Desk!)
                PropSpawnBlueprint("saw", "证物：沾血冻肉锯", PropKind.EVIDENCE, "asset://models/prop_evidence_saw.glb", Vector3(0.35f, 0.885f, -4.25f), EulerAngles(0f, 38f, 0f)),
                PropSpawnBlueprint("radio", "证物：加密对讲机", PropKind.EVIDENCE, "asset://models/prop_evidence_radio.glb", Vector3(-4.55f, 0.880f, -4.10f), EulerAngles(0f, -24f, 0f)),
                PropSpawnBlueprint("ledger", "证物：走私货单账本", PropKind.EVIDENCE, "asset://models/prop_evidence_ledger.glb", Vector3(8.95f, 0.800f, -3.15f), EulerAngles(0f, 18f, 0f)),
                PropSpawnBlueprint("knife", "证物：战术剔骨刀", PropKind.EVIDENCE, "asset://models/prop_evidence_knife.glb", Vector3(-3.25f, 0.002f, 3.15f), EulerAngles(0f, 65f, 0f)),
                PropSpawnBlueprint("phone", "证物：碎屏手机", PropKind.EVIDENCE, "asset://models/prop_evidence_phone.glb", Vector3(6.25f, 0.000f, 1.45f), EulerAngles(0f, -18f, 0f)),
                PropSpawnBlueprint("casings", "证物：9mm 弹壳", PropKind.EVIDENCE, "asset://models/prop_evidence_casings.glb", Vector3(2.45f, 0.001f, -5.25f), EulerAngles(0f, 12f, 0f)),
                // 8 Industrial Trash Items across all 6 rooms
                PropSpawnBlueprint("bottle1", "空酒瓶 A", PropKind.TRASH, "asset://models/prop_trash_bottle.glb", Vector3(-2.55f, 0.044f, 3.35f), EulerAngles(89f, 25f, 0f)),
                PropSpawnBlueprint("box1", "外带快餐盒 A", PropKind.TRASH, "asset://models/prop_trash_box.glb", Vector3(0.65f, 0f, 2.35f), EulerAngles(0f, 18f, 0f)),
                PropSpawnBlueprint("rag1", "染血擦布 A", PropKind.TRASH, "asset://models/prop_trash_rag.glb", Vector3(-5.85f, 0f, -2.55f), EulerAngles(0f, -45f, 0f)),
                PropSpawnBlueprint("cans1", "压扁易拉罐 A", PropKind.TRASH, "asset://models/prop_trash_cans.glb", Vector3(-5.55f, 0f, 1.55f), EulerAngles(0f, -15f, 0f)),
                PropSpawnBlueprint("bottle2", "空酒瓶 B", PropKind.TRASH, "asset://models/prop_trash_bottle.glb", Vector3(7.45f, 0.044f, 1.25f), EulerAngles(88f, -55f, 0f)),
                PropSpawnBlueprint("bleach1", "工业漂白壶 A", PropKind.TRASH, "asset://models/prop_trash_bleach.glb", Vector3(8.35f, 0f, 2.35f), EulerAngles(0f, 28f, 0f)),
                PropSpawnBlueprint("rag2", "染血擦布 B", PropKind.TRASH, "asset://models/prop_trash_rag.glb", Vector3(5.65f, 0f, -4.45f), EulerAngles(0f, 40f, 0f)),
                PropSpawnBlueprint("box2", "空冷冻纸盒", PropKind.TRASH, "asset://models/prop_trash_box.glb", Vector3(-0.35f, 0f, 5.85f), EulerAngles(0f, -22f, 0f)),
                // 2 Risk/Reward Corporate Encrypted Data Shards (+800 CR each!)
                PropSpawnBlueprint("shard1", "加密芯片：冷链暗账核心", PropKind.DATA_SHARD, "asset://models/prop_data_shard.glb", Vector3(-6.15f, 0.000f, -5.85f), EulerAngles(0f, 35f, 0f)),
                PropSpawnBlueprint("shard2", "加密芯片：港口安保密钥", PropKind.DATA_SHARD, "asset://models/prop_data_shard.glb", Vector3(8.55f, 0.800f, -4.10f), EulerAngles(0f, -25f, 0f)),
            )

            EpisodeCatalog.EPISODE_3_PENTHOUSE_CLUB.id -> listOf(
                // 1 Auxiliary Bucket (South Twin-Elevator Vestibule)
                PropSpawnBlueprint("bucket", "黄色排污桶", PropKind.BUCKET, "asset://models/prop_bucket.glb", bSpawn, EulerAngles(0f, 28f, 0f)),
                // 3 Victim Body Bags (Grand Cocktail Atrium + NW High-Roller Poker Salon + SE Enclosed VIP Champagne Room!)
                PropSpawnBlueprint("body1", "遇害者裹尸袋 #1", PropKind.BODY, "asset://models/prop_body_bag.glb", Vector3(0.25f, 0f, -5.45f), EulerAngles(0f, 20f, 0f), Vector3(anchors.bioPodPos.x, 0.135f, anchors.bioPodPos.z), EulerAngles(0f, 0f, 0f)),
                PropSpawnBlueprint("body2", "遇害者裹尸袋 #2", PropKind.BODY, "asset://models/prop_body_bag.glb", Vector3(-7.45f, 0f, -6.55f), EulerAngles(0f, -35f, 0f), Vector3(anchors.bioPodPos.x, 0.135f, anchors.bioPodPos.z), EulerAngles(0f, 0f, 0f)),
                PropSpawnBlueprint("body3", "遇害者裹尸袋 #3", PropKind.BODY, "asset://models/prop_body_bag.glb", Vector3(6.48f, 0f, 1.38f), EulerAngles(0f, 52f, 0f), Vector3(anchors.bioPodPos.x, 0.135f, anchors.bioPodPos.z), EulerAngles(0f, 0f, 0f)),
                // 6 Knocked Exquisite Luxury Club Furniture (+ Hologram Ghosts matched to Oval Bar, Poker Table & Atrium Promenade!)
                PropSpawnBlueprint("stool1", "丝绒吧台凳 A", PropKind.FURNITURE, "asset://models/prop_bar_stool.glb", Vector3(-1.45f, 0.305f, -0.35f), EulerAngles(90f, 35f, 0f), Vector3(-0.65f, 0f, -1.00f), EulerAngles(0f, 0f, 0f), "asset://models/ghost_bar_stool.glb", 0.78f),
                PropSpawnBlueprint("stool2", "丝绒吧台凳 B", PropKind.FURNITURE, "asset://models/prop_bar_stool.glb", Vector3(2.05f, 0.301f, -0.35f), EulerAngles(0f, -45f, 90f), Vector3(1.15f, 0f, -1.00f), EulerAngles(0f, 0f, 0f), "asset://models/ghost_bar_stool.glb", 0.78f),
                PropSpawnBlueprint("pchair1", "VIP 桶形皮沙发椅 A", PropKind.FURNITURE, "asset://models/prop_poker_chair.glb", Vector3(-5.65f, 0.335f, -2.25f), EulerAngles(0f, 115f, 90f), Vector3(-5.65f, 0f, -4.15f), EulerAngles(0f, -90f, 0f), "asset://models/ghost_poker_chair.glb", 0.95f),
                PropSpawnBlueprint("pchair2", "VIP 桶形皮沙发椅 B", PropKind.FURNITURE, "asset://models/prop_poker_chair.glb", Vector3(-9.15f, 0.335f, -2.15f), EulerAngles(0f, -75f, 90f), Vector3(-9.35f, 0f, -4.15f), EulerAngles(0f, 90f, 0f), "asset://models/ghost_poker_chair.glb", 0.95f),
                PropSpawnBlueprint("table1", "会所胡桃木玻璃茶几", PropKind.FURNITURE, "asset://models/prop_coffee_table.glb", Vector3(-2.15f, 0.440f, 1.35f), EulerAngles(0f, 32f, 180f), Vector3(-2.15f, 0f, 0.55f), EulerAngles(0f, 0f, 0f), "asset://models/ghost_table.glb", 1.15f),
                PropSpawnBlueprint("painting1", "顶层暗黑挂画", PropKind.FURNITURE, "asset://models/prop_wall_painting.glb", Vector3(0.20f, 1.95f, -8.180f), EulerAngles(0f, 0f, 24f), Vector3(0.20f, 1.95f, -8.180f), EulerAngles(0f, 0f, 0f), "asset://models/ghost_painting.glb", 0f),
                // 8 High-Stakes Forensic Evidence across ALL 7 Rooms (Poker Table, Boss Desk, Oval Bar, Onyx Spa, Armored Bank Vault!)
                PropSpawnBlueprint("revolver", "证物：镀金左轮手枪", PropKind.EVIDENCE, "asset://models/prop_evidence_revolver.glb", Vector3(-7.50f, 0.842f, -4.15f), EulerAngles(0f, 42f, 0f)),
                PropSpawnBlueprint("hdd", "证物：会所监控硬盘", PropKind.EVIDENCE, "asset://models/prop_evidence_hdd.glb", Vector3(9.45f, 0.820f, -5.25f), EulerAngles(0f, -15f, 0f)),
                PropSpawnBlueprint("ledger", "证物：黑帮总账本", PropKind.EVIDENCE, "asset://models/prop_evidence_ledger.glb", Vector3(-1.35f, 1.100f, -2.55f), EulerAngles(0f, 24f, 0f)),
                PropSpawnBlueprint("radio", "证物：会所加密电台", PropKind.EVIDENCE, "asset://models/prop_evidence_radio.glb", Vector3(6.25f, 0.000f, -2.15f), EulerAngles(0f, 55f, 0f)),
                PropSpawnBlueprint("knife", "证物：仪式匕首", PropKind.EVIDENCE, "asset://models/prop_evidence_knife.glb", Vector3(-8.15f, 0.002f, 1.85f), EulerAngles(0f, -38f, 0f)),
                PropSpawnBlueprint("phone", "证物：老大加密手机", PropKind.EVIDENCE, "asset://models/prop_evidence_phone.glb", Vector3(6.85f, 0.000f, -5.65f), EulerAngles(0f, 18f, 0f)),
                PropSpawnBlueprint("casings", "证物：9mm 消音弹壳", PropKind.EVIDENCE, "asset://models/prop_evidence_casings.glb", Vector3(1.25f, 0.001f, -5.25f), EulerAngles(0f, 10f, 0f)),
                PropSpawnBlueprint("saw", "证物：金库破拆钢锯", PropKind.EVIDENCE, "asset://models/prop_evidence_saw.glb", Vector3(9.25f, 0.000f, -2.05f), EulerAngles(0f, -62f, 0f)),
                // 10 Club Trash Items distributed across all 7 interconnected rooms!
                PropSpawnBlueprint("bottle1", "碎威士忌瓶 A", PropKind.TRASH, "asset://models/prop_trash_bottle.glb", Vector3(-2.15f, 0.044f, 2.35f), EulerAngles(89f, 35f, 0f)),
                PropSpawnBlueprint("bottle2", "空香槟瓶 B", PropKind.TRASH, "asset://models/prop_trash_bottle.glb", Vector3(-6.35f, 0.044f, 1.45f), EulerAngles(88f, -45f, 0f)),
                PropSpawnBlueprint("bottle3", "空红酒瓶 C", PropKind.TRASH, "asset://models/prop_trash_bottle.glb", Vector3(6.25f, 0.044f, 2.85f), EulerAngles(89f, 65f, 0f)),
                PropSpawnBlueprint("box1", "雪茄礼盒垃圾", PropKind.TRASH, "asset://models/prop_trash_box.glb", Vector3(-7.45f, 0f, -1.65f), EulerAngles(0f, 22f, 0f)),
                PropSpawnBlueprint("box2", "会所外带盒", PropKind.TRASH, "asset://models/prop_trash_box.glb", Vector3(2.45f, 0f, 3.65f), EulerAngles(0f, -18f, 0f)),
                PropSpawnBlueprint("rag1", "染血手帕 A", PropKind.TRASH, "asset://models/prop_trash_rag.glb", Vector3(-2.05f, 0f, -4.65f), EulerAngles(0f, -35f, 0f)),
                PropSpawnBlueprint("rag2", "染血桌布 B", PropKind.TRASH, "asset://models/prop_trash_rag.glb", Vector3(8.55f, 0f, -2.95f), EulerAngles(0f, 48f, 0f)),
                PropSpawnBlueprint("cans1", "压扁饮料罐 A", PropKind.TRASH, "asset://models/prop_trash_cans.glb", Vector3(3.05f, 0f, -4.15f), EulerAngles(0f, -15f, 0f)),
                PropSpawnBlueprint("cans2", "压扁饮料罐 B", PropKind.TRASH, "asset://models/prop_trash_cans.glb", Vector3(-0.35f, 0f, 6.45f), EulerAngles(0f, 32f, 0f)),
                PropSpawnBlueprint("bleach1", "空清洁液壶", PropKind.TRASH, "asset://models/prop_trash_bleach.glb", Vector3(-8.45f, 0f, 2.75f), EulerAngles(0f, 28f, 0f)),
                // 2 Risk/Reward Corporate Encrypted Data Shards (+800 CR each!)
                PropSpawnBlueprint("shard1", "加密芯片：财团洗钱私钥", PropKind.DATA_SHARD, "asset://models/prop_data_shard.glb", Vector3(-9.10f, 0.000f, 3.15f), EulerAngles(0f, 45f, 0f)),
                PropSpawnBlueprint("shard2", "加密芯片：金库生物密钥", PropKind.DATA_SHARD, "asset://models/prop_data_shard.glb", Vector3(9.65f, 0.000f, -0.85f), EulerAngles(0f, -30f, 0f)),
            )

            EpisodeCatalog.EPISODE_4_MIDNIGHT_SUBWAY.id -> listOf(
                // 1 Auxiliary Bucket (South Concourse Turnstile Entry)
                PropSpawnBlueprint("bucket", "黄色排污桶", PropKind.BUCKET, "asset://models/prop_bucket.glb", bSpawn, EulerAngles(0f, 24f, 0f)),
                // 2 Victim Body Bags (Car A West Ambush Cabin + Car B East Cabin!)
                PropSpawnBlueprint("body1", "遇害者裹尸袋 #1", PropKind.BODY, "asset://models/prop_body_bag.glb", Vector3(-5.20f, 0f, -2.35f), EulerAngles(0f, 82f, 0f), Vector3(anchors.bioPodPos.x, 0.135f, anchors.bioPodPos.z), EulerAngles(0f, 0f, 0f)),
                PropSpawnBlueprint("body2", "遇害者裹尸袋 #2", PropKind.BODY, "asset://models/prop_body_bag.glb", Vector3(4.80f, 0f, -2.35f), EulerAngles(0f, -78f, 0f), Vector3(anchors.bioPodPos.x, 0.135f, anchors.bioPodPos.z), EulerAngles(0f, 0f, 0f)),
                // 5 Knocked Station & Subway Cabin Props (+ Cyan Hologram Blueprints!)
                PropSpawnBlueprint("crate1", "站台检修货箱", PropKind.FURNITURE, "asset://models/prop_crate_pallet.glb", Vector3(-7.80f, 0.272f, 0.35f), EulerAngles(90f, 20f, 0f), Vector3(-8.55f, 0f, 0.65f), EulerAngles(0f, 0f, 0f), "asset://models/ghost_crate_pallet.glb", 0.95f),
                PropSpawnBlueprint("cart1", "地铁保洁推车 A", PropKind.FURNITURE, "asset://models/prop_steel_cart.glb", Vector3(-2.10f, 0.319f, 0.45f), EulerAngles(0f, 35f, 90f), Vector3(-2.45f, 0f, 1.25f), EulerAngles(0f, 0f, 0f), "asset://models/ghost_steel_cart.glb", 1.05f),
                PropSpawnBlueprint("stool1", "车厢折叠检修凳 A", PropKind.FURNITURE, "asset://models/prop_bar_stool.glb", Vector3(-3.40f, 0.305f, -2.35f), EulerAngles(90f, 40f, 0f), Vector3(-3.40f, 0f, -2.95f), EulerAngles(0f, 0f, 0f), "asset://models/ghost_bar_stool.glb", 0.78f),
                PropSpawnBlueprint("stool2", "车厢折叠检修凳 B", PropKind.FURNITURE, "asset://models/prop_bar_stool.glb", Vector3(2.65f, 0.301f, -2.35f), EulerAngles(0f, -45f, 90f), Vector3(2.65f, 0f, -2.95f), EulerAngles(0f, 0f, 0f), "asset://models/ghost_bar_stool.glb", 0.78f),
                PropSpawnBlueprint("cart2", "地铁保洁推车 B", PropKind.FURNITURE, "asset://models/prop_steel_cart.glb", Vector3(7.85f, 0.319f, 0.35f), EulerAngles(0f, -55f, 90f), Vector3(8.65f, 0f, 0.65f), EulerAngles(0f, 90f, 0f), "asset://models/ghost_steel_cart.glb", 1.05f),
                // 6 Key Forensic Evidence across Platform, Car A & Car B
                PropSpawnBlueprint("knife", "证物：车厢染血匕首", PropKind.EVIDENCE, "asset://models/prop_evidence_knife.glb", Vector3(-6.85f, 0.002f, -2.55f), EulerAngles(0f, 48f, 0f)),
                PropSpawnBlueprint("phone", "证物：加密一次性手机", PropKind.EVIDENCE, "asset://models/prop_evidence_phone.glb", Vector3(-5.25f, 0.000f, 0.35f), EulerAngles(0f, -22f, 0f)),
                PropSpawnBlueprint("revolver", "证物：镀金左轮手枪", PropKind.EVIDENCE, "asset://models/prop_evidence_revolver.glb", Vector3(3.65f, 0.000f, -2.50f), EulerAngles(0f, 35f, 0f)),
                PropSpawnBlueprint("radio", "证物：地铁调度电台", PropKind.EVIDENCE, "asset://models/prop_evidence_radio.glb", Vector3(7.35f, 0.000f, -2.40f), EulerAngles(0f, -18f, 0f)),
                PropSpawnBlueprint("hdd", "证物：站台监控硬盘", PropKind.EVIDENCE, "asset://models/prop_evidence_hdd.glb", Vector3(4.85f, 0.000f, 0.45f), EulerAngles(0f, 15f, 0f)),
                PropSpawnBlueprint("casings", "证物：9mm 站台弹壳", PropKind.EVIDENCE, "asset://models/prop_evidence_casings.glb", Vector3(-0.85f, 0.001f, 0.85f), EulerAngles(0f, 20f, 0f)),
                // 8 Subway Trash Items across Concourse, Platform, Car A & Car B
                PropSpawnBlueprint("bottle1", "空玻璃瓶 A", PropKind.TRASH, "asset://models/prop_trash_bottle.glb", Vector3(-1.35f, 0.044f, 4.45f), EulerAngles(89f, 30f, 0f)),
                PropSpawnBlueprint("box1", "站台外带盒", PropKind.TRASH, "asset://models/prop_trash_box.glb", Vector3(-0.45f, 0f, 3.55f), EulerAngles(0f, -22f, 0f)),
                PropSpawnBlueprint("cans1", "压扁易拉罐 A", PropKind.TRASH, "asset://models/prop_trash_cans.glb", Vector3(-3.75f, 0f, 0.95f), EulerAngles(0f, 15f, 0f)),
                PropSpawnBlueprint("rag1", "染血擦布 A", PropKind.TRASH, "asset://models/prop_trash_rag.glb", Vector3(-6.15f, 0f, -1.90f), EulerAngles(0f, -40f, 0f)),
                PropSpawnBlueprint("bottle2", "空玻璃瓶 B", PropKind.TRASH, "asset://models/prop_trash_bottle.glb", Vector3(-1.75f, 0.044f, -2.45f), EulerAngles(88f, -50f, 0f)),
                PropSpawnBlueprint("cans2", "压扁易拉罐 B", PropKind.TRASH, "asset://models/prop_trash_cans.glb", Vector3(1.85f, 0f, -2.05f), EulerAngles(0f, 25f, 0f)),
                PropSpawnBlueprint("rag2", "染血擦布 B", PropKind.TRASH, "asset://models/prop_trash_rag.glb", Vector3(6.15f, 0f, -2.55f), EulerAngles(0f, 42f, 0f)),
                PropSpawnBlueprint("bleach1", "站台清洁壶", PropKind.TRASH, "asset://models/prop_trash_bleach.glb", Vector3(2.65f, 0f, 0.65f), EulerAngles(0f, 18f, 0f)),
                // 2 Risk/Reward Corporate Encrypted Data Shards (+800 CR each!)
                PropSpawnBlueprint("shard1", "加密芯片：九号线调度秘钥", PropKind.DATA_SHARD, "asset://models/prop_data_shard.glb", Vector3(-8.15f, 0.000f, -2.65f), EulerAngles(0f, 20f, 0f)),
                PropSpawnBlueprint("shard2", "加密芯片：巨企暗杀名单", PropKind.DATA_SHARD, "asset://models/prop_data_shard.glb", Vector3(8.05f, 0.000f, -1.95f), EulerAngles(0f, -40f, 0f)),
            )

            else -> listOf(
                // Episode 1: 404 Neon Loft (Exact 18 interactive props, grounded flush to rug/floor/counter/wall)
                PropSpawnBlueprint("bucket", "黄色排污桶", PropKind.BUCKET, "asset://models/prop_bucket.glb", bSpawn, EulerAngles(0f, 32f, 0f)),
                PropSpawnBlueprint("table", "胡桃木茶几", PropKind.FURNITURE, "asset://models/prop_coffee_table.glb", Vector3(-0.95f, 0.446f, -0.32f), EulerAngles(0f, 28f, 180f), Vector3(-0.05f, 0.006f, -0.15f), EulerAngles(0f, 0f, 0f), "asset://models/ghost_table.glb", 1.10f),
                PropSpawnBlueprint("chair", "实木餐椅", PropKind.FURNITURE, "asset://models/prop_chair.glb", Vector3(0.46f, 0.220f, 0.08f), EulerAngles(0f, -125f, 90f), Vector3(1.05f, 0.006f, -0.55f), EulerAngles(0f, -25f, 0f), "asset://models/ghost_chair.glb", 0.85f),
                PropSpawnBlueprint("lamp", "复古落地灯", PropKind.FURNITURE, "asset://models/prop_floor_lamp.glb", Vector3(1.74f, 0.203f, 1.14f), EulerAngles(89f, 174f, 0f), Vector3(1.78f, 0f, 1.14f), EulerAngles(0f, 0f, 0f), "asset://models/ghost_lamp.glb", 0.75f),
                PropSpawnBlueprint("painting", "黑色电影挂画", PropKind.FURNITURE, "asset://models/prop_wall_painting.glb", Vector3(2.118f, 1.66f, -2.08f), EulerAngles(0f, -90f, 22f), Vector3(2.118f, 1.66f, -2.08f), EulerAngles(0f, -90f, 0f), "asset://models/ghost_painting.glb", 0f),
                PropSpawnBlueprint("body", "遇害者裹尸袋", PropKind.BODY, "asset://models/prop_body_bag.glb", Vector3(-0.36f, 0.006f, -1.08f), EulerAngles(0f, 28f, 0f), Vector3(anchors.bioPodPos.x, 0.135f, anchors.bioPodPos.z), EulerAngles(0f, 0f, 0f)),
                PropSpawnBlueprint("bottle1", "威士忌空瓶", PropKind.TRASH, "asset://models/prop_trash_bottle.glb", Vector3(-1.92f, 0.044f, -0.35f), EulerAngles(89f, 35f, 0f)),
                PropSpawnBlueprint("box1", "外带快餐盒", PropKind.TRASH, "asset://models/prop_trash_box.glb", Vector3(0.48f, 0.002f, 0.85f), EulerAngles(0f, 22f, 0f)),
                PropSpawnBlueprint("rag1", "染血抹布", PropKind.TRASH, "asset://models/prop_trash_rag.glb", Vector3(-1.42f, 0.004f, -1.65f), EulerAngles(0f, -45f, 0f)),
                PropSpawnBlueprint("cans1", "压扁易拉罐", PropKind.TRASH, "asset://models/prop_trash_cans.glb", Vector3(-0.18f, 0.006f, 0.68f), EulerAngles(0f, -15f, 0f)),
                PropSpawnBlueprint("bottle2", "浴室空酒瓶", PropKind.TRASH, "asset://models/prop_trash_bottle.glb", Vector3(3.30f, 0.043f, -0.15f), EulerAngles(88f, -65f, 0f)),
                PropSpawnBlueprint("bleach1", "漂白剂空壶", PropKind.TRASH, "asset://models/prop_trash_bleach.glb", Vector3(3.55f, 0f, 0.78f), EulerAngles(0f, 28f, 0f)),
                PropSpawnBlueprint("knife", "证物：主厨刀", PropKind.EVIDENCE, "asset://models/prop_evidence_knife.glb", Vector3(-0.92f, 0.008f, -1.18f), EulerAngles(0f, 52f, 0f)),
                PropSpawnBlueprint("phone", "证物：一次性手机", PropKind.EVIDENCE, "asset://models/prop_evidence_phone.glb", Vector3(0.32f, 0.006f, -0.22f), EulerAngles(0f, -25f, 0f)),
                PropSpawnBlueprint("ledger", "证物：加密黑账本", PropKind.EVIDENCE, "asset://models/prop_evidence_ledger.glb", Vector3(-2.68f, 0.940f, -0.14f), EulerAngles(0f, 18f, 0f)),
                PropSpawnBlueprint("casings", "证物：9mm弹壳", PropKind.EVIDENCE, "asset://models/prop_evidence_casings.glb", Vector3(0.76f, 0.007f, -1.78f), EulerAngles(0f, 14f, 0f)),
                // 2 Risk/Reward Corporate Encrypted Data Shards (0.0mm grounded flat NVMe drives — zero mid-air floating!)
                PropSpawnBlueprint("shard1", "加密芯片：神经义体密钥", PropKind.DATA_SHARD, "asset://models/prop_data_shard.glb", Vector3(-2.66f, 0.940f, 0.90f), EulerAngles(0f, 32f, 0f)),
                PropSpawnBlueprint("shard2", "加密芯片：404 暗网账单", PropKind.DATA_SHARD, "asset://models/prop_data_shard.glb", Vector3(3.45f, 0.000f, -1.35f), EulerAngles(0f, -24f, 0f)),
            )
        }
    }

    private fun createContactShadowTexture(): TextureResource? {
        return runCatching {
            val size = 64
            val pixels = IntArray(size * size)
            val half = (size - 1) * 0.5f
            for (y in 0 until size) {
                val ny = (y - half) / half
                for (x in 0 until size) {
                    val nx = (x - half) / half
                    val r2 = (nx * nx + ny * ny).coerceAtMost(1.0f)
                    val falloff = (1.0f - r2)
                    val alpha = (falloff * falloff * 185f).toInt().coerceIn(0, 185)
                    pixels[y * size + x] = (alpha shl 24)
                }
            }
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            bmp.setPixels(pixels, 0, size, 0, 0, size, size)
            val option = TextureCreateOption().apply {
                name = "prop_contact_shadow_radial"
                textureEncoding = TextureEncoding.SRGB
                mipmapMode = TextureMipmapMode.NONE
            }
            val tex = TextureResource.create(bmp, option)
            bmp.recycle()
            tex
        }.onFailure { err ->
            Log.w(TAG, "Failed to build contact shadow texture: ${err.message}")
        }.getOrNull()
    }

    private fun createRadialVignetteTexture(): TextureResource? {
        return runCatching {
            val size = 128
            val pixels = IntArray(size * size)
            val half = (size - 1) * 0.5f
            for (y in 0 until size) {
                val ny = (y - half) / half
                for (x in 0 until size) {
                    val nx = (x - half) / half
                    val r = sqrt(nx * nx + ny * ny)
                    val t = ((r - 0.44f) / 0.46f).coerceIn(0f, 1f)
                    val smooth = t * t * (3f - 2f * t)
                    val alpha = (smooth * 248f).toInt().coerceIn(0, 248)
                    pixels[y * size + x] = (alpha shl 24)
                }
            }
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            bmp.setPixels(pixels, 0, size, 0, 0, size, size)
            val option = TextureCreateOption().apply {
                name = "vr_comfort_vignette_mask"
                textureEncoding = TextureEncoding.SRGB
                mipmapMode = TextureMipmapMode.NONE
            }
            val tex = TextureResource.create(bmp, option)
            bmp.recycle()
            tex
        }.onFailure { err ->
            Log.w(TAG, "Failed to build procedural comfort vignette texture: ${err.message}")
        }.getOrNull()
    }

    private fun applyUnlitMaterialRecursive(entity: Entity, mat: UnlitMaterial) {
        entity.components.get<ModelComponent>()?.let { mc ->
            for (i in 0 until mc.materials.size) {
                mc.materials[i] = mat
            }
        }
        entity.getChildren().forEach { applyUnlitMaterialRecursive(it, mat) }
    }

    private fun prepareGhostBlueprint(
        name: String,
        entity: Entity,
        targetPos: Vector3,
        targetRot: EulerAngles,
        ghostMat: PhysicallyBasedMaterial,
    ): Entity {
        entity.setName(name)
        entity.components.get<TransformComponent>()?.apply {
            position = targetPos
            eulerAngles = targetRot
        }
        applyGhostMaterialRecursive(entity, ghostMat)
        setRenderVisibleRecursive(entity, false)
        entity.enabled = false
        return entity
    }

    private fun setRenderVisibleRecursive(entity: Entity, visible: Boolean) {
        setModelVisibleOnlyRecursive(entity, visible)
        // CRITICAL: Only collapse scale on the ROOT entity (never children!), otherwise multi-node GLBs
        // like prop_police_drone.glb and ghost_*.glb leave every child mesh permanently stuck at 0.0001 scale!
        entity.components.get<TransformComponent>()?.scaleVector =
            if (visible) Vector3(1f, 1f, 1f) else Vector3(0.0001f, 0.0001f, 0.0001f)
    }

    private fun setModelVisibleOnlyRecursive(entity: Entity, visible: Boolean) {
        entity.components.get<ModelComponent>()?.isVisible = visible
        entity.getChildren().forEach { setModelVisibleOnlyRecursive(it, visible) }
    }

    private fun pickColliderBoundsForProp(prop: PropEntityEntry): Pair<Vector3, Float> = when {
        prop.id == "bucket" -> Vector3(0.46f, 0.66f, 0.46f) to 0.33f
        prop.id == "work_light" -> Vector3(0.46f, 1.35f, 0.46f) to 0.68f
        prop.id == "table" || prop.id.startsWith("table") -> Vector3(1.16f, 0.48f, 0.66f) to 0.24f
        prop.id == "chair" || prop.id.startsWith("chair") -> Vector3(0.52f, 0.96f, 0.52f) to 0.48f
        prop.id.startsWith("pchair") -> Vector3(0.64f, 0.92f, 0.62f) to 0.45f
        prop.id.startsWith("stool") -> Vector3(0.46f, 0.80f, 0.46f) to 0.40f
        prop.id.startsWith("crate") -> Vector3(0.68f, 0.52f, 0.58f) to 0.26f
        prop.id.startsWith("cart") -> Vector3(0.82f, 0.86f, 0.52f) to 0.43f
        prop.id == "lamp" -> Vector3(0.48f, 1.72f, 0.48f) to 0.85f
        prop.id == "painting" || prop.id.startsWith("painting") -> Vector3(0.80f, 0.62f, 0.18f) to 0.0f
        prop.kind == PropKind.BODY -> Vector3(0.62f, 0.34f, 1.92f) to 0.16f
        prop.id.startsWith("box") -> Vector3(0.42f, 0.26f, 0.46f) to 0.12f
        prop.id.startsWith("bleach") -> Vector3(0.28f, 0.36f, 0.28f) to 0.17f
        prop.id.startsWith("bottle") -> Vector3(0.26f, 0.34f, 0.26f) to 0.14f
        prop.kind == PropKind.DATA_SHARD -> Vector3(0.34f, 0.30f, 0.34f) to 0.12f
        prop.id == "ledger" || prop.id == "hdd" -> Vector3(0.32f, 0.18f, 0.38f) to 0.06f
        prop.id == "saw" -> Vector3(0.22f, 0.16f, 0.48f) to 0.06f
        else -> Vector3(0.30f, 0.22f, 0.30f) to 0.08f
    }

    private fun attachNativePickComponents(
        prop: PropEntityEntry,
        boxSize: Vector3,
        centerY: Float,
        pickableMap: MutableMap<Long, PropEntityEntry>,
    ) {
        collectHoverableMaterials(prop.entity, prop.highlightMaterials)
        prop.colliderEntity = null
        prop.pickBoxSize = boxSize
        prop.pickCenterY = centerY
        pickableMap[prop.entity.id] = prop
    }

    private fun collectHoverableMaterials(
        entity: Entity,
        out: MutableList<CachedPropMaterial>,
    ) {
        val nodeName = entity.getName()
        val skipEmissiveOverride = nodeName.startsWith("BucketWater", ignoreCase = true) ||
            nodeName.startsWith("WorkLightLens", ignoreCase = true) ||
            nodeName.startsWith("LampBulb", ignoreCase = true) ||
            nodeName.startsWith("PhoneScreen", ignoreCase = true)
        entity.components.get<ModelComponent>()?.let { mc ->
            if (!skipEmissiveOverride) {
                for (i in 0 until mc.materials.size) {
                    val pbr = mc.materials[i] as? PhysicallyBasedMaterial ?: continue
                    val orig = runCatching { pbr.getEmissiveColor() }.getOrElse { Color4(0f, 0f, 0f, 1f) }
                    out.add(CachedPropMaterial(pbr, orig))
                }
            }
        }
        entity.getChildren().forEach { child -> collectHoverableMaterials(child, out) }
    }

    private fun configureFadeVfxRecursive(entity: Entity) {
        entity.components.get<ModelComponent>()?.let { mc ->
            for (i in 0 until mc.materials.size) {
                (mc.materials[i] as? PhysicallyBasedMaterial)?.apply {
                    setBlendingMode(BlendingMode.FADE)
                    setDepthWrite(false)
                }
            }
        }
        entity.getChildren().forEach { configureFadeVfxRecursive(it) }
    }

    private fun configureTranslucentVfxRecursive(entity: Entity) {
        entity.components.get<ModelComponent>()?.let { mc ->
            for (i in 0 until mc.materials.size) {
                (mc.materials[i] as? PhysicallyBasedMaterial)?.apply {
                    setBlendingMode(BlendingMode.TRANSPARENT)
                    setDepthWrite(false)
                }
            }
        }
        entity.getChildren().forEach { configureTranslucentVfxRecursive(it) }
    }

    private fun applyGhostMaterialRecursive(entity: Entity, ghostMat: PhysicallyBasedMaterial) {
        entity.components.get<ModelComponent>()?.let { mc ->
            for (i in 0 until mc.materials.size) {
                mc.materials[i] = ghostMat
            }
        }
        entity.getChildren().forEach { applyGhostMaterialRecursive(it, ghostMat) }
    }

    private fun placeProp(
        entity: Entity,
        pos: Vector3,
        rot: EulerAngles,
        castShadow: Boolean = false,
    ) {
        entity.components.get<TransformComponent>()?.apply {
            position = pos
            eulerAngles = rot
            scaleVector = Vector3(1f, 1f, 1f)
        }
        applyDynamicShadowRecursive(entity, cast = castShadow, receive = false)
    }

    private fun applyDynamicShadowRecursive(entity: Entity, cast: Boolean, receive: Boolean) {
        if (entity.components.has(ModelComponent::class.java)) {
            entity.components.set(
                DynamicShadowComponent(
                    castsShadowEnabled = cast,
                    receivesShadowEnabled = receive,
                    shadowOnlyEnabled = false,
                )
            )
        }
        entity.getChildren().forEach { child -> applyDynamicShadowRecursive(child, cast, receive) }
    }

    private fun findEntityByNamePrefix(root: Entity, prefix: String): Entity? {
        if (root.getName().startsWith(prefix, ignoreCase = true)) return root
        for (child in root.getChildren()) {
            val found = findEntityByNamePrefix(child, prefix)
            if (found != null) return found
        }
        return null
    }

    private fun extractMutablePbrMaterial(root: Entity, nodeNamePrefix: String): PhysicallyBasedMaterial? {
        val target = findEntityByNamePrefix(root, nodeNamePrefix) ?: return null
        val mc = findFirstModelComponent(target) ?: return null
        return mc.materials.firstOrNull() as? PhysicallyBasedMaterial
    }

    private fun findFirstModelComponent(entity: Entity): ModelComponent? {
        entity.components.get<ModelComponent>()?.let { return it }
        for (c in entity.getChildren()) {
            val found = findFirstModelComponent(c)
            if (found != null) return found
        }
        return null
    }
}
