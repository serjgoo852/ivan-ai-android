package com.ivan.ai.ui

import com.ivan.ai.model.AvatarState
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/**
 * Pure transform/layout calculations for the avatar renderer.
 *
 * The current source supports one full-portrait layer only. Layer metadata is
 * explicit so future genuinely transparent assets can be added without
 * accidentally drawing the same semantic part twice.
 *
 * Speech pose is calculated independently of bitmap drawing. It is deliberately
 * not painted over the flattened face until a clean mouth mask and reconstructed
 * background are available.
 */
internal object AvatarLayerRenderer {
    enum class Part { PORTRAIT }

    data class NormalizedBounds(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float
    )

    data class Pivot(val x: Float, val y: Float)

    data class Layer(
        val part: Part,
        val bounds: NormalizedBounds,
        val pivot: Pivot
    )

    data class SpeechPose(
        /** Wrapped oscillator phase in radians; zero while not speaking. */
        val phaseRadians: Float,
        /** Smooth normalized mouth-opening envelope in [0, 1]. Not drawn yet. */
        val mouthOpen: Float
    )

    data class Motion(
        val translationY: Float,
        val rotationDegrees: Float,
        val scale: Float,
        val speechPose: SpeechPose
    )

    private val baseLayers = listOf(
        Layer(
            part = Part.PORTRAIT,
            bounds = NormalizedBounds(0f, 0f, 1f, 1f),
            pivot = Pivot(0.5f, 0.52f)
        )
    )

    fun layers(): List<Layer> = baseLayers

    fun hasNoDuplicateParts(layers: List<Layer>): Boolean =
        layers.map { it.part }.distinct().size == layers.size

    /**
     * The single portrait covers the complete normalized canvas. This avoids
     * internal seams/gaps by construction; it does not claim that future
     * independently cut-out layers are seam-free.
     */
    fun hasContinuousCoverage(layers: List<Layer>): Boolean {
        if (layers.size != 1) return false
        val bounds = layers.single().bounds
        return bounds.left <= 0f &&
            bounds.top <= 0f &&
            bounds.right >= 1f &&
            bounds.bottom >= 1f
    }

    fun hasValidPivots(layers: List<Layer>): Boolean = layers.all { layer ->
        layer.pivot.x.isFinite() && layer.pivot.y.isFinite() &&
            layer.pivot.x in 0f..1f && layer.pivot.y in 0f..1f
    }

    /**
     * Produces a speech-synchronous oscillator pose from the already available
     * speaking boolean. No bitmap, mask, path or pixel work is performed here.
     * The returned mouth envelope is data only until a validated mouth mask exists.
     */
    fun calculateSpeechPose(nowMs: Long, speaking: Boolean): SpeechPose {
        if (!speaking) return SpeechPose(phaseRadians = 0f, mouthOpen = 0f)

        val phase = ((nowMs % SPEECH_PERIOD_MS).toFloat() / SPEECH_PERIOD_MS) *
            (2f * PI.toFloat())
        val opening = max(0f, sin(phase)).pow(SPEECH_OPENING_EASE)
        return SpeechPose(phaseRadians = phase, mouthOpen = opening.coerceIn(0f, 1f))
    }

    fun calculateMotion(
        state: AvatarState,
        nowMs: Long,
        density: Float,
        breathingAmplitude: Float,
        speaking: Boolean = state == AvatarState.SPEAKING
    ): Motion {
        val elapsedSeconds = nowMs / 1_000f
        val frequency = when (state) {
            AvatarState.IDLE -> 0.22f
            AvatarState.LISTENING -> 0.38f
            AvatarState.THINKING -> 0.52f
            AvatarState.SPEAKING -> 1.05f
        }
        val bobAmplitudeDp = when (state) {
            AvatarState.IDLE -> 0.12f
            AvatarState.LISTENING -> 0.55f
            AvatarState.THINKING -> 0.30f
            AvatarState.SPEAKING -> 0.85f
        }
        val tiltAmplitude = when (state) {
            AvatarState.IDLE -> 0.04f
            AvatarState.LISTENING -> 0.18f
            AvatarState.THINKING -> 0.10f
            AvatarState.SPEAKING -> 0.16f
        }
        val cycle = elapsedSeconds * (2f * PI.toFloat()) * frequency
        val breathing = 1f + sin(
            (nowMs % BREATH_PERIOD_MS).toFloat() / BREATH_PERIOD_MS *
                (2f * PI.toFloat())
        ) * breathingAmplitude

        return Motion(
            translationY = sin(cycle) * bobAmplitudeDp * density,
            rotationDegrees = sin(cycle * 0.5f) * tiltAmplitude,
            scale = breathing,
            speechPose = calculateSpeechPose(nowMs, speaking)
        )
    }

    private const val BREATH_PERIOD_MS = 3_800L
    private const val SPEECH_PERIOD_MS = 260L
    private const val SPEECH_OPENING_EASE = 1.6f
}
