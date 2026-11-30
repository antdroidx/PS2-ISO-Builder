// SPDX-License-Identifier: GPL-3.0-or-later
package com.armsx2.next

import org.ncaanext.isobuilder.IsoProject
import java.io.File
import java.util.Locale
import java.util.zip.ZipFile

/** Version-neutral official installer layout. Reads data and cleanup declarations, never executes scripts. */
object NextInstaller {
    const val DOWNLOAD_URL = "https://github.com/ncaanext/ncaa-next-27/releases"
    fun build(original: File, installer: File, output: File, progress: (NextIsoBuilder.Progress) -> Unit, cancelled: () -> Boolean): File {
        require(installer.isFile && installer.canRead()) { "Choose an installer ZIP." }
        val length = installer.length(); val modified = installer.lastModified()
        val project = IsoProject.open(original)
        require(project.contains("SLUS_212.14") && project.contains("SYSTEM.CNF")) { "Select an NCAA Football 06 USA ISO." }
        progress(NextIsoBuilder.Progress("Reading installer layout"))
        return ZipFile(installer).use { zip ->
            val entries = zip.entries().asSequence().take(20_001).toList()
            require(entries.size <= 20_000) { "Installer has too many entries." }
            entries.forEach { entry -> require(!entry.name.startsWith('/') && entry.name.none { it in "\\:\u0000\r\n\t" } && entry.name.split('/').none { it == "." || it == ".." }) { "Unsafe installer path." } }
            require(entries.map { it.name.uppercase(Locale.ROOT) }.distinct().size == entries.size) { "Duplicate installer paths." }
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
            NextIso9660.cancel(cancelled)
            require(installer.length() == length && installer.lastModified() == modified) { "Installer changed during planning." }
            project.rebuild(output, "NCAA_NEXT", progress, cancelled)
        }
    }
}
