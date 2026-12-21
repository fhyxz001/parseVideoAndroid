package com.videoparser.app

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

/**
 * 体积优先模式的本地转码器：
 * 使用 Media3 Transformer 将视频压到 720P 级别（H.264 + 约 1.5 Mbps），音频必要时转 AAC。
 * 实际编解码由系统 MediaCodec 硬件加速完成。
 */
@androidx.annotation.OptIn(UnstableApi::class)
object VideoCompressor {

    /** 读取本地视频宽高、旋转、时长与 HDR 信息；读取失败返回 null。 */
    fun readSourceInfo(file: File): VideoSourceInfo? {
        if (!file.exists() || file.length() <= 0L) return null
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val hasVideo = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO
            ) == "yes"
            val width = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH
            )?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT
            )?.toIntOrNull() ?: 0
            val rotation = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION
            )?.toIntOrNull() ?: 0
            val durationMs = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_DURATION
            )?.toLongOrNull() ?: 0L
            val bitrate = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_BITRATE
            )?.toLongOrNull() ?: 0L
            if (!hasVideo || width <= 0 || height <= 0 || durationMs <= 0L) {
                null
            } else {
                VideoSourceInfo(
                    width = width,
                    height = height,
                    rotationDegrees = rotation,
                    durationMs = durationMs,
                    bitrate = bitrate,
                    isHdr = isHdrVideo(file)
                )
            }
        } catch (e: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * 将 [input] 转码到 [output]。成功返回 true；失败或协程取消返回 false。
     * [onProgress] 在转码过程中回调 0~100。
     */
    suspend fun compress(
        context: Context,
        input: File,
        output: File,
        info: VideoSourceInfo,
        onProgress: (Int) -> Unit
    ): Boolean {
        if (info.isHdr || !input.exists() || input.length() <= 0L) return false
        output.delete()
        return withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine { continuation ->
                val mainHandler = Handler(Looper.getMainLooper())
                val videoEffects = buildList<Effect> {
                    targetCompressionHeight(info)?.let { targetHeight ->
                        add(Presentation.createForHeight(targetHeight))
                    }
                }
                val encoderFactory = DefaultEncoderFactory.Builder(context.applicationContext)
                    .setRequestedVideoEncoderSettings(
                        VideoEncoderSettings.Builder()
                            .setBitrate(SIZE_FIRST_VIDEO_BITRATE)
                            .build()
                    )
                    .build()
                val mediaItem = MediaItem.fromUri(Uri.fromFile(input))
                val editedMediaItem = EditedMediaItem.Builder(mediaItem)
                    .setEffects(Effects(emptyList(), videoEffects))
                    .build()
                val progressHolder = ProgressHolder()
                lateinit var transformer: Transformer

                val progressRunnable = object : Runnable {
                    override fun run() {
                        if (!continuation.isActive) return
                        val state = runCatching {
                            transformer.getProgress(progressHolder)
                        }.getOrDefault(Transformer.PROGRESS_STATE_UNAVAILABLE)
                        if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                            onProgress(progressHolder.progress.coerceIn(0, 99))
                        }
                        mainHandler.postDelayed(this, PROGRESS_INTERVAL_MS)
                    }
                }

                val listener = object : Transformer.Listener {
                    override fun onCompleted(
                        composition: Composition,
                        exportResult: ExportResult
                    ) {
                        mainHandler.removeCallbacks(progressRunnable)
                        if (continuation.isActive) {
                            onProgress(100)
                            continuation.resume(true)
                        }
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        mainHandler.removeCallbacks(progressRunnable)
                        if (continuation.isActive) continuation.resume(false)
                    }
                }

                transformer = Transformer.Builder(context.applicationContext)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .setEncoderFactory(encoderFactory)
                    .addListener(listener)
                    .build()

                continuation.invokeOnCancellation {
                    mainHandler.removeCallbacks(progressRunnable)
                    mainHandler.post {
                        runCatching { transformer.cancel() }
                        runCatching { output.delete() }
                    }
                }

                try {
                    transformer.start(editedMediaItem, output.absolutePath)
                    mainHandler.postDelayed(progressRunnable, PROGRESS_INTERVAL_MS)
                } catch (e: Exception) {
                    mainHandler.removeCallbacks(progressRunnable)
                    if (continuation.isActive) continuation.resume(false)
                }
            }
        }
    }

    /** 检测 HDR10 / HLG / 杜比视界；这类视频跳过压缩，直接保留原文件。 */
    private fun isHdrVideo(file: File): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            for (index in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(index)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (!mime.startsWith("video/")) continue
                if (mime.contains("dolby", ignoreCase = true) ||
                    mime.contains("dvh", ignoreCase = true)
                ) {
                    return true
                }
                if (format.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) {
                    val transfer = runCatching {
                        format.getInteger(MediaFormat.KEY_COLOR_TRANSFER)
                    }.getOrNull()
                    if (transfer == MediaFormat.COLOR_TRANSFER_ST2084 ||
                        transfer == MediaFormat.COLOR_TRANSFER_HLG
                    ) {
                        return true
                    }
                }
            }
            false
        } catch (e: Exception) {
            false
        } finally {
            runCatching { extractor.release() }
        }
    }

    private const val PROGRESS_INTERVAL_MS = 250L
}
