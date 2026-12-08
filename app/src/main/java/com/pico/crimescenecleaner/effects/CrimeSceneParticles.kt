package com.pico.crimescenecleaner.effects

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ParticleComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.particle.ParticleBlendingMode
import com.pico.spatial.core.ecs.particle.ParticleColorGradient
import com.pico.spatial.core.ecs.particle.ParticleColorVaryingProperty
import com.pico.spatial.core.ecs.particle.ParticleEmitterShape
import com.pico.spatial.core.ecs.particle.ParticleEmitterShapeType
import com.pico.spatial.core.ecs.particle.ParticleFloatVaryingProperty
import com.pico.spatial.core.ecs.particle.ParticleVaryingPropertyType
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Distinct, high-craft programmatic ParticleComponent VFX per tool (Spatial SDK 6.2.8):
 * - Pressure Washer: ultra-fast crystal-white/sky-blue wide impact spray droplets
 * - Bio-Foam Gun: huge chunky buoyant neon-mint & frosty-white floating foam bubbles
 * - Cyber Vac-X9: INWARD floor-to-nozzle crimson-pink & emerald suction droplet stream!
 * - Anti-Gravity Picker: golden-violet zero-G levitation motes orbiting carried props!
 */
class CrimeSceneParticles(worldRoot: Entity) {

    // 1. Cyber Vac-X9 INWARD Floor-to-Nozzle Suction Stream (crimson-pink sludge beads + neon-emerald ionization!)
    val vacSuctionComp = ParticleComponent().apply {
        isLoop = true
        isEmitting = false
        emitterShape = ParticleEmitterShape(type = ParticleEmitterShapeType.CONE)
        birthRateFull = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.CONSTANT, 44f, 44f)
        mainSimulation.apply {
            maxParticleCount = 28
            lifetime = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.22f, 0.44f)
            startSize = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.018f, 0.035f)
            startSpeed = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 2.8f, 4.3f)
            emitSpreadingAngle = 16f
            material.blendingMode = ParticleBlendingMode.ADDITIVE
            startColor = ParticleColorVaryingProperty(
                ParticleVaryingPropertyType.RANDOM,
                Color4(1.0f, 0.26f, 0.48f, 0.94f),
                Color4(0.16f, 1.0f, 0.78f, 0.92f),
            )
            isColorGradientEnabled = true
            colorGradient = ParticleColorGradient(
                Color4(1.0f, 0.42f, 0.60f, 0.96f),
                Color4(0.14f, 1.0f, 0.80f, 0.0f),
            )
        }
    }

    // 2. Anti-Gravity Zero-G Orbital Motes swirling around levitated bodies & furniture!
    val gravOrbitComp = ParticleComponent().apply {
        isLoop = true
        isEmitting = false
        emitterShape = ParticleEmitterShape(type = ParticleEmitterShapeType.SPHERE)
        birthRateFull = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.CONSTANT, 24f, 24f)
        mainSimulation.apply {
            maxParticleCount = 40
            lifetime = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.55f, 1.05f)
            startSize = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.018f, 0.034f)
            startSpeed = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.22f, 0.52f)
            emitSpreadingAngle = 180f
            material.blendingMode = ParticleBlendingMode.ADDITIVE
            startColor = ParticleColorVaryingProperty(
                ParticleVaryingPropertyType.RANDOM,
                Color4(1.0f, 0.84f, 0.26f, 0.94f),
                Color4(0.24f, 0.86f, 1.0f, 0.92f),
            )
            isColorGradientEnabled = true
            colorGradient = ParticleColorGradient(
                Color4(1.0f, 0.88f, 0.36f, 0.96f),
                Color4(0.45f, 0.32f, 1.0f, 0.0f),
            )
        }
    }

    val bucketSplashComp = ParticleComponent().apply {
        isLoop = true
        isEmitting = false
        emitterShape = ParticleEmitterShape(type = ParticleEmitterShapeType.SPHERE)
        birthRateFull = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.CONSTANT, 48f, 48f)
        mainSimulation.apply {
            maxParticleCount = 36
            lifetime = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.30f, 0.48f)
            startSize = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.018f, 0.030f)
            startSpeed = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.72f, 1.25f)
            emitSpreadingAngle = 68f
            material.blendingMode = ParticleBlendingMode.ALPHA
            startColor = ParticleColorVaryingProperty(
                ParticleVaryingPropertyType.RANDOM,
                Color4(0.18f, 1.0f, 0.76f, 0.88f),
                Color4(0.85f, 0.96f, 1.0f, 0.86f),
            )
            isColorGradientEnabled = true
            colorGradient = ParticleColorGradient(
                Color4(0.24f, 1.0f, 0.82f, 0.92f),
                Color4(0.55f, 0.90f, 1.0f, 0.0f),
            )
        }
    }

    val senseMotesComp = ParticleComponent().apply {
        isLoop = true
        isEmitting = false
        emitterShape = ParticleEmitterShape(type = ParticleEmitterShapeType.SPHERE)
        birthRateFull = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.CONSTANT, 11f, 11f)
        mainSimulation.apply {
            maxParticleCount = 30
            lifetime = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.9f, 1.4f)
            startSize = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.018f, 0.030f)
            startSpeed = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.15f, 0.34f)
            emitSpreadingAngle = 180f
            material.blendingMode = ParticleBlendingMode.ADDITIVE
            startColor = ParticleColorVaryingProperty(
                ParticleVaryingPropertyType.RANDOM,
                Color4(0.72f, 0.42f, 1.0f, 0.90f),
                Color4(1.0f, 0.80f, 0.25f, 0.90f),
            )
            isColorGradientEnabled = true
            colorGradient = ParticleColorGradient(
                Color4(0.85f, 0.65f, 1.0f, 0.95f),
                Color4(1.0f, 0.85f, 0.40f, 0.0f),
            )
        }
    }

    // 3. Pressure Washer High-Velocity Icy Crystal Spray Droplets
    val washerJetComp = ParticleComponent().apply {
        isLoop = true
        isEmitting = false
        emitterShape = ParticleEmitterShape(type = ParticleEmitterShapeType.CONE)
        birthRateFull = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.CONSTANT, 64f, 64f)
        mainSimulation.apply {
            maxParticleCount = 34
            lifetime = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.16f, 0.32f)
            startSize = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.011f, 0.022f)
            startSpeed = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 2.4f, 4.4f)
            emitSpreadingAngle = 74f
            material.blendingMode = ParticleBlendingMode.ALPHA
            startColor = ParticleColorVaryingProperty(
                ParticleVaryingPropertyType.RANDOM,
                Color4(0.95f, 0.99f, 1.0f, 0.82f),
                Color4(0.56f, 0.88f, 1.0f, 0.70f),
            )
            isColorGradientEnabled = true
            colorGradient = ParticleColorGradient(
                Color4(0.94f, 0.98f, 1.0f, 0.84f),
                Color4(0.68f, 0.90f, 1.0f, 0.0f),
            )
        }
    }

    // 4. Bio-Foam Gun Chunky Buoyant Floating Acid Bio-Lime Foam Bubbles (zero color overlap with Cyber Vac cyan!)
    val foamSprayComp = ParticleComponent().apply {
        isLoop = true
        isEmitting = false
        emitterShape = ParticleEmitterShape(type = ParticleEmitterShapeType.CONE)
        birthRateFull = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.CONSTANT, 58f, 58f)
        mainSimulation.apply {
            maxParticleCount = 44
            lifetime = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.65f, 1.18f)
            startSize = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.042f, 0.078f)
            startSpeed = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.24f, 0.56f)
            emitSpreadingAngle = 78f
            material.blendingMode = ParticleBlendingMode.ALPHA
            startColor = ParticleColorVaryingProperty(
                ParticleVaryingPropertyType.RANDOM,
                Color4(0.84f, 1.0f, 0.68f, 0.94f),
                Color4(0.36f, 1.0f, 0.22f, 0.90f),
            )
            isColorGradientEnabled = true
            colorGradient = ParticleColorGradient(
                Color4(0.54f, 1.0f, 0.36f, 0.95f),
                Color4(0.86f, 1.0f, 0.78f, 0.0f),
            )
        }
    }

    // 5. Cyber Vac-X9 Physical Crimson Liquid Purge Stream into Yellow Bucket!
    val bucketPurgeComp = ParticleComponent().apply {
        isLoop = true
        isEmitting = false
        emitterShape = ParticleEmitterShape(type = ParticleEmitterShapeType.CONE)
        birthRateFull = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.CONSTANT, 82f, 82f)
        mainSimulation.apply {
            maxParticleCount = 38
            lifetime = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.20f, 0.36f)
            startSize = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.020f, 0.038f)
            startSpeed = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 3.0f, 4.6f)
            emitSpreadingAngle = 11f
            material.blendingMode = ParticleBlendingMode.ALPHA
            startColor = ParticleColorVaryingProperty(
                ParticleVaryingPropertyType.RANDOM,
                Color4(0.62f, 0.04f, 0.07f, 0.94f),
                Color4(0.92f, 0.14f, 0.22f, 0.92f),
            )
            isColorGradientEnabled = true
            colorGradient = ParticleColorGradient(
                Color4(0.76f, 0.07f, 0.12f, 0.95f),
                Color4(0.45f, 0.04f, 0.06f, 0.0f),
            )
        }
    }

    // 6. Subzero -18°C Walk-In Freezer Cold Mist (Ep 2 atmospheric vapor, zero GPU cost when outside freezer!)
    val freezerMistComp = ParticleComponent().apply {
        isLoop = true
        isEmitting = false
        emitterShape = ParticleEmitterShape(type = ParticleEmitterShapeType.SPHERE)
        birthRateFull = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.CONSTANT, 7f, 7f)
        mainSimulation.apply {
            maxParticleCount = 24
            lifetime = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 1.8f, 2.8f)
            startSize = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.12f, 0.24f)
            startSpeed = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.08f, 0.22f)
            emitSpreadingAngle = 180f
            material.blendingMode = ParticleBlendingMode.ALPHA
            startColor = ParticleColorVaryingProperty(
                ParticleVaryingPropertyType.RANDOM,
                Color4(0.76f, 0.90f, 1.0f, 0.20f),
                Color4(0.88f, 0.96f, 1.0f, 0.14f),
            )
            isColorGradientEnabled = true
            colorGradient = ParticleColorGradient(
                Color4(0.82f, 0.93f, 1.0f, 0.22f),
                Color4(0.76f, 0.90f, 1.0f, 0.0f),
            )
        }
    }

    // 7. Overcharge Plasma Flash-Purge & Data Shard Electric Burst (additive neon-cyan & violet arcs!)
    val overchargeBurstComp = ParticleComponent().apply {
        isLoop = true
        isEmitting = false
        emitterShape = ParticleEmitterShape(type = ParticleEmitterShapeType.SPHERE)
        birthRateFull = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.CONSTANT, 78f, 78f)
        mainSimulation.apply {
            maxParticleCount = 40
            lifetime = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.35f, 0.68f)
            startSize = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.024f, 0.048f)
            startSpeed = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 1.8f, 3.6f)
            emitSpreadingAngle = 180f
            material.blendingMode = ParticleBlendingMode.ADDITIVE
            startColor = ParticleColorVaryingProperty(
                ParticleVaryingPropertyType.RANDOM,
                Color4(0.14f, 1.0f, 0.92f, 0.98f),
                Color4(0.72f, 0.30f, 1.0f, 0.96f),
            )
            isColorGradientEnabled = true
            colorGradient = ParticleColorGradient(
                Color4(0.24f, 1.0f, 0.96f, 0.98f),
                Color4(0.60f, 0.20f, 1.0f, 0.0f),
            )
        }
    }

    private val vacSuctionEntity = Entity().apply {
        setName("Vfx_VacSuctionStream")
        enabled = false
        components.set(vacSuctionComp)
    }
    private val gravOrbitEntity = Entity().apply {
        setName("Vfx_GravOrbitMotes")
        enabled = false
        components.set(gravOrbitComp)
    }
    private val splashEntity = Entity().apply {
        setName("Vfx_BucketSplash")
        enabled = false
        components.set(bucketSplashComp)
    }
    private val senseEntity = Entity().apply {
        setName("Vfx_SenseMotes")
        enabled = false
        components.set(senseMotesComp)
    }
    private val washerEntity = Entity().apply {
        setName("Vfx_WasherJet")
        enabled = false
        components.set(washerJetComp)
    }
    private val foamEntity = Entity().apply {
        setName("Vfx_FoamSuds")
        enabled = false
        components.set(foamSprayComp)
    }
    private val bucketPurgeEntity = Entity().apply {
        setName("Vfx_BucketPurgeStream")
        enabled = false
        components.set(bucketPurgeComp)
    }
    private val freezerMistEntity = Entity().apply {
        setName("Vfx_FreezerColdMist")
        enabled = false
        components.set(freezerMistComp)
    }
    private val overchargeBurstEntity = Entity().apply {
        setName("Vfx_OverchargeBurst")
        enabled = false
        components.set(overchargeBurstComp)
    }

    private var vacTimer = 0f
    private var vacDisableTimer = 0f
    private var splashTimer = 0f
    private var splashDisableTimer = 0f
    private var washerTimer = 0f
    private var washerDisableTimer = 0f
    private var foamTimer = 0f
    private var foamDisableTimer = 0f
    private var purgeTimer = 0f
    private var purgeDisableTimer = 0f
    private var overchargeTimer = 0f
    private var overchargeDisableTimer = 0f

    init {
        worldRoot.addChild(vacSuctionEntity)
        worldRoot.addChild(gravOrbitEntity)
        worldRoot.addChild(splashEntity)
        worldRoot.addChild(senseEntity)
        worldRoot.addChild(washerEntity)
        worldRoot.addChild(foamEntity)
        worldRoot.addChild(bucketPurgeEntity)
        worldRoot.addChild(freezerMistEntity)
        worldRoot.addChild(overchargeBurstEntity)
    }

    /** Launch crimson-pink sludge droplets & emerald plasma sparks OFF the floor straight INTO the Cyber Vac-X9 nozzle! */
    fun triggerVacSuction(fromFloorWorld: Vector3, toNozzleWorld: Vector3, drinkingWashWater: Boolean = true) {
        if (!vacSuctionEntity.enabled) vacSuctionEntity.enabled = true
        val dx = toNozzleWorld.x - fromFloorWorld.x
        val dy = toNozzleWorld.y - fromFloorWorld.y
        val dz = toNozzleWorld.z - fromFloorWorld.z
        val dist = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.15f)
        val nx = dx / dist
        val ny = dy / dist
        val nz = dz / dist
        vacSuctionEntity.components.get<TransformComponent>()?.apply {
            position = Vector3(fromFloorWorld.x, fromFloorWorld.y + 0.04f, fromFloorWorld.z)
            quaternion = quatFromUpToDir(nx, ny, nz)
        }
        val travelSec = (dist / 3.5f).coerceIn(0.14f, 0.74f)
        vacSuctionComp.mainSimulation.lifetime = ParticleFloatVaryingProperty(
            ParticleVaryingPropertyType.RANDOM,
            travelSec * 0.78f,
            travelSec * 1.08f,
        )
        vacSuctionComp.mainSimulation.startColor = if (drinkingWashWater) {
            ParticleColorVaryingProperty(
                ParticleVaryingPropertyType.RANDOM,
                Color4(1.0f, 0.24f, 0.46f, 0.95f),
                Color4(0.16f, 1.0f, 0.76f, 0.92f),
            )
        } else {
            ParticleColorVaryingProperty(
                ParticleVaryingPropertyType.RANDOM,
                Color4(0.20f, 0.92f, 1.0f, 0.86f),
                Color4(0.14f, 1.0f, 0.78f, 0.84f),
            )
        }
        vacSuctionComp.isEmitting = true
        vacTimer = 0.14f
        vacDisableTimer = 0f
    }

    fun triggerScrub(worldPos: Vector3) {
        triggerVacSuction(worldPos, Vector3(worldPos.x, worldPos.y + 1.15f, worldPos.z), drinkingWashWater = true)
    }

    fun updateGravOrbit(activeTargetWorld: Vector3?) {
        if (activeTargetWorld != null) {
            if (!gravOrbitEntity.enabled) gravOrbitEntity.enabled = true
            gravOrbitEntity.components.get<TransformComponent>()?.position = activeTargetWorld
            gravOrbitComp.isEmitting = true
        } else {
            gravOrbitComp.isEmitting = false
            if (gravOrbitEntity.enabled) gravOrbitEntity.enabled = false
        }
    }

    fun triggerWasherJet(worldPos: Vector3, isWall: Boolean = false) {
        if (!washerEntity.enabled) washerEntity.enabled = true
        washerEntity.components.get<TransformComponent>()?.apply {
            position = if (isWall) {
                Vector3(worldPos.x, worldPos.y, worldPos.z + 0.05f)
            } else {
                Vector3(worldPos.x, worldPos.y + 0.04f, worldPos.z)
            }
            eulerAngles = if (isWall) EulerAngles(90f, 0f, 0f) else EulerAngles(0f, 0f, 0f)
        }
        washerJetComp.isEmitting = true
        washerTimer = 0.12f
        washerDisableTimer = 0f
    }

    fun triggerFoamSpray(worldPos: Vector3, isWall: Boolean = false) {
        if (!foamEntity.enabled) foamEntity.enabled = true
        foamEntity.components.get<TransformComponent>()?.apply {
            position = if (isWall) {
                Vector3(worldPos.x, worldPos.y, worldPos.z + 0.05f)
            } else {
                Vector3(worldPos.x, worldPos.y + 0.04f, worldPos.z)
            }
            eulerAngles = if (isWall) EulerAngles(90f, 0f, 0f) else EulerAngles(0f, 0f, 0f)
        }
        foamSprayComp.isEmitting = true
        foamTimer = 0.16f
        foamDisableTimer = 0f
    }

    fun triggerBucketSplash(worldPos: Vector3, bloody: Boolean = false) {
        if (!splashEntity.enabled) splashEntity.enabled = true
        splashEntity.components.get<TransformComponent>()?.position =
            Vector3(worldPos.x, worldPos.y + 0.30f, worldPos.z)
        bucketSplashComp.mainSimulation.startColor = if (bloody) {
            ParticleColorVaryingProperty(
                ParticleVaryingPropertyType.RANDOM,
                Color4(0.76f, 0.08f, 0.14f, 0.90f),
                Color4(0.95f, 0.32f, 0.38f, 0.86f),
            )
        } else {
            ParticleColorVaryingProperty(
                ParticleVaryingPropertyType.RANDOM,
                Color4(0.18f, 1.0f, 0.76f, 0.88f),
                Color4(0.85f, 0.96f, 1.0f, 0.86f),
            )
        }
        bucketSplashComp.isEmitting = true
        splashTimer = 0.38f
        splashDisableTimer = 0f
    }

    /** High-pressure liquid stream (dark crimson sewage purge OR sparkling cyan clean faucet refill!). */
    fun triggerBucketPurgeStream(fromNozzleWorld: Vector3, bucketPos: Vector3, cleanWater: Boolean = false) {
        if (!bucketPurgeEntity.enabled) bucketPurgeEntity.enabled = true
        val target = Vector3(bucketPos.x, bucketPos.y + 0.28f, bucketPos.z)
        val dx = target.x - fromNozzleWorld.x
        val dy = target.y - fromNozzleWorld.y
        val dz = target.z - fromNozzleWorld.z
        val dist = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.18f)
        bucketPurgeEntity.components.get<TransformComponent>()?.apply {
            position = fromNozzleWorld
            quaternion = quatFromUpToDir(dx / dist, dy / dist, dz / dist)
        }
        val travelSec = (dist / 3.8f).coerceIn(0.12f, 0.60f)
        bucketPurgeComp.mainSimulation.lifetime = ParticleFloatVaryingProperty(
            ParticleVaryingPropertyType.RANDOM,
            travelSec * 0.80f,
            travelSec * 1.10f,
        )
        bucketPurgeComp.mainSimulation.startColor = if (cleanWater) {
            ParticleColorVaryingProperty(
                ParticleVaryingPropertyType.RANDOM,
                Color4(0.46f, 0.90f, 1.0f, 0.90f),
                Color4(0.86f, 0.98f, 1.0f, 0.88f),
            )
        } else {
            ParticleColorVaryingProperty(
                ParticleVaryingPropertyType.RANDOM,
                Color4(0.62f, 0.04f, 0.07f, 0.94f),
                Color4(0.92f, 0.14f, 0.22f, 0.92f),
            )
        }
        bucketPurgeComp.isEmitting = true
        purgeTimer = 0.28f
        purgeDisableTimer = 0f
        triggerBucketSplash(bucketPos, bloody = !cleanWater)
    }

    fun updateFreezerMist(active: Boolean, anchorPos: Vector3) {
        if (active) {
            if (!freezerMistEntity.enabled) freezerMistEntity.enabled = true
            freezerMistEntity.components.get<TransformComponent>()?.position = anchorPos
            freezerMistComp.isEmitting = true
        } else if (freezerMistEntity.enabled) {
            freezerMistComp.isEmitting = false
            freezerMistEntity.enabled = false
        }
    }

    fun updateSenseBeacon(active: Boolean, targetPos: Vector3?) {
        if (active && targetPos != null) {
            if (!senseEntity.enabled) senseEntity.enabled = true
            senseEntity.components.get<TransformComponent>()?.position =
                Vector3(targetPos.x, targetPos.y + 0.22f, targetPos.z)
            senseMotesComp.isEmitting = true
        } else {
            senseMotesComp.isEmitting = false
            if (senseEntity.enabled) senseEntity.enabled = false
        }
    }

    fun triggerOverchargeBurst(originWorld: Vector3, isShardPickup: Boolean = false) {
        if (!overchargeBurstEntity.enabled) overchargeBurstEntity.enabled = true
        overchargeBurstEntity.components.get<TransformComponent>()?.position =
            Vector3(originWorld.x, originWorld.y + 0.12f, originWorld.z)
        overchargeBurstComp.mainSimulation.startColor = if (isShardPickup) {
            ParticleColorVaryingProperty(
                ParticleVaryingPropertyType.RANDOM,
                Color4(0.12f, 0.96f, 1.0f, 0.98f),
                Color4(1.0f, 0.84f, 0.24f, 0.96f),
            )
        } else {
            ParticleColorVaryingProperty(
                ParticleVaryingPropertyType.RANDOM,
                Color4(0.14f, 1.0f, 0.88f, 0.98f),
                Color4(0.76f, 0.30f, 1.0f, 0.98f),
            )
        }
        overchargeBurstComp.mainSimulation.startSpeed = if (isShardPickup) {
            ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.85f, 1.75f)
        } else {
            ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 2.2f, 4.2f)
        }
        overchargeBurstComp.isEmitting = true
        overchargeTimer = if (isShardPickup) 0.22f else 0.42f
        overchargeDisableTimer = 0f
    }

    fun tick(dt: Float) {
        if (vacTimer > 0f) {
            vacTimer -= dt
            if (vacTimer <= 0f) {
                vacSuctionComp.isEmitting = false
                vacDisableTimer = 0.55f
            }
        } else if (vacDisableTimer > 0f) {
            vacDisableTimer -= dt
            if (vacDisableTimer <= 0f) vacSuctionEntity.enabled = false
        }
        if (splashTimer > 0f) {
            splashTimer -= dt
            if (splashTimer <= 0f) {
                bucketSplashComp.isEmitting = false
                splashDisableTimer = 0.55f
            }
        } else if (splashDisableTimer > 0f) {
            splashDisableTimer -= dt
            if (splashDisableTimer <= 0f) splashEntity.enabled = false
        }
        if (washerTimer > 0f) {
            washerTimer -= dt
            if (washerTimer <= 0f) {
                washerJetComp.isEmitting = false
                washerDisableTimer = 0.55f
            }
        } else if (washerDisableTimer > 0f) {
            washerDisableTimer -= dt
            if (washerDisableTimer <= 0f) washerEntity.enabled = false
        }
        if (foamTimer > 0f) {
            foamTimer -= dt
            if (foamTimer <= 0f) {
                foamSprayComp.isEmitting = false
                foamDisableTimer = 0.85f
            }
        } else if (foamDisableTimer > 0f) {
            foamDisableTimer -= dt
            if (foamDisableTimer <= 0f) foamEntity.enabled = false
        }
        if (purgeTimer > 0f) {
            purgeTimer -= dt
            if (purgeTimer <= 0f) {
                bucketPurgeComp.isEmitting = false
                purgeDisableTimer = 0.55f
            }
        } else if (purgeDisableTimer > 0f) {
            purgeDisableTimer -= dt
            if (purgeDisableTimer <= 0f) bucketPurgeEntity.enabled = false
        }
        if (overchargeTimer > 0f) {
            overchargeTimer -= dt
            if (overchargeTimer <= 0f) {
                overchargeBurstComp.isEmitting = false
                overchargeDisableTimer = 0.72f
            }
        } else if (overchargeDisableTimer > 0f) {
            overchargeDisableTimer -= dt
            if (overchargeDisableTimer <= 0f) overchargeBurstEntity.enabled = false
        }
    }

    private fun quatFromUpToDir(dx: Float, dy: Float, dz: Float): Quat {
        val clampedY = dy.coerceIn(-1f, 1f)
        if (clampedY > 0.9995f) return Quat.identity()
        if (clampedY < -0.9995f) return EulerAngles(180f, 0f, 0f).toQuat()
        val horiz = sqrt(dx * dx + dz * dz).coerceAtLeast(1e-5f)
        val ax = dz / horiz
        val az = -dx / horiz
        val half = acos(clampedY) * 0.5f
        val s = sin(half)
        return Quat(ax * s, 0f, az * s, cos(half))
    }
}
