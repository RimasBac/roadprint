package com.rimasbac.roadprint.share

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.InflaterInputStream

/** An AWS Terrain Tiles (Terrarium) tile: `{base}/{z}/{x}/{y}.png`. */
data class TerrainTileId(val z: Int, val x: Int, val y: Int) {
    val path: String get() = "$z/$x/$y.png"
}

/**
 * Elevation tiles for the Terrain card (ADR 0006, iOS TerrainTileStore): public AWS Terrain Tiles for the card's area
 * only. A request carries the tile's coordinates and nothing else: no cookies (the app installs no CookieHandler), no
 * identifiers, a generic User-Agent, never the route. Tiles are cached in cacheDir/TerrainTiles (200 MB, least
 * recently used out first) and erased by Delete all data. This is the app's only network use.
 */
object TerrainTiles {
    /** One base URL (ADR 0006 point 1), so a RoadPrint proxy needs no other change. */
    const val BASE_URL = "https://s3.amazonaws.com/elevation-tiles-prod/terrarium"
    const val CACHE_LIMIT_BYTES = 200L * 1024 * 1024
    const val CONCURRENT_REQUESTS = 6
    /** iOS timeoutIntervalForRequest: no data for this long fails the request. */
    private const val REQUEST_TIMEOUT_MS = 20_000
    /** iOS timeoutIntervalForResource: one tile may take at most this long. */
    private const val RESOURCE_TIMEOUT_MS = 90_000L

    /** No connection, a timeout, a server error or a bad tile: the share sheet offers to try again. */
    class Offline(cause: Throwable? = null) : Exception("offline", cause)

    fun directory(context: Context) = File(context.cacheDir, "TerrainTiles")

    private fun file(dir: File, id: TerrainTileId) = File(dir, "${id.z}-${id.x}-${id.y}.png")

    /**
     * Every tile in `ids`, decoded and packed for the core (`AndroidCore.unpackTiles`: per tile six little-endian
     * Int32 z, x, y, width, height, bytesPerPixel, then RGB), fetching the ones not cached. `progress` runs 0 → 1.
     */
    suspend fun packed(context: Context, ids: List<TerrainTileId>, progress: (Double) -> Unit): ByteArray = withContext(Dispatchers.IO) {
        val dir = directory(context).apply { mkdirs() }
        val out = ConcurrentHashMap<TerrainTileId, TerrainPng.Image>()
        val missing = mutableListOf<TerrainTileId>()
        for (id in ids) {
            val f = file(dir, id)
            val tile = if (f.isFile) runCatching { TerrainPng.decode(f.readBytes()) }.getOrNull() else null
            if (tile != null) {
                out[id] = tile
                // Touch it, so pruning keeps recently used tiles.
                f.setLastModified(System.currentTimeMillis())
            } else {
                missing += id
            }
        }
        val total = maxOf(ids.size, 1).toDouble()
        val done = AtomicInteger(out.size)
        progress(done.get() / total)
        val gate = Semaphore(CONCURRENT_REQUESTS)
        try {
            coroutineScope {
                for (id in missing) launch {
                    gate.withPermit {
                        val bytes = fetch(id)
                        out[id] = TerrainPng.decode(bytes) ?: throw Offline()
                        val f = file(dir, id)
                        val tmp = File(dir, f.name + ".tmp")
                        runCatching { tmp.writeBytes(bytes); if (!tmp.renameTo(f)) tmp.delete() }
                        progress(done.incrementAndGet() / total)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Offline) {
            throw e
        } catch (e: Exception) {
            throw Offline(e)
        }
        prune(dir)
        pack(ids.mapNotNull { id -> out[id]?.let { id to it } })
    }

    /** One tile's PNG bytes. A non-200 answer or any error is `Offline`. */
    private suspend fun fetch(id: TerrainTileId): ByteArray = coroutineScope {
        val connection = URL("$BASE_URL/${id.path}").openConnection() as HttpURLConnection
        connection.apply {
            useCaches = false
            connectTimeout = REQUEST_TIMEOUT_MS
            readTimeout = REQUEST_TIMEOUT_MS
            // Nothing that identifies the phone or the driver (ADR 0006 point 3).
            setRequestProperty("User-Agent", "RoadPrint")
        }
        // Closing the connection is the only way to stop a blocked read: on the resource timeout or on cancel.
        val watchdog = launch(Dispatchers.IO) {
            try { delay(RESOURCE_TIMEOUT_MS) } finally { connection.disconnect() }
        }
        try {
            if (connection.responseCode != 200) throw Offline()
            connection.inputStream.use { it.readBytes() }
        } catch (e: Offline) {
            throw e
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            throw Offline(e)
        } finally {
            watchdog.cancel()
        }
    }

    private fun pack(tiles: List<Pair<TerrainTileId, TerrainPng.Image>>): ByteArray {
        val buffer = ByteBuffer.allocate(tiles.sumOf { 24 + it.second.rgb.size }).order(ByteOrder.LITTLE_ENDIAN)
        for ((id, t) in tiles) {
            buffer.putInt(id.z).putInt(id.x).putInt(id.y).putInt(t.width).putInt(t.height).putInt(3)
            buffer.put(t.rgb)
        }
        return buffer.array()
    }

    /** Deletes every cached tile (Delete all data). */
    fun purge(context: Context) {
        directory(context).deleteRecursively()
    }

    /** Keeps the cache under the limit, removing the least recently used tiles first. */
    private fun prune(dir: File) {
        val files = dir.listFiles()?.filter { it.isFile } ?: return
        var size = files.sumOf { it.length() }
        if (size <= CACHE_LIMIT_BYTES) return
        for (f in files.sortedBy { it.lastModified() }) {
            if (size <= CACHE_LIMIT_BYTES) break
            val bytes = f.length()
            if (f.delete()) size -= bytes
        }
    }
}

/**
 * PNG decoding for the terrain data without colour management: a Terrarium pixel is a number, not a colour, so its
 * bytes must reach the core unchanged (iOS TerrainPNG). Non-interlaced grey, RGB, palette, grey + alpha and RGBA
 * at 1–16 bits; 16-bit samples keep their high byte.
 */
object TerrainPng {
    class Image(val width: Int, val height: Int, val rgb: ByteArray)

    private val SIGNATURE = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)

    fun decode(png: ByteArray): Image? = runCatching { read(ByteArrayInputStream(png)) }.getOrNull()

    fun decode(stream: InputStream): Image? = runCatching { read(stream) }.getOrNull()

    /** The bundled land-cover raster (5400 × 2700 palette PNG) as RGB, about 44 MB: load it for a render and let it go. */
    fun landCover(context: Context): Image? = runCatching { context.assets.open("terrain/landcover-4min.png").use { read(it) } }.getOrNull()

    private fun read(input: InputStream): Image {
        val s = DataInputStream(BufferedInputStream(input, 1 shl 16))
        val signature = ByteArray(8).also { s.readFully(it) }
        require(signature.contentEquals(SIGNATURE)) { "not a PNG" }
        var width = 0; var height = 0; var depth = 0; var type = -1
        var palette = ByteArray(0)
        val idat = ByteArrayOutputStream()
        while (true) {
            val length = s.readInt()
            require(length >= 0) { "chunk length" }
            val kind = String(ByteArray(4).also { s.readFully(it) }, Charsets.US_ASCII)
            val body = ByteArray(length).also { s.readFully(it) }
            s.readInt() // CRC
            when (kind) {
                "IHDR" -> {
                    val b = ByteBuffer.wrap(body)
                    width = b.int; height = b.int
                    depth = body[8].toInt() and 0xff; type = body[9].toInt() and 0xff
                    require(body[12].toInt() == 0) { "interlaced" }
                }
                "PLTE" -> palette = body
                "IDAT" -> idat.write(body)
                "IEND" -> break
            }
        }
        require(width in 1..20_000 && height in 1..20_000) { "size" }
        val channels = when (type) { 0 -> 1; 2 -> 3; 3 -> 1; 4 -> 2; 6 -> 4; else -> error("colour type $type") }
        require(depth in intArrayOf(1, 2, 4, 8, 16) && (depth >= 8 || type == 0 || type == 3) && !(type == 3 && depth == 16)) { "bit depth" }
        val bits = channels * depth
        val bpp = maxOf(1, bits / 8)
        val rowBytes = (width * bits + 7) / 8
        var prev = ByteArray(rowBytes)
        var cur = ByteArray(rowBytes)
        val out = ByteArray(width * height * 3)
        val z = DataInputStream(InflaterInputStream(ByteArrayInputStream(idat.toByteArray()), java.util.zip.Inflater(), 1 shl 16))
        val step = depth / 8 // bytes per sample, 16-bit: 2 (high byte first)
        val maxSample = (1 shl depth) - 1
        fun sample(i: Int): Int { // sub-byte samples: grey or palette index
            val bit = i * depth
            return ((cur[bit shr 3].toInt() and 0xff) shr (8 - depth - (bit and 7))) and maxSample
        }
        for (y in 0 until height) {
            val filter = z.readUnsignedByte()
            z.readFully(cur)
            unfilter(filter, cur, prev, bpp)
            var o = y * width * 3
            for (x in 0 until width) {
                when (type) {
                    2, 6 -> {
                        val base = x * channels * step
                        out[o] = cur[base]; out[o + 1] = cur[base + step]; out[o + 2] = cur[base + 2 * step]
                    }
                    0, 4 -> {
                        val v = if (depth >= 8) cur[x * channels * step] else (sample(x) * 255 / maxSample).toByte()
                        out[o] = v; out[o + 1] = v; out[o + 2] = v
                    }
                    else -> {
                        val index = if (depth == 8) cur[x].toInt() and 0xff else sample(x)
                        val p = index * 3
                        if (p + 2 < palette.size) { out[o] = palette[p]; out[o + 1] = palette[p + 1]; out[o + 2] = palette[p + 2] }
                    }
                }
                o += 3
            }
            val t = prev; prev = cur; cur = t
        }
        return Image(width, height, out)
    }

    private fun unfilter(filter: Int, cur: ByteArray, prev: ByteArray, bpp: Int) {
        val n = cur.size
        when (filter) {
            0 -> Unit
            1 -> for (i in bpp until n) cur[i] = (cur[i] + cur[i - bpp]).toByte()
            2 -> for (i in 0 until n) cur[i] = (cur[i] + prev[i]).toByte()
            3 -> for (i in 0 until n) {
                val left = if (i >= bpp) cur[i - bpp].toInt() and 0xff else 0
                cur[i] = (cur[i] + ((left + (prev[i].toInt() and 0xff)) shr 1)).toByte()
            }
            4 -> for (i in 0 until n) {
                val a = if (i >= bpp) cur[i - bpp].toInt() and 0xff else 0
                val b = prev[i].toInt() and 0xff
                val c = if (i >= bpp) prev[i - bpp].toInt() and 0xff else 0
                val p = a + b - c
                val pa = kotlin.math.abs(p - a); val pb = kotlin.math.abs(p - b); val pc = kotlin.math.abs(p - c)
                val pred = if (pa <= pb && pa <= pc) a else if (pb <= pc) b else c
                cur[i] = (cur[i] + pred).toByte()
            }
            else -> error("filter $filter")
        }
    }
}
