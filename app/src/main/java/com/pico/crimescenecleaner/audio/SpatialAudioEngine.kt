package com.pico.crimescenecleaner.audio

import android.os.SystemClock
import android.util.Log
import com.pico.spatial.core.ecs.AmbientAudioComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.LoadType
import com.pico.spatial.core.ecs.ObjectAudioComponent
import com.pico.spatial.core.ecs.audio.AmbientOrientationMode
import com.pico.spatial.core.ecs.audio.AudioPlayerController
import com.pico.spatial.core.ecs.audio.Directivity
import com.pico.spatial.core.ecs.audio.DistanceAttenuationMode
import com.pico.spatial.core.ecs.resource.AudioResource
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

class LoadedAudioAssets(
    val ambientRain: AudioResource?,
    val ambientColdStorage: AudioResource?,
    val ambientPenthouseClub: AudioResource?,
    val ambientMidnightSubway: AudioResource?,
    val scrub: AudioResource?,
    val rinse: AudioResource?,
    val refill: AudioResource?,
    val trashBag: AudioResource?,
    val evidenceCollect: AudioResource?,
    val furnitureRestore: AudioResource?,
    val cleanerSense: AudioResource?,
    val missionComplete: AudioResource?,
    val pressureWasher: AudioResource?,
    val foamSpray: AudioResource?,
    val stubbornDissolve: AudioResource?,
    val bootSquelch: AudioResource?,
    val phoneRing: AudioResource?,
    val radioDispatch: AudioResource?,
    val gravBeam: AudioResource?,
    val heavyDrop: AudioResource?,
    val toolEquip: AudioResource?,
    val flashlightClick: AudioResource?,
    val lockSnap: AudioResource?,
    val distantThunder: AudioResource?,
    val policeSiren: AudioResource?,
    val droneHum: AudioResource?,
    val droneScan: AudioResource?,
    val droneAlarm: AudioResource?,
    val droneClear: AudioResource?,
    val cctvFfwd: AudioResource?,
    val cctvSnap: AudioResource?,
    val cashPayout: AudioResource?,
    val opticPing: AudioResource? = null,
    val overchargePurge: AudioResource? = null,
    val dataShard: AudioResource? = null,
    val counterHack: AudioResource? = null,
    val voEp1Call: AudioResource?,
    val voEp2Call: AudioResource?,
    val voEp3Call: AudioResource?,
    val voEp4Call: AudioResource?,
    val voMechDone: AudioResource?,
    val voPolice60s: AudioResource?,
    val voPolice15s: AudioResource?,
    val voDroneScan: AudioResource?,
    val voVerdictPass: AudioResource?,
    val voVerdictFail: AudioResource?,
) {
    fun closeAll() {
        listOfNotNull(
            ambientRain,
            ambientColdStorage,
            ambientPenthouseClub,
            ambientMidnightSubway,
            scrub,
            rinse,
            refill,
            trashBag,
            evidenceCollect,
            furnitureRestore,
            cleanerSense,
            missionComplete,
            pressureWasher,
            foamSpray,
            stubbornDissolve,
            bootSquelch,
            phoneRing,
            radioDispatch,
            gravBeam,
            heavyDrop,
            toolEquip,
            flashlightClick,
            lockSnap,
            distantThunder,
            policeSiren,
            droneHum,
            droneScan,
            droneAlarm,
            droneClear,
            cctvFfwd,
            cctvSnap,
            cashPayout,
            opticPing,
            overchargePurge,
            dataShard,
            counterHack,
            voEp1Call,
            voEp2Call,
            voEp3Call,
            voEp4Call,
            voMechDone,
            voPolice60s,
            voPolice15s,
            voDroneScan,
            voVerdictPass,
            voVerdictFail,
        ).forEach { runCatching { it.close() } }
    }
}

/**
 * Spatial Audio Engine managing moody ambient loops (AmbientAudioComponent) and 3D localized
 * foley cues (ObjectAudioComponent) on tools, mop bucket, sink fixtures, and the Police Recon Drone.
 */
class SpatialAudioEngine(private val assets: LoadedAudioAssets) {
    private var ambientController: AudioPlayerController? = null
    private var voiceoverController: AudioPlayerController? = null
    private val sfxPool = HashMap<Pair<Long, AudioResource>, AudioPlayerController>()
    private var ambientEntity: Entity? = null
    private var handEntity: Entity? = null
    private var bucketEntity: Entity? = null
    private var sinkEntity: Entity? = null
    private var droneEntity: Entity? = null

    private var lastScrubSfxMs = 0L
    private var lastWasherSfxMs = 0L
    private var lastFoamSfxMs = 0L
    private var lastDissolveSfxMs = 0L
    private var lastGravBeamSfxMs = 0L
    private var lastDroneHumSfxMs = 0L
    private var lastSirenSfxMs = 0L
    private var lastCctvFfwdMs = 0L
    private var muted = false

    fun attachEntities(
        ambientRoot: Entity,
        rightHandRoot: Entity,
        bucket: Entity,
        faucetAnchor: Entity,
        policeDrone: Entity? = null,
        episodeId: String = "ep1_neon_loft",
    ) {
        ambientEntity = ambientRoot
        handEntity = rightHandRoot
        bucketEntity = bucket
        sinkEntity = faucetAnchor
        droneEntity = policeDrone

        ambientRoot.components.set(
            AmbientAudioComponent(
                volume = 0.42f,
                ambientOrientationMode = AmbientOrientationMode.ORIENTATION_ONLY,
            )
        )
        rightHandRoot.components.set(
            ObjectAudioComponent(
                volume = 0.85f,
                directivity = Directivity(0.2f, 0.5f),
                distanceAttenuationMode = DistanceAttenuationMode.INVERSE_SQUARED,
                reverbVolume = 0.35f,
            )
        )
        bucket.components.set(
            ObjectAudioComponent(
                volume = 0.90f,
                directivity = Directivity(0.1f, 0.25f),
                distanceAttenuationMode = DistanceAttenuationMode.INVERSE_SQUARED,
                reverbVolume = 0.40f,
            )
        )
        faucetAnchor.components.set(
            ObjectAudioComponent(
                volume = 0.90f,
                directivity = Directivity(0.15f, 0.35f),
                distanceAttenuationMode = DistanceAttenuationMode.INVERSE_SQUARED,
                reverbVolume = 0.45f,
            )
        )
        policeDrone?.components?.set(
            ObjectAudioComponent(
                volume = 0.95f,
                directivity = Directivity(0.10f, 0.25f),
                distanceAttenuationMode = DistanceAttenuationMode.INVERSE_SQUARED,
                reverbVolume = 0.48f,
            )
        )

        val ambientRes = when (episodeId) {
            "ep2_dock_cold_storage" -> assets.ambientColdStorage ?: assets.ambientRain
            "ep3_penthouse_club" -> assets.ambientPenthouseClub ?: assets.ambientRain
            "ep4_midnight_subway" -> assets.ambientMidnightSubway ?: assets.ambientRain
            else -> assets.ambientRain
        }
        if (ambientRes != null) {
            runCatching {
                ambientController = ambientRoot.prepareAudio(ambientRes).apply {
                    setLoop(true)
                    setVolume(0.42f)
                    play()
                }
            }.onFailure {
                Log.w(TAG, "Ambient audio start failed: ${it.message}")
            }
        }
    }

    fun setMuted(mute: Boolean) {
        muted = mute
        runCatching {
            ambientController?.setVolume(if (mute) 0f else 0.42f)
            if (mute) stopActiveVoiceover()
        }
    }

    fun playScrub() {
        val now = SystemClock.uptimeMillis()
        if (muted || now - lastScrubSfxMs < 360L) return
        lastScrubSfxMs = now
        playOneShot(handEntity, assets.scrub, 0.55f)
    }

    fun playWasherSpray() {
        val now = SystemClock.uptimeMillis()
        if (muted || now - lastWasherSfxMs < 480L) return
        lastWasherSfxMs = now
        playOneShot(handEntity, assets.pressureWasher, 0.65f)
    }

    fun playFoamSpray() {
        val now = SystemClock.uptimeMillis()
        if (muted || now - lastFoamSfxMs < 460L) return
        lastFoamSfxMs = now
        playOneShot(handEntity, assets.foamSpray ?: assets.pressureWasher, 0.68f)
    }

    fun playStubbornDissolve() {
        val now = SystemClock.uptimeMillis()
        if (muted || now - lastDissolveSfxMs < 620L) return
        lastDissolveSfxMs = now
        playOneShot(handEntity, assets.stubbornDissolve ?: assets.foamSpray, 0.74f)
    }

    fun playCctvFastForward() {
        val now = SystemClock.uptimeMillis()
        if (muted || now - lastCctvFfwdMs < 360L) return
        lastCctvFfwdMs = now
        playOneShot(ambientEntity, assets.cctvFfwd ?: assets.flashlightClick, 0.68f)
    }

    fun playCctvSnap() = playOneShot(ambientEntity, assets.cctvSnap ?: assets.flashlightClick, 0.82f)
    fun playCashPayout() = playOneShot(ambientEntity, assets.cashPayout ?: assets.missionComplete, 0.88f)

    fun playGravBeam() {
        val now = SystemClock.uptimeMillis()
        if (muted || now - lastGravBeamSfxMs < 520L) return
        lastGravBeamSfxMs = now
        playOneShot(handEntity, assets.gravBeam, 0.52f)
    }

    fun playBootSquelch() = playOneShot(ambientEntity, assets.bootSquelch, 0.45f)
    fun playRinse() = playOneShot(bucketEntity, assets.rinse, 0.90f)
    fun playRefill() = playOneShot(sinkEntity, assets.refill, 0.90f)
    fun playTrash() = playOneShot(handEntity, assets.trashBag, 0.85f)
    fun playEvidence() = playOneShot(handEntity, assets.evidenceCollect, 0.90f)
    fun playFurniture() = playOneShot(handEntity, assets.furnitureRestore, 0.85f)
    fun playHeavyDrop() = playOneShot(handEntity, assets.heavyDrop ?: assets.furnitureRestore, 0.88f)
    fun playSensePing() = playOneShot(ambientEntity, assets.cleanerSense, 0.72f)
    fun playMissionComplete() = playOneShot(ambientEntity, assets.missionComplete, 0.90f)
    fun playPhoneRing() = playOneShot(ambientEntity, assets.phoneRing, 0.82f)
    fun playRadioDispatch() = playOneShot(ambientEntity, assets.radioDispatch, 0.72f)
    fun playToolEquip() = playOneShot(handEntity, assets.toolEquip, 0.62f)
    fun playFlashlightClick() = playOneShot(ambientEntity, assets.flashlightClick, 0.70f)
    fun playLockSnap() = playOneShot(handEntity, assets.lockSnap, 0.78f)
    fun playDistantThunder() = playOneShot(ambientEntity, assets.distantThunder, 0.52f)

    fun playPoliceSiren(volume: Float = 0.48f, minIntervalMs: Long = 3200L) {
        val now = SystemClock.uptimeMillis()
        if (muted || now - lastSirenSfxMs < minIntervalMs) return
        lastSirenSfxMs = now
        playOneShot(ambientEntity, assets.policeSiren, volume.coerceIn(0.15f, 0.92f))
    }

    fun playDroneHum() {
        val now = SystemClock.uptimeMillis()
        if (muted || now - lastDroneHumSfxMs < 680L) return
        lastDroneHumSfxMs = now
        playOneShot(droneEntity ?: ambientEntity, assets.droneHum, 0.66f)
    }

    fun playDroneScan() = playOneShot(droneEntity ?: ambientEntity, assets.droneScan, 0.72f)
    fun playDroneAlarm() = playOneShot(droneEntity ?: ambientEntity, assets.droneAlarm, 0.94f)
    fun playDroneClear() = playOneShot(droneEntity ?: ambientEntity, assets.droneClear, 0.88f)

    fun playEpisodeBriefingVo(episodeId: String) {
        val res = when (episodeId) {
            "ep2_dock_cold_storage" -> assets.voEp2Call
            "ep3_penthouse_club" -> assets.voEp3Call
            "ep4_midnight_subway" -> assets.voEp4Call
            else -> assets.voEp1Call
        }
        playVoiceover(res, 0.96f)
    }

    fun playMechDoneVo() = playVoiceover(assets.voMechDone, 0.95f)
    fun playPolice60sVo() = playVoiceover(assets.voPolice60s, 0.94f)
    fun playPolice15sVo() = playVoiceover(assets.voPolice15s, 0.98f)
    fun playDroneScanVo() = playVoiceover(assets.voDroneScan, 0.95f)
    fun playVerdictVo(passed: Boolean) = playVoiceover(if (passed) assets.voVerdictPass else assets.voVerdictFail, 0.98f)
    fun playOpticPing() = playOneShot(ambientEntity ?: handEntity, assets.opticPing ?: assets.cleanerSense, 0.92f)
    fun playOverchargePurge() = playOneShot(handEntity ?: ambientEntity, assets.overchargePurge ?: assets.missionComplete, 0.98f)
    fun playDataShard() = playOneShot(handEntity ?: ambientEntity, assets.dataShard ?: assets.evidenceCollect, 0.95f)
    fun playCounterHack() = playOneShot(handEntity ?: ambientEntity, assets.counterHack ?: assets.missionComplete, 0.95f)

    fun stopActiveVoiceover() {
        runCatching {
            voiceoverController?.stop()
            voiceoverController?.close()
        }
        voiceoverController = null
    }

    private fun playVoiceover(res: AudioResource?, volume: Float) {
        val host = ambientEntity
        if (muted || host == null || res == null) return
        stopActiveVoiceover()
        runCatching {
            voiceoverController = host.prepareAudio(res).apply {
                setLoop(false)
                setVolume(volume)
                play()
            }
        }.onFailure {
            Log.w(TAG, "Voiceover play failed: ${it.message}")
        }
    }

    private fun playOneShot(entity: Entity?, res: AudioResource?, volume: Float) {
        if (muted || entity == null || res == null) return
        val key = entity.id to res
        runCatching {
            val cached = sfxPool[key]
            if (cached != null) {
                cached.setVolume(volume)
                cached.seekTo(0L)
                if (cached.play()) return
                runCatching { cached.close() }
                sfxPool.remove(key)
            }
            val created = entity.prepareAudio(res).apply {
                setLoop(false)
                setVolume(volume)
                play()
            }
            sfxPool[key] = created
        }.onFailure {
            Log.w(TAG, "Audio play failed: ${it.message}")
        }
    }

    fun dispose() {
        stopActiveVoiceover()
        sfxPool.values.forEach { ctrl ->
            runCatching {
                ctrl.stop()
                ctrl.close()
            }
        }
        sfxPool.clear()
        runCatching {
            ambientController?.stop()
            ambientController?.close()
        }
        ambientController = null
        // Shared LoadedAudioAssets stays cached process-wide so episode switches incur 0ms WAV reload!
    }

    companion object {
        private const val TAG = "CrimeSceneCleaner"

        @Volatile
        private var cachedSharedAssets: LoadedAudioAssets? = null

        suspend fun getOrLoadSharedOnIo(): LoadedAudioAssets {
            cachedSharedAssets?.let { return it }
            val loaded = coroutineScope {
                val defs = listOf(
                    "rain_bed" to "ambient_noir_rain.wav",
                    "cold_storage_bed" to "ambient_cold_storage.wav",
                    "penthouse_club_bed" to "ambient_penthouse_club.wav",
                    "midnight_subway_bed" to "ambient_midnight_subway.wav",
                    "mop_scrub" to "sfx_mop_scrub.wav",
                    "water_rinse" to "sfx_water_rinse.wav",
                    "faucet_refill" to "sfx_faucet_refill.wav",
                    "trash_bag" to "sfx_trash_bag.wav",
                    "evidence_collect" to "sfx_evidence_collect.wav",
                    "furniture_restore" to "sfx_furniture_restore.wav",
                    "cleaner_sense" to "sfx_cleaner_sense.wav",
                    "mission_complete" to "sfx_mission_complete.wav",
                    "pressure_washer" to "sfx_pressure_washer.wav",
                    "foam_spray" to "sfx_foam_spray.wav",
                    "stubborn_dissolve" to "sfx_stubborn_dissolve.wav",
                    "boot_squelch" to "sfx_boot_squelch.wav",
                    "phone_ring" to "sfx_phone_ring.wav",
                    "radio_dispatch" to "sfx_radio_dispatch.wav",
                    "grav_beam" to "sfx_grav_beam.wav",
                    "heavy_drop" to "sfx_heavy_drop.wav",
                    "tool_equip" to "sfx_tool_equip.wav",
                    "flashlight_click" to "sfx_flashlight_click.wav",
                    "lock_snap" to "sfx_lock_snap.wav",
                    "distant_thunder" to "sfx_distant_thunder.wav",
                    "police_siren" to "sfx_police_siren.wav",
                    "drone_hum" to "sfx_drone_hum.wav",
                    "drone_scan" to "sfx_drone_scan.wav",
                    "drone_alarm" to "sfx_drone_alarm.wav",
                    "drone_clear" to "sfx_drone_clear.wav",
                    "cctv_ffwd" to "sfx_cctv_ffwd.wav",
                    "cctv_snap" to "sfx_cctv_snap.wav",
                    "cash_payout" to "sfx_cash_payout.wav",
                    "optic_ping" to "sfx_optic_ping.wav",
                    "overcharge_purge" to "sfx_overcharge_purge.wav",
                    "data_shard" to "sfx_data_shard.wav",
                    "counter_hack" to "sfx_counter_hack.wav",
                    "vo_ep1_call" to "vo_ep1_call.wav",
                    "vo_ep2_call" to "vo_ep2_call.wav",
                    "vo_ep3_call" to "vo_ep3_call.wav",
                    "vo_ep4_call" to "vo_ep4_call.wav",
                    "vo_mech_done" to "vo_mech_done.wav",
                    "vo_police_60s" to "vo_police_60s.wav",
                    "vo_police_15s" to "vo_police_15s.wav",
                    "vo_drone_scan" to "vo_drone_scan.wav",
                    "vo_verdict_pass" to "vo_verdict_pass.wav",
                    "vo_verdict_fail" to "vo_verdict_fail.wav",
                ).map { (k, fn) ->
                    k to async { loadOne(k, fn) }
                }
                val map = defs.associate { (k, d) -> k to d.await() }
                LoadedAudioAssets(
                    ambientRain = map["rain_bed"],
                    ambientColdStorage = map["cold_storage_bed"],
                    ambientPenthouseClub = map["penthouse_club_bed"],
                    ambientMidnightSubway = map["midnight_subway_bed"],
                    scrub = map["mop_scrub"],
                    rinse = map["water_rinse"],
                    refill = map["faucet_refill"],
                    trashBag = map["trash_bag"],
                    evidenceCollect = map["evidence_collect"],
                    furnitureRestore = map["furniture_restore"],
                    cleanerSense = map["cleaner_sense"],
                    missionComplete = map["mission_complete"],
                    pressureWasher = map["pressure_washer"],
                    foamSpray = map["foam_spray"],
                    stubbornDissolve = map["stubborn_dissolve"],
                    bootSquelch = map["boot_squelch"],
                    phoneRing = map["phone_ring"],
                    radioDispatch = map["radio_dispatch"],
                    gravBeam = map["grav_beam"],
                    heavyDrop = map["heavy_drop"],
                    toolEquip = map["tool_equip"],
                    flashlightClick = map["flashlight_click"],
                    lockSnap = map["lock_snap"],
                    distantThunder = map["distant_thunder"],
                    policeSiren = map["police_siren"],
                    droneHum = map["drone_hum"],
                    droneScan = map["drone_scan"],
                    droneAlarm = map["drone_alarm"],
                    droneClear = map["drone_clear"],
                    cctvFfwd = map["cctv_ffwd"],
                    cctvSnap = map["cctv_snap"],
                    cashPayout = map["cash_payout"],
                    opticPing = map["optic_ping"],
                    overchargePurge = map["overcharge_purge"],
                    dataShard = map["data_shard"],
                    counterHack = map["counter_hack"],
                    voEp1Call = map["vo_ep1_call"],
                    voEp2Call = map["vo_ep2_call"],
                    voEp3Call = map["vo_ep3_call"],
                    voEp4Call = map["vo_ep4_call"],
                    voMechDone = map["vo_mech_done"],
                    voPolice60s = map["vo_police_60s"],
                    voPolice15s = map["vo_police_15s"],
                    voDroneScan = map["vo_drone_scan"],
                    voVerdictPass = map["vo_verdict_pass"],
                    voVerdictFail = map["vo_verdict_fail"],
                )
            }
            cachedSharedAssets = loaded
            Log.i(TAG, "Audio preload complete (parallel & cached): 46 WAV assets ready")
            return loaded
        }

        fun loadAllOnIo(): LoadedAudioAssets {
            cachedSharedAssets?.let { return it }
            val loaded = LoadedAudioAssets(
                ambientRain = loadOne("rain_bed", "ambient_noir_rain.wav"),
                ambientColdStorage = loadOne("cold_storage_bed", "ambient_cold_storage.wav"),
                ambientPenthouseClub = loadOne("penthouse_club_bed", "ambient_penthouse_club.wav"),
                ambientMidnightSubway = loadOne("midnight_subway_bed", "ambient_midnight_subway.wav"),
                scrub = loadOne("mop_scrub", "sfx_mop_scrub.wav"),
                rinse = loadOne("water_rinse", "sfx_water_rinse.wav"),
                refill = loadOne("faucet_refill", "sfx_faucet_refill.wav"),
                trashBag = loadOne("trash_bag", "sfx_trash_bag.wav"),
                evidenceCollect = loadOne("evidence_collect", "sfx_evidence_collect.wav"),
                furnitureRestore = loadOne("furniture_restore", "sfx_furniture_restore.wav"),
                cleanerSense = loadOne("cleaner_sense", "sfx_cleaner_sense.wav"),
                missionComplete = loadOne("mission_complete", "sfx_mission_complete.wav"),
                pressureWasher = loadOne("pressure_washer", "sfx_pressure_washer.wav"),
                foamSpray = loadOne("foam_spray", "sfx_foam_spray.wav"),
                stubbornDissolve = loadOne("stubborn_dissolve", "sfx_stubborn_dissolve.wav"),
                bootSquelch = loadOne("boot_squelch", "sfx_boot_squelch.wav"),
                phoneRing = loadOne("phone_ring", "sfx_phone_ring.wav"),
                radioDispatch = loadOne("radio_dispatch", "sfx_radio_dispatch.wav"),
                gravBeam = loadOne("grav_beam", "sfx_grav_beam.wav"),
                heavyDrop = loadOne("heavy_drop", "sfx_heavy_drop.wav"),
                toolEquip = loadOne("tool_equip", "sfx_tool_equip.wav"),
                flashlightClick = loadOne("flashlight_click", "sfx_flashlight_click.wav"),
                lockSnap = loadOne("lock_snap", "sfx_lock_snap.wav"),
                distantThunder = loadOne("distant_thunder", "sfx_distant_thunder.wav"),
                policeSiren = loadOne("police_siren", "sfx_police_siren.wav"),
                droneHum = loadOne("drone_hum", "sfx_drone_hum.wav"),
                droneScan = loadOne("drone_scan", "sfx_drone_scan.wav"),
                droneAlarm = loadOne("drone_alarm", "sfx_drone_alarm.wav"),
                droneClear = loadOne("drone_clear", "sfx_drone_clear.wav"),
                cctvFfwd = loadOne("cctv_ffwd", "sfx_cctv_ffwd.wav"),
                cctvSnap = loadOne("cctv_snap", "sfx_cctv_snap.wav"),
                cashPayout = loadOne("cash_payout", "sfx_cash_payout.wav"),
                opticPing = loadOne("optic_ping", "sfx_optic_ping.wav"),
                overchargePurge = loadOne("overcharge_purge", "sfx_overcharge_purge.wav"),
                dataShard = loadOne("data_shard", "sfx_data_shard.wav"),
                counterHack = loadOne("counter_hack", "sfx_counter_hack.wav"),
                voEp1Call = loadOne("vo_ep1_call", "vo_ep1_call.wav"),
                voEp2Call = loadOne("vo_ep2_call", "vo_ep2_call.wav"),
                voEp3Call = loadOne("vo_ep3_call", "vo_ep3_call.wav"),
                voEp4Call = loadOne("vo_ep4_call", "vo_ep4_call.wav"),
                voMechDone = loadOne("vo_mech_done", "vo_mech_done.wav"),
                voPolice60s = loadOne("vo_police_60s", "vo_police_60s.wav"),
                voPolice15s = loadOne("vo_police_15s", "vo_police_15s.wav"),
                voDroneScan = loadOne("vo_drone_scan", "vo_drone_scan.wav"),
                voVerdictPass = loadOne("vo_verdict_pass", "vo_verdict_pass.wav"),
                voVerdictFail = loadOne("vo_verdict_fail", "vo_verdict_fail.wav"),
            )
            val count = listOfNotNull(
                loaded.ambientRain, loaded.ambientColdStorage, loaded.ambientPenthouseClub,
                loaded.scrub, loaded.rinse, loaded.refill,
                loaded.trashBag, loaded.evidenceCollect, loaded.furnitureRestore,
                loaded.cleanerSense, loaded.missionComplete,
                loaded.pressureWasher, loaded.foamSpray, loaded.stubbornDissolve, loaded.bootSquelch,
                loaded.phoneRing, loaded.radioDispatch, loaded.gravBeam, loaded.heavyDrop,
                loaded.toolEquip, loaded.flashlightClick, loaded.lockSnap, loaded.distantThunder,
                loaded.policeSiren, loaded.droneHum, loaded.droneScan, loaded.droneAlarm, loaded.droneClear,
                loaded.cctvFfwd, loaded.cctvSnap, loaded.cashPayout,
            ).size
            Log.i(TAG, "Audio preload complete: $count/31 WAV assets loaded")
            return loaded
        }

        private fun loadOne(key: String, filename: String): AudioResource? {
            return runCatching {
                AudioResource.load(key, "audio/$filename", LoadType.FROM_ASSETS).apply { toGlobal() }
            }.recoverCatching {
                AudioResource.load(key, "asset://audio/$filename", LoadType.FROM_ASSETS).apply { toGlobal() }
            }.onFailure { err ->
                Log.w(TAG, "AudioResource.load($filename) failed: ${err.message}")
            }.getOrNull()
        }
    }
}
