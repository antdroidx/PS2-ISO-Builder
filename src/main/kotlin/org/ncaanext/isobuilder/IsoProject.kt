// SPDX-License-Identifier: GPL-3.0-or-later
package org.ncaanext.isobuilder

import com.armsx2.next.NextIso9660
import com.armsx2.next.NextIsoFiles
import com.armsx2.next.NextUdfBridge
import java.io.*
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Locale
import java.util.Properties
import java.util.UUID

/** Edits are a small in-memory plan. Original ISO and replacement files stay in place. */
class IsoProject private constructor(val original: File, private val image: NextIso9660.Image?) {
    data class Item(val path: String, val size: Long, val originalEntry: NextIso9660.Entry? = null,
                    val replacement: File? = null, val input: (() -> InputStream)? = null, val expectedHash: String? = null, val change: String = "Original", val directory: Boolean = false)
    private val entries = sortedMapOf<String, Item>()
    val fromFolder = image == null
    var label = image?.label.orEmpty().takeIf { it.matches(Regex("[A-Z0-9_]{1,30}")) } ?: "PS2_EDITED"
    private val originalSize = original.length()
    private val originalModified = original.lastModified()
    var dirty = false; private set
    init {
        image?.directories?.forEach { entries[it] = Item(it, 0, directory = true) }
        image?.files?.forEach { (path, entry) -> entries[path] = Item(path, entry.size, originalEntry = entry) }
    }
    fun items() = entries.values.toList()
    fun contains(path: String) = canonicalPath(path) in entries
    fun add(file: File, path: String, replace: Boolean = false) {
        val name = canonicalPath(path)
        require(file.isFile && file.canRead()) { "Choose a readable replacement file." }
        require(file.length() <= 0xFFFFFFFFL) { "Individual files over 4 GiB are not supported." }
        val old = entries[name]
        require(old == null || (replace && !old.directory)) { "Path already exists: $name" }
        val parents = ancestors(name)
        require(parents.none { entries[it]?.directory == false }) { "A file occupies a parent folder." }
        parents.forEach { entries.putIfAbsent(it, Item(it, 0, directory = true, change = "Added")) }
        entries[name] = Item(name, file.length(), replacement = file.canonicalFile, change = if (old == null) "Added" else "Replaced")
        dirty = true
    }
    fun addFolder(folder: File, destination: String) {
        require(folder.isDirectory && !Files.isSymbolicLink(folder.toPath())) { "Choose a real folder." }
        val prefix = canonicalPath(destination)
        val tree = folder.walkTopDown().onEnter { require(!Files.isSymbolicLink(it.toPath())) { "Symlinks are not supported." }; true }.take(11_025).toList()
        require(tree.size <= 11_024) { "Folder exceeds supported entry count." }
        val plan = tree.map { it to canonicalPath(prefix + if (it == folder) "" else "/" + it.relativeTo(folder).invariantSeparatorsPath) }
        require(plan.map { it.second }.distinct().size == plan.size) { "Names collide after ISO uppercase normalization." }
        plan.forEach { (file, path) ->
            require(!Files.isSymbolicLink(file.toPath()) && path !in entries && (file.isDirectory || file.isFile)) { "Unsupported or existing folder path: $path" }
            require(file.isDirectory || file.length() <= 0xFFFFFFFFL)
        }
        require((ancestors(prefix) + prefix).none { entries[it]?.directory == false })
        ancestors(prefix).forEach { entries.putIfAbsent(it, Item(it, 0, directory = true, change = "Added")) }
        plan.forEach { (file, path) -> entries[path] = if (file.isDirectory) Item(path, 0, directory = true, change = "Added") else Item(path, file.length(), replacement = file.canonicalFile, change = "Added") }
        dirty = true
    }
    fun remove(paths: List<String>): Int {
        val names = paths.map(::canonicalPath)
        val remove = entries.keys.filter { path -> names.any { path == it || path.startsWith("$it/") } }
        remove.forEach(entries::remove); if (remove.isNotEmpty()) dirty = true
        return remove.size
    }
    fun renamed(from: String, to: String) {
        val old = canonicalPath(from); val target = canonicalPath(to)
        require(old in entries && target != old && !target.startsWith("$old/")) { "Choose a different destination." }
        val moving = entries.values.filter { it.path == old || it.path.startsWith("$old/") }
        val changed = moving.map { it.copy(path = target + it.path.removePrefix(old), change = "Renamed") }
        require(changed.none { it.path in entries } && ancestors(target).none { entries[it]?.directory == false }) { "Destination already exists or crosses a file." }
        moving.forEach { entries.remove(it.path) }
        ancestors(target).forEach { entries.putIfAbsent(it, Item(it, 0, directory = true, change = "Added")) }
        changed.forEach { entries[it.path] = it }; dirty = true
    }
    private fun unchanged() { if (fromFolder) return; require(original.length() == originalSize && original.lastModified() == originalModified) { "Source ISO changed since opening. Reopen it before continuing." } }
    private fun open(item: Item, source: java.nio.channels.FileChannel?): InputStream = item.input?.invoke() ?: item.replacement?.let {
        require(it.isFile && it.length() == item.size) { "Replacement changed or disappeared: ${item.path}" }; it.inputStream()
    } ?: NextIso9660.stream(requireNotNull(source), item.originalEntry ?: error("Not a file"))
    fun extract(paths: List<String>, output: File, progress: (com.armsx2.next.NextIsoBuilder.Progress) -> Unit, cancelled: () -> Boolean): File {
        unchanged(); require(output.isDirectory)
        val selected = entries.values.filter { row -> !row.directory && paths.any { row.path == it || row.path.startsWith("$it/") } }
        require(selected.isNotEmpty()) { "Select files or a nonempty folder to extract." }
        val root = File(output, "PS2-ISO-Extract-${UUID.randomUUID()}"); check(root.mkdir())
        val total = selected.sumOf { it.size }; var done = 0L
        withSource { source -> selected.forEach { item ->
            NextIso9660.cancel(cancelled); val target = NextIsoFiles.safe(root, item.path); check(target.parentFile.mkdirs() || target.parentFile.isDirectory)
            open(item, source).use { input -> target.outputStream().use { out ->
                val buffer = ByteArray(1024 * 1024); var copied = 0L
                while (true) { NextIso9660.cancel(cancelled); val n = input.read(buffer); if (n < 0) break
                    copied += n; require(copied <= item.size); out.write(buffer, 0, n); done += n
                    progress(com.armsx2.next.NextIsoBuilder.Progress("Extracting", done, total, item.path)) }
                require(copied == item.size)
            } }
        } }
        return root
    }
    fun rebuild(output: File, volumeLabel: String, progress: (com.armsx2.next.NextIsoBuilder.Progress) -> Unit, cancelled: () -> Boolean): File {
        unchanged(); val rows = items(); val files = rows.filter { !it.directory }; val dirs = rows.filter { it.directory }.map { it.path }.toSet()
        require(files.isNotEmpty() && files.size <= 10_000 && dirs.size <= 1023)
        require(output.isDirectory && !Files.isSymbolicLink(output.toPath())) { "Choose an existing output folder." }
        require(!fromFolder || !output.canonicalFile.toPath().startsWith(original.toPath())) { "Choose an output folder outside the prepared game folder." }
        require(pending(output).isEmpty()) { "Recover the interrupted editor build first." }
        val total = files.sumOf { it.size }; require(output.usableSpace >= total + 16 * 1024 * 1024 + NextIsoFiles.SPACE_MARGIN) { "Not enough free space for a separate ISO and safety margin." }
        return withSource { source ->
            validateBoot()
            val hashes = linkedMapOf<String, String>(); var done = 0L
            files.forEach { item ->
                hashes[item.path] = digest(open(item, source), item.size, cancelled) { n ->
                    progress(com.armsx2.next.NextIsoBuilder.Progress("Hashing source files", done + n, total, item.path))
                }
                require(item.expectedHash == null || hashes[item.path] == item.expectedHash) { "Patch payload SHA-256 mismatch: ${item.path}" }
                done += item.size
            }
            unchanged()
            val job = File(output, "PS2-ISO-build-${UUID.randomUUID()}"); check(job.mkdir()); File(job, "owner").writeText(OWNER)
            state(job, "writing"); val partial = File(job, "PS2-Edited.iso.partial")
            try {
                // Preserve original file order where possible. Added files go last; fixed LBAs are not preserved.
                val content = files.sortedWith(compareBy<Item> { it.originalEntry?.offset ?: image?.files?.get(it.path)?.offset ?: Long.MAX_VALUE }.thenBy { it.path }).map { item ->
                    NextIso9660.Content(item.path, item.size, hashes.getValue(item.path)) { open(item, source) }
                }
                val length = FileOutputStream(partial).use { out -> NextIso9660.write(source?.let { NextIso9660.read(it, 0, 32768) } ?: ByteArray(32768), content, out,
                    { a, b, detail -> progress(com.armsx2.next.NextIsoBuilder.Progress("Writing ISO", a, b, detail)) }, cancelled, volumeLabel, dirs, "PS2 ISO BUILDER") }
                require(partial.length() == length); state(job, "verifying")
                FileInputStream(partial).use { built ->
                    val actual = NextIso9660.inspect(built.channel, cancelled); require(NextUdfBridge.matchesIso(built.channel)) { "UDF and ISO9660 disagree." }
                    require(actual.files.keys == files.map { it.path }.toSet() && actual.directories == dirs)
                    done = 0
                    files.forEach { item ->
                        val entry = actual.files.getValue(item.path); require(entry.size == item.size)
                        require(digest(NextIso9660.stream(built.channel, entry), item.size, cancelled) { n -> progress(com.armsx2.next.NextIsoBuilder.Progress("Verifying output", done + n, total, item.path)) } == hashes[item.path])
                        done += item.size
                    }
                }
                unchanged(); NextIso9660.cancel(cancelled)
                val complete = File(job, "PS2-Edited.iso"); Files.move(partial.toPath(), complete.toPath()); state(job, "complete"); dirty = false; return@withSource complete
            } catch (e: Exception) { Files.deleteIfExists(partial.toPath()); state(job, "discarded"); throw e }
        }
    }
    fun validateBoot() = withSource { source ->
        val cnf = entries.values.singleOrNull { !it.directory && it.path == "SYSTEM.CNF" } ?: error("SYSTEM.CNF is required at the root.")
        require(cnf.size <= 64 * 1024) { "SYSTEM.CNF is too large." }
        val boot = open(cnf, source).use { NextIsoFiles.readLimited(it, 64 * 1024).also { bytes -> require(bytes.size.toLong() == cnf.size) { "SYSTEM.CNF size changed." } }.toString(Charsets.US_ASCII) }
        val elf = Regex("(?im)^\\s*BOOT2\\s*=\\s*cdrom0?:[\\\\/]([^\\r\\n]+)").find(boot)?.groupValues?.get(1)?.trim()?.removeSuffix(";1")?.replace('\\', '/')
            ?: error("SYSTEM.CNF needs a PS2 BOOT2 entry (PS1/CD images are not supported).")
        require(entries.values.any { !it.directory && it.path == canonicalPath(elf) }) { "The BOOT2 executable is missing: $elf" }
    }
    fun verifySourceHashes(expected: Map<String, String>, progress: (com.armsx2.next.NextIsoBuilder.Progress) -> Unit, cancelled: () -> Boolean) = withSource { source ->
        unchanged()
        expected.forEach { (path, hash) ->
            val item = entries[canonicalPath(path)] ?: error("Required base file missing: $path")
            require(!item.directory)
            require(digest(open(item, source), item.size, cancelled) { done -> progress(com.armsx2.next.NextIsoBuilder.Progress("Checking base game", done, item.size, path)) } == hash) { "Base game SHA-256 mismatch: $path" }
        }
        unchanged()
    }
    private fun <T> withSource(work: (java.nio.channels.FileChannel?) -> T): T =
        if (fromFolder) work(null) else FileInputStream(original).use { work(it.channel) }
    /** ZIP-backed input stays open for the complete build; no large staging copy. */
    fun addContent(path: String, size: Long, expectedHash: String? = null, input: () -> InputStream) {
        val name = canonicalPath(path)
        require(size in 0..0xFFFFFFFFL && entries[name]?.directory != true)
        require(ancestors(name).none { entries[it]?.directory == false })
        ancestors(name).forEach { entries.putIfAbsent(it, Item(it, 0, directory = true)) }
        entries[name] = Item(name, size, input = input, expectedHash = expectedHash, change = "Installer"); dirty = true
    }
    companion object {
        private const val OWNER = "PS2 ISO Builder editor v1\n"
        fun open(file: File): IsoProject {
            require(file.isFile && file.canRead()) { "Select a readable ISO." }
            return FileInputStream(file).use { IsoProject(file.canonicalFile, NextIso9660.inspect(it.channel)) }
        }
        fun fromFolder(folder: File): IsoProject {
            require(folder.isDirectory && folder.canRead() && !Files.isSymbolicLink(folder.toPath())) { "Select a readable prepared game folder." }
            val project = IsoProject(folder.canonicalFile, null)
            val tree = folder.walkTopDown().onEnter { require(!Files.isSymbolicLink(it.toPath())) { "Symlinks are not supported." }; true }.drop(1).take(11_025).toList()
            require(tree.size <= 11_024) { "Folder exceeds supported entry count." }
            tree.forEach { file ->
                require(!Files.isSymbolicLink(file.toPath()) && (file.isFile || file.isDirectory) && file.canRead()) { "Unsupported or unreadable input: $file" }
                val path = canonicalPath(file.relativeTo(folder).invariantSeparatorsPath)
                require(path !in project.entries) { "Names collide after uppercase normalization: $path" }
                require(file.isDirectory || file.length() <= 0xFFFFFFFFL)
                project.entries[path] = Item(path, if (file.isDirectory) 0 else file.length(), replacement = if (file.isFile) file.canonicalFile else null, directory = file.isDirectory, change = "Folder source")
            }
            project.label = "PS2_DISC"; project.dirty = true
            return project
        }
        fun canonicalPath(value: String): String = value.replace('\\', '/').uppercase(Locale.ROOT).also {
            require(it.isNotEmpty() && it.split('/').size <= 9 && it.split('/').all { part -> part.matches(Regex("[A-Z0-9_][A-Z0-9_.]{0,30}")) && part !in listOf(".", "..") }) { "Use relative ISO paths, 1–31 ASCII letters/numbers/underscores/dots per component, at most 8 folders deep." }
        }
        private fun ancestors(path: String): List<String> { val result = mutableListOf<String>(); var p = path.substringBeforeLast('/', ""); while (p.isNotEmpty()) { result += p; p = p.substringBeforeLast('/', "") }; return result.reversed() }
        private fun digest(input: InputStream, size: Long, cancelled: () -> Boolean, progress: (Long) -> Unit): String = input.use {
            val hash = MessageDigest.getInstance("SHA-256"); val buffer = ByteArray(1024 * 1024); var done = 0L
            while (true) { NextIso9660.cancel(cancelled); val n = it.read(buffer); if (n < 0) break; done += n; require(done <= size); hash.update(buffer, 0, n); progress(done) }
            require(done == size); NextIso9660.hex(hash.digest())
        }
        private fun state(job: File, phase: String) { FileOutputStream(NextIsoFiles.safe(job, "state.properties")).use { out -> Properties().apply { setProperty("phase", phase) }.store(out, null); out.fd.sync() } }
        fun pending(root: File) = root.listFiles().orEmpty().filter { job ->
            job.name.matches(Regex("PS2-ISO-build-[0-9a-f-]{36}")) && job.isDirectory && !Files.isSymbolicLink(job.toPath()) &&
                runCatching { NextIsoFiles.safe(job, "owner").readText() == OWNER && !NextIsoFiles.safe(job, "PS2-Edited.iso").exists() &&
                    (!NextIsoFiles.safe(job, "state.properties").isFile || Properties().apply { NextIsoFiles.safe(job, "state.properties").inputStream().use(::load) }.getProperty("phase") !in setOf("complete", "discarded")) }.getOrDefault(false)
        }
        fun recover(root: File) { pending(root).forEach { job -> Files.deleteIfExists(NextIsoFiles.safe(job, "PS2-Edited.iso.partial").toPath()); state(job, "discarded") } }
    }
}
