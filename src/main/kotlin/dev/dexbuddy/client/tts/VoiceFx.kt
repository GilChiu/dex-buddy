package dev.dexbuddy.client.tts

import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Turns a plain voice into the companion's: higher pitch and a light electric buzz. Our own DSP, so the
 * result is an original voice, not a copy of anyone's.
 */
object VoiceFx {
    /**
     * [pitch] > 1 raises the voice. Piper already stretched the speech by the same factor, so resampling
     * here brings the length back to normal while the pitch goes up.
     */
    fun apply(pcm: ShortArray, rate: Int, pitch: Double, buzz: Double, wobble: Double = 0.0): ShortArray {
        val shifted = if (pitch == 1.0 && wobble == 0.0) pcm else resample(pcm, pitch, wobble, rate)
        if (buzz <= 0.0) return shifted
        val out = ShortArray(shifted.size)
        val depth = buzz.coerceIn(0.0, 1.0) * 0.45
        val hum = 2 * PI * 92.0 / rate      // ring-modulation rate: the "electric" flutter
        val crackle = 2 * PI * 1730.0 / rate // faint high shimmer
        for (i in shifted.indices) {
            val s = shifted[i] / 32768.0
            val ring = 1.0 - depth + depth * (0.5 + 0.5 * sin(hum * i))
            var v = s * ring + s * depth * 0.18 * sin(crackle * i)
            v = tanh(v * (1.0 + buzz * 1.4)) / tanh(1.0 + buzz * 1.4) // gentle saturation
            out[i] = (v * 32767.0).toInt().coerceIn(-32768, 32767).toShort()
        }
        return out
    }

    /**
     * The rest of a Dex sound after its pitch and buzz: a little speaker (high/low pass, a presence bump), a metal
     * ring (short echoes) and flutter (tremolo). The result is kept as loud as [pcm] was.
     */
    fun sound(pcm: ShortArray, rate: Int, s: VoiceCatalog.Sound): ShortArray {
        if (s.highPass <= 0 && s.lowPass <= 0 && s.peakDb == 0.0 && s.echoes.isEmpty() && s.tremoloDepth <= 0) return pcm
        var x = DoubleArray(pcm.size) { pcm[it] / 32768.0 }
        if (s.highPass > 0) x = Biquad.highPass(s.highPass, rate).run(x)
        if (s.lowPass > 0 && s.lowPass < rate / 2.0) x = Biquad.lowPass(s.lowPass, rate).run(x)
        if (s.peakDb != 0.0) x = Biquad.peak(s.peakHz, s.peakQ, s.peakDb, rate).run(x)
        if (s.echoes.isNotEmpty()) {
            val src = x.copyOf()
            for ((ms, gain) in s.echoes) {
                val d = (ms * rate / 1000).toInt()
                for (i in d until x.size) x[i] += src[i - d] * gain
            }
        }
        if (s.tremoloDepth > 0) {
            val w = 2 * PI * s.tremoloHz / rate
            for (i in x.indices) x[i] *= 1 - s.tremoloDepth / 2 + s.tremoloDepth / 2 * sin(w * i)
        }
        return matchLoudness(x, pcm)
    }

    /**
     * Turns any voice into a whisper: each short slice keeps the shape of the mouth (its spectral envelope, found
     * by linear prediction) but the voice itself is replaced with breath (noise). Pitch effects done before stay,
     * so a small creature whispers like a small creature. Comes out a bit softer than speaking.
     */
    fun whisper(pcm: ShortArray, rate: Int): ShortArray {
        if (pcm.size < 64) return pcm
        val x = DoubleArray(pcm.size) { pcm[it] / 32768.0 }
        val frame = (rate * 0.025).toInt().coerceAtLeast(64)
        val hop = frame / 2
        val order = (2 + rate / 1000).coerceIn(10, 28)
        val win = DoubleArray(frame) { 0.5 - 0.5 * kotlin.math.cos(2 * PI * it / frame) }
        val out = DoubleArray(x.size + frame)
        val rnd = java.util.Random()
        val seg = DoubleArray(frame)
        val y = DoubleArray(frame)
        var start = 0
        while (start < x.size) {
            var energy = 0.0
            for (i in 0 until frame) { val v = if (start + i < x.size) x[start + i] else 0.0; seg[i] = v * win[i]; energy += v * v }
            if (energy > 1e-7) {
                val a = lpc(seg, order)
                // Breath through the mouth shape, then set to the slice's own loudness.
                for (i in 0 until frame) {
                    var v = rnd.nextGaussian()
                    for (k in 1..order) if (i - k >= 0) v -= a[k] * y[i - k]
                    y[i] = v
                }
                var ye = 0.0; for (v in y) ye += v * v
                val g = if (ye > 0) kotlin.math.sqrt(energy / ye) else 0.0
                for (i in 0 until frame) out[start + i] += y[i] * g * win[i]
            }
            start += hop
        }
        // Breath has no low rumble.
        val hp = Biquad.highPass(180.0, rate).run(out.copyOf(x.size))
        return matchLoudness(hp, pcm, 0.6)
    }

    /** Linear-prediction coefficients a[1..order] (a[0] = 1) of a windowed slice (Levinson-Durbin). */
    private fun lpc(s: DoubleArray, order: Int): DoubleArray {
        val r = DoubleArray(order + 1)
        for (lag in 0..order) { var sum = 0.0; for (i in lag until s.size) sum += s[i] * s[i - lag]; r[lag] = sum }
        r[0] *= 1.0001 // a touch of white noise keeps the filter stable
        val a = DoubleArray(order + 1).also { it[0] = 1.0 }
        var err = r[0]
        for (i in 1..order) {
            if (err <= 0) break
            var acc = r[i]
            for (j in 1 until i) acc += a[j] * r[i - j]
            val k = -acc / err
            val prev = a.copyOf()
            for (j in 1 until i) a[j] = prev[j] + k * prev[i - j]
            a[i] = k
            err *= 1 - k * k
        }
        return a
    }

    /** Back to 16-bit at the loudness (RMS) of [ref] times [gain], with gentle limiting so peaks never clip. */
    private fun matchLoudness(x: DoubleArray, ref: ShortArray, gain: Double = 1.0): ShortArray {
        var a = 0.0; for (v in ref) a += (v / 32768.0) * (v / 32768.0)
        var b = 0.0; for (v in x) b += v * v
        val g = if (b > 0) kotlin.math.sqrt(a / b) * gain else 0.0
        return ShortArray(x.size) { i ->
            var v = x[i] * g
            if (kotlin.math.abs(v) > 0.8) v = kotlin.math.sign(v) * (0.8 + 0.2 * tanh((kotlin.math.abs(v) - 0.8) / 0.2))
            (v * 32767.0).toInt().coerceIn(-32768, 32767).toShort()
        }
    }

    /** One two-pole filter (RBJ's audio EQ cookbook). */
    private class Biquad(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double) {
        fun run(x: DoubleArray): DoubleArray {
            val y = DoubleArray(x.size)
            var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0
            for (i in x.indices) {
                val v = b0 * x[i] + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
                x2 = x1; x1 = x[i]; y2 = y1; y1 = v; y[i] = v
            }
            return y
        }

        companion object {
            private fun make(b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double) = Biquad(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
            fun highPass(f: Double, rate: Int, q: Double = 0.707): Biquad {
                val w = 2 * PI * f / rate; val c = kotlin.math.cos(w); val al = sin(w) / (2 * q)
                return make((1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + al, -2 * c, 1 - al)
            }
            fun lowPass(f: Double, rate: Int, q: Double = 0.707): Biquad {
                val w = 2 * PI * f / rate; val c = kotlin.math.cos(w); val al = sin(w) / (2 * q)
                return make((1 - c) / 2, 1 - c, (1 - c) / 2, 1 + al, -2 * c, 1 - al)
            }
            fun peak(f: Double, q: Double, db: Double, rate: Int): Biquad {
                val amp = Math.pow(10.0, db / 40); val w = 2 * PI * f / rate; val c = kotlin.math.cos(w); val al = sin(w) / (2 * q)
                return make(1 + al * amp, -2 * c, 1 - al * amp, 1 + al / amp, -2 * c, 1 - al / amp)
            }
        }
    }

    /**
     * Linear-interpolation resample, reading [factor] samples per output sample. [wobble] slowly sways the
     * pitch up and down (a few percent, under once a second) so long sentences don't sound flat.
     */
    private fun resample(pcm: ShortArray, factor: Double, wobble: Double, rate: Int): ShortArray {
        val out = ArrayList<Short>((pcm.size / factor).toInt() + 16)
        val sway = 2 * PI * 0.85 / rate
        val phase = Math.random() * 2 * PI
        var pos = 0.0
        var i = 0
        while (pos < pcm.size - 1) {
            val a = pos.toInt()
            val f = pos - a
            out += (pcm[a] * (1 - f) + pcm[a + 1] * f).toInt().toShort()
            pos += factor * (1 + wobble * sin(sway * i + phase))
            i++
        }
        return out.toShortArray()
    }
}
