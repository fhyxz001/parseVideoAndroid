package com.videoparser.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoCompressionPolicyTest {

    @Test
    fun landscapeAndPortraitTargetsAreCappedTo720pLevel() {
        val landscape = VideoSourceInfo(width = 1920, height = 1080, durationMs = 60_000)
        val portrait = VideoSourceInfo(width = 1080, height = 1920, durationMs = 60_000)
        val rotatedPortrait = VideoSourceInfo(
            width = 1920,
            height = 1080,
            rotationDegrees = 90,
            durationMs = 60_000
        )

        assertEquals(720, targetCompressionHeight(landscape))
        assertEquals(1280, targetCompressionHeight(portrait))
        assertEquals(1280, targetCompressionHeight(rotatedPortrait))
    }

    @Test
    fun sourceAtOrBelowTargetIsNotUpscaled() {
        assertNull(targetCompressionHeight(VideoSourceInfo(1280, 720, durationMs = 60_000)))
        assertNull(targetCompressionHeight(VideoSourceInfo(720, 1280, durationMs = 60_000)))
        assertNull(targetCompressionHeight(VideoSourceInfo(640, 360, durationMs = 60_000)))
        assertNull(targetCompressionHeight(VideoSourceInfo(0, 1080, durationMs = 60_000)))
    }

    @Test
    fun estimatedSizeUsesDurationAndTargetBitrate() {
        assertEquals(12_210_000L, estimateCompressedSizeBytes(60_000))
        assertEquals(0L, estimateCompressedSizeBytes(-1))
    }

    @Test
    fun largeVideoIsCompressedButSmallOrHdrVideoIsKept() {
        val info = VideoSourceInfo(width = 1920, height = 1080, durationMs = 60_000)
        val already720pHighBitrate = VideoSourceInfo(width = 1280, height = 720, durationMs = 60_000)

        assertTrue(shouldCompressVideo(30_000_000L, info))
        assertFalse(shouldCompressVideo(10_000_000L, info))
        assertFalse(shouldCompressVideo(30_000_000L, info.copy(isHdr = true)))
        assertFalse(shouldCompressVideo(30_000_000L, info.copy(durationMs = 0L)))
        assertFalse(shouldCompressVideo(30_000_000L, null))
        assertTrue(shouldCompressVideo(30_000_000L, already720pHighBitrate))
    }
}
