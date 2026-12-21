package com.videoparser.app

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoQualityTest {

    @Test
    fun qualityFirstPicksHighestResolution() {
        val variants = listOf(
            VideoVariant(url = "https://cdn.example/720.mp4", label = "720P", width = 1280, height = 720),
            VideoVariant(url = "https://cdn.example/1080.mp4", label = "1080P", width = 1920, height = 1080),
            VideoVariant(url = "https://cdn.example/480.mp4", label = "480P", width = 854, height = 480)
        )

        assertEquals(
            "https://cdn.example/1080.mp4",
            selectVideoVariantUrl(variants, DownloadQualityPreference.QUALITY_FIRST)
        )
    }

    @Test
    fun sizeFirstPicksSmallestKnownSize() {
        val variants = listOf(
            VideoVariant(url = "https://cdn.example/hd.mp4", sizeBytes = 50_000_000),
            VideoVariant(url = "https://cdn.example/sd.mp4", sizeBytes = 12_000_000),
            VideoVariant(url = "https://cdn.example/uhd.mp4", sizeBytes = 120_000_000)
        )

        assertEquals(
            "https://cdn.example/sd.mp4",
            selectVideoVariantUrl(variants, DownloadQualityPreference.SIZE_FIRST)
        )
    }

    @Test
    fun sizeFirstFallsBackToBitrateWhenSizeIsMissing() {
        val variants = listOf(
            VideoVariant(url = "https://cdn.example/high.mp4", bitrate = 3_500_000),
            VideoVariant(url = "https://cdn.example/low.mp4", bitrate = 900_000)
        )

        assertEquals(
            "https://cdn.example/low.mp4",
            selectVideoVariantUrl(variants, DownloadQualityPreference.SIZE_FIRST)
        )
    }

    @Test
    fun labelsCanProvideResolutionWhenWidthAndHeightAreMissing() {
        val variants = listOf(
            VideoVariant(url = "https://cdn.example/720.mp4", label = "高清 720P"),
            VideoVariant(url = "https://cdn.example/1080.mp4", label = "超清 1080P")
        )

        assertEquals(
            "https://cdn.example/1080.mp4",
            selectVideoVariantUrl(variants, DownloadQualityPreference.QUALITY_FIRST)
        )
        assertEquals(
            "https://cdn.example/720.mp4",
            selectVideoVariantUrl(variants, DownloadQualityPreference.SIZE_FIRST)
        )
    }

    @Test
    fun transcodeOnlyWhenSizeFirstHasNoSmallerVariant() {
        val variants = listOf(
            VideoVariant(url = "https://cdn.example/hd.mp4", width = 1920, height = 1080, sizeBytes = 50_000_000),
            VideoVariant(url = "https://cdn.example/sd.mp4", width = 1280, height = 720, sizeBytes = 12_000_000)
        )

        assertEquals(
            false,
            shouldTranscodeForSizePriority(variants, "https://cdn.example/sd.mp4")
        )
        assertEquals(
            true,
            shouldTranscodeForSizePriority(variants, "https://cdn.example/hd.mp4")
        )
        assertEquals(
            true,
            shouldTranscodeForSizePriority(
                listOf(VideoVariant(url = "https://cdn.example/only.mp4")),
                "https://cdn.example/only.mp4"
            )
        )
    }

    @Test
    fun singleVariantAndFallbackStillWork() {
        val single = listOf(VideoVariant(url = "https://cdn.example/only.mp4"))
        assertEquals(
            "https://cdn.example/only.mp4",
            selectVideoVariantUrl(single, DownloadQualityPreference.SIZE_FIRST)
        )
        assertEquals(
            "https://cdn.example/legacy.mp4",
            selectVideoVariantUrl(emptyList(), DownloadQualityPreference.QUALITY_FIRST, "https://cdn.example/legacy.mp4")
        )
    }
}
