package com.videoparser.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoApiParsingTest {

    @Test
    fun legacySingleUrlIsKeptAsOneVariant() {
        val data = JSONObject(
            """
            {
              "video_url": "https://cdn.example/only.mp4",
              "title": "测试视频",
              "video_width": 1080,
              "video_height": 1920,
              "video_bit_rate": 2500000
            }
            """.trimIndent()
        )

        val variants = VideoApi.extractVariants(data)

        assertEquals(1, variants.size)
        assertEquals("https://cdn.example/only.mp4", variants[0].url)
        assertEquals(1080, variants[0].width)
        assertEquals(1920, variants[0].height)
        assertEquals(2_500_000L, variants[0].bitrate)
    }

    @Test
    fun videoDataArrayIsParsedAndSelectable() {
        val data = JSONObject(
            """
            {
              "video_url": "https://cdn.example/legacy.mp4",
              "video_data": [
                {
                  "url": "https://cdn.example/720.mp4",
                  "quality": "720P",
                  "width": 1280,
                  "height": 720,
                  "bit_rate": 1500000,
                  "size": 12000000
                },
                {
                  "url": "https://cdn.example/1080.mp4",
                  "quality": "1080P",
                  "width": 1920,
                  "height": 1080,
                  "bit_rate": 4200000,
                  "size": 35000000
                }
              ]
            }
            """.trimIndent()
        )

        val variants = VideoApi.extractVariants(data)
        val urls = variants.map { it.url }.toSet()

        assertEquals(3, variants.size)
        assertTrue(urls.containsAll(listOf(
            "https://cdn.example/legacy.mp4",
            "https://cdn.example/720.mp4",
            "https://cdn.example/1080.mp4"
        )))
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
    fun qualityMappingObjectIsParsedWithLabels() {
        val data = JSONObject(
            """
            {
              "qualities": {
                "1080P": "https://cdn.example/1080.mp4",
                "720P": "https://cdn.example/720.mp4"
              }
            }
            """.trimIndent()
        )

        val variants = VideoApi.extractVariants(data)

        assertEquals(2, variants.size)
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
    fun duplicateUrlsAreMergedAndMetadataIsPreserved() {
        val data = JSONObject(
            """
            {
              "video_url": "https://cdn.example/same.mp4",
              "videos": [
                {
                  "video_url": "https://cdn.example/same.mp4",
                  "definition": "超清 1080P",
                  "height": 1080,
                  "bitrate": 3000000,
                  "file_size": "20000000"
                }
              ]
            }
            """.trimIndent()
        )

        val variants = VideoApi.extractVariants(data)

        assertEquals(1, variants.size)
        assertEquals("超清 1080P", variants[0].label)
        assertEquals(1080, variants[0].height)
        assertEquals(3_000_000L, variants[0].bitrate)
        assertEquals(20_000_000L, variants[0].sizeBytes)
    }
}
