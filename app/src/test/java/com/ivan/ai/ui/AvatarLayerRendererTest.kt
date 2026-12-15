package com.ivan.ai.ui

import com.ivan.ai.model.AvatarState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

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
            assertTrue(motion.translationY.isFinite())
            assertTrue(motion.rotationDegrees.isFinite())
            assertTrue(motion.scale.isFinite())
            assertTrue(motion.scale > 0f)
        }
        assertNotEquals(
            transforms.getValue(AvatarState.IDLE).translationY,
            transforms.getValue(AvatarState.SPEAKING).translationY
        )
    }
}
