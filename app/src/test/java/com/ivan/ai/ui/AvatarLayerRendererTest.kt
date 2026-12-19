package com.ivan.ai.ui

import com.ivan.ai.model.AvatarState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class AvatarLayerRendererTest {

    @Test
    fun basePortraitHasOneUniqueLayerAndNoDuplicateParts() {
        val layers = AvatarLayerRenderer.layers()
        assertTrue(layers.size == 1)
        assertTrue(AvatarLayerRenderer.hasNoDuplicateParts(layers))
        assertTrue(AvatarLayerRenderer.hasContinuousCoverage(layers))
        assertTrue(AvatarLayerRenderer.hasValidPivots(layers))
    }

    @Test
    fun duplicateSemanticPartsAreRejected() {
        val portrait = AvatarLayerRenderer.layers().single()
        assertFalse(
            AvatarLayerRenderer.hasNoDuplicateParts(listOf(portrait, portrait))
        )
    }

    @Test
    fun pivotsOutsideNormalizedImageAreRejected() {
        val invalid = AvatarLayerRenderer.layers().single().copy(
            pivot = AvatarLayerRenderer.Pivot(1.2f, 0.5f)
        )
        assertFalse(AvatarLayerRenderer.hasValidPivots(listOf(invalid)))
    }

    @Test
    fun incompleteLayerCoverageIsRejected() {
        val partial = AvatarLayerRenderer.layers().single().copy(
            bounds = AvatarLayerRenderer.NormalizedBounds(0.1f, 0f, 1f, 1f)
        )
        assertFalse(AvatarLayerRenderer.hasContinuousCoverage(listOf(partial)))
    }

    @Test
    fun allStatesProduceFiniteTransformsAndSpeakingHasDistinctMotion() {
        val transforms = AvatarState.values().associateWith { state ->
            AvatarLayerRenderer.calculateMotion(
                state = state,
                nowMs = 1_250L,
                density = 1f,
                breathingAmplitude = 0.01f
            )
        }
        transforms.values.forEach { motion ->
            assertTrue(motion.translationX.isFinite())
            assertTrue(motion.translationY.isFinite())
            assertTrue(motion.rotationDegrees.isFinite())
            assertTrue(motion.scale.isFinite())
            assertTrue(motion.scale > 0f)
            assertTrue(motion.speechPose.phaseRadians.isFinite())
            assertTrue(motion.speechPose.mouthOpen in 0f..1f)
        }
        assertTrue(
            abs(
                transforms.getValue(AvatarState.IDLE).translationY -
                    transforms.getValue(AvatarState.SPEAKING).translationY
            ) > 0f
        )
    }

    @Test
    fun nonFiniteDensityAndBreathingAmplitudeCannotProduceNonFiniteMotion() {
        val motion = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.SPEAKING,
            nowMs = 1_250L,
            density = Float.NaN,
            breathingAmplitude = Float.POSITIVE_INFINITY
        )

        assertTrue(motion.translationX.isFinite())
        assertTrue(motion.translationY.isFinite())
        assertTrue(motion.rotationDegrees.isFinite())
        assertTrue(motion.scale.isFinite())
    }

    @Test
    fun negativeDensityAndBreathingAmplitudeAreTreatedAsZero() {
        val zeroInputs = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.SPEAKING,
            nowMs = 475L,
            density = 0f,
            breathingAmplitude = 0f
        )
        val negativeInputs = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.SPEAKING,
            nowMs = 475L,
            density = -1f,
            breathingAmplitude = -0.5f
        )

        assertEquals(zeroInputs.translationX, negativeInputs.translationX, 0f)
        assertEquals(zeroInputs.translationY, negativeInputs.translationY, 0f)
        assertEquals(zeroInputs.scale, negativeInputs.scale, 0f)
    }

    @Test
    fun breathingAddsSmoothVerticalDisplacementInPhaseWithScale() {
        val rising = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.IDLE,
            nowMs = 950L,
            density = 1f,
            breathingAmplitude = 0.01f
        )
        val falling = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.IDLE,
            nowMs = 2_850L,
            density = 1f,
            breathingAmplitude = 0.01f
        )
        val risingWithoutBreathing = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.IDLE,
            nowMs = 950L,
            density = 1f,
            breathingAmplitude = 0f
        )
        val fallingWithoutBreathing = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.IDLE,
            nowMs = 2_850L,
            density = 1f,
            breathingAmplitude = 0f
        )

        val risingBreathOffset = rising.translationY - risingWithoutBreathing.translationY
        val fallingBreathOffset = falling.translationY - fallingWithoutBreathing.translationY
        assertTrue(risingBreathOffset > 0f)
        assertTrue(fallingBreathOffset < 0f)
        assertEquals(risingBreathOffset, -fallingBreathOffset, 0.0001f)
    }

    @Test
    fun breathingAddsSmoothHorizontalSwayInQuadratureWithVerticalCycle() {
        val start = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.IDLE,
            nowMs = 0L,
            density = 1f,
            breathingAmplitude = 0.01f
        )
        val quarterCycle = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.IDLE,
            nowMs = 950L,
            density = 1f,
            breathingAmplitude = 0.01f
        )
        val halfCycle = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.IDLE,
            nowMs = 1_900L,
            density = 1f,
            breathingAmplitude = 0.01f
        )
        val nearbyA = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.IDLE,
            nowMs = 100L,
            density = 1f,
            breathingAmplitude = 0.01f
        )
        val nearbyB = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.IDLE,
            nowMs = 101L,
            density = 1f,
            breathingAmplitude = 0.01f
        )

        assertTrue(start.translationX > 0f)
        assertTrue(quarterCycle.translationX in -0.0001f..0.0001f)
        assertTrue(halfCycle.translationX < 0f)
        assertEquals(start.translationX, -halfCycle.translationX, 0.0001f)
        assertTrue(abs(nearbyB.translationX - nearbyA.translationX) < 0.0002f)
        assertTrue(abs(start.translationX) <= 0.14f)
    }

    @Test
    fun breathingAddsSubtleSmoothRotationInPhaseWithVerticalDisplacement() {
        val rising = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.IDLE,
            nowMs = 950L,
            density = 1f,
            breathingAmplitude = 0.01f
        )
        val falling = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.IDLE,
            nowMs = 2_850L,
            density = 1f,
            breathingAmplitude = 0.01f
        )
        val risingWithoutBreathing = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.IDLE,
            nowMs = 950L,
            density = 1f,
            breathingAmplitude = 0f
        )
        val fallingWithoutBreathing = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.IDLE,
            nowMs = 2_850L,
            density = 1f,
            breathingAmplitude = 0f
        )
        val nearbyA = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.IDLE,
            nowMs = 949L,
            density = 1f,
            breathingAmplitude = 0.01f
        )
        val nearbyB = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.IDLE,
            nowMs = 950L,
            density = 1f,
            breathingAmplitude = 0.01f
        )

        val risingTilt = rising.rotationDegrees - risingWithoutBreathing.rotationDegrees
        val fallingTilt = falling.rotationDegrees - fallingWithoutBreathing.rotationDegrees
        assertTrue(risingTilt > 0f)
        assertTrue(fallingTilt < 0f)
        assertEquals(0.0625f, risingTilt, 0.0001f)
        assertEquals(-0.0625f, fallingTilt, 0.0001f)
        assertTrue(abs(nearbyB.rotationDegrees - nearbyA.rotationDegrees) < 0.001f)
        assertTrue(abs(risingTilt) <= 0.0625f)
    }

    @Test
    fun stateTransitionStartsAtOldProfileAndEndsAtNewProfile() {
        val atStart = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.SPEAKING,
            fromState = AvatarState.IDLE,
            transitionProgress = 0f,
            nowMs = 1_250L,
            density = 1f,
            breathingAmplitude = 0.01f
        )
        val oldState = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.IDLE,
            nowMs = 1_250L,
            density = 1f,
            breathingAmplitude = 0.01f
        )
        val atEnd = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.SPEAKING,
            fromState = AvatarState.IDLE,
            transitionProgress = 1f,
            nowMs = 1_250L,
            density = 1f,
            breathingAmplitude = 0.01f
        )
        val newState = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.SPEAKING,
            nowMs = 1_250L,
            density = 1f,
            breathingAmplitude = 0.01f
        )

        assertEquals(oldState.translationY, atStart.translationY, 0.0001f)
        assertEquals(oldState.rotationDegrees, atStart.rotationDegrees, 0.0001f)
        assertEquals(newState.translationY, atEnd.translationY, 0.0001f)
        assertEquals(newState.rotationDegrees, atEnd.rotationDegrees, 0.0001f)
    }

    @Test
    fun intermediateStateTransitionDoesNotJumpOutsideEndpointProfiles() {
        val oldState = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.IDLE,
            nowMs = 900L,
            density = 1f,
            breathingAmplitude = 0.01f
        )
        val newState = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.THINKING,
            nowMs = 900L,
            density = 1f,
            breathingAmplitude = 0.01f
        )
        val middle = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.THINKING,
            fromState = AvatarState.IDLE,
            transitionProgress = 0.5f,
            nowMs = 900L,
            density = 1f,
            breathingAmplitude = 0.01f
        )

        assertTrue(middle.translationY.isFinite())
        assertTrue(middle.rotationDegrees.isFinite())
        assertTrue(
            middle.translationY in
                (minOf(oldState.translationY, newState.translationY) - 0.0001f)..
                (maxOf(oldState.translationY, newState.translationY) + 0.0001f)
        )
        assertTrue(
            middle.rotationDegrees in
                (minOf(oldState.rotationDegrees, newState.rotationDegrees) - 0.0001f)..
                (maxOf(oldState.rotationDegrees, newState.rotationDegrees) + 0.0001f)
        )
        assertTrue(oldState.translationY.isFinite())
        assertTrue(newState.translationY.isFinite())
    }

    @Test
    fun transitionProgressIsClampedAtBothBoundaries() {
        val oldEndpoint = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.IDLE,
            fromState = AvatarState.IDLE,
            transitionProgress = 0f,
            nowMs = 1_100L,
            density = 1f,
            breathingAmplitude = 0.01f
        )
        val belowRange = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.SPEAKING,
            fromState = AvatarState.IDLE,
            transitionProgress = -10f,
            nowMs = 1_100L,
            density = 1f,
            breathingAmplitude = 0.01f
        )
        val newEndpoint = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.SPEAKING,
            fromState = AvatarState.IDLE,
            transitionProgress = 1f,
            nowMs = 1_100L,
            density = 1f,
            breathingAmplitude = 0.01f
        )
        val aboveRange = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.SPEAKING,
            fromState = AvatarState.IDLE,
            transitionProgress = 10f,
            nowMs = 1_100L,
            density = 1f,
            breathingAmplitude = 0.01f
        )

        assertEquals(oldEndpoint.translationY, belowRange.translationY, 0.0001f)
        assertEquals(oldEndpoint.rotationDegrees, belowRange.rotationDegrees, 0.0001f)
        assertEquals(newEndpoint.translationY, aboveRange.translationY, 0.0001f)
        assertEquals(newEndpoint.rotationDegrees, aboveRange.rotationDegrees, 0.0001f)
    }


    @Test
    fun transitionProgressClampsInfiniteValuesToEndpointProfiles() {
        val nowMs = 1_100L
        val atStart = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.SPEAKING,
            fromState = AvatarState.IDLE,
            transitionProgress = 0f,
            nowMs = nowMs,
            density = 1f,
            breathingAmplitude = 0.01f
        )
        val belowStart = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.SPEAKING,
            fromState = AvatarState.IDLE,
            transitionProgress = Float.NEGATIVE_INFINITY,
            nowMs = nowMs,
            density = 1f,
            breathingAmplitude = 0.01f
        )
        val atEnd = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.SPEAKING,
            fromState = AvatarState.IDLE,
            transitionProgress = 1f,
            nowMs = nowMs,
            density = 1f,
            breathingAmplitude = 0.01f
        )
        val aboveEnd = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.SPEAKING,
            fromState = AvatarState.IDLE,
            transitionProgress = Float.POSITIVE_INFINITY,
            nowMs = nowMs,
            density = 1f,
            breathingAmplitude = 0.01f
        )

        assertEquals(atStart.translationY, belowStart.translationY, 0.0001f)
        assertEquals(atStart.rotationDegrees, belowStart.rotationDegrees, 0.0001f)
        assertEquals(atEnd.translationY, aboveEnd.translationY, 0.0001f)
        assertEquals(atEnd.rotationDegrees, aboveEnd.rotationDegrees, 0.0001f)
    }

    @Test
    fun transitionProgressNaNUsesTargetEndpointProfile() {
        val nowMs = 65L
        val targetEndpoint = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.SPEAKING,
            fromState = AvatarState.IDLE,
            transitionProgress = 1f,
            nowMs = nowMs,
            density = 1f,
            breathingAmplitude = 0.01f
        )
        val invalidProgress = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.SPEAKING,
            fromState = AvatarState.IDLE,
            transitionProgress = Float.NaN,
            nowMs = nowMs,
            density = 1f,
            breathingAmplitude = 0.01f
        )

        assertEquals(targetEndpoint.translationY, invalidProgress.translationY, 0.0001f)
        assertEquals(targetEndpoint.rotationDegrees, invalidProgress.rotationDegrees, 0.0001f)
        assertEquals(
            targetEndpoint.speechPose.mouthOpen,
            invalidProgress.speechPose.mouthOpen,
            0.0001f
        )
    }


    @Test
    fun stateProfilesAreNoticeableAndRemainWithinSafeTransformBounds() {
        val breathingAmplitudes = mapOf(
            AvatarState.IDLE to 0.006f,
            AvatarState.LISTENING to 0.010f,
            AvatarState.THINKING to 0.012f,
            AvatarState.SPEAKING to 0.016f
        )
        val peakVerticalMotion = mutableMapOf<AvatarState, Float>()

        AvatarState.values().forEach { state ->
            var peakY = 0f
            for (nowMs in 0L..6_000L step 20L) {
                val motion = AvatarLayerRenderer.calculateMotion(
                    state = state,
                    nowMs = nowMs,
                    density = 1f,
                    breathingAmplitude = breathingAmplitudes.getValue(state)
                )
                peakY = maxOf(peakY, abs(motion.translationY))
                assertTrue("X bound for $state at $nowMs", abs(motion.translationX) <= 0.2201f)
                assertTrue("Y bound for $state at $nowMs", abs(motion.translationY) <= 2.251f)
                assertTrue("rotation bound for $state at $nowMs", abs(motion.rotationDegrees) <= 0.671f)
                assertTrue("scale lower bound for $state at $nowMs", motion.scale >= 0.984f)
                assertTrue("scale upper bound for $state at $nowMs", motion.scale <= 1.016f)
            }
            peakVerticalMotion[state] = peakY
        }

        assertTrue("IDLE remains subtle", peakVerticalMotion.getValue(AvatarState.IDLE) < 0.60f)
        assertTrue("THINKING is visibly stronger than IDLE",
            peakVerticalMotion.getValue(AvatarState.THINKING) > 1.00f)
        assertTrue("SPEAKING is visibly stronger than THINKING",
            peakVerticalMotion.getValue(AvatarState.SPEAKING) > 1.50f)
    }

    @Test
    fun finiteBreathingAmplitudeIsClampedToPortraitSafeMaximum() {
        val maximum = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.SPEAKING,
            nowMs = 875L,
            density = 1f,
            breathingAmplitude = 0.016f
        )
        val excessive = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.SPEAKING,
            nowMs = 875L,
            density = 1f,
            breathingAmplitude = 10f
        )

        assertEquals(maximum.translationX, excessive.translationX, 0f)
        assertEquals(maximum.translationY, excessive.translationY, 0f)
        assertEquals(maximum.rotationDegrees, excessive.rotationDegrees, 0f)
        assertEquals(maximum.scale, excessive.scale, 0f)
    }


    @Test
    fun speechPoseIsSilentWhenSpeakingSignalIsFalse() {
        val pose = AvatarLayerRenderer.calculateSpeechPose(
            nowMs = 137L,
            speaking = false
        )

        assertEquals(0f, pose.phaseRadians, 0f)
        assertEquals(0f, pose.mouthOpen, 0f)
    }

    @Test
    fun speechPoseHasBoundedSmoothOpeningWhenSpeaking() {
        val first = AvatarLayerRenderer.calculateSpeechPose(
            nowMs = 65L,
            speaking = true
        )
        val second = AvatarLayerRenderer.calculateSpeechPose(
            nowMs = 130L,
            speaking = true
        )
        val wrapped = AvatarLayerRenderer.calculateSpeechPose(
            nowMs = 425L,
            speaking = true
        )

        assertTrue(first.phaseRadians in 0f..(2f * Math.PI.toFloat()))
        assertTrue(second.phaseRadians in 0f..(2f * Math.PI.toFloat()))
        assertTrue(first.mouthOpen in 0f..1f)
        assertTrue(second.mouthOpen in 0f..1f)
        assertTrue(abs(first.phaseRadians - second.phaseRadians) > 0.1f)
        assertEquals(first.phaseRadians, wrapped.phaseRadians, 0.0001f)
        assertEquals(first.mouthOpen, wrapped.mouthOpen, 0.0001f)
    }

    @Test
    fun explicitSpeakingFalseOverridesSpeakingAvatarState() {
        val motion = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.SPEAKING,
            nowMs = 100L,
            density = 1f,
            breathingAmplitude = 0.01f,
            speaking = false
        )

        assertEquals(0f, motion.speechPose.phaseRadians, 0f)
        assertEquals(0f, motion.speechPose.mouthOpen, 0f)
    }
    @Test
    fun speakingTransitionFadesSpeechEnvelopeFromIdleToFull() {
        val atStart = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.SPEAKING,
            fromState = AvatarState.IDLE,
            transitionProgress = 0f,
            nowMs = 90L,
            density = 1f,
            breathingAmplitude = 0.01f
        )
        val halfway = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.SPEAKING,
            fromState = AvatarState.IDLE,
            transitionProgress = 0.5f,
            nowMs = 90L,
            density = 1f,
            breathingAmplitude = 0.01f
        )
        val atEnd = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.SPEAKING,
            fromState = AvatarState.IDLE,
            transitionProgress = 1f,
            nowMs = 90L,
            density = 1f,
            breathingAmplitude = 0.01f
        )

        assertEquals(0f, atStart.speechPose.mouthOpen, 0.0001f)
        assertEquals(0.5f, halfway.speechPose.mouthOpen, 0.0001f)
        assertEquals(1f, atEnd.speechPose.mouthOpen, 0.0001f)
        assertEquals(atStart.speechPose.phaseRadians, halfway.speechPose.phaseRadians, 0f)
        assertEquals(halfway.speechPose.phaseRadians, atEnd.speechPose.phaseRadians, 0f)
    }

    @Test
    fun stoppingSpeechFadesWholePortraitCounterSwayAtTransitionBoundary() {
        val nowMs = 32L
        val speakingEndpoint = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.SPEAKING,
            nowMs = nowMs,
            density = 1f,
            breathingAmplitude = 0.01f
        )
        val idleEndpoint = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.IDLE,
            nowMs = nowMs,
            density = 1f,
            breathingAmplitude = 0.01f
        )
        val transitionStart = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.IDLE,
            fromState = AvatarState.SPEAKING,
            transitionProgress = 0f,
            nowMs = nowMs,
            density = 1f,
            breathingAmplitude = 0.01f,
            speaking = false
        )
        val transitionMiddle = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.IDLE,
            fromState = AvatarState.SPEAKING,
            transitionProgress = 0.5f,
            nowMs = nowMs,
            density = 1f,
            breathingAmplitude = 0.01f,
            speaking = false
        )
        val transitionEnd = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.IDLE,
            fromState = AvatarState.SPEAKING,
            transitionProgress = 1f,
            nowMs = nowMs,
            density = 1f,
            breathingAmplitude = 0.01f,
            speaking = false
        )

        assertEquals(
            speakingEndpoint.rotationDegrees,
            transitionStart.rotationDegrees,
            0.0001f
        )
        assertEquals(
            idleEndpoint.rotationDegrees,
            transitionEnd.rotationDegrees,
            0.0001f
        )
        assertTrue(
            abs(transitionMiddle.rotationDegrees - idleEndpoint.rotationDegrees) <=
                abs(speakingEndpoint.rotationDegrees - idleEndpoint.rotationDegrees)
        )
        assertEquals(0f, transitionStart.speechPose.mouthOpen, 0f)
        assertEquals(0f, transitionMiddle.speechPose.mouthOpen, 0f)
        assertEquals(0f, transitionEnd.speechPose.mouthOpen, 0f)
    }

    @Test
    fun stoppingSpeechKeepsSpeechPoseSilentThroughoutSpeakingToIdleTransition() {
        listOf(0f, 0.5f, 1f).forEach { progress ->
            val motion = AvatarLayerRenderer.calculateMotion(
                state = AvatarState.IDLE,
                fromState = AvatarState.SPEAKING,
                transitionProgress = progress,
                nowMs = 130L,
                density = 1f,
                breathingAmplitude = 0.01f,
                speaking = false
            )

            assertEquals(0f, motion.speechPose.phaseRadians, 0f)
            assertEquals(0f, motion.speechPose.mouthOpen, 0f)
        }
    }


    @Test
    fun listeningToThinkingTransitionMatchesBothEndpointProfiles() {
        val nowMs = 1_475L
        val oldEndpoint = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.LISTENING,
            nowMs = nowMs,
            density = 1f,
            breathingAmplitude = 0.01f
        )
        val newEndpoint = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.THINKING,
            nowMs = nowMs,
            density = 1f,
            breathingAmplitude = 0.01f
        )
        val transitionStart = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.THINKING,
            fromState = AvatarState.LISTENING,
            transitionProgress = 0f,
            nowMs = nowMs,
            density = 1f,
            breathingAmplitude = 0.01f
        )
        val transitionEnd = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.THINKING,
            fromState = AvatarState.LISTENING,
            transitionProgress = 1f,
            nowMs = nowMs,
            density = 1f,
            breathingAmplitude = 0.01f
        )

        assertEquals(oldEndpoint.translationY, transitionStart.translationY, 0.0001f)
        assertEquals(oldEndpoint.rotationDegrees, transitionStart.rotationDegrees, 0.0001f)
        assertEquals(newEndpoint.translationY, transitionEnd.translationY, 0.0001f)
        assertEquals(newEndpoint.rotationDegrees, transitionEnd.rotationDegrees, 0.0001f)
    }


    @Test
    fun listeningToThinkingTransitionClampsProgressOutsideUnitRange() {
        val nowMs = 1_475L
        val atStart = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.THINKING,
            fromState = AvatarState.LISTENING,
            transitionProgress = 0f,
            nowMs = nowMs,
            density = 1f,
            breathingAmplitude = 0.01f
        )
        val belowStart = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.THINKING,
            fromState = AvatarState.LISTENING,
            transitionProgress = -2f,
            nowMs = nowMs,
            density = 1f,
            breathingAmplitude = 0.01f
        )
        val atEnd = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.THINKING,
            fromState = AvatarState.LISTENING,
            transitionProgress = 1f,
            nowMs = nowMs,
            density = 1f,
            breathingAmplitude = 0.01f
        )
        val aboveEnd = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.THINKING,
            fromState = AvatarState.LISTENING,
            transitionProgress = 3f,
            nowMs = nowMs,
            density = 1f,
            breathingAmplitude = 0.01f
        )

        assertEquals(atStart.translationY, belowStart.translationY, 0.0001f)
        assertEquals(atStart.rotationDegrees, belowStart.rotationDegrees, 0.0001f)
        assertEquals(atEnd.translationY, aboveEnd.translationY, 0.0001f)
        assertEquals(atEnd.rotationDegrees, aboveEnd.rotationDegrees, 0.0001f)
    }


    @Test
    fun speakingTransitionClampsSpeechEnvelopeOutsideUnitRange() {
        val atStart = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.SPEAKING,
            fromState = AvatarState.IDLE,
            transitionProgress = 0f,
            nowMs = 65L,
            density = 1f,
            breathingAmplitude = 0.01f,
            speaking = true
        )
        val belowStart = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.SPEAKING,
            fromState = AvatarState.IDLE,
            transitionProgress = -2f,
            nowMs = 65L,
            density = 1f,
            breathingAmplitude = 0.01f,
            speaking = true
        )
        val atEnd = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.SPEAKING,
            fromState = AvatarState.IDLE,
            transitionProgress = 1f,
            nowMs = 90L,
            density = 1f,
            breathingAmplitude = 0.01f,
            speaking = true
        )
        val aboveEnd = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.SPEAKING,
            fromState = AvatarState.IDLE,
            transitionProgress = 3f,
            nowMs = 90L,
            density = 1f,
            breathingAmplitude = 0.01f,
            speaking = true
        )

        assertEquals(0f, atStart.speechPose.mouthOpen, 0.0001f)
        assertEquals(atStart.speechPose.mouthOpen, belowStart.speechPose.mouthOpen, 0.0001f)
        assertEquals(1f, atEnd.speechPose.mouthOpen, 0.0001f)
        assertEquals(atEnd.speechPose.mouthOpen, aboveEnd.speechPose.mouthOpen, 0.0001f)
        assertEquals(atStart.speechPose.phaseRadians, belowStart.speechPose.phaseRadians, 0f)
        assertEquals(atEnd.speechPose.phaseRadians, aboveEnd.speechPose.phaseRadians, 0f)
    }


    @Test
    fun stateTransitionDoesNotChangeBreathingScale() {
        val nowMs = 1_900L
        val expectedScale = AvatarLayerRenderer.calculateMotion(
            state = AvatarState.SPEAKING,
            nowMs = nowMs,
            density = 1f,
            breathingAmplitude = 0.01f
        ).scale

        listOf(-1f, 0f, 0.25f, 0.5f, 0.75f, 1f, 2f).forEach { progress ->
            val motion = AvatarLayerRenderer.calculateMotion(
                state = AvatarState.SPEAKING,
                fromState = AvatarState.LISTENING,
                transitionProgress = progress,
                nowMs = nowMs,
                density = 1f,
                breathingAmplitude = 0.01f
            )
            assertEquals(expectedScale, motion.scale, 0f)
        }
    }


    @Test
    fun everyStateTransitionMatchesBothEndpointProfiles() {
        val nowMs = 2_350L
        val states = AvatarState.values()

        states.forEach { fromState ->
            states.forEach { toState ->
                val oldEndpoint = AvatarLayerRenderer.calculateMotion(
                    state = fromState,
                    nowMs = nowMs,
                    density = 1f,
                    breathingAmplitude = 0.01f
                )
                val newEndpoint = AvatarLayerRenderer.calculateMotion(
                    state = toState,
                    nowMs = nowMs,
                    density = 1f,
                    breathingAmplitude = 0.01f
                )
                val transitionStart = AvatarLayerRenderer.calculateMotion(
                    state = toState,
                    fromState = fromState,
                    transitionProgress = 0f,
                    nowMs = nowMs,
                    density = 1f,
                    breathingAmplitude = 0.01f
                )
                val transitionEnd = AvatarLayerRenderer.calculateMotion(
                    state = toState,
                    fromState = fromState,
                    transitionProgress = 1f,
                    nowMs = nowMs,
                    density = 1f,
                    breathingAmplitude = 0.01f
                )

                assertEquals(
                    "translationY at start: $fromState -> $toState",
                    oldEndpoint.translationY,
                    transitionStart.translationY,
                    0.0001f
                )
                assertEquals(
                    "rotation at start: $fromState -> $toState",
                    oldEndpoint.rotationDegrees,
                    transitionStart.rotationDegrees,
                    0.0001f
                )
                assertEquals(
                    "translationY at end: $fromState -> $toState",
                    newEndpoint.translationY,
                    transitionEnd.translationY,
                    0.0001f
                )
                assertEquals(
                    "rotation at end: $fromState -> $toState",
                    newEndpoint.rotationDegrees,
                    transitionEnd.rotationDegrees,
                    0.0001f
                )
            }
        }
    }


    @Test
    fun breathingScaleIsInvariantAcrossEveryStateTransition() {
        val nowMs = 2_650L
        val states = AvatarState.values()
        val progressValues = listOf(-1f, 0f, 0.25f, 0.5f, 0.75f, 1f, 2f)

        states.forEach { fromState ->
            states.forEach { toState ->
                val expectedScale = AvatarLayerRenderer.calculateMotion(
                    state = toState,
                    nowMs = nowMs,
                    density = 1f,
                    breathingAmplitude = 0.01f
                ).scale

                progressValues.forEach { progress ->
                    val motion = AvatarLayerRenderer.calculateMotion(
                        state = toState,
                        fromState = fromState,
                        transitionProgress = progress,
                        nowMs = nowMs,
                        density = 1f,
                        breathingAmplitude = 0.01f
                    )

                    assertEquals(
                        "scale for $fromState -> $toState at progress $progress",
                        expectedScale,
                        motion.scale,
                        0f
                    )
                }
            }
        }
    }

    @Test
    fun speechAddsBoundedSmoothCounterSwayToWholePortraitOnlyWhileSpeaking() {
        fun motion(nowMs: Long, speaking: Boolean) =
            AvatarLayerRenderer.calculateMotion(
                state = AvatarState.SPEAKING,
                nowMs = nowMs,
                density = 1f,
                breathingAmplitude = 0.01f,
                speaking = speaking
            )

        val firstHalf = motion(45L, speaking = true)
        val secondHalf = motion(135L, speaking = true)
        val silentFirstHalf = motion(45L, speaking = false)
        val silentSecondHalf = motion(135L, speaking = false)
        val nearbyA = motion(31L, speaking = true)
        val nearbyB = motion(32L, speaking = true)

        val firstSpeechTilt = firstHalf.rotationDegrees - silentFirstHalf.rotationDegrees
        val secondSpeechTilt = secondHalf.rotationDegrees - silentSecondHalf.rotationDegrees
        assertTrue(firstSpeechTilt > 0f)
        assertTrue(secondSpeechTilt < 0f)
        assertTrue(abs(firstSpeechTilt) <= 0.12f)
        assertTrue(abs(secondSpeechTilt) <= 0.12f)
        assertTrue(abs(nearbyB.rotationDegrees - nearbyA.rotationDegrees) < 0.005f)
        assertEquals(0f, silentFirstHalf.speechPose.mouthOpen, 0f)
        assertEquals(0f, silentSecondHalf.speechPose.mouthOpen, 0f)
    }


    @Test
    fun facialPoseProducesClosedPartialAndOpenMouthFramesFromSpeechEnvelope() {
        val silent = AvatarLayerRenderer.calculateFacialPose(90L, speaking = false)
        val partial = AvatarLayerRenderer.calculateFacialPose(45L, speaking = true)
        val open = AvatarLayerRenderer.calculateFacialPose(90L, speaking = true)

        assertEquals(AvatarLayerRenderer.MouthFrame.CLOSED, silent.mouthFrame)
        assertEquals(AvatarLayerRenderer.MouthFrame.PARTIAL, partial.mouthFrame)
        assertEquals(AvatarLayerRenderer.MouthFrame.OPEN, open.mouthFrame)
        assertEquals(0f, silent.mouthOpen, 0f)
        assertTrue(partial.mouthOpen in 0f..1f)
        assertTrue(open.mouthOpen in 0f..1f)
    }

    @Test
    fun facialPoseUsesTransitionSmoothedMouthEnvelopeWhenProvided() {
        val closed = AvatarLayerRenderer.calculateFacialPose(
            nowMs = 90L,
            speaking = true,
            mouthOpenOverride = 0f
        )
        val partial = AvatarLayerRenderer.calculateFacialPose(
            nowMs = 90L,
            speaking = true,
            mouthOpenOverride = 0.4f
        )
        val open = AvatarLayerRenderer.calculateFacialPose(
            nowMs = 90L,
            speaking = true,
            mouthOpenOverride = 1f
        )
        val invalid = AvatarLayerRenderer.calculateFacialPose(
            nowMs = 90L,
            speaking = true,
            mouthOpenOverride = Float.NaN
        )

        assertEquals(AvatarLayerRenderer.MouthFrame.CLOSED, closed.mouthFrame)
        assertEquals(AvatarLayerRenderer.MouthFrame.PARTIAL, partial.mouthFrame)
        assertEquals(AvatarLayerRenderer.MouthFrame.OPEN, open.mouthFrame)
        assertEquals(AvatarLayerRenderer.MouthFrame.CLOSED, invalid.mouthFrame)
        assertEquals(0f, invalid.mouthOpen, 0f)
    }

    @Test
    fun blinkPoseIsBoundedAndReturnsToOpenEyesBetweenBlinkCycles() {
        val closedAtPeak = AvatarLayerRenderer.calculateFacialPose(90L, speaking = false)
        val openBetweenBlinks = AvatarLayerRenderer.calculateFacialPose(500L, speaking = false)
        val nextCycle = AvatarLayerRenderer.calculateFacialPose(4_290L, speaking = false)

        assertEquals(1f, closedAtPeak.blinkClosed, 0.0001f)
        assertEquals(0f, openBetweenBlinks.blinkClosed, 0f)
        assertEquals(closedAtPeak.blinkClosed, nextCycle.blinkClosed, 0.0001f)
        assertTrue(closedAtPeak.blinkClosed in 0f..1f)
    }

    @Test
    fun facialPoseWrapsBlinkAndSpeechCyclesIndependentlyAndStaysSilent() {
        val first = AvatarLayerRenderer.calculateFacialPose(135L, speaking = true)
        val blinkWrapped = AvatarLayerRenderer.calculateFacialPose(4_335L, speaking = true)
        val mouthWrapped = AvatarLayerRenderer.calculateFacialPose(495L, speaking = true)
        val silent = AvatarLayerRenderer.calculateFacialPose(135L, speaking = false)

        // Blink repeats every 4,200 ms; speech mouth phase repeats every 360 ms.
        assertEquals(first.blinkClosed, blinkWrapped.blinkClosed, 0.0001f)
        assertEquals(first.mouthOpen, mouthWrapped.mouthOpen, 0.0001f)
        assertEquals(AvatarLayerRenderer.MouthFrame.CLOSED, silent.mouthFrame)
        assertEquals(0f, silent.mouthOpen, 0f)
    }

}
