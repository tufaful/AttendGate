package com.example

import com.example.core.camera.FaceCandidate
import com.example.core.camera.PrimaryFaceSelection
import com.example.core.camera.PrimaryFaceSelector
import org.junit.Assert.assertEquals
import org.junit.Test

class PrimaryFaceSelectorTest {

    @Test
    fun `empty list returns None and single face returns Selected`() {
        assertEquals(
            PrimaryFaceSelection.None,
            PrimaryFaceSelector.select(emptyList(), stickyTrackingId = null)
        )
        val solo = FaceCandidate(index = 0, trackingId = 7, 0.3f, 0.25f, 0.7f, 0.65f)
        assertEquals(
            PrimaryFaceSelection.Selected(0),
            PrimaryFaceSelector.select(listOf(solo), stickyTrackingId = null)
        )
    }

    @Test
    fun `queue ignores smaller faces standing behind the front person`() {
        val front = FaceCandidate(index = 1, trackingId = 10, 0.30f, 0.22f, 0.70f, 0.66f)
        val behindLeft = FaceCandidate(index = 0, trackingId = 11, 0.12f, 0.26f, 0.30f, 0.46f)
        val behindRight = FaceCandidate(index = 2, trackingId = 12, 0.68f, 0.28f, 0.86f, 0.48f)

        val result = PrimaryFaceSelector.select(
            candidates = listOf(behindLeft, front, behindRight),
            stickyTrackingId = null
        )
        assertEquals(PrimaryFaceSelection.Selected(1), result)
    }

    @Test
    fun `sticky tracking keeps focus on active foreground person`() {
        val activePerson = FaceCandidate(index = 0, trackingId = 21, 0.25f, 0.25f, 0.62f, 0.65f)
        val leaningIn = FaceCandidate(index = 1, trackingId = 22, 0.42f, 0.24f, 0.82f, 0.68f)

        val result = PrimaryFaceSelector.select(
            candidates = listOf(activePerson, leaningIn),
            stickyTrackingId = 21
        )
        assertEquals(PrimaryFaceSelection.Selected(0), result)
    }

    @Test
    fun `centered face beats equal-size face near screen edge`() {
        val centered = FaceCandidate(index = 0, trackingId = 31, 0.32f, 0.26f, 0.68f, 0.66f)
        val edgeWalker = FaceCandidate(index = 1, trackingId = 32, 0.01f, 0.26f, 0.37f, 0.66f)

        val result = PrimaryFaceSelector.select(
            candidates = listOf(centered, edgeWalker),
            stickyTrackingId = null
        )
        assertEquals(PrimaryFaceSelection.Selected(0), result)
    }

    @Test
    fun `equal size side by side faces near center return AmbiguousSideBySide`() {
        val left = FaceCandidate(index = 0, trackingId = 41, 0.15f, 0.28f, 0.47f, 0.68f)
        val right = FaceCandidate(index = 1, trackingId = 42, 0.53f, 0.28f, 0.85f, 0.68f)

        val result = PrimaryFaceSelector.select(
            candidates = listOf(left, right),
            stickyTrackingId = null,
            blockEqualSideBySide = true
        )
        assertEquals(PrimaryFaceSelection.AmbiguousSideBySide, result)
    }
}
