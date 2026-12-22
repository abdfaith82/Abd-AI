package com.abd.allai
// Reused from «محرك التحريك» (anim-engine v1.6), same author; package renamed only.

import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Built-in professional sound, synthesised in code — no audio assets.
 * Warm chord-pad progression (C–Am–F–G), soft plucked pentatonic
 * melody, gentle kick/hat groove, and soft pop accents on the beat.
 * Written as 44.1kHz 16-bit stereo WAV, ready for the audio merger.
 */
object SoundSynth {
    private const val SAMPLE_RATE = 44100

    /** Built-in music styles, all synthesised in code. */
    enum class Style { CLASSIC, CALM, ENERGETIC, KIDS }

    private data class Config(
        val chordOrder: IntArray,
        val barSeconds: Float,
        val beatSeconds: Float,
        val padGain: Float,
        val bassGain: Float,
        val kickGain: Float,
        val hatGain: Float,
        val melodyGain: Float,
        val melodyTranspose: Float,
        val pluckDecay: Float,
        val popEverySeconds: Float,
        val popGain: Float,
    )

    private fun configFor(style: Style): Config = when (style) {
        // Warm pad + gentle groove (the original v1.3 sound).
        Style.CLASSIC -> Config(
            intArrayOf(0, 1, 2, 3), 2.0f, 0.5f,
            0.055f, 0.10f, 0.16f, 0.025f, 0.075f, 1f, 5.5f, 2.0f, 0.05f,
        )
        // Slow breathing pad, no drums, long soft plucks — for face/baby clips.
        Style.CALM -> Config(
            intArrayOf(0, 1, 2, 3), 3.2f, 0.8f,
            0.070f, 0.05f, 0f, 0f, 0.060f, 1f, 2.5f, 0f, 0f,
        )
        // Faster drive, stronger kick/hat/bass — for walk/spin/action.
        Style.ENERGETIC -> Config(
            intArrayOf(1, 2, 0, 3), 1.6f, 0.4f,
            0.040f, 0.14f, 0.22f, 0.040f, 0.090f, 1f, 7f, 0.8f, 0.04f,
        )
        // Bouncy marimba-like melody an octave up with playful pops.
        Style.KIDS -> Config(
            intArrayOf(0, 3, 1, 2), 1.6f, 0.4f,
            0.035f, 0.09f, 0.12f, 0.020f, 0.110f, 2f, 9f, 0.4f, 0.06f,
        )
    }

    fun generate(
        outFile: File,
        durationSeconds: Float,
        style: Style = Style.CLASSIC,
    ) {
        val cfg = configFor(style)
        val totalSamples = (durationSeconds * SAMPLE_RATE).toInt()
            .coerceAtLeast(SAMPLE_RATE)
        val left = FloatArray(totalSamples)
        val right = FloatArray(totalSamples)

        // Chord roots/frequencies: C4 A3 F3 G3 with major/minor thirds+fifths
        val chords = arrayOf(
            floatArrayOf(261.63f, 329.63f, 392.00f), // C
            floatArrayOf(220.00f, 261.63f, 329.63f), // Am
            floatArrayOf(174.61f, 220.00f, 261.63f), // F
            floatArrayOf(196.00f, 246.94f, 293.66f), // G
        )
        val barSeconds = cfg.barSeconds
        val beatSeconds = cfg.beatSeconds
        val melody = floatArrayOf(
            523.25f, 587.33f, 659.25f, 783.99f, 659.25f, 587.33f,
            523.25f, 440.00f, 523.25f, 587.33f, 659.25f, 587.33f,
        )
        val rnd = Random(7)

        for (i in 0 until totalSamples) {
            val t = i.toFloat() / SAMPLE_RATE
            val bar = (t / barSeconds).toInt() % cfg.chordOrder.size
            val barT = t % barSeconds
            val chord = chords[cfg.chordOrder[bar]]
            var sample = 0f

            // Pad: slow attack/release per bar, soft harmonics
            val padEnv = minOf(1f, barT / 0.4f) *
                minOf(1f, (barSeconds - barT) / 0.4f)
            for ((idx, freq) in chord.withIndex()) {
                val detune = 1f + (idx - 1) * 0.0015f
                sample += cfg.padGain * padEnv * (
                    sin(2 * PI * freq * detune * t).toFloat() +
                        0.35f * sin(2 * PI * freq * 2 * t).toFloat() +
                        0.12f * sin(2 * PI * freq * 3 * t).toFloat()
                    )
            }
            // Bass root, one octave down, gentle pulse on beats
            val beatT = t % beatSeconds
            val bassEnv = exp(-beatT * 4f)
            sample += cfg.bassGain * bassEnv *
                sin(2 * PI * (chord[0] / 2f) * t).toFloat()

            // Kick on every beat, hat on off-beats
            if (beatT < 0.12f) {
                val f = 120f - 60f * (beatT / 0.12f)
                sample += cfg.kickGain * exp(-beatT * 22f) *
                    sin(2 * PI * f * beatT).toFloat()
            }
            val hatT = (t + beatSeconds / 2f) % beatSeconds
            if (hatT < 0.04f) {
                sample += cfg.hatGain * exp(-hatT * 90f) *
                    (rnd.nextFloat() * 2f - 1f)
            }

            // Plucked melody, one note per beat
            val noteIndex = (t / beatSeconds).toInt()
            val noteT = t % beatSeconds
            val noteFreq = melody[noteIndex % melody.size] * cfg.melodyTranspose
            val pluckEnv = exp(-noteT * cfg.pluckDecay)
            sample += cfg.melodyGain * pluckEnv * (
                sin(2 * PI * noteFreq * t).toFloat() +
                    0.4f * sin(2 * PI * noteFreq * 2 * t).toFloat()
                )

            // Soft pop accents (scene/motion changes); off for CALM.
            if (cfg.popGain > 0f && cfg.popEverySeconds > 0f) {
                val popT = t % cfg.popEverySeconds
                if (popT < 0.09f) {
                    val f = 700f - 400f * (popT / 0.09f)
                    sample += cfg.popGain * exp(-popT * 45f) *
                        sin(2 * PI * f * popT).toFloat()
                }
            }

            // Master fade in/out + soft limiting
            val fade = minOf(1f, t / 0.3f) *
                minOf(1f, (durationSeconds - t) / 0.6f)
            val mastered = (sample * fade).coerceIn(-0.92f, 0.92f)
            left[i] = mastered
            // Slight stereo width: right channel delayed melody emphasis
            right[i] = mastered * 0.94f
        }

        writeWav(outFile, left, right)
    }

    private fun writeWav(file: File, left: FloatArray, right: FloatArray) {
        val dataSize = left.size * 4
        FileOutputStream(file).use { out ->
            fun writeIntLE(v: Int) {
                out.write(v and 0xFF); out.write((v shr 8) and 0xFF)
                out.write((v shr 16) and 0xFF); out.write((v shr 24) and 0xFF)
            }
            fun writeShortLE(v: Int) {
                out.write(v and 0xFF); out.write((v shr 8) and 0xFF)
            }
            out.write("RIFF".toByteArray()); writeIntLE(36 + dataSize)
            out.write("WAVE".toByteArray())
            out.write("fmt ".toByteArray()); writeIntLE(16)
            writeShortLE(1); writeShortLE(2)
            writeIntLE(SAMPLE_RATE); writeIntLE(SAMPLE_RATE * 4)
            writeShortLE(4); writeShortLE(16)
            out.write("data".toByteArray()); writeIntLE(dataSize)
            val buffer = ByteArray(8192)
            var pos = 0
            for (i in left.indices) {
                for (channel in floatArrayOf(left[i], right[i])) {
                    val v = (channel * 32767f).toInt().coerceIn(-32768, 32767)
                    buffer[pos++] = (v and 0xFF).toByte()
                    buffer[pos++] = ((v shr 8) and 0xFF).toByte()
                    if (pos >= buffer.size) {
                        out.write(buffer); pos = 0
                    }
                }
            }
            if (pos > 0) out.write(buffer, 0, pos)
        }
    }
}

