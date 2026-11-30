// SPDX-License-Identifier: GPL-3.0-or-later
package com.armsx2.next

import java.io.File
import java.nio.file.Files

/** ISO-only extraction of the Android installer's path containment checks. */
object NextIsoFiles {
    const val SPACE_MARGIN = 512L * 1024 * 1024
    fun readLimited(input: java.io.InputStream, limit: Int): ByteArray {
        val bytes = ByteArray(limit + 1); var used = 0
        while (used < bytes.size) { val n = input.read(bytes, used, bytes.size - used); if (n < 0) break; used += n }
        require(used <= limit) { "Input exceeds supported metadata size." }
        return bytes.copyOf(used)
    }
    fun safe(root: File, relative: String): File {
        require(relative.isNotEmpty() && !relative.startsWith('/') && relative.none { it in "\\:\u0000\t\r\n" })
        val parts = relative.split('/')
        require(parts.none { it in listOf("", ".", "..") })
        var file = root.canonicalFile
        for (part in parts) {
            file = File(file, part)
            require(!Files.isSymbolicLink(file.toPath())) { "Symbolic links are not supported in output paths." }
        }
        require(file.canonicalPath.startsWith(root.canonicalPath + File.separator))
        return file
    }
}
