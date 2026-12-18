package com.pico.crimescenecleaner.cleaning

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Log
import com.pico.crimescenecleaner.core.CleanableSurfaceSpec
import com.pico.crimescenecleaner.state.RushContract
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.DrawOrderGroup
import com.pico.spatial.core.ecs.DrawOrderGroupComponent
import com.pico.spatial.core.ecs.DynamicShadowComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialTextureParameter
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.TextureCreateOption
import com.pico.spatial.core.ecs.resource.TextureEncoding
import com.pico.spatial.core.ecs.resource.TextureMipmapMode
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.ecs.simulation.CollisionInfoDetailLevel
import com.pico.spatial.core.ecs.simulation.CollisionResponseMode
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/** Coordinates & mapping utilities between apartment world coords and cleanable BloodMaskTiles. */
object BloodSurfaceMath {
    data class TileHit(
        val tileIndex: Int,
        val localU: Float,
        val localV: Float,
    )

    fun mapWorldPointToTile(spec: CleanableSurfaceSpec, wx: Float, wy: Float, wz: Float): TileHit? {
        val uTotal: Float
        val vTotal: Float
        if (spec.isFloor) {
            if (wy < -0.15f || wy > 0.25f) return null
            if (wx < spec.minX || wx > spec.maxX || wz < spec.minZ || wz > spec.maxZ) return null
            uTotal = ((wx - spec.minX) / (spec.maxX - spec.minX)).coerceIn(0f, 0.9999f)
            // EulerAngles(-90, 0, 0) maps +Y (top of texture v=0) to -Z (minZ) and -Y (v=1) to +Z (maxZ)
            vTotal = ((wz - spec.minZ) / (spec.maxZ - spec.minZ)).coerceIn(0f, 0.9999f)
        } else {
            if (abs(wz - spec.minZ) > 0.26f) return null
            if (wx < spec.minX || wx > spec.maxX || wy < spec.yBottom || wy > spec.yTop) return null
            uTotal = ((wx - spec.minX) / (spec.maxX - spec.minX)).coerceIn(0f, 0.9999f)
            vTotal = (1f - (wy - spec.yBottom) / (spec.yTop - spec.yBottom)).coerceIn(0f, 0.9999f)
        }

        val col = (uTotal * spec.cols).toInt().coerceIn(0, spec.cols - 1)
        val row = (vTotal * spec.rows).toInt().coerceIn(0, spec.rows - 1)
        val localU = (uTotal * spec.cols) - col
        val localV = (vTotal * spec.rows) - row
        return TileHit(row * spec.cols + col, localU, localV)
    }
}

data class PatternStamp(val pixels: IntArray, val w: Int, val h: Int)

private class TileRuntimeNode(
    val spec: CleanableSurfaceSpec,
    val tile: BloodMaskTile,
    val centerWorld: Vector3,
    val tileW: Float,
    val tileH: Float,
    val entity: Entity,
    val material: UnlitMaterial,
    val bitmap: Bitmap,
    var currentTexture: TextureResource?,
    var lastUploadMs: Long = 0L,
)

class ChunkedBloodSurface(
    private val context: Context,
    private val specs: List<CleanableSurfaceSpec>,
    private val episodeId: String = "ep1_neon_loft",
    private val rushContract: RushContract? = null,
) {
    val rootEntity: Entity = Entity().apply { setName("BloodStainRoot") }
    private val nodes = mutableListOf<TileRuntimeNode>()
    private val colliderToSurface = HashMap<Long, CleanableSurfaceSpec>()
    private var initialBloodWeight: Long = 1L

    private val stampsCache = mutableListOf<PatternStamp?>()
    private var bootStampCache: PatternStamp? = null
    private var resetStartMs: Long = 0L
    private var staggeredResetActive: Boolean = false

    fun buildAndAttach(preloadedStamps: List<PatternStamp?>? = null, preloadedBootStamp: PatternStamp? = null) {
        val stamps = preloadedStamps ?: loadBrushStamps(context)
        bootStampCache = preloadedBootStamp ?: loadBootPrintStamp(context)
        stampsCache.clear()
        stampsCache.addAll(stamps)
        val drawGroup = DrawOrderGroup.create()
        var drawOrder = 10

        for (spec in specs) {
            val totalW = spec.maxX - spec.minX
            val totalH = if (spec.isFloor) (spec.maxZ - spec.minZ) else (spec.yTop - spec.yBottom)
            val tileW = totalW / spec.cols
            val tileH = totalH / spec.rows

            for (row in 0 until spec.rows) {
                for (col in 0 until spec.cols) {
                    val cx = spec.minX + (col + 0.5f) * tileW
                    val cy: Float
                    val cz: Float
                    if (spec.isFloor) {
                        cy = spec.yBottom
                        cz = spec.minZ + (row + 0.5f) * tileH
                    } else {
                        cy = spec.yTop - (row + 0.5f) * tileH
                        cz = spec.minZ
                    }

                    val tile = BloodMaskTile("${spec.id}_${row}_${col}", TILE_RES, TILE_RES, isFloor = spec.isFloor)
                    val mesh = MeshResource.createPlane(tileW, tileH)
                    // UnlitMaterial(BlendingMode.FADE) avoids full-screen double PBR+IBL evaluation on all 20-36 floor/wall stain quads
                    // while preserving smooth feathered transparency, vivid crimson/foam/wetness colors, and tone-mapping!
                    val material = UnlitMaterial.create(BlendingMode.FADE).apply {
                        setBaseColor(Color4.WHITE)
                        setApplyToneMapping(true)
                        setDepthWrite(false)
                    }
                    val tileEntity = Entity().apply {
                        setName("StainTile_${tile.id}")
                        components.set(ModelComponent(mesh, material))
                        components.set(DrawOrderGroupComponent(drawGroup, drawOrder++))
                        components.set(
                            DynamicShadowComponent(
                                castsShadowEnabled = false,
                                receivesShadowEnabled = false,
                                shadowOnlyEnabled = false,
                            )
                        )
                        components.get<TransformComponent>()?.apply {
                            position = Vector3(cx, cy, cz)
                            eulerAngles = if (spec.isFloor) EulerAngles(-90f, 0f, 0f) else EulerAngles(0f, 0f, 0f)
                        }
                    }
                    val bmp = Bitmap.createBitmap(TILE_RES, TILE_RES, Bitmap.Config.ARGB_8888)
                    val node = TileRuntimeNode(
                        spec = spec,
                        tile = tile,
                        centerWorld = Vector3(cx, cy, cz),
                        tileW = tileW,
                        tileH = tileH,
                        entity = tileEntity,
                        material = material,
                        bitmap = bmp,
                        currentTexture = null,
                    )
                    nodes.add(node)
                    rootEntity.addChild(tileEntity)
                }
            }
        }

        seedCurrentEpisodeStains(stamps)
        initialBloodWeight = max(1L, totalBloodWeight())

        val now = SystemClock.uptimeMillis()
        var queued = 0
        for (node in nodes) {
            if (node.tile.hasAnyBlood) {
                if (node.tile.totalCombinedDirtWeight < 350L && node.tile.residueActiveCount == 0) {
                    node.tile.clearBloodOnly()
                    node.entity.enabled = false
                    node.entity.components.get<ModelComponent>()?.isVisible = false
                    node.entity.components.get<TransformComponent>()?.scaleVector = Vector3(0.0001f, 0.0001f, 0.0001f)
                    node.material.setOpacity(0f)
                    node.tile.dirtyForUpload = false
                } else {
                    // Defer GPU TextureResource uploads to staggered 2-tiles/frame streaming so startup never freezes @MainThread for 7.8s!
                    node.entity.enabled = false
                    node.entity.components.get<ModelComponent>()?.isVisible = false
                    node.entity.components.get<TransformComponent>()?.scaleVector = Vector3(0.0001f, 0.0001f, 0.0001f)
                    node.material.setOpacity(0f)
                    node.tile.dirtyForUpload = true
                    node.lastUploadMs = 0L
                    queued++
                }
            } else {
                node.entity.enabled = false
                node.entity.components.get<ModelComponent>()?.isVisible = false
                node.entity.components.get<TransformComponent>()?.scaleVector = Vector3(0.0001f, 0.0001f, 0.0001f)
                node.material.setOpacity(0f)
                node.tile.dirtyForUpload = false
            }
        }
        resetStartMs = now
        staggeredResetActive = queued > 0
        Log.i(TAG, "ChunkedBloodSurface built ${nodes.size} tiles (queued=$queued staggered GPU uploads), initialWeight=$initialBloodWeight")
    }

    /**
     * Resets all Episode 1 bloodstains without blocking the main thread for 1.3s:
     * CPU tile masks re-seed immediately (<15ms, exact initialBloodWeight) while GPU
     * TextureResource uploads stream in smoothly at 1 tile/frame via [flushDirtyTextures].
     */
    fun resetEpisodeStains() {
        val t0 = SystemClock.uptimeMillis()
        nodes.forEach { n ->
            n.tile.clear()
            n.currentTexture?.close()
            n.currentTexture = null
            n.lastUploadMs = 0L
            n.entity.enabled = false
            n.entity.components.get<ModelComponent>()?.isVisible = false
            n.entity.components.get<TransformComponent>()?.scaleVector = Vector3(0.0001f, 0.0001f, 0.0001f)
            n.material.setOpacity(0f)
        }
        seedCurrentEpisodeStains(stampsCache)
        initialBloodWeight = max(1L, totalBloodWeight())
        var queued = 0
        for (node in nodes) {
            if (node.tile.hasVisibleContent) {
                node.tile.dirtyForUpload = true
                queued++
            } else {
                node.tile.dirtyForUpload = false
            }
        }
        resetStartMs = t0
        staggeredResetActive = queued > 0
        val cpuMs = SystemClock.uptimeMillis() - t0
        Log.i(TAG, "[BLOOD_RESET] episode=$episodeId staggeredReset cpuMs=${cpuMs}ms queuedTiles=$queued initialWeight=$initialBloodWeight")
    }

    private fun seedCurrentEpisodeStains(stamps: List<PatternStamp?>) {
        when (episodeId) {
            "ep2_dock_cold_storage" -> seedEpisode2DockWarehouseStains(stamps)
            "ep3_penthouse_club" -> seedEpisode3PenthouseClubStains(stamps)
            "ep4_midnight_subway" -> seedEpisode4MidnightSubwayStains(stamps)
            else -> seedEpisode1CrimeStains(stamps)
        }
        val rush = rushContract ?: return
        val floorSpecs = specs.filter { it.isFloor }
        if (floorSpecs.isEmpty()) return
        rush.bonusSplatterUvs.forEachIndexed { idx, (u, v) ->
            val targetFloor = floorSpecs[idx % floorSpecs.size]
            val wx = targetFloor.minX + (targetFloor.maxX - targetFloor.minX) * u
            val wz = targetFloor.minZ + (targetFloor.maxZ - targetFloor.minZ) * v
            stampWorldSplatter(wx, targetFloor.yBottom, wz, 0.78f, stamps.getOrNull(idx % max(1, stamps.size)), deep = true)
            if (rush.modifier.forceStubbornClots) {
                stampWorldStubbornClot(wx, targetFloor.yBottom, wz, 0.56f)
            }
        }
    }

    private fun seedEpisode2DockWarehouseStains(stamps: List<PatternStamp?>) {
        val rng = Random(2027)

        // 1. Room 3 (NW Walk-In -18C Blast Freezer): frozen arterial pool + STUBBORN clot #1 right beside Body #1!
        stampWorldSplatter(-4.55f, 0.012f, -5.35f, 1.05f, stamps.getOrNull(0), deep = true)
        stampWorldStubbornClot(-4.55f, 0.012f, -5.30f, 0.66f)
        stampWorldSplatter(-3.45f, 0.012f, -3.45f, 0.80f, stamps.getOrNull(1 % stamps.size), deep = true)

        // 2. Room 4 (NE Subway-Tile Butcher Room): main slaughter spill + STUBBORN clot #2 + North tile wall splatter!
        stampWorldSplatter(0.85f, 0.012f, -2.55f, 0.96f, stamps.getOrNull(0), deep = true)
        stampWorldStubbornClot(0.85f, 0.012f, -2.55f, 0.62f)
        stampWorldSplatter(1.95f, 0.012f, -5.15f, 0.78f, stamps.getOrNull(2 % stamps.size), deep = true)

        // 3. Room 2 (SW Forklift & Pallet Maze): ambush blood trail leading out the Blast Freezer portal!
        stampWorldSplatter(-4.75f, 0.012f, 0.55f, 0.84f, stamps.getOrNull(3 % stamps.size), deep = true)
        stampWorldSplatter(-3.25f, 0.012f, 2.95f, 0.68f, stamps.getOrNull(4 % stamps.size), deep = false)

        // 4. Drag trail through Butcher Entryway -> Central Staging Hub -> South Cargo Dock Foyer!
        for (i in 0..12) {
            val t = i / 12f
            val wx = 1.25f - t * 0.65f + (rng.nextFloat() - 0.5f) * 0.22f
            val wz = 0.20f + t * 5.60f
            stampWorldSplatter(wx, 0.012f, wz, 0.36f + 0.12f * (1f - t), stamps.getOrNull((i + 1) % stamps.size), deep = i < 4)
        }

        // 5. Room 5 & Room 6 (East Supervisor Office + Staff Locker & Decon Washroom) + STUBBORN clot #3!
        stampWorldSplatter(6.65f, 0.012f, -2.65f, 0.96f, stamps.getOrNull(0), deep = true)
        stampWorldStubbornClot(6.65f, 0.012f, -2.65f, 0.60f)
        stampWorldSplatter(6.35f, 0.012f, 1.55f, 0.72f, stamps.getOrNull(1 % stamps.size), deep = true)
        stampWorldSplatter(8.25f, 0.012f, 1.95f, 0.55f, stamps.getOrNull(2 % stamps.size), deep = false)

        // 6. Butcher Room North White Subway-Tile Back Wall dramatic cast-off blood splatter (Z=-6.76)
        stampWorldSplatter(0.25f, 1.72f, -6.76f, 0.66f, stamps.getOrNull(2 % stamps.size), deep = true)
        stampWorldSplatter(2.35f, 1.58f, -6.76f, 0.58f, stamps.getOrNull(3 % stamps.size), deep = false)
    }

    private fun seedEpisode3PenthouseClubStains(stamps: List<PatternStamp?>) {
        val rng = Random(2028)

        // 1. Room 2 (Grand Skylight Cocktail Atrium): bar gunfight pools + STUBBORN clots #1 & #2
        stampWorldSplatter(0.25f, 0.012f, -5.25f, 1.10f, stamps.getOrNull(0), deep = true)
        stampWorldStubbornClot(0.25f, 0.012f, -5.20f, 0.68f)
        stampWorldSplatter(-1.65f, 0.012f, -0.35f, 0.90f, stamps.getOrNull(2 % stamps.size), deep = true)
        stampWorldStubbornClot(-1.65f, 0.012f, -0.35f, 0.58f)
        stampWorldSplatter(2.65f, 0.012f, 0.95f, 0.74f, stamps.getOrNull(3 % stamps.size), deep = false)

        // 2. Room 1 (South Twin-Elevator Vestibule): bloody drag trail curving cleanly around central velvet settee!
        for (i in 0..10) {
            val t = i / 10f
            val wx = 2.45f - t * 1.95f + (rng.nextFloat() - 0.5f) * 0.20f
            val wz = 1.65f + t * 5.65f
            stampWorldSplatter(wx, 0.012f, wz, 0.36f, stamps.getOrNull((i + 2) % stamps.size), deep = i < 4)
        }

        // 3. Room 3 (NW High-Roller Poker Salon) & Room 4 (SW Enclosed Onyx Spa & Soaking Tub) + STUBBORN clots #3 & #4!
        stampWorldSplatter(-7.45f, 0.012f, -6.45f, 1.00f, stamps.getOrNull(0), deep = true)
        stampWorldStubbornClot(-7.45f, 0.012f, -6.45f, 0.64f)
        stampWorldSplatter(-7.65f, 0.012f, 1.65f, 0.92f, stamps.getOrNull(1 % stamps.size), deep = true)
        stampWorldStubbornClot(-7.65f, 0.012f, 1.65f, 0.58f)
        stampWorldSplatter(-6.45f, 0.012f, -2.05f, 0.65f, stamps.getOrNull(4 % stamps.size), deep = false)

        // 4. Room 5 (Boss Study), Room 6 (Armored Bank-Vault Ante-Chamber) & Room 7 (Enclosed VIP Champagne Suite) + STUBBORN clot #5!
        stampWorldSplatter(9.15f, 0.012f, -2.05f, 0.98f, stamps.getOrNull(0), deep = true)
        stampWorldStubbornClot(9.15f, 0.012f, -2.05f, 0.62f)
        stampWorldSplatter(6.85f, 0.012f, -5.55f, 0.78f, stamps.getOrNull(2 % stamps.size), deep = true)
        stampWorldSplatter(6.55f, 0.012f, 1.55f, 0.88f, stamps.getOrNull(1 % stamps.size), deep = true)

        // 5. North Penthouse Center Gallery Monolith Wall splatter (Z=-8.14, clear of panoramic glass!)
        stampWorldSplatter(-1.15f, 1.85f, -8.14f, 0.64f, stamps.getOrNull(2 % stamps.size), deep = true)
        stampWorldSplatter(1.35f, 1.72f, -8.14f, 0.58f, stamps.getOrNull(3 % stamps.size), deep = true)
    }

    private fun seedEpisode4MidnightSubwayStains(stamps: List<PatternStamp?>) {
        val rng = Random(2029)

        // 1. Subway Car A (West Commuter Ambush Cabin): heavy arterial pool + STUBBORN clot #1 beside Body #1!
        stampWorldSplatter(-5.25f, 0.012f, -2.35f, 1.05f, stamps.getOrNull(0), deep = true)
        stampWorldStubbornClot(-5.25f, 0.012f, -2.35f, 0.64f)
        stampWorldSplatter(-6.75f, 0.012f, -2.45f, 0.72f, stamps.getOrNull(1 % stamps.size), deep = true)

        // 2. Car A East Doorway & Inter-Car Gangway Approach + STUBBORN clot #2!
        stampWorldSplatter(-1.85f, 0.012f, -2.25f, 0.92f, stamps.getOrNull(2 % stamps.size), deep = true)
        stampWorldStubbornClot(-1.85f, 0.012f, -2.25f, 0.56f)

        // 3. Subway Car B (East Cabin & Driver Cab Approach): ambush splatter + STUBBORN clot #3 beside Body #2!
        stampWorldSplatter(4.75f, 0.012f, -2.35f, 1.02f, stamps.getOrNull(0), deep = true)
        stampWorldStubbornClot(4.75f, 0.012f, -2.35f, 0.64f)
        stampWorldSplatter(7.15f, 0.012f, -2.45f, 0.68f, stamps.getOrNull(3 % stamps.size), deep = false)

        // 4. Platform Drag Trail from Car A East Door (-1.9, -0.7) -> Central Platform -> Turnstile Concourse!
        for (i in 0..11) {
            val t = i / 11f
            val wx = -1.85f + t * 1.95f + (rng.nextFloat() - 0.5f) * 0.22f
            val wz = -0.65f + t * 4.55f
            stampWorldSplatter(wx, 0.012f, wz, 0.36f + 0.08f * (1f - t), stamps.getOrNull((i + 1) % stamps.size), deep = i < 4)
        }
        // Platform East & West secondary splatter pools
        stampWorldSplatter(-5.35f, 0.012f, 0.35f, 0.78f, stamps.getOrNull(4 % stamps.size), deep = true)
        stampWorldSplatter(4.85f, 0.012f, 0.45f, 0.74f, stamps.getOrNull(2 % stamps.size), deep = false)

        // 5. Car B North Interior Wall cast-off splatter (Z = -4.00)
        stampWorldSplatter(4.75f, 1.48f, -4.00f, 0.56f, stamps.getOrNull(2 % stamps.size), deep = true)
        stampWorldSplatter(5.65f, 1.38f, -4.00f, 0.48f, stamps.getOrNull(3 % stamps.size), deep = false)
    }

    private fun seedEpisode1CrimeStains(stamps: List<PatternStamp?>) {
        val rng = Random(2026)

        // 1. Living Room main victim blood pool on & beside Persian rug
        stampWorldSplatter(-0.52f, 0.005f, -0.95f, 0.72f, stamps.getOrNull(0), deep = true)
        stampWorldSplatter(-0.35f, 0.005f, -0.60f, 0.56f, stamps.getOrNull(1 % stamps.size), deep = true)
        stampWorldSplatter(-0.78f, 0.005f, -0.82f, 0.44f, stamps.getOrNull(2 % stamps.size), deep = false)
        stampWorldSplatter(0.82f, 0.005f, -1.65f, 0.34f, stamps.getOrNull(4 % stamps.size), deep = true)

        // 2. Drag trail from Living pool (-0.45, -0.55) toward Foyer (0.05, 1.30)
        for (i in 0..11) {
            val t = i / 11f
            val wx = -0.45f + t * 0.48f + (rng.nextFloat() - 0.5f) * 0.14f
            val wz = -0.55f + t * 1.85f
            stampWorldSplatter(wx, 0.005f, wz, 0.28f + 0.08f * (1f - t), stamps.getOrNull((i + 2) % stamps.size), deep = i < 4)
        }

        // 3. Kitchenette spill & broken bottle stain near (-1.95, 0.20)
        stampWorldSplatter(-1.85f, 0.005f, 0.15f, 0.42f, stamps.getOrNull(3 % stamps.size), deep = false)
        stampWorldSplatter(-1.55f, 0.005f, -0.25f, 0.34f, stamps.getOrNull(4 % stamps.size), deep = false)

        // 4. Foyer bloody boot prints & extraction zone trace
        for (step in 0..5) {
            val side = if (step % 2 == 0) -0.14f else 0.14f
            stampWorldSplatter(0.0f + side, 0.005f, 1.72f + step * 0.24f, 0.16f, stamps.getOrNull(step % stamps.size), deep = false)
        }

        // 5. Bathroom doorway & bathtub floor splatters
        stampWorldSplatter(2.65f, 0.005f, -0.45f, 0.38f, stamps.getOrNull(1 % stamps.size), deep = false)
        stampWorldSplatter(3.25f, 0.005f, -0.85f, 0.52f, stamps.getOrNull(0), deep = true)
        stampWorldSplatter(3.95f, 0.005f, 0.35f, 0.32f, stamps.getOrNull(4 % stamps.size), deep = false)

        // 6. Unobstructed wall cast-off splatter on Living North Wall above sofa (zero fridge/dado occlusion!)
        stampWorldSplatter(1.22f, 1.56f, -3.188f, 0.44f, stamps.getOrNull(2 % stamps.size), deep = false)
        stampWorldSplatter(1.62f, 1.32f, -3.188f, 0.34f, stamps.getOrNull(3 % stamps.size), deep = true)
    }

    /** Samples current floor blood alpha (0..255) under player's feet/aim point. */
    fun sampleBloodAlphaAtWorld(wx: Float, wy: Float, wz: Float): Int {
        for (node in nodes) {
            val spec = node.spec
            val tileMinX = node.centerWorld.x - node.tileW * 0.5f
            val tileMaxX = node.centerWorld.x + node.tileW * 0.5f
            val hitHere = if (spec.isFloor) {
                val tileMinZ = node.centerWorld.z - node.tileH * 0.5f
                val tileMaxZ = node.centerWorld.z + node.tileH * 0.5f
                abs(wy - spec.yBottom) < 0.22f && wx in tileMinX..tileMaxX && wz in tileMinZ..tileMaxZ
            } else {
                val tileMinY = node.centerWorld.y - node.tileH * 0.5f
                val tileMaxY = node.centerWorld.y + node.tileH * 0.5f
                abs(wz - spec.minZ) < 0.25f && wx in tileMinX..tileMaxX && wy in tileMinY..tileMaxY
            }
            if (!hitHere) continue
            if (!node.tile.hasAnyBlood) return 0
            val u = ((wx - tileMinX) / node.tileW).coerceIn(0f, 0.999f)
            val v = if (spec.isFloor) {
                ((wz - (node.centerWorld.z - node.tileH * 0.5f)) / node.tileH).coerceIn(0f, 0.999f)
            } else {
                (((node.centerWorld.y + node.tileH * 0.5f) - wy) / node.tileH).coerceIn(0f, 0.999f)
            }
            return node.tile.sampleAlphaAt(u, v)
        }
        return 0
    }

    /** Stamps a lugged bloody boot footprint when player walks with bloody boots. */
    fun stampBootPrint(wx: Float, wz: Float, yawRad: Float, isLeft: Boolean) {
        val stamp = bootStampCache ?: return
        val sideSign = if (isLeft) -1f else 1f
        val px = wx + kotlin.math.cos(yawRad) * 0.13f * sideSign
        val pz = wz - kotlin.math.sin(yawRad) * 0.13f * sideSign
        val radiusW = 0.11f
        val radiusH = 0.21f
        for (node in nodes) {
            val spec = node.spec
            if (!spec.isFloor) continue
            val tileMinX = node.centerWorld.x - node.tileW * 0.5f
            val tileMaxX = node.centerWorld.x + node.tileW * 0.5f
            val tileMinZ = node.centerWorld.z - node.tileH * 0.5f
            val tileMaxZ = node.centerWorld.z + node.tileH * 0.5f
            if (px + 0.16f < tileMinX || px - 0.16f > tileMaxX || pz + 0.16f < tileMinZ || pz - 0.16f > tileMaxZ) continue
            val u = (px - tileMinX) / node.tileW
            val v = (pz - tileMinZ) / node.tileH
            node.tile.stampPatternRotated(
                centerU = u,
                centerV = v,
                sizeUvX = radiusW / node.tileW,
                sizeUvY = radiusH / node.tileH,
                angleRad = -yawRad,
                patternPixels = stamp.pixels,
                patternW = stamp.w,
                patternH = stamp.h,
                alphaScale = 0.68f,
            )
        }
    }

    /** Samples stubborn coagulated crust alpha (0..255) under world point (requires Bio-Foam Gun). */
    fun sampleStubbornAtWorld(wx: Float, wy: Float, wz: Float): Int =
        sampleTileChannelAtWorld(wx, wy, wz) { tile, u, v -> tile.sampleStubbornAt(u, v) }

    /** Samples persistent diluted floor wash-water alpha (0..255) under world point (requires Mop). */
    fun sampleWashWaterAtWorld(wx: Float, wy: Float, wz: Float): Int =
        sampleTileChannelAtWorld(wx, wy, wz) { tile, u, v -> tile.sampleWashWaterAt(u, v) }

    private inline fun sampleTileChannelAtWorld(
        wx: Float,
        wy: Float,
        wz: Float,
        sampler: (BloodMaskTile, Float, Float) -> Int,
    ): Int {
        for (node in nodes) {
            val spec = node.spec
            val tileMinX = node.centerWorld.x - node.tileW * 0.5f
            val tileMaxX = node.centerWorld.x + node.tileW * 0.5f
            val hitHere = if (spec.isFloor) {
                val tileMinZ = node.centerWorld.z - node.tileH * 0.5f
                val tileMaxZ = node.centerWorld.z + node.tileH * 0.5f
                abs(wy - spec.yBottom) < 0.22f && wx in tileMinX..tileMaxX && wz in tileMinZ..tileMaxZ
            } else {
                val tileMinY = node.centerWorld.y - node.tileH * 0.5f
                val tileMaxY = node.centerWorld.y + node.tileH * 0.5f
                abs(wz - spec.minZ) < 0.25f && wx in tileMinX..tileMaxX && wy in tileMinY..tileMaxY
            }
            if (!hitHere) continue
            if (!node.tile.hasAnyBlood) return 0
            val u = ((wx - tileMinX) / node.tileW).coerceIn(0f, 0.999f)
            val v = if (spec.isFloor) {
                ((wz - (node.centerWorld.z - node.tileH * 0.5f)) / node.tileH).coerceIn(0f, 0.999f)
            } else {
                (((node.centerWorld.y + node.tileH * 0.5f) - wy) / node.tileH).coerceIn(0f, 0.999f)
            }
            return sampler(node.tile, u, v)
        }
        return 0
    }

    /** Returns center world position of the dirtiest remaining stain tile for Cleaner Sense guidance. */
    fun findDirtiestTileCenter(): Vector3? {
        return nodes
            .filter { it.tile.totalCombinedDirtWeight > 0L }
            .maxByOrNull { it.tile.totalCombinedDirtWeight }
            ?.centerWorld
    }

    private fun stampWorldStubbornClot(wx: Float, wy: Float, wz: Float, worldRadius: Float) {
        for (node in nodes) {
            val spec = node.spec
            if (!spec.isFloor) continue
            val tileMinX = node.centerWorld.x - node.tileW * 0.5f
            val tileMaxX = node.centerWorld.x + node.tileW * 0.5f
            val tileMinZ = node.centerWorld.z - node.tileH * 0.5f
            val tileMaxZ = node.centerWorld.z + node.tileH * 0.5f
            if (abs(wy - spec.yBottom) >= 0.2f ||
                wx + worldRadius < tileMinX || wx - worldRadius > tileMaxX ||
                wz + worldRadius < tileMinZ || wz - worldRadius > tileMaxZ
            ) continue
            val localU = (wx - tileMinX) / node.tileW
            val localV = (wz - tileMinZ) / node.tileH
            val radiusUv = worldRadius / min(node.tileW, node.tileH)
            node.tile.stampStubbornClot(localU, localV, radiusUv)
        }
    }

    private fun stampWorldSplatter(
        wx: Float,
        wy: Float,
        wz: Float,
        worldRadius: Float,
        stamp: PatternStamp?,
        deep: Boolean,
    ) {
        for (node in nodes) {
            val spec = node.spec
            val hit = BloodSurfaceMath.mapWorldPointToTile(spec, wx, wy, wz)
            val tileMinX = node.centerWorld.x - node.tileW * 0.5f
            val tileMaxX = node.centerWorld.x + node.tileW * 0.5f
            val overlaps = if (spec.isFloor) {
                val tileMinZ = node.centerWorld.z - node.tileH * 0.5f
                val tileMaxZ = node.centerWorld.z + node.tileH * 0.5f
                abs(wy - spec.yBottom) < 0.2f &&
                    wx + worldRadius >= tileMinX && wx - worldRadius <= tileMaxX &&
                    wz + worldRadius >= tileMinZ && wz - worldRadius <= tileMaxZ
            } else {
                val tileMinY = node.centerWorld.y - node.tileH * 0.5f
                val tileMaxY = node.centerWorld.y + node.tileH * 0.5f
                abs(wz - spec.minZ) < 0.2f &&
                    wx + worldRadius >= tileMinX && wx - worldRadius <= tileMaxX &&
                    wy + worldRadius >= tileMinY && wy - worldRadius <= tileMaxY
            }
            if (!overlaps && hit?.tileIndex == null) continue

            val localU = (wx - tileMinX) / node.tileW
            val localV = if (spec.isFloor) {
                (wz - (node.centerWorld.z - node.tileH * 0.5f)) / node.tileH
            } else {
                ((node.centerWorld.y + node.tileH * 0.5f) - wy) / node.tileH
            }
            val sizeUvX = (worldRadius * 2f) / node.tileW
            val sizeUvY = (worldRadius * 2f) / node.tileH
            if (stamp != null) {
                node.tile.stampPattern(localU, localV, sizeUvX, sizeUvY, stamp.pixels, stamp.w, stamp.h, alphaScale = 0.96f, tintDeep = deep)
            } else {
                node.tile.stampDisc(localU, localV, max(sizeUvX, sizeUvY) * 0.45f)
            }
        }
    }

    fun scrubWorld(
        wx: Float,
        wy: Float,
        wz: Float,
        brushRadiusMeters: Float,
        cleanStrength: Float,
        toolDirtiness: Float,
        mode: ScrubMode = ScrubMode.MOP,
    ): ScrubOutcome {
        var totalRemoved = 0
        var totalDirt = 0f
        var smearedAny = false
        var totalDissolvedStubborn = 0
        var blockedByStubbornAny = false
        var blockedByDryBloodAny = false
        var totalCreatedWashWater = 0
        var totalMoppedWashWater = 0

        for (node in nodes) {
            val spec = node.spec
            val tileMinX = node.centerWorld.x - node.tileW * 0.5f
            val tileMaxX = node.centerWorld.x + node.tileW * 0.5f
            val inBounds = if (spec.isFloor) {
                val tileMinZ = node.centerWorld.z - node.tileH * 0.5f
                val tileMaxZ = node.centerWorld.z + node.tileH * 0.5f
                abs(wy - spec.yBottom) < 0.25f &&
                    wx + brushRadiusMeters >= tileMinX && wx - brushRadiusMeters <= tileMaxX &&
                    wz + brushRadiusMeters >= tileMinZ && wz - brushRadiusMeters <= tileMaxZ
            } else {
                val tileMinY = node.centerWorld.y - node.tileH * 0.5f
                val tileMaxY = node.centerWorld.y + node.tileH * 0.5f
                abs(wz - spec.minZ) < 0.28f &&
                    wx + brushRadiusMeters >= tileMinX && wx - brushRadiusMeters <= tileMaxX &&
                    wy + brushRadiusMeters >= tileMinY && wy - brushRadiusMeters <= tileMaxY
            }
            if (!inBounds) continue
            // Pressure Washer & Bio-Foam Sprayer also leave evaporating wet sheen / frothy suds on clean tiles!
            if (mode == ScrubMode.MOP && !node.tile.hasAnyBlood && toolDirtiness < BloodMaskTile.SMEAR_THRESHOLD) continue

            val localU = (wx - tileMinX) / node.tileW
            val localV = if (spec.isFloor) {
                (wz - (node.centerWorld.z - node.tileH * 0.5f)) / node.tileH
            } else {
                ((node.centerWorld.y + node.tileH * 0.5f) - wy) / node.tileH
            }
            val rUv = brushRadiusMeters / min(node.tileW, node.tileH)
            val outcome = node.tile.scrubAt(localU, localV, rUv, cleanStrength, toolDirtiness, mode = mode)
            totalRemoved += outcome.cleanedAlphaUnits
            totalDirt += outcome.dirtAbsorbed
            smearedAny = smearedAny || outcome.smeared
            totalDissolvedStubborn += outcome.dissolvedStubbornUnits
            blockedByStubbornAny = blockedByStubbornAny || outcome.blockedByStubborn
            blockedByDryBloodAny = blockedByDryBloodAny || outcome.blockedByDryBlood
            totalCreatedWashWater += outcome.createdWashWaterUnits
            totalMoppedWashWater += outcome.moppedWashWaterUnits
        }
        return ScrubOutcome(
            cleanedAlphaUnits = totalRemoved,
            dirtAbsorbed = totalDirt,
            smeared = smearedAny,
            dissolvedStubbornUnits = totalDissolvedStubborn,
            blockedByStubborn = blockedByStubbornAny,
            blockedByDryBlood = blockedByDryBloodAny,
            createdWashWaterUnits = totalCreatedWashWater,
            moppedWashWaterUnits = totalMoppedWashWater,
        )
    }

    /**
     * Overcharge Plasma Flash-Purge: sweeps every floor and wall tile within [radiusMeters] around
     * ([wx], [wy], [wz]), instantaneously vaporizing blood, wash-water, and stubborn clots.
     */
    fun overchargeFlashPurge(wx: Float, wy: Float, wz: Float, radiusMeters: Float = 2.4f): Int {
        var totalVaporized = 0
        for (node in nodes) {
            val spec = node.spec
            val tileMinX = node.centerWorld.x - node.tileW * 0.5f
            val tileMaxX = node.centerWorld.x + node.tileW * 0.5f
            val inBounds = if (spec.isFloor) {
                val tileMinZ = node.centerWorld.z - node.tileH * 0.5f
                val tileMaxZ = node.centerWorld.z + node.tileH * 0.5f
                wx + radiusMeters >= tileMinX && wx - radiusMeters <= tileMaxX &&
                    wz + radiusMeters >= tileMinZ && wz - radiusMeters <= tileMaxZ
            } else {
                val tileMinY = node.centerWorld.y - node.tileH * 0.5f
                val tileMaxY = node.centerWorld.y + node.tileH * 0.5f
                abs(wz - spec.minZ) <= radiusMeters &&
                    wx + radiusMeters >= tileMinX && wx - radiusMeters <= tileMaxX &&
                    wy + radiusMeters >= tileMinY && wy - radiusMeters <= tileMaxY
            }
            if (!inBounds) continue
            val localU = (wx - tileMinX) / node.tileW
            val localV = if (spec.isFloor) {
                (wz - (node.centerWorld.z - node.tileH * 0.5f)) / node.tileH
            } else {
                ((node.centerWorld.y + node.tileH * 0.5f) - wy) / node.tileH
            }
            val rUv = radiusMeters / min(node.tileW, node.tileH)
            val purged = node.tile.flashPurgeAt(localU, localV, rUv)
            if (purged > 0) node.lastUploadMs = 0L
            totalVaporized += purged
        }
        flushDirtyTextures()
        return totalVaporized
    }

    /** Evaporates glossy water sheen & frothy bio-foam suds smoothly across active tiles (O(1) when dry). */
    fun tickWetnessEvaporation(dtSeconds: Float) {
        for (node in nodes) {
            node.tile.tickResidueDecay(dtSeconds)
        }
    }

    fun flushDirtyTextures() {
        val now = SystemClock.uptimeMillis()
        val budget = if (staggeredResetActive) 1 else MAX_UPLOADS_PER_FRAME
        var uploaded = 0
        var anyDirtyRemaining = false
        for (node in nodes) {
            if (!node.tile.dirtyForUpload) continue
            if (uploaded >= budget) {
                anyDirtyRemaining = true
                break
            }
            val minInterval = if (!node.tile.hasAnyBlood && node.tile.residueActiveCount > 0) {
                MIN_RESIDUE_UPLOAD_INTERVAL_MS
            } else {
                MIN_UPLOAD_INTERVAL_MS
            }
            if (node.lastUploadMs != 0L && now - node.lastUploadMs < minInterval) {
                anyDirtyRemaining = true
                continue
            }
            if (node.tile.hasAnyBlood && node.tile.totalCombinedDirtWeight < 200L && node.tile.residueActiveCount == 0) {
                node.tile.clearBloodOnly()
            }
            uploadTileTexture(node, now)
            uploaded++
        }
        if (staggeredResetActive && !anyDirtyRemaining) {
            staggeredResetActive = false
            val wallMs = SystemClock.uptimeMillis() - resetStartMs
            Log.i(TAG, "[BLOOD_RESET] staggeredUploadsComplete wallMs=${wallMs}ms")
        }
    }

    fun isCleanableCollider(entity: Entity?): Boolean = entity != null && colliderToSurface.containsKey(entity.id)

    fun isWallCollider(entity: Entity?): Boolean = entity != null && colliderToSurface[entity.id]?.isFloor == false

    fun totalBloodWeight(): Long = nodes.sumOf { it.tile.totalCombinedDirtWeight }

    fun totalStubbornWeight(): Long = nodes.sumOf { it.tile.totalStubbornWeight }

    fun totalThickBloodWeight(): Long = nodes.sumOf { it.tile.totalAlphaWeight }

    fun totalWashWaterWeight(): Long = nodes.sumOf { it.tile.totalWashWaterWeight }

    fun activeResidueTileCount(): Int = nodes.count { it.tile.residueActiveCount > 0 }

    fun cleanedPercent(): Int {
        val rem = totalBloodWeight()
        if (rem <= 0L) return 100
        val cleanedRatio = (initialBloodWeight - rem).coerceAtLeast(0L).toDouble() / initialBloodWeight.toDouble()
        if (cleanedRatio >= AUTO_FINISH_CLEAN_RATIO) return 100
        return ((cleanedRatio / AUTO_FINISH_CLEAN_RATIO) * 99.0).toInt().coerceIn(0, 99)
    }

    /** Clears invisible residual micro-specks once >=96.5% blood is cleaned while letting wet sheen/foam evaporate naturally. */
    fun clearResidualIfComplete(): Boolean {
        val rem = totalBloodWeight()
        if (rem <= 0L) return false
        val cleanedRatio = (initialBloodWeight - rem).coerceAtLeast(0L).toDouble() / initialBloodWeight.toDouble()
        if (cleanedRatio < AUTO_FINISH_CLEAN_RATIO) return false
        for (node in nodes) {
            if (node.tile.hasAnyBlood) {
                node.tile.clearBloodOnly()
                node.lastUploadMs = 0L
            }
        }
        return true
    }

    private fun uploadTileTexture(node: TileRuntimeNode, nowMs: Long) {
        if (!node.tile.hasVisibleContent) {
            node.entity.enabled = false
            node.entity.components.get<ModelComponent>()?.isVisible = false
            node.entity.components.get<TransformComponent>()?.scaleVector = Vector3(0.0001f, 0.0001f, 0.0001f)
            node.material.setOpacity(0f)
            node.tile.dirtyForUpload = false
            node.lastUploadMs = nowMs
            node.currentTexture?.close()
            node.currentTexture = null
            return
        }
        node.entity.enabled = true
        node.entity.components.get<ModelComponent>()?.isVisible = true
        node.entity.components.get<TransformComponent>()?.scaleVector = Vector3(1f, 1f, 1f)
        node.bitmap.setPixels(node.tile.displayPixels, 0, TILE_RES, 0, 0, TILE_RES, TILE_RES)
        val option = TextureCreateOption().apply {
            name = "blood_${node.tile.id}"
            textureEncoding = TextureEncoding.SRGB
            mipmapMode = TextureMipmapMode.NONE
        }
        val newTex = TextureResource.create(node.bitmap, option)
        node.material.setOpacity(1f)
        node.material.setBaseColorTextureParameter(MaterialTextureParameter(newTex))
        node.currentTexture?.close()
        node.currentTexture = newTex
        node.tile.dirtyForUpload = false
        node.lastUploadMs = nowMs
    }

    fun dispose() {
        for (node in nodes) {
            node.currentTexture?.close()
            node.currentTexture = null
            if (!node.bitmap.isRecycled) node.bitmap.recycle()
        }
    }

    companion object {
        private const val TAG = "CrimeSceneCleaner"
        const val TILE_RES = 128
        private const val MIN_UPLOAD_INTERVAL_MS = 85L
        private const val MIN_RESIDUE_UPLOAD_INTERVAL_MS = 220L
        private const val MAX_UPLOADS_PER_FRAME = 1
        private const val AUTO_FINISH_CLEAN_RATIO = 0.965

        private fun loadPatternFromAsset(context: Context, assetPath: String): PatternStamp? {
            return runCatching {
                context.assets.open(assetPath).use { stream ->
                    val bmp = BitmapFactory.decodeStream(stream)
                    val w = bmp.width
                    val h = bmp.height
                    val px = IntArray(w * h)
                    bmp.getPixels(px, 0, w, 0, 0, w, h)
                    bmp.recycle()
                    PatternStamp(px, w, h)
                }
            }.getOrNull()
        }

        fun loadBrushStamps(context: Context): List<PatternStamp?> =
            (0..4).map { idx -> loadPatternFromAsset(context, "textures/blood_brush_$idx.png") }

        fun loadBootPrintStamp(context: Context): PatternStamp? =
            loadPatternFromAsset(context, "textures/blood_boot_print.png")
    }
}
