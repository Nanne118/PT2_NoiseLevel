package io.github.nanne118.noise_android

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * A-weighting filter (IEC 61672-1): makes the level follow how loud a sound seems to people.
 * Three second-order sections from the analogue poles through the bilinear transform,
 * normalised to 0 dB at 1 kHz.
 */
class AWeighting(sampleRate: Int) {
    private val sections: List<Biquad>

    init {
        val w1 = 2 * PI * 20.598997
        val w2 = 2 * PI * 107.65265
        val w3 = 2 * PI * 737.86223
        val w4 = 2 * PI * 12194.217
        val c = 2.0 * sampleRate
        val highPass1 = Biquad.bilinear(1.0, 0.0, 2 * w1, w1 * w1, c)
        val highPass2 = Biquad.bilinear(1.0, 0.0, w2 + w3, w2 * w3, c)
        val lowPass = Biquad.bilinear(0.0, w4 * w4, 2 * w4, w4 * w4, c)
        val w = 2 * PI * 1000.0 / sampleRate
        highPass1.scale(1 / (highPass1.gain(w) * highPass2.gain(w) * lowPass.gain(w)))
        sections = listOf(highPass1, highPass2, lowPass)
    }

    fun process(x: Double): Double {
        var y = x
        for (i in sections.indices) y = sections[i].process(y)
        return y
    }
}

/** Second-order filter section, transposed direct form II. */
private class Biquad(
    private var b0: Double, private var b1: Double, private var b2: Double,
    private val a1: Double, private val a2: Double,
) {
    private var z1 = 0.0
    private var z2 = 0.0

    fun process(x: Double): Double {
        val y = b0 * x + z1
        z1 = b1 * x - a1 * y + z2
        z2 = b2 * x - a2 * y
        return y
    }

    fun scale(k: Double) {
        b0 *= k
        b1 *= k
        b2 *= k
    }

    /** Magnitude response at [w] radians per sample. */
    fun gain(w: Double): Double =
        hypot(b0 + b1 * cos(w) + b2 * cos(2 * w), b1 * sin(w) + b2 * sin(2 * w)) /
            hypot(1 + a1 * cos(w) + a2 * cos(2 * w), a1 * sin(w) + a2 * sin(2 * w))

    companion object {
        /** (n2 s² + n0) / (s² + d1 s + d0) with s = c (1 - z⁻¹) / (1 + z⁻¹). */
        fun bilinear(n2: Double, n0: Double, d1: Double, d0: Double, c: Double): Biquad {
            val cc = c * c
            val a0 = cc + d1 * c + d0
            return Biquad(
                (n2 * cc + n0) / a0, 2 * (n0 - n2 * cc) / a0, (n2 * cc + n0) / a0,
                2 * (d0 - cc) / a0, (cc - d1 * c + d0) / a0,
            )
        }
    }
}
