// SPDX-License-Identifier: GPL-3.0-or-later
package com.armsx2.next

import java.nio.channels.FileChannel

/** UDF 1.02 bridge (ECMA-167), sharing every file extent with ISO9660.
 * No game/BIOS bytes are generated here. All addresses in the partition are
 * relative to its start; volume descriptors and anchors use absolute sectors.
 */
class NextUdfBridge(val partitionStart: Long, directoryPaths: List<String>, files: List<NextIso9660.Content>, private val volumeLabel: String = "NCAA_NEXT_27", private val authorName: String = "NCAA NEXT ANDROID") {
    companion object {
        /** Reject old authored ISO-only images and verify both namespaces address the same bytes. */
        fun matchesIso(channel: FileChannel): Boolean = runCatching {
            val iso = NextIso9660.inspect(channel)
            fun u(b: ByteArray, p: Int, n: Int = 4): Long { var v = 0L; for (i in 0 until n) v = v or ((b[p + i].toLong() and 255) shl (i * 8)); return v }
            fun tagged(lba: Long, id: Int, relative: Long = lba): ByteArray {
                val b = NextIso9660.read(channel, lba * 2048, 2048)
                require(u(b, 0, 2) == id.toLong() && u(b, 2, 2) == 2L && u(b, 12) == relative)
                require((b.take(16).filterIndexed { i, _ -> i != 4 }.sumOf { it.toInt() and 255 } and 255).toLong() == u(b, 4, 1))
                val count = u(b, 10, 2).toInt(); require(count <= 2032)
                var crc = 0
                for (i in 16 until 16 + count) { crc = crc xor ((b[i].toInt() and 255) shl 8); repeat(8) { crc = ((crc shl 1) xor if (crc and 0x8000 != 0) 0x1021 else 0) and 65535 } }
                require(crc.toLong() == u(b, 8, 2)); return b
            }
            require(NextIso9660.read(channel, 19L * 2048 + 1, 5).toString(Charsets.US_ASCII) == "NSR02")
            val anchor = tagged(256, 2); val main = u(anchor, 20)
            val pd = tagged(main + 2, 5); val start = u(pd, 188); val length = u(pd, 192)
            require(start > 256 && length > 0 && (start + length + 1) * 2048 == channel.size())
            tagged(start + length, 2)
            val lvd = tagged(main + 3, 6); require(u(lvd, 212) == 2048L && u(lvd, 264) == 6L && u(lvd, 268) == 1L)
            val fsd = tagged(start + u(lvd, 252), 256, u(lvd, 252))
            val found = linkedMapOf<String, Pair<Long, Long>>(); val visited = HashSet<Long>()
            fun walk(icb: Long, path: String, depth: Int) {
                require(depth <= 32 && visited.add(icb) && visited.size <= 11_024 && icb < length)
                val fe = tagged(start + icb, 261, icb); val size = u(fe, 56, 8)
                val offset = 176 + u(fe, 168).toInt(); val ads = u(fe, 172).toInt()
                require(offset >= 176 && ads >= 0 && ads % 8 == 0 && offset + ads <= 2048 && u(fe, 34, 2) and 7L == 0L)
                var total = 0L; var first = -1L
                for (at in offset until offset + ads step 8) {
                    val count = u(fe, at); val position = u(fe, at + 4)
                    require(count in 1..0x3FFFFFFFL && position + (count + 2047) / 2048 <= length)
                    if (first < 0) first = position else require(position == first + total / 2048)
                    total += count
                }
                require(total == size)
                if (u(fe, 27, 1) == 4L) {
                    require(size in 40..16 * 1024 * 1024L)
                    val data = NextIso9660.read(channel, (start + first) * 2048, size.toInt()); var at = 0
                    while (at < data.size) {
                        require(at + 38 <= data.size && u(data, at, 2) == 257L)
                        val nameLength = u(data, at + 19, 1).toInt(); val imp = u(data, at + 36, 2).toInt()
                        val row = (38 + imp + nameLength + 3) and -4; require(at + row <= data.size)
                        if (u(data, at + 18, 1) and 8L == 0L) {
                            require(nameLength > 1 && u(data, at + 38 + imp, 1) == 8L)
                            val name = data.copyOfRange(at + 39 + imp, at + 38 + imp + nameLength).toString(Charsets.US_ASCII)
                            require(name.matches(Regex("[A-Z0-9_][A-Z0-9_.]{0,30}")))
                            walk(u(data, at + 24), path + name + if (u(data, at + 18, 1) and 2L != 0L) "/" else "", depth + 1)
                        }
                        at += row
                    }
                } else { require(u(fe, 27, 1) == 5L); found[path] = ((start + first) * 2048) to size }
            }
            walk(u(fsd, 404), "", 0)
            require(found.keys == iso.files.keys)
            found.all { (path, extent) -> val entry = iso.files.getValue(path); extent.second == entry.size && (entry.size == 0L || extent.first == entry.offset) }
        }.getOrDefault(false)
    }
    private class Node(val path: String, val directory: Boolean, var size: Long) {
        var icb = 0L; var data = 0L
    }
    private val dirs = directoryPaths.map { Node(it, true, 0) }
    private val nodes = dirs + files.map { Node(it.path, false, it.size) }
    private val byPath = nodes.associateBy { it.path }
    private fun parent(path: String) = path.substringBeforeLast('/', "")
    private fun children(node: Node) = nodes.filter { it.path.isNotEmpty() && parent(it.path) == node.path }.sortedBy { it.path }
    val dataStart: Long
    init {
        require(dirs.first().path.isEmpty() && nodes.size <= 11_024)
        nodes.forEachIndexed { i, n -> n.icb = 2L + i }
        var next = 2L + nodes.size
        dirs.forEach { d ->
            // Parent FID (40 bytes) followed by compressed Unicode file identifiers.
            d.size = 40L + children(d).sumOf { align4(39 + it.path.substringAfterLast('/').length).toLong() }
            d.data = next; next += blocks(d.size)
        }
        dataStart = partitionStart + next
    }
    private fun align4(n: Int) = (n + 3) and -4
    private fun blocks(n: Long) = (n + 2047) / 2048
    private fun number(b: ByteArray, p: Int, v: Long, count: Int = 4) { for (i in 0 until count) b[p + i] = (v ushr (8 * i)).toByte() }
    private fun ascii(b: ByteArray, p: Int, s: String) { s.toByteArray(Charsets.US_ASCII).copyInto(b, p) }
    private fun entity(b: ByteArray, p: Int, s: String, domain: Boolean = false) {
        require(s.length <= 23); ascii(b, p + 1, s)
        if (domain) { number(b, p + 24, 0x102, 2); b[p + 26] = 3 }
    }
    private fun charset(b: ByteArray, p: Int) { ascii(b, p + 1, "OSTA Compressed Unicode") }
    private fun dstring(b: ByteArray, p: Int, size: Int, s: String) {
        require(s.length <= size - 2); b[p] = 8; ascii(b, p + 1, s); b[p + size - 1] = (s.length + 1).toByte()
    }
    private fun timestamp(b: ByteArray, p: Int) {
        number(b, p, 0x1000, 2); number(b, p + 2, 2026, 2); b[p + 4] = 11; b[p + 5] = 29
    }
    private fun crc(b: ByteArray, start: Int, length: Int): Int {
        var value = 0
        for (i in start until start + length) {
            value = value xor ((b[i].toInt() and 255) shl 8)
            repeat(8) { value = ((value shl 1) xor if (value and 0x8000 != 0) 0x1021 else 0) and 0xFFFF }
        }
        return value
    }
    private fun tag(b: ByteArray, id: Int, location: Long, length: Int) {
        number(b, 0, id.toLong(), 2); number(b, 2, 2, 2); number(b, 6, 1, 2)
        number(b, 8, crc(b, 16, length - 16).toLong(), 2); number(b, 10, (length - 16).toLong(), 2)
        number(b, 12, location); b[4] = b.indices.take(16).filter { it != 4 }.sumOf { b[it].toInt() and 255 }.toByte()
    }
    private fun descriptor(id: Int, location: Long, size: Int = 512, fill: (ByteArray) -> Unit = {}): ByteArray =
        ByteArray(2048).also { fill(it); tag(it, id, location, size) }
    private fun longAd(b: ByteArray, p: Int, size: Long, location: Long) { number(b, p, size); number(b, p + 4, location) }
    private fun anchor(location: Long) = descriptor(2, location) {
        number(it, 16, 16 * 2048L); number(it, 20, 32); number(it, 24, 16 * 2048L); number(it, 28, 48)
    }
    /** Metadata prefix through sector 256. PVD/terminator are written by ISO9660. */
    fun volumePrefix(totalBlocks: Long): ByteArray {
        val partitionBlocks = totalBlocks - 1 - partitionStart
        require(partitionBlocks > 0)
        val prefix = ByteArray(257 * 2048)
        fun sector(lba: Int, value: ByteArray) { value.copyInto(prefix, lba * 2048) }
        for ((i, id) in listOf("BEA01", "NSR02", "TEA01").withIndex()) sector(18 + i, ByteArray(2048).also { ascii(it, 1, id); it[6] = 1 })
        for (base in listOf(32, 48)) {
            sector(base, descriptor(1, base.toLong()) {
                number(it, 16, 1); dstring(it, 24, 32, volumeLabel)
                for (p in listOf(56, 58, 60, 62)) number(it, p, if (p < 60) 1 else 2, 2)
                number(it, 64, 1); number(it, 68, 1); dstring(it, 72, 128, "20261129NCAA_NEXT")
                charset(it, 200); charset(it, 264); entity(it, 344, authorName); timestamp(it, 376); entity(it, 388, authorName)
            })
            sector(base + 1, descriptor(4, base + 1L) {
                number(it, 16, 2); entity(it, 20, "*UDF LV Info"); number(it, 44, 0x102, 2)
                charset(it, 52); dstring(it, 116, 128, volumeLabel)
                for (p in listOf(244, 280, 316)) dstring(it, p, 36, "")
                entity(it, 352, authorName)
            })
            sector(base + 2, descriptor(5, base + 2L) {
                number(it, 16, 3); number(it, 20, 1, 2); entity(it, 24, "+NSR02")
                number(it, 184, 1); number(it, 188, partitionStart); number(it, 192, partitionBlocks); entity(it, 196, authorName)
            })
            sector(base + 3, descriptor(6, base + 3L, 446) {
                number(it, 16, 4); charset(it, 20); dstring(it, 84, 128, volumeLabel); number(it, 212, 2048)
                entity(it, 216, "*OSTA UDF Compliant", true); longAd(it, 248, 4096, 0)
                number(it, 264, 6); number(it, 268, 1); entity(it, 272, authorName)
                number(it, 432, 4096); number(it, 436, 64); it[440] = 1; it[441] = 6; number(it, 442, 1, 2)
            })
            sector(base + 4, descriptor(7, base + 4L, 24) { number(it, 16, 5) })
            sector(base + 5, descriptor(8, base + 5L))
        }
        sector(64, descriptor(9, 64, 136) {
            timestamp(it, 16); number(it, 28, 1); number(it, 40, nodes.size + 16L, 8)
            number(it, 72, 1); number(it, 76, 48); number(it, 84, partitionBlocks)
            entity(it, 88, authorName); number(it, 120, (nodes.size - dirs.size).toLong()); number(it, 124, dirs.size.toLong())
            for (p in listOf(128, 130, 132)) number(it, p, 0x102, 2)
        })
        sector(65, descriptor(8, 65)); sector(256, anchor(256))
        return prefix
    }
    fun trailer(totalBlocks: Long) = anchor(totalBlocks - 1)
    /** Partition metadata only; file bytes remain in the ISO9660 stream exactly once. */
    fun partitionMetadata(locations: Map<String, Long>): ByteArray {
        nodes.filter { !it.directory }.forEach { it.data = locations.getValue(it.path) - partitionStart }
        val metadata = ByteArray(((dataStart - partitionStart) * 2048).toInt())
        fun sector(relative: Long, bytes: ByteArray) { bytes.copyInto(metadata, (relative * 2048).toInt()) }
        sector(0, descriptor(256, 0) {
            timestamp(it, 16); number(it, 28, 3, 2); number(it, 30, 3, 2); number(it, 32, 1); number(it, 36, 1)
            charset(it, 48); dstring(it, 112, 128, volumeLabel); charset(it, 240)
            dstring(it, 304, 32, "PLAYSTATION2 DVD-ROM FILE SET"); longAd(it, 400, 2048, dirs.first().icb)
            entity(it, 416, "*OSTA UDF Compliant", true)
        })
        sector(1, descriptor(8, 1))
        nodes.forEachIndexed { index, n ->
            val extents = allocation(n.size, n.data)
            sector(n.icb, descriptor(261, n.icb, 176 + extents.size * 8) {
                number(it, 20, 4, 2); number(it, 24, 1, 2); it[27] = if (n.directory) 4 else 5
                number(it, 28, byPath.getValue(parent(n.path)).icb); number(it, 34, 0x630, 2)
                number(it, 36, 0xFFFFFFFFL); number(it, 40, 0xFFFFFFFFL); number(it, 44, 0x14A5)
                number(it, 48, if (n.directory) children(n).count { c -> c.directory } + 1L else 1, 2)
                number(it, 56, n.size, 8); number(it, 64, blocks(n.size), 8)
                for (p in listOf(72, 84, 96)) timestamp(it, p)
                number(it, 108, 1); entity(it, 128, authorName); number(it, 160, if (index == 0) 0 else index + 15L, 8)
                number(it, 172, extents.size * 8L)
                extents.forEachIndexed { i, (size, position) -> number(it, 176 + i * 8, size); number(it, 180 + i * 8, position) }
            })
        }
        dirs.forEach { d ->
            val data = ByteArray((blocks(d.size) * 2048).toInt()); var offset = 0
            fun fid(n: Node, parent: Boolean) {
                val name = if (parent) byteArrayOf() else byteArrayOf(8) + n.path.substringAfterLast('/').toByteArray(Charsets.US_ASCII)
                val row = ByteArray(align4(38 + name.size))
                number(row, 16, 1, 2); row[18] = ((if (n.directory) 2 else 0) or if (parent) 8 else 0).toByte()
                row[19] = name.size.toByte(); longAd(row, 20, 2048, n.icb); name.copyInto(row, 38)
                tag(row, 257, d.data + offset / 2048, row.size); row.copyInto(data, offset); offset += row.size
            }
            fid(byPath.getValue(parent(d.path)), true); children(d).forEach { fid(it, false) }
            check(offset.toLong() == d.size); sector(d.data, data)
        }
        return metadata
    }
    private fun allocation(size: Long, start: Long): List<Pair<Long, Long>> {
        var remaining = size; var position = start; val result = mutableListOf<Pair<Long, Long>>()
        while (remaining > 0) {
            val count = minOf(remaining, 0x3FFFF800L); result += count to position
            remaining -= count; position += blocks(count)
        }
        return result
    }
}
