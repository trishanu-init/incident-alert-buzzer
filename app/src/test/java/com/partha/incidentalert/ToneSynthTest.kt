package com.partha.incidentalert

import com.partha.incidentalert.buzzer.ToneSynth
import com.partha.incidentalert.data.BuzzerSound
import org.junit.Assert.assertTrue
import org.junit.Test

class ToneSynthTest {
    @Test fun everyToneRendersAudibleAudio() {
        BuzzerSound.builtIn.filter { it.id.startsWith("tone:") }.forEach { t ->
            val pcm = ToneSynth.render(t.id)
            assertTrue("${t.id} empty", pcm.size > ToneSynth.SAMPLE_RATE / 10)
            assertTrue("${t.id} silent", pcm.maxOf { it.toInt() } > 20_000)
        }
    }

    /** Rough pitch check: count zero crossings in the first 0.2 s of the 3 kHz beep. */
    @Test fun beepIsAbout3kHz() {
        val pcm = ToneSynth.render("tone:beep3k")
        val n = ToneSynth.SAMPLE_RATE / 5
        var crossings = 0
        for (i in 1 until n) if ((pcm[i - 1] < 0) != (pcm[i] < 0)) crossings++
        val hz = crossings / 2.0 / 0.2
        assertTrue("got $hz Hz", hz in 2800.0..3200.0)
    }
}
