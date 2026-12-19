package com.ivan.ai.ui

import com.ivan.ai.model.AvatarState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/**
 * Pure transform/layout calculations for the avatar renderer.
 *
 * The approved source is one flattened portrait. State profiles therefore
 * animate the complete portrait continuously; semantic body parts are not
 * fabricated or independently overdrawn.
 */
internal object AvatarLayerRenderer {
    enum class Part { PORTRAIT }

    /** Full-canvas transparent overlays; coordinates are pixel-aligned to the source PNG. */
    enum class FaceLayer {
        FACE_RESTORE,
        EYES_OPEN,
        EYES_CLOSED,
        MOUTH_CLOSED,
        MOUTH_PARTIAL,
        MOUTH_OPEN
    }

    enum class MouthFrame { CLOSED, PARTIAL, OPEN }

    data class FacialPose(
        /** 0 = open eyes, 1 = fully closed eyes. */
        val blinkClosed: Float,
        val mouthFrame: MouthFrame,
        val mouthOpen: Float
    )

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
        /** Smooth normalized mouth-opening envelope in [0, 1]. Data only. */
        val mouthOpen: Float
    )

    data class Motion(
        val translationX: Float,
        val translationY: Float,
        val rotationDegrees: Float,
        val scale: Float,
        val speechPose: SpeechPose
    )

    private data class MotionProfile(
        val frequency: Float,
        val bobAmplitudeDp: Float,
        val tiltAmplitude: Float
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
     * Calculates deterministic blink and speech mouth states. Rendering is
     * deliberately separated: the view composites the supplied aligned masks.
     */
    fun calculateFacialPose(
        nowMs: Long,
        speaking: Boolean,
        mouthOpenOverride: Float? = null
    ): FacialPose {
        val blinkPhase = Math.floorMod(nowMs, BLINK_PERIOD_MS).toFloat()
        val blinkClosed = if (blinkPhase < BLINK_DURATION_MS) {
            sin((blinkPhase / BLINK_DURATION_MS) * PI.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
        val calculatedMouthOpen = calculateSpeechPose(nowMs, speaking).mouthOpen
        val mouthOpen = (mouthOpenOverride ?: calculatedMouthOpen)
            .takeIf { it.isFinite() }
            ?.coerceIn(0f, 1f)
            ?: 0f
        val mouthFrame = when {
            mouthOpen < MOUTH_PARTIAL_THRESHOLD -> MouthFrame.CLOSED
            mouthOpen < MOUTH_OPEN_THRESHOLD -> MouthFrame.PARTIAL
            else -> MouthFrame.OPEN
        }
        return FacialPose(blinkClosed, mouthFrame, mouthOpen)
    }

    /**
     * Speech-synchronous oscillator. It performs scalar math only: no bitmap,
     * mask, path or pixel work. The envelope is not drawn on the RGB portrait.
     */
    fun calculateSpeechPose(nowMs: Long, speaking: Boolean): SpeechPose {
        if (!speaking) return SpeechPose(phaseRadians = 0f, mouthOpen = 0f)

        val phase = ((nowMs % SPEECH_PERIOD_MS).toFloat() / SPEECH_PERIOD_MS) *
            (2f * PI.toFloat())
        val opening = max(0f, sin(phase)).pow(SPEECH_OPENING_EASE)
        return SpeechPose(phaseRadians = phase, mouthOpen = opening.coerceIn(0f, 1f))
    }

    /**
     * Interpolates the old and new state profiles with smoothstep. Defaults
     * preserve the original single-state call behavior for existing callers.
     */
    fun calculateMotion(
        state: AvatarState,
        nowMs: Long,
        density: Float,
        breathingAmplitude: Float,
        speaking: Boolean = state == AvatarState.SPEAKING,
        fromState: AvatarState = state,
        transitionProgress: Float = 1f
    ): Motion {
        val progress = smoothStep(normalizeTransitionProgress(transitionProgress))
        val safeDensity = density.takeIf { it.isFinite() && it >= 0f } ?: 0f
        val safeBreathingAmplitude = (breathingAmplitude.takeIf { it.isFinite() && it >= 0f } ?: 0f)
            .coerceAtMost(MAX_BREATHING_AMPLITUDE)
        val oldProfile = profile(fromState)
        val newProfile = profile(state)
        val frequency = lerp(oldProfile.frequency, newProfile.frequency, progress)
        val bobAmplitudeDp = lerp(
            oldProfile.bobAmplitudeDp,
            newProfile.bobAmplitudeDp,
            progress
        )
        val tiltAmplitude = lerp(
            oldProfile.tiltAmplitude,
            newProfile.tiltAmplitude,
            progress
        )

        val elapsedSeconds = nowMs / 1_000f
        val cycle = elapsedSeconds * (2f * PI.toFloat()) * frequency
        val breathingPhase = (nowMs % BREATH_PERIOD_MS).toFloat() / BREATH_PERIOD_MS *
            (2f * PI.toFloat())
        val breathing = 1f + sin(breathingPhase) * safeBreathingAmplitude
        val breathingSwayX = cos(breathingPhase) * BREATHING_SWAY_DP * safeDensity *
            (safeBreathingAmplitude / REFERENCE_BREATHING_AMPLITUDE).coerceIn(0f, 1f)
        val breathingTilt = sin(breathingPhase) * BREATHING_TILT_DEGREES *
            (safeBreathingAmplitude / REFERENCE_BREATHING_AMPLITUDE).coerceIn(0f, 1f)

        val rawSpeechPose = calculateSpeechPose(nowMs, speaking)
        val speechBlend = if (speaking && fromState != state) progress else 1f
        val speechPose = rawSpeechPose.copy(
            mouthOpen = rawSpeechPose.mouthOpen * speechBlend
        )
        // Keep the outgoing speaking profile continuous without exposing a
        // speech pose after the speaking signal has stopped.
        val speechTiltPose = if (
            !speaking && fromState == AvatarState.SPEAKING && state != AvatarState.SPEAKING
        ) {
            calculateSpeechPose(nowMs, speaking = true).let { outgoingPose ->
                outgoingPose.copy(mouthOpen = outgoingPose.mouthOpen * (1f - progress))
            }
        } else {
            speechPose
        }
        // A tiny whole-portrait counter-sway follows the speech envelope;
        // it does not draw or synthesize facial features on the flattened image.
        val speechTilt = sin(speechTiltPose.phaseRadians * 2f) *
            SPEECH_TILT_DEGREES * speechTiltPose.mouthOpen

        val breathingDisplacement = (breathing - 1f) * BREATHING_DISPLACEMENT_DP * safeDensity

        return Motion(
            translationX = breathingSwayX,
            translationY = sin(cycle) * bobAmplitudeDp * safeDensity + breathingDisplacement,
            rotationDegrees = sin(cycle * 0.5f) * tiltAmplitude + breathingTilt + speechTilt,
            scale = breathing,
            speechPose = speechPose
        )
    }

    private fun profile(state: AvatarState): MotionProfile = when (state) {
        AvatarState.IDLE -> MotionProfile(
            frequency = 0.18f,
            bobAmplitudeDp = 0.20f,
            tiltAmplitude = 0.08f
        )
        AvatarState.LISTENING -> MotionProfile(
            frequency = 0.38f,
            bobAmplitudeDp = 0.55f,
            tiltAmplitude = 0.18f
        )
        AvatarState.THINKING -> MotionProfile(
            frequency = 0.40f,
            bobAmplitudeDp = 1.10f,
            tiltAmplitude = 0.32f
        )
        AvatarState.SPEAKING -> MotionProfile(
            frequency = 0.78f,
            bobAmplitudeDp = 1.70f,
            tiltAmplitude = 0.45f
        )
    }

    /** NaN means the transition clock is invalid; settle on the target profile. */
    private fun normalizeTransitionProgress(value: Float): Float =
        if (value.isNaN()) 1f else value.coerceIn(0f, 1f)

    private fun lerp(start: Float, end: Float, fraction: Float): Float =
        start + (end - start) * fraction

    private fun smoothStep(value: Float): Float = value * value * (3f - 2f * value)

    private const val BREATHING_DISPLACEMENT_DP = 0.55f
    private const val BREATHING_SWAY_DP = 0.22f
    private const val BREATHING_TILT_DEGREES = 0.10f
    private const val REFERENCE_BREATHING_AMPLITUDE = 0.016f
    private const val MAX_BREATHING_AMPLITUDE = 0.016f
    private const val BREATH_PERIOD_MS = 3_800L
    private const val SPEECH_PERIOD_MS = 360L
    private const val SPEECH_TILT_DEGREES = 0.12f
    private const val SPEECH_OPENING_EASE = 1.6f
    private const val BLINK_PERIOD_MS = 4_200L
    private const val BLINK_DURATION_MS = 180f
    private const val MOUTH_PARTIAL_THRESHOLD = 0.18f
    private const val MOUTH_OPEN_THRESHOLD = 0.68f
}
