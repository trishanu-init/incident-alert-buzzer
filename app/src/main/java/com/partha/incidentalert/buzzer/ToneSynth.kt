package com.partha.incidentalert.buzzer

import kotlin.math.PI
import kotlin.math.sin

/**
 * Builds one loop of 16-bit mono PCM for each built-in tone.
 * Pure Kotlin so it can be unit tested.
 */
object ToneSynth {
    const val SAMPLE_RATE = 44_100
    private const val AMP = 0.95 * Short.MAX_VALUE

    /** A segment of the pattern: frequency (Hz, 0 = silence) for a duration. */
    private data class Seg(val startHz: Double, val endHz: Double, val seconds: Double)

    private fun tone(hz: Double, s: Double) = Seg(hz, hz, s)
    private fun gap(s: Double) = Seg(0.0, 0.0, s)

    private fun pattern(id: String): List<Seg> = when (id) {
        "tone:pulse4k" -> List(5) { listOf(tone(4000.0, 0.07), gap(0.05)) }.flatten() + gap(0.3)
        "tone:siren" -> listOf(Seg(1500.0, 3500.0, 0.9), Seg(3500.0, 1500.0, 0.9))
        "tone:chirp" -> listOf(tone(2500.0, 0.1), gap(0.07), tone(2500.0, 0.1), gap(0.5))
        else -> listOf(tone(3000.0, 0.25), gap(0.15)) // tone:beep3k and fallback
    }

    fun render(id: String): ShortArray {
        val segs = pattern(id)
        val total = segs.sumOf { (it.seconds * SAMPLE_RATE).toInt() }
        val out = ShortArray(total)
        var i = 0
        var phase = 0.0
        for (seg in segs) {
            val n = (seg.seconds * SAMPLE_RATE).toInt()
            val fade = minOf(n / 10, SAMPLE_RATE / 500) // ~2 ms ramp to avoid clicks
            for (k in 0 until n) {
                if (seg.startHz == 0.0) {
                    out[i++] = 0
                    phase = 0.0
                    continue
                }
                val hz = seg.startHz + (seg.endHz - seg.startHz) * k / n
                phase += 2 * PI * hz / SAMPLE_RATE
                if (phase > 2 * PI) phase -= 2 * PI
                val env = when {
                    seg.startHz != seg.endHz -> 1.0 // continuous sweep, no ramp
                    k < fade -> k.toDouble() / fade
                    k > n - fade -> (n - k).toDouble() / fade
                    else -> 1.0
                }
                out[i++] = (sin(phase) * AMP * env).toInt().toShort()
            }
        }
        return out
    }
}
