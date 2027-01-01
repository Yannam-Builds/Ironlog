package com.ironlog.app.ui.screens.body

import java.io.DataInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.ShortBuffer

/** Signed XYZ in 1/64 units about the body centre, palette index, then the signed unit normal. */
internal const val ATLAS_VERTEX_SHORTS = 7
internal const val ATLAS_PALETTE_SIZE = 64

internal data class AtlasGlPart(
    val id: String,
    val role: String,
    val vertices: ShortBuffer,
    val indices: ShortBuffer,
    val firstVertex: Int,
)

internal data class AtlasGlMesh(val parts: List<AtlasGlPart>) {
    companion object {
        /** Decode the bundled ILM1 surface from design/body-map/atlas/android-mesh.mjs off the UI thread. */
        fun load(input: InputStream): AtlasGlMesh {
            val data = DataInputStream(input.buffered())
            require(data.readInt() == 0x494C4D31) { "Unsupported IronLog mesh" }
            val count = data.readUnsignedByte()
            require(count in 3..ATLAS_PALETTE_SIZE)
            // Bound direct allocations even for a damaged asset. Every cell has six indices.
            var remainingVertices = 150_000
            val keys = mutableSetOf<String>()
            var batchVertices = 0
            val parts = List(count) { slot ->
                val role = when (data.readUnsignedByte()) {
                    0 -> "base"
                    1 -> "detail"
                    2 -> "muscle"
                    else -> error("Invalid atlas surface role")
                }
                val length = data.readUnsignedByte()
                require(length <= 64 && (role == "muscle") == (length > 0))
                val id = String(ByteArray(length).also(data::readFully), Charsets.US_ASCII)
                require(id.all { it in 'a'..'z' || it in 'A'..'Z' } && keys.add(id.ifEmpty { role }))
                val grids = List(data.readUnsignedByte()) {
                    val width = data.readUnsignedByte()
                    val height = data.readUnsignedByte()
                    val winding = data.readUnsignedByte()
                    require(width >= 2 && height >= 2 && winding <= 1)
                    Grid(width, height, winding == 1)
                }
                val vertexCount = grids.sumOf { it.width * it.height }
                require(vertexCount in 1..minOf(65535, remainingVertices))
                remainingVertices -= vertexCount
                val indexCount = grids.sumOf { (it.width - 1) * (it.height - 1) * 6 }
                // ES 2 indices are unsigned shorts. Start a fresh draw before an index can overflow.
                if (batchVertices + vertexCount > 65535) batchVertices = 0
                val vertices = directBuffer(vertexCount * ATLAS_VERTEX_SHORTS * Short.SIZE_BYTES).asShortBuffer()
                val indices = directBuffer(indexCount * Short.SIZE_BYTES).asShortBuffer()
                var start = batchVertices
                for (grid in grids) {
                    grid.readVertices(data, vertices, slot)
                    grid.putIndices(start, indices)
                    start += grid.width * grid.height
                }
                vertices.rewind()
                indices.rewind()
                val part = AtlasGlPart(id, role, vertices, indices, batchVertices)
                batchVertices = start
                part
            }
            require(parts.any { it.role == "base" } && parts.any { it.role == "detail" } && data.read() == -1)
            return AtlasGlMesh(parts)
        }

        private fun directBuffer(bytes: Int): ByteBuffer =
            ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())
    }

    private class Grid(val width: Int, val height: Int, val mirrored: Boolean) {
        fun readVertices(data: DataInputStream, out: ShortBuffer, slot: Int) {
            // Preserve the asset's precision. Only Y is unsigned on disk, so centre it for GL_SHORT.
            val row = ByteBuffer.allocate(width * 6 * Short.SIZE_BYTES)
            repeat(height) {
                data.readFully(row.array())
                row.rewind()
                repeat(width) {
                    val x = row.short
                    val y = (row.short.toInt() and 0xFFFF) - 32000
                    val z = row.short
                    val nx = row.short
                    val ny = row.short
                    val nz = row.short
                    require(x.toFloat() * x + z.toFloat() * z < 16896f * 16896f && y <= 32000)
                    val squared = nx.toFloat() * nx + ny.toFloat() * ny + nz.toFloat() * nz
                    require(squared / (32767f * 32767f) in 0.999f..1.001f)
                    out.put(x).put(y.toShort()).put(z).put(slot.toShort()).put(nx).put(ny).put(nz)
                }
            }
        }

        fun putIndices(start: Int, out: ShortBuffer) {
            // Mirror the sculpt's triangle winding as well as its coordinates.
            repeat(height - 1) { y ->
                repeat(width - 1) { x ->
                    val a = start + width * y + x
                    val b = a + width
                    val right = (a + 1).toShort()
                    val below = b.toShort()
                    out.put(a.toShort())
                    if (mirrored) out.put(right).put(below) else out.put(below).put(right)
                    out.put(below)
                    if (mirrored) out.put(right).put((b + 1).toShort()) else out.put((b + 1).toShort()).put(right)
                }
            }
        }
    }
}
