package com.rimasbac.roadprint.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.io.File

/** What one frame of a map card shows (core `CardVideoFrame`): the route drawn so far and the fades. */
class CardMotion(val progress: Float, val summit: Float, val end: Float) {
    companion object {
        /** The picture: everything drawn. */
        val STILL = CardMotion(1f, 1f, 1f)
    }
}

/**
 * A map card as a short video for Stories and TikTok (iOS App/Share/CardVideo.swift): 1080 × 1920, H.264 at
 * 10 Mbps, 30 fps, 5 s. The core decides every frame (`ShareCardDisplay.video`, a `CardVideoPlan` with the
 * timing of iOS `CardVideo.Timing`: hold 0.2 s, draw 2.8 s eased out, end hold 2 s, the summit and end fading
 * in over 0.25 s); this only draws and encodes them. Everything is made on the phone; nothing is uploaded.
 */
object CardVideo {
    private const val MIME = MediaFormat.MIMETYPE_VIDEO_AVC
    private const val BIT_RATE = 10_000_000
    private const val TIMEOUT_US = 10_000L

    /** One frame of the plan, and whether it looks exactly like the frame before it. */
    class Frame(val motion: CardMotion, val repeatsPrevious: Boolean)

    class Plan(val fps: Int, val frames: List<Frame>) {
        /** The frame shown `seconds` into the video, looping (for the live preview). */
        fun frameIndex(seconds: Float): Int {
            if (frames.isEmpty()) return 0
            val i = (seconds * fps).toInt().coerceIn(0, frames.size - 1)
            // A repeated frame draws the same picture as the first of its run, so the preview needn't redraw.
            var first = i
            while (first > 0 && frames[first].repeatsPrevious) first--
            return first
        }

        val duration: Float get() = frames.size.toFloat() / fps
    }

    /** The core's frames for this card, or null when it has none (no map). */
    fun plan(card: JSONObject): Plan? {
        val video = card.optJSONObject("video") ?: return null
        val frames = video.getJSONArray("frames")
        val list = (0 until frames.length()).map { i ->
            val f = frames.getJSONObject(i)
            Frame(CardMotion(f.getDouble("progress").toFloat(), f.getDouble("summit").toFloat(), f.getDouble("end").toFloat()),
                f.optBoolean("repeatsPrevious"))
        }
        return if (list.isEmpty()) null else Plan(video.getInt("fps"), list)
    }

    /**
     * Writes the card's video to `file` as MP4, calling `onProgress` with 0…1 after each frame. Run it off the
     * main thread; it stops when its coroutine is cancelled. Frames that look the same are drawn once.
     */
    suspend fun write(context: Context, file: File, card: JSONObject, texts: CardTexts, onProgress: (Float) -> Unit) {
        val plan = plan(card) ?: error("no video for this card")
        // H.264 wants even sizes.
        val width = (ShareCardArt.WIDTH * ShareCardArt.EXPORT_SCALE).toInt() / 2 * 2
        val height = (ShareCardArt.HEIGHT * ShareCardArt.EXPORT_SCALE).toInt() / 2 * 2
        file.delete()
        val (codec, format) = encoder(width, height, plan.fps)
        var muxer: MediaMuxer? = null
        var running = false
        var done = false
        try {
            try {
                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            } catch (e: Exception) {
                // An encoder that lists High but won't take it: its default profile.
                if (!format.containsKey(MediaFormat.KEY_PROFILE)) throw e
                format.removeKey(MediaFormat.KEY_PROFILE)
                codec.reset()
                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            }
            codec.start()
            running = true
            val mux = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also { muxer = it }
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val pixels = IntArray(width * height)
            val yuv = Yuv(width, height)
            val info = MediaCodec.BufferInfo()
            var track = -1
            var ended = false

            // Moves whatever the encoder has finished into the file; `wait` waits a little for it first.
            fun drain(wait: Boolean) {
                while (true) {
                    val index = codec.dequeueOutputBuffer(info, if (wait) TIMEOUT_US else 0L)
                    if (index == MediaCodec.INFO_TRY_AGAIN_LATER) return
                    if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        check(track < 0) { "format changed twice" }
                        track = mux.addTrack(codec.outputFormat)
                        mux.start()
                    } else if (index >= 0) {
                        val buffer = codec.getOutputBuffer(index) ?: error("no output buffer")
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                        if (info.size > 0) {
                            check(track >= 0) { "data before the format" }
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            mux.writeSampleData(track, buffer, info)
                        }
                        codec.releaseOutputBuffer(index, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) { ended = true; return }
                    }
                }
            }

            for ((frame, step) in plan.frames.withIndex()) {
                currentCoroutineContext().ensureActive()
                if (frame == 0 || !step.repeatsPrevious) {
                    canvas.save()
                    canvas.scale(width / ShareCardArt.WIDTH, height / ShareCardArt.HEIGHT)
                    ShareCardArt.draw(context, canvas, card, texts, step.motion)
                    canvas.restore()
                    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
                    yuv.convert(pixels)
                }
                val input = dequeueInput(codec) { drain(false) }
                val image = codec.getInputImage(input) ?: error("no input image")
                yuv.write(image)
                codec.queueInputBuffer(input, 0, width * height * 3 / 2, frame * 1_000_000L / plan.fps, 0)
                drain(false)
                onProgress((frame + 1).toFloat() / plan.frames.size)
            }
            val last = dequeueInput(codec) { drain(false) }
            codec.queueInputBuffer(last, 0, 0, plan.frames.size * 1_000_000L / plan.fps, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            var waits = 0
            while (!ended) {
                drain(true)
                check(++waits < 1000) { "the encoder didn't finish" }
            }
            check(track >= 0) { "no video track" }
            bitmap.recycle()
            codec.stop()
            running = false
            mux.stop()
            done = true
        } finally {
            if (running) runCatching { codec.stop() }
            codec.release()
            runCatching { muxer?.release() }
            if (!done) file.delete()
        }
    }

    private inline fun dequeueInput(codec: MediaCodec, whileWaiting: () -> Unit): Int {
        repeat(1000) {
            val index = codec.dequeueInputBuffer(TIMEOUT_US)
            if (index >= 0) return index
            whileWaiting()
        }
        error("the encoder has no input buffer")
    }

    /** An H.264 encoder for the size, High profile if it has it, fed YUV 4:2:0 images. */
    private fun encoder(width: Int, height: Int, fps: Int): Pair<MediaCodec, MediaFormat> {
        val format = MediaFormat.createVideoFormat(MIME, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            // sRGB pictures: BT.709, limited range (what Yuv writes).
            setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
            setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
            setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
        }
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        val name = list.findEncoderForFormat(format)
            ?: list.codecInfos.firstOrNull { info ->
                info.isEncoder && MIME in info.supportedTypes.map { it.lowercase() } &&
                    info.getCapabilitiesForType(MIME).videoCapabilities?.isSizeSupported(width, height) == true
            }?.name
            ?: error("no H.264 encoder for $width × $height")
        val codec = MediaCodec.createByCodecName(name)
        val high = runCatching {
            codec.codecInfo.getCapabilitiesForType(MIME).profileLevels.any { it.profile == MediaCodecInfo.CodecProfileLevel.AVCProfileHigh }
        }.getOrDefault(false)
        // Auto level: only the profile is asked for.
        if (high) format.setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileHigh)
        return codec to format
    }

    /** One picture as YUV 4:2:0 (BT.709, limited range), chroma averaged over each 2 × 2 block. */
    private class Yuv(val width: Int, val height: Int) {
        val y = ByteArray(width * height)
        val u = ByteArray(width / 2 * (height / 2))
        val v = ByteArray(width / 2 * (height / 2))

        fun convert(argb: IntArray) {
            for (i in argb.indices) {
                val c = argb[i]
                val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
                y[i] = (((47 * r + 157 * g + 16 * b + 128) shr 8) + 16).toByte()
            }
            val cw = width / 2
            for (row in 0 until height / 2) {
                val top = row * 2 * width
                for (col in 0 until cw) {
                    val i = top + col * 2
                    val p0 = argb[i]; val p1 = argb[i + 1]; val p2 = argb[i + width]; val p3 = argb[i + width + 1]
                    val r = (((p0 shr 16) and 0xFF) + ((p1 shr 16) and 0xFF) + ((p2 shr 16) and 0xFF) + ((p3 shr 16) and 0xFF) + 2) shr 2
                    val g = (((p0 shr 8) and 0xFF) + ((p1 shr 8) and 0xFF) + ((p2 shr 8) and 0xFF) + ((p3 shr 8) and 0xFF) + 2) shr 2
                    val b = ((p0 and 0xFF) + (p1 and 0xFF) + (p2 and 0xFF) + (p3 and 0xFF) + 2) shr 2
                    u[row * cw + col] = (((-26 * r - 87 * g + 112 * b + 128) shr 8) + 128).toByte()
                    v[row * cw + col] = (((112 * r - 102 * g - 10 * b + 128) shr 8) + 128).toByte()
                }
            }
        }

        /** Copies the planes into the encoder's image, whatever its strides. */
        fun write(image: android.media.Image) {
            val planes = image.planes
            plane(planes[0], y, width, height)
            plane(planes[1], u, width / 2, height / 2)
            plane(planes[2], v, width / 2, height / 2)
        }

        private fun plane(plane: android.media.Image.Plane, data: ByteArray, w: Int, h: Int) {
            val buffer = plane.buffer
            val rowStride = plane.rowStride
            val pixelStride = plane.pixelStride
            for (row in 0 until h) {
                val base = row * rowStride
                if (pixelStride == 1) {
                    buffer.position(base)
                    buffer.put(data, row * w, w)
                } else {
                    for (col in 0 until w) buffer.put(base + col * pixelStride, data[row * w + col])
                }
            }
        }
    }
}
