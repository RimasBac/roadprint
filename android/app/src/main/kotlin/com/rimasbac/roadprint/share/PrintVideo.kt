package com.rimasbac.roadprint.share

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * The Print card over the driver's own video (iOS PrintVideo, board 2026-12-07): the video fills 1080 × 1920 (cropped,
 * not letterboxed), the transparent Print picture lies on every frame, the sound is kept, and at most the first
 * [MAX_MS] are used. Made on the phone with Media3 Transformer; nothing is uploaded.
 */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
object PrintVideo {
    const val MAX_MS = 60_000L
    private const val WIDTH = 1080
    private const val HEIGHT = 1920

    /** The video's first frame: the preview backdrop and what picks the card's ink. */
    fun firstFrame(context: Context, uri: Uri): Bitmap? = runCatching {
        MediaMetadataRetriever().use { r ->
            r.setDataSource(context, uri)
            r.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        }
    }.getOrNull()

    /** Writes the card (`overlay`, 1080 × 1920 with transparency) over the video to an .mp4 in the cards folder. */
    suspend fun export(context: Context, uri: Uri, overlay: Bitmap): File = withContext(Dispatchers.Main) {
        val out = File(CardFiles.dir(context), "RoadPrint-print-video.mp4").apply { delete() }
        val item = MediaItem.Builder().setUri(uri)
            .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setEndPositionMs(MAX_MS).build())
            .build()
        val effects = Effects(listOf(), listOf(
            Presentation.createForWidthAndHeight(WIDTH, HEIGHT, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP),
            OverlayEffect(listOf<TextureOverlay>(BitmapOverlay.createStaticBitmapOverlay(overlay)))))
        val edited = EditedMediaItem.Builder(item).setEffects(effects).build()
        suspendCancellableCoroutine { cont ->
            val transformer = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (cont.isActive) cont.resume(out)
                    }

                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        if (cont.isActive) cont.resumeWithException(exportException)
                    }
                })
                .build()
            transformer.start(edited, out.absolutePath)
            cont.invokeOnCancellation { Handler(Looper.getMainLooper()).post { transformer.cancel() } }
        }
    }
}
