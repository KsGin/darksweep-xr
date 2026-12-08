package com.pico.crimescenecleaner

import com.pico.crimescenecleaner.state.GameStateSnapshot
import com.pico.crimescenecleaner.state.NarrativeAudioCue
import com.pico.crimescenecleaner.state.NarrativeDirector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NarrativeDirectorTest {

    @Test
    fun openingPhoneCallAndDispatchBriefFireInNoirCadence() {
        val director = NarrativeDirector()
        val startState = GameStateSnapshot(shiftStarted = true)

        // Too early -> silent
        assertNull(director.update(0.30f, startState))

        // At 0.70s -> incoming "Bad Call" phone ring with wrist buzz
        val call = director.update(0.40f, startState)
        assertNotNull(call)
        assertEquals("intro_call", call!!.id)
        assertEquals(NarrativeAudioCue.PHONE_RING, call.audioCue)
        assertTrue(call.hapticBuzz)
        assertTrue(call.text.startsWith("☎"))

        // While cooldown active -> does not spam overlapping cue
        assertNull(director.update(1.5f, startState))

        // After ~6.0s elapsed & cooldown done -> encrypted dispatch briefing plays
        val brief = director.update(4.2f, startState)
        assertNotNull(brief)
        assertEquals("intro_brief", brief!!.id)
        assertEquals(NarrativeAudioCue.RADIO_DISPATCH, brief.audioCue)
        assertTrue(brief.text.startsWith("📻"))
    }

    @Test
    fun reactiveMilestonesAndGradeSignOffFireOnceAndResetCleanly() {
        val director = NarrativeDirector()
        // Advance past opening beats
        director.update(0.8f, GameStateSnapshot())
        director.update(5.6f, GameStateSnapshot())
        director.update(5.6f, GameStateSnapshot())

        val evid1 = director.update(0.2f, GameStateSnapshot(evidenceCollected = 1))
        assertEquals("first_evidence", evid1?.id)

        // Cooldown prevents instant overwrite; queued blood_half waits cleanly until cooldown elapses
        val blocked = director.update(0.1f, GameStateSnapshot(evidenceCollected = 4, bloodCleanedPercent = 60))
        assertNull(blocked)

        val evidAll = director.update(5.0f, GameStateSnapshot(evidenceCollected = 4, bloodCleanedPercent = 60))
        assertEquals("all_evidence", evidAll?.id)

        val bloodHalf = director.update(5.0f, GameStateSnapshot(evidenceCollected = 4, bloodCleanedPercent = 60))
        assertEquals("blood_half", bloodHalf?.id)

        // Mission complete S-rank sign-off
        val sState = GameStateSnapshot(
            bloodCleanedPercent = 100,
            evidenceCollected = 4,
            trashCollected = 6,
            furnitureRestored = 4,
            bodyExtracted = true,
            missionCompleted = true,
        )
        // Drain body_extracted + blood_clear if queued before complete, verify shift_complete arrives cleanly
        val collectedIds = mutableListOf<String>()
        repeat(4) {
            director.update(6.0f, sState)?.let { collectedIds.add(it.id) }
        }
        assertTrue("Expected shift_complete cue, got $collectedIds", collectedIds.contains("shift_complete"))

        // Reset clears all fired beats so next shift starts fresh with opening phone call
        director.reset()
        assertFalse(director.hasFired("intro_call"))
        val replayCall = director.update(0.75f, GameStateSnapshot())
        assertEquals("intro_call", replayCall?.id)
    }
}
