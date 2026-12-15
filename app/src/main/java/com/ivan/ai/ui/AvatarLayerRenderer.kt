package com.ivan.ai.ui

import com.ivan.ai.model.AvatarState
import kotlin.math.PI
import kotlin.math.sin

/**
 * Pure transform/layout calculations for the avatar renderer.
 *
 * The current source supports one full-portrait layer only. Layer metadata is
 * explicit so future genuinely transparent assets can be added without
 * accidentally drawing the same semantic part twice.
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

    data class Motion(
        val translationY: Float,
        val rotationDegrees: Float,
        val scale: Float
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

    fun calculateMotion(
        state: AvatarState,
        nowMs: Long,
        density: Float,
        breathingAmplitude: Float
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
            scale = breathing
        )
    }

    private const val BREATH_PERIOD_MS = 3_800L
}
