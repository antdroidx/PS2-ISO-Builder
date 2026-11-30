// SPDX-License-Identifier: GPL-3.0-or-later
package com.armsx2.next

import org.ncaanext.isobuilder.IsoProject
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/** Reads declarative manifests or the legacy mod/ installer layout. Never executes scripts. */
object NextInstaller {
    const val DOWNLOAD_URL = "https://github.com/ncaanext/ncaa-next-27/releases"
    data class Review(val title: String, val changes: List<String>, val token: String, val manifest: Boolean) {
        val text: String get() = title + "\n" + (if (manifest) "install.txt patch manifest" else "Legacy mod/ installer") +
            "\n${changes.size} changes\n\n" + changes.joinToString("\n") +
            "\n\nCreates a new ISO. Source files are retained. Declared SHA-256 checks are enforced when building."
    }
    fun review(original: File, installer: File, progress: (NextIsoBuilder.Progress) -> Unit = {}, cancelled: () -> Boolean = { false }): Review =
        withPlan(original, installer, progress, cancelled) { _, review -> review }

    fun build(original: File, installer: File, output: File, progress: (NextIsoBuilder.Progress) -> Unit, cancelled: () -> Boolean, approvedToken: String? = null): File =
        withPlan(original, installer, progress, cancelled) { project, review ->
            require(approvedToken == null || approvedToken == review.token) { "Patch or source changed since review. Review the selected files again." }
            project.rebuild(output, "NCAA_NEXT", progress, cancelled)
        }

    private fun <T> withPlan(original: File, installer: File, progress: (NextIsoBuilder.Progress) -> Unit, cancelled: () -> Boolean, work: (IsoProject, Review) -> T): T {
        require(installer.isFile && installer.canRead()) { "Choose a patch or installer ZIP." }
        val length = installer.length(); val modified = installer.lastModified()
        val sourceLength = original.length(); val sourceModified = original.lastModified()
        val project = IsoProject.open(original); val before = project.items().associateBy { it.path }
        progress(NextIsoBuilder.Progress("Reading patch plan"))
        return ZipFile(installer).use { zip ->
            val entries = zip.entries().asSequence().take(20_001).toList()
            require(entries.size <= 20_000) { "Installer has too many entries." }
            entries.forEach { entry -> PatchManifest.archivePath(entry.name.removeSuffix("/")) }
            require(entries.map { it.name.uppercase(Locale.ROOT) }.distinct().size == entries.size) { "Duplicate installer paths." }
            val manifests = entries.filter { !it.isDirectory && it.name.substringAfterLast('/').equals("install.txt", true) }
            require(manifests.size <= 1) { "Patch ZIP must contain only one install.txt manifest." }
            val manifest = manifests.singleOrNull()?.let { entry ->
                require(entry.size in 0..1024 * 1024) { "install.txt exceeds 1 MiB." }
                PatchManifest.read(zip.getInputStream(entry).use { NextIsoFiles.readLimited(it, 1024 * 1024) })
            }
            if (manifest != null) {
                project.verifySourceHashes(manifest.sourceHashes, progress, cancelled)
                val prefix = manifests.single().name.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
                val archive = entries.associateBy { it.name }
                manifest.operations.forEach { operation ->
                    NextIso9660.cancel(cancelled)
                    val existing = before[operation.target]
                    when (operation.kind) {
                        "replace" -> require(existing != null && !existing.directory) { "Replacement target is missing or a folder: ${operation.target}" }
                        "add" -> require(existing == null) { "Addition already exists: ${operation.target}" }
                        "remove" -> require(existing != null && existing.directory == operation.directory) { "Removal target missing or wrong type (folders need trailing '/'): ${operation.target}" }
                    }
                    if (operation.kind == "remove") project.remove(listOf(operation.target))
                    else {
                        val payload = requireNotNull(operation.payload)
                        val entry = archive[prefix + payload] ?: error("Missing ZIP payload: $payload")
                        require(!entry.isDirectory && entry.size in 0..0xFFFFFFFFL) { "Invalid ZIP payload: $payload" }
                        project.addContent(operation.target, entry.size, manifest.payloadHashes[payload]) { zip.getInputStream(entry) }
                    }
                }
            } else {
                require(project.contains("SLUS_212.14") && project.contains("SYSTEM.CNF")) { "Select an NCAA Football 06 USA ISO." }
                applyLegacy(zip, entries, project, cancelled)
            }
            project.validateBoot()
            val after = project.items().associateBy { it.path }
            val changes = mutableListOf<String>()
            before.values.filter { it.path !in after }.forEach { changes += "REMOVE ${it.path}${if (it.directory) "/" else ""}" }
            after.values.forEach { item ->
                if (item.path !in before) changes += "ADD ${item.path}${if (item.directory) "/" else " (${item.size} bytes)"}"
                else if (item.input != null) changes += "REPLACE ${item.path} (${before.getValue(item.path).size} -> ${item.size} bytes)"
            }
            NextIso9660.cancel(cancelled)
            require(installer.length() == length && installer.lastModified() == modified && original.length() == sourceLength && original.lastModified() == sourceModified) { "Patch or source changed during planning." }
            val title = manifest?.let { it.name + if (it.version.isEmpty()) "" else " ${it.version}" } ?: "NCAA NEXT installer"
            val identity = listOf(original.canonicalPath, sourceLength, sourceModified, installer.canonicalPath, length, modified, title,
                manifest.toString(), changes.joinToString("\n"), entries.joinToString("\n") { "${it.name}:${it.size}:${it.crc}" }).joinToString("\n")
            val token = NextIso9660.hex(MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8)))
            work(project, Review(title, changes, token, manifest != null))
        }
    }
    private fun applyLegacy(zip: ZipFile, entries: List<ZipEntry>, project: IsoProject, cancelled: () -> Boolean) {
        val roots = entries.filter { !it.isDirectory && it.name.substringAfterLast('/').equals("SLUS_212.14", true) && it.name.substringBeforeLast('/').substringAfterLast('/').equals("mod", true) }
        require(roots.size == 1) { "Expected one mod/SLUS_212.14 payload. For other installer layouts, prepare the game folder and use Create from folder." }
        val prefix = roots.single().name.substringBeforeLast('/') + "/"
        val script = entries.singleOrNull { it.name.equals(prefix + "install.bat", true) }
            ?: error("This installer has no mod/install.bat cleanup declaration. Use a prepared game folder for this layout.")
        require(script.size in 0..65536) { "Installer cleanup declaration is too large." }
        val cleanup = zip.getInputStream(script).use { NextIsoFiles.readLimited(it, 65536).also { bytes -> require(bytes.size.toLong() == script.size) { "Cleanup declaration size mismatch." } }.toString(Charsets.ISO_8859_1) }
        val payload = entries.filter { !it.isDirectory && it.name.startsWith(prefix, true) && it != script }
        require(payload.isNotEmpty() && payload.size <= 10_000)
        payload.forEach { entry ->
            NextIso9660.cancel(cancelled)
            val path = IsoProject.canonicalPath(entry.name.substring(prefix.length))
            require(!path.endsWith(".BAT") && !path.endsWith(".EXE") && !path.endsWith(".PS1")) { "Unexpected executable helper inside mod payload: $path. Use a prepared game folder." }
            project.addContent(path, entry.size) { zip.getInputStream(entry) }
        }
        // Apply deletions after overlays, matching the official installer ordering.
        cleanup.lineSequence().map { it.trim().removePrefix("@").trim() }.forEach { line ->
            val command = line.substringBefore(' ').lowercase(Locale.ROOT)
            if (command in setOf("del", "erase", "rmdir", "rd")) {
                val tokens = line.split(Regex("\\s+")).drop(1).filterNot { it.startsWith('/') }
                require(tokens.size == 1) { "Unsupported cleanup instruction: $line. Use a prepared game folder." }
                val path = tokens.single().trim('"').replace('\\', '/').uppercase(Locale.ROOT)
                require(path.split('/').all { it.matches(Regex("[A-Z0-9_*?][A-Z0-9_.*?]{0,30}")) && it !in setOf(".", "..") } && path.split('/').size <= 9) { "Unsafe cleanup path." }
                if (command in setOf("rd", "rmdir")) {
                    require('*' !in path && '?' !in path); project.remove(listOf(path))
                } else {
                    require('*' !in path.substringBeforeLast('/', "") && '?' !in path.substringBeforeLast('/', "")) { "Unsupported cleanup folder wildcard." }
                    val pattern = Regex("^" + path.map { when (it) { '*' -> "[^/]*"; '?' -> "[^/]"; else -> Regex.escape(it.toString()) } }.joinToString("") + "$")
                    project.remove(project.items().filter { !it.directory && pattern.matches(it.path) }.map { it.path })
                }
            }
            require(!Regex("(?i)\\b(if|for|call|cmd|powershell)\\b.*\\b(del|erase|rmdir|rd)\\b").containsMatchIn(line)) { "Conditional cleanup needs a prepared game folder." }
        }

    }
}
