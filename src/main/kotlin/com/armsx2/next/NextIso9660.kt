// SPDX-License-Identifier: GPL-3.0-or-later
package com.armsx2.next

import java.io.*
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest

/** Bounded primary ISO9660 reader and deterministic writer. No native core changes. */
object NextIso9660 {
    const val BLOCK = 2048
    data class Entry(val path: String, val offset: Long, val size: Long)
    data class Image(val files: Map<String, Entry>, val volumeBytes: Long, val directories: Set<String>, val label: String)
    data class Content(val path: String, val size: Long, val sha256: String, val open: () -> InputStream)
    private fun u(data: ByteArray, at: Int, n: Int, big: Boolean = false): Long =
        (0 until n).fold(0L) { value, i -> value or ((data[at + i].toLong() and 255) shl (8 * if (big) n - i - 1 else i)) }
    private fun both(data: ByteArray, at: Int, n: Int): Long = u(data, at, n).also {
        require(it == u(data, at + n, n, true)) { "ISO endian fields disagree." }
    }
    fun read(channel: FileChannel, offset: Long, size: Int): ByteArray {
        require(offset >= 0 && size >= 0 && offset <= channel.size() - size) { "ISO extent exceeds the image." }
        val data = ByteBuffer.allocate(size)
        while (data.hasRemaining()) check(channel.read(data, offset + data.position()) > 0) { "Truncated ISO." }
        return data.array()
    }
    /** Match pinned RC4 InputIsoFile::tryIsoType, including its historical root-length heuristic. */
    fun rc4DetectsDvd(channel: FileChannel): Boolean = u(read(channel, 16L * BLOCK, BLOCK), 166, 2) != BLOCK.toLong()
    fun validateAuthoredBootMedia(channel: FileChannel) {
        val pvd = read(channel, 16L * BLOCK, BLOCK)
        val authored = pvd.copyOfRange(574, 702).toString(Charsets.US_ASCII).trim() == "NCAA NEXT ANDROID"
        require(!authored || (rc4DetectsDvd(channel) && NextUdfBridge.matchesIso(channel))) {
            "This created ISO has incomplete DVD filesystem metadata. Rebuild it with the updated ISO creator. Updating the app does not repair the existing ISO."
        }
    }
    fun stream(channel: FileChannel, entry: Entry): InputStream = object : InputStream() {
        var position = 0L
        override fun read(): Int { val data = ByteArray(1); return if (read(data, 0, 1) < 0) -1 else data[0].toInt() and 255 }
        override fun read(data: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (position >= entry.size) return -1
            val n = channel.read(ByteBuffer.wrap(data, offset, minOf(length.toLong(), entry.size - position).toInt()), entry.offset + position)
            if (n <= 0) throw EOFException("Truncated ISO file: ${entry.path}")
            position += n; return n
        }
    }
    fun inspect(channel: FileChannel, cancelled: () -> Boolean = { false }): Image {
        require(channel.size() >= 18L * BLOCK && channel.size() % BLOCK == 0L) { "Choose a seekable 2048-byte-sector .iso image." }
        var primary: ByteArray? = null
        var terminated = false
        for (sector in 16..79) {
            cancel(cancelled)
            val descriptor = read(channel, sector.toLong() * BLOCK, BLOCK)
            require(descriptor.copyOfRange(1, 7).contentEquals("CD001\u0001".toByteArray())) { "Unsupported disc image format." }
            if (descriptor[0].toInt() == 1) { require(primary == null); primary = descriptor }
            if (descriptor[0].toInt() and 255 == 255) { terminated = true; break }
        }
        val pvd = primary ?: error("ISO primary volume descriptor missing.")
        require(terminated && both(pvd, 128, 2) == BLOCK.toLong() && both(pvd, 120, 2) == 1L && both(pvd, 124, 2) == 1L) { "Unsupported ISO volume layout." }
        val volume = both(pvd, 80, 4) * BLOCK
        require(volume in (18L * BLOCK)..channel.size()) { "Invalid ISO volume length." }
        val files = linkedMapOf<String, Entry>()
        val directories = linkedSetOf<String>()
        val visited = HashSet<Long>()
        val names = HashSet<String>()
        fun directory(record: ByteArray, prefix: String, depth: Int) {
            if (prefix.isNotEmpty()) directories += prefix.removeSuffix("/")
            cancel(cancelled)
            val offset = both(record, 2, 4) * BLOCK
            val size = both(record, 10, 4)
            require(depth <= 8 && visited.add(offset) && visited.size <= 1024 && size in 1..(16L * 1024 * 1024) && offset <= volume - size)
            val bytes = read(channel, offset, size.toInt())
            var i = 0
            while (i < bytes.size) {
                cancel(cancelled)
                val n = bytes[i].toInt() and 255
                if (n == 0) { i = (i / BLOCK + 1) * BLOCK; continue }
                require(n >= 34 && i + n <= bytes.size && i % BLOCK + n <= BLOCK) { "Invalid ISO directory record." }
                val row = bytes.copyOfRange(i, i + n); i += n
                val nameLength = row[32].toInt() and 255
                require(33 + nameLength <= row.size && row[1] == 0.toByte() && row[26] == 0.toByte() && row[27] == 0.toByte() && both(row, 28, 2) == 1L) { "Unsupported ISO file layout." }
                val raw = row.copyOfRange(33, 33 + nameLength)
                if (raw.contentEquals(byteArrayOf(0)) || raw.contentEquals(byteArrayOf(1))) continue
                require(raw.all { it.toInt() in 32..126 })
                val name = raw.toString(Charsets.US_ASCII).removeSuffix(";1")
                require(name.matches(Regex("[A-Z0-9_][A-Z0-9_.]{0,30}")) && name !in listOf(".", "..")) { "Unsupported ISO filename." }
                val path = prefix + name
                require(names.add(path) && files.size < 10_000 && row[25].toInt() and 0xFC == 0) { "Duplicate, multi-extent or unsupported ISO record." }
                val start = both(row, 2, 4) * BLOCK; val count = both(row, 10, 4)
                require(start <= volume - count) { "ISO file extent exceeds the volume." }
                if (row[25].toInt() and 2 != 0) directory(row, "$path/", depth + 1)
                else files[path] = Entry(path, start, count)
            }
        }
        directory(pvd.copyOfRange(156, 190), "", 0)
        return Image(files, volume, directories, pvd.copyOfRange(40, 72).toString(Charsets.US_ASCII).trim())
    }

    private fun put(data: ByteArray, at: Int, value: Long, n: Int, big: Boolean = false) {
        for (i in 0 until n) data[at + i] = (value ushr (8 * if (big) n - i - 1 else i)).toByte()
    }
    private fun putBoth(data: ByteArray, at: Int, value: Long, n: Int) { put(data, at, value, n); put(data, at + n, value, n, true) }
    private fun blocks(size: Long) = (size + BLOCK - 1) / BLOCK
    private fun record(name: ByteArray, lba: Long, size: Long, directory: Boolean): ByteArray =
        ByteArray(33 + name.size + if (name.size % 2 == 0) 1 else 0).also {
            it[0] = it.size.toByte(); putBoth(it, 2, lba, 4); putBoth(it, 10, size, 4)
            byteArrayOf(126, 11, 28, 0, 0, 0, 0).copyInto(it, 18)
            it[25] = if (directory) 2 else 0; putBoth(it, 28, 1, 2)
            it[32] = name.size.toByte(); name.copyInto(it, 33)
        }
    private class Dir(val path: String) { var lba = 0L; var size = 0; var id = 0 }
    /** Writes sequentially, hashing source content while copying. Caller owns output reservation. */
    fun write(systemArea: ByteArray, contents: List<Content>, output: FileOutputStream,
              progress: (Long, Long, String) -> Unit, cancelled: () -> Boolean,
              volumeLabel: String = "NCAA_NEXT_27", extraDirectories: Set<String> = emptySet(),
              authorName: String = "NCAA NEXT ANDROID"): Long {
        require(systemArea.size == 16 * BLOCK && contents.isNotEmpty() && contents.size <= 10_000)
        require(contents.map { it.path }.distinct().size == contents.size)
        contents.forEach { require(it.size in 0..0xFFFFFFFFL && it.sha256.matches(Regex("[0-9a-f]{64}")) && it.path.split('/').all { part -> part.matches(Regex("[A-Z0-9_][A-Z0-9_.]{0,30}")) }) }
        val paths = sortedSetOf("")
        require(volumeLabel.matches(Regex("[A-Z0-9_]{1,30}"))) { "Use 1–30 letters, numbers or underscores for the volume label." }
        require(authorName.matches(Regex("[A-Z0-9_ ]{1,23}")))
        extraDirectories.forEach { path ->
            require(path.isNotEmpty() && path.split('/').all { it.matches(Regex("[A-Z0-9_][A-Z0-9_.]{0,30}")) })
            paths += path
            var ancestor = path.substringBeforeLast('/', "")
            while (ancestor.isNotEmpty()) { paths += ancestor; ancestor = ancestor.substringBeforeLast('/', "") }
        }
        contents.forEach { var parent = it.path.substringBeforeLast('/', ""); while (parent.isNotEmpty()) { paths += parent; parent = parent.substringBeforeLast('/', "") } }
        val dirs = paths.sortedWith(compareBy<String> { if (it.isEmpty()) 0 else it.count { c -> c == '/' } + 1 }.thenBy { it }).map { Dir(it) }
        require(dirs.size <= 1024)
        val byPath = dirs.associateBy { it.path }
        dirs.forEachIndexed { i, d -> d.id = i + 1 }
        fun parent(path: String) = path.substringBeforeLast('/', "")
        fun children(d: Dir) = dirs.filter { it.path.isNotEmpty() && parent(it.path) == d.path }
        fun files(d: Dir) = contents.filter { parent(it.path) == d.path }.sortedBy { it.path }
        fun packed(rows: List<ByteArray>, padEnd: Boolean = true): ByteArray {
            val result = ByteArrayOutputStream()
            rows.forEach { if (result.size() % BLOCK + it.size > BLOCK) result.write(ByteArray(BLOCK - result.size() % BLOCK)); result.write(it) }
            if (padEnd && result.size() % BLOCK != 0) result.write(ByteArray(BLOCK - result.size() % BLOCK))
            return result.toByteArray()
        }
        fun rows(d: Dir, locations: Map<String, Long>) = listOf(record(byteArrayOf(0), d.lba, d.size.toLong(), true), record(byteArrayOf(1), byPath.getValue(parent(d.path)).lba, byPath.getValue(parent(d.path)).size.toLong(), true)) +
            (children(d).map { record(it.path.substringAfterLast('/').toByteArray(), it.lba, it.size.toLong(), true) } +
                files(d).map { record((it.path.substringAfterLast('/') + ";1").toByteArray(), locations[it.path] ?: 0L, it.size, false) }).sortedBy { it.copyOfRange(33, it.size).toString(Charsets.US_ASCII) }
        val pathBytes = dirs.sumOf { 8 + (if (it.path.isEmpty()) 1 else it.path.substringAfterLast('/').length).let { n -> n + n % 2 } }
        val littleLba = 257L; val bigLba = littleLba + blocks(pathBytes.toLong())
        var lba = bigLba + blocks(pathBytes.toLong())
        // Record the logical directory length, as on the known-good DVD image.
        // Keep physical sector padding separate: RC4's InputIsoFile::tryIsoType
        // classifies a root data length with low word 2048 as CD media.
        dirs.forEach { it.size = packed(rows(it, emptyMap()), padEnd = false).size; it.lba = lba; lba += blocks(it.size.toLong()) }
        require(dirs.first().size and 0xFFFF != BLOCK) { "Directory layout would be misidentified as CD media." }
        val udf = NextUdfBridge(lba, dirs.map { it.path }, contents, volumeLabel, authorName)
        lba = udf.dataStart
        val locations = linkedMapOf<String, Long>()
        contents.forEach { locations[it.path] = lba; lba += blocks(it.size) }
        lba++ // Last-sector UDF anchor; data extents are shared by both filesystems.
        val totalBytes = lba * BLOCK
        val pvd = ByteArray(BLOCK)
        pvd[0] = 1; "CD001\u0001".toByteArray().copyInto(pvd, 1)
        fun text(at: Int, size: Int, value: String) { ByteArray(size) { 32 }.copyInto(pvd, at); value.toByteArray().copyInto(pvd, at) }
        text(8, 32, "PLAYSTATION"); text(40, 32, volumeLabel); putBoth(pvd, 80, lba, 4)
        putBoth(pvd, 120, 1, 2); putBoth(pvd, 124, 1, 2); putBoth(pvd, 128, BLOCK.toLong(), 2)
        putBoth(pvd, 132, pathBytes.toLong(), 4); put(pvd, 140, littleLba, 4); put(pvd, 148, bigLba, 4, true)
        record(byteArrayOf(0), dirs.first().lba, dirs.first().size.toLong(), true).copyInto(pvd, 156)
        for (at in listOf(190, 318, 446, 574)) text(at, 128, if (at == 574) authorName else "")
        for (at in listOf(702, 739, 776)) text(at, 37, "")
        for (at in listOf(813, 830, 847, 864)) "0000000000000000".toByteArray().copyInto(pvd, at)
        pvd[881] = 1
        val end = ByteArray(BLOCK); end[0] = 255.toByte(); "CD001\u0001".toByteArray().copyInto(end, 1)
        val prefix = udf.volumePrefix(lba)
        systemArea.copyInto(prefix); pvd.copyInto(prefix, 16 * BLOCK); end.copyInto(prefix, 17 * BLOCK)
        output.write(prefix)
        for (big in listOf(false, true)) {
            val table = ByteArray(blocks(pathBytes.toLong()).toInt() * BLOCK); var at = 0
            for (d in dirs) {
                val name = if (d.path.isEmpty()) byteArrayOf(0) else d.path.substringAfterLast('/').toByteArray()
                table[at] = name.size.toByte(); put(table, at + 2, d.lba, 4, big); put(table, at + 6, byPath.getValue(parent(d.path)).id.toLong(), 2, big)
                name.copyInto(table, at + 8); at += 8 + name.size + name.size % 2
            }
            output.write(table)
        }
        dirs.forEach { output.write(packed(rows(it, locations))) }
        output.write(udf.partitionMetadata(locations))
        val buffer = ByteArray(1024 * 1024); var done = 0L; val total = contents.sumOf { it.size }
        for (content in contents) {
            cancel(cancelled); val digest = MessageDigest.getInstance("SHA-256"); var size = 0L
            content.open().use { input -> while (true) {
                cancel(cancelled); val n = input.read(buffer); if (n < 0) break
                size += n; require(size <= content.size) { "Source grew: ${content.path}" }
                digest.update(buffer, 0, n); output.write(buffer, 0, n); done += n
                progress(done, total, content.path)
            } }
            require(size == content.size && hex(digest.digest()) == content.sha256) { "Source content differs from supported release: ${content.path}" }
            output.write(ByteArray((blocks(size) * BLOCK - size).toInt()))
        }
        output.write(udf.trailer(lba))
        output.flush(); output.fd.sync(); return totalBytes
    }
    fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }
    fun cancel(cancelled: () -> Boolean) { if (cancelled()) throw InterruptedIOException("Cancelled; original ISO unchanged.") }
}
