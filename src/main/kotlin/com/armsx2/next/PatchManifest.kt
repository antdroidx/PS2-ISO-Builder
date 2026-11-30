// SPDX-License-Identifier: GPL-3.0-or-later
package com.armsx2.next

import org.ncaanext.isobuilder.IsoProject
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.Locale

/** Declarative patch format v1. No commands, wildcards or implicit file operations. */
data class PatchManifest(val name: String, val version: String, val operations: List<Operation>,
                         val sourceHashes: Map<String, String>, val payloadHashes: Map<String, String>) {
    data class Operation(val kind: String, val target: String, val payload: String? = null, val directory: Boolean = false)
    companion object {
        fun archivePath(value: String): String = value.also {
            require(it.isNotEmpty() && !it.startsWith('/') && it.none { c -> c == '\\' || c == ':' || c.code < 32 || c.code == 127 } && it.split('/').none { part -> part in setOf("", ".", "..") }) { "Unsafe patch ZIP path: $value" }
        }
        fun read(bytes: ByteArray): PatchManifest {
            require(bytes.size <= 1024 * 1024) { "install.txt exceeds 1 MiB." }
            val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
            val sections = linkedMapOf<String, MutableList<String>>(); var section: String? = null
            text.lineSequence().forEachIndexed { index, raw ->
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith('#') || line.startsWith(';')) return@forEachIndexed
                require(line.none { it.code < 32 }) { "Control character on manifest line ${index + 1}." }
                if (line.startsWith('[') && line.endsWith(']')) {
                    val name = line.substring(1, line.lastIndex).lowercase(Locale.ROOT)
                    require(name in setOf("patch", "replace", "add", "remove", "source-sha256", "payload-sha256") && name !in sections) { "Unknown or duplicate manifest section: $name" }
                    section = name; sections[name] = mutableListOf()
                } else { require(section != null) { "Manifest line outside a section: ${index + 1}" }; sections.getValue(section).add(line) }
            }
            fun pairs(section: String, normalize: (String) -> String): Map<String, String> {
                val result = linkedMapOf<String, String>()
                sections[section].orEmpty().forEach { line ->
                    val at = line.indexOf('='); require(at > 0 && at < line.lastIndex) { "Expected key=value in [$section]." }
                    val key = normalize(line.take(at).trim()); val value = line.substring(at + 1).trim()
                    require(value.isNotEmpty() && result.put(key, value) == null) { "Empty value or duplicate key in [$section]: $key" }
                }; return result
            }
            require("patch" in sections) { "install.txt needs a [patch] section." }
            val metadata = pairs("patch") { it.lowercase(Locale.ROOT) }
            require(metadata.keys.all { it in setOf("format", "name", "version") } && metadata.getOrDefault("format", "1") == "1") { "Unsupported patch format or metadata key." }
            val name = metadata["name"] ?: error("[patch] needs a name.")
            val version = metadata["version"].orEmpty(); require(name.length <= 120 && version.length <= 80)
            val operations = mutableListOf<Operation>()
            for (kind in listOf("replace", "add")) pairs(kind, IsoProject::canonicalPath).forEach { (target, payload) -> operations += Operation(kind, target, archivePath(payload)) }
            sections["remove"].orEmpty().forEach { line ->
                require('=' !in line) { "[remove] contains one ISO path per line, without '='." }
                operations += Operation("remove", IsoProject.canonicalPath(line.removeSuffix("/")), directory = line.endsWith('/'))
            }
            require(operations.isNotEmpty() && operations.size <= 10_000) { "Manifest needs 1-10,000 operations." }
            require(operations.map { it.target }.distinct().size == operations.size) { "Duplicate or conflicting operation targets." }
            operations.filter { it.kind == "remove" }.forEach { removal ->
                require(operations.none { it !== removal && it.target.startsWith(removal.target + "/") }) { "Removal overlaps another operation: ${removal.target}" }
            }
            fun hashes(section: String, normalize: (String) -> String) = pairs(section, normalize).mapValues { (_, hash) ->
                hash.lowercase(Locale.ROOT).also { require(it.matches(Regex("[0-9a-f]{64}"))) { "Invalid SHA-256 in [$section]." } }
            }
            val sourceHashes = hashes("source-sha256", IsoProject::canonicalPath)
            val payloadHashes = hashes("payload-sha256", ::archivePath)
            require(payloadHashes.keys.all { path -> operations.any { it.payload == path } }) { "Payload hash refers to an unused file." }
            return PatchManifest(name, version, operations, sourceHashes, payloadHashes)
        }
    }
}
