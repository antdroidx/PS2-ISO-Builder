package org.ncaanext.isobuilder

import com.armsx2.next.NextIso9660
import com.armsx2.next.NextUdfBridge
import org.junit.Assert.*
import org.junit.Test
import java.io.*
import java.nio.file.Files
import java.security.MessageDigest

class IsoProjectTest {
    private fun sha(data: ByteArray) = NextIso9660.hex(MessageDigest.getInstance("SHA-256").digest(data))
    private fun fixture(work: (File, File) -> Unit) {
        val root = Files.createTempDirectory("ps2-editor-").toFile()
        try {
            val files = linkedMapOf("SYSTEM.CNF" to "BOOT2 = cdrom0:\\SLUS_212.14;1\r\n".toByteArray(), "SLUS_212.14" to "elf fixture".toByteArray(), "DATA/OLD.DAT" to "old".toByteArray())
            val iso = File(root, "original.iso")
            FileOutputStream(iso).use { out -> NextIso9660.write(ByteArray(32768), files.map { (path, bytes) -> NextIso9660.Content(path, bytes.size.toLong(), sha(bytes)) { bytes.inputStream() } }, out, { _, _, _ -> }, { false }, "ORIGINAL", setOf("EMPTY")) }
            work(root, iso)
        } finally { root.deleteRecursively() }
    }
    @Test fun editRemoveAddReplaceRenameAndEmptyFoldersRoundTripWithoutTouchingSource() = fixture { root, iso ->
        val before = sha(iso.readBytes()); val p = IsoProject.open(iso)
        val mod = File(root, "mod.dat").apply { writeText("replacement") }
        p.add(mod, "SLUS_212.14", true); p.remove(listOf("DATA")); p.add(mod, "NEW/FILE.DAT"); p.renamed("NEW", "RENAMED")
        val output = p.rebuild(root, "EDITED", {}, { false })
        assertEquals(before, sha(iso.readBytes()))
        FileInputStream(output).use { stream ->
            val image = NextIso9660.inspect(stream.channel)
            assertEquals("EDITED", image.label); assertEquals(setOf("EMPTY", "RENAMED"), image.directories)
            assertEquals(setOf("SYSTEM.CNF", "SLUS_212.14", "RENAMED/FILE.DAT"), image.files.keys)
            assertTrue(NextUdfBridge.matchesIso(stream.channel))
            assertEquals("replacement", NextIso9660.stream(stream.channel, image.files.getValue("SLUS_212.14")).readBytes().toString(Charsets.UTF_8))
        }
    }
    @Test fun unsafePathsAndExistingEntriesAreRejectedBeforeChangingPlan() = fixture { root, iso ->
        val p = IsoProject.open(iso); val file = File(root, "x").apply { writeText("x") }
        for (path in listOf("../X", "/X", "C:/X", "A//X")) assertThrows(IllegalArgumentException::class.java) { p.add(file, path) }
        assertThrows(IllegalArgumentException::class.java) { p.add(file, "DATA/OLD.DAT") }
        assertFalse(p.dirty)
    }
    @Test fun extractUsesUniqueFolderAndPreservesExistingFiles() = fixture { root, iso ->
        val unrelated = File(root, "DATA/OLD.DAT").apply { parentFile.mkdirs(); writeText("sentinel") }
        val extracted = IsoProject.open(iso).extract(listOf("DATA"), root, {}, { false })
        assertEquals("old", File(extracted, "DATA/OLD.DAT").readText()); assertEquals("sentinel", unrelated.readText())
    }
    @Test fun missingBootFileStopsBeforeOutputCreation() = fixture { root, iso ->
        val p = IsoProject.open(iso); p.remove(listOf("SLUS_212.14"))
        assertThrows(IllegalArgumentException::class.java) { p.rebuild(root, "EDITED", {}, { false }) }
        assertFalse(root.listFiles()!!.any { it.name.startsWith("PS2-ISO-build-") })
    }
    @Test fun cancelledWritingDoesNotExposePartialAsIso() = fixture { root, iso ->
        var cancel = false
        assertThrows(InterruptedIOException::class.java) { IsoProject.open(iso).rebuild(root, "EDITED", { if (it.phase == "Writing ISO") cancel = true }, { cancel }) }
        assertEquals(listOf(iso), root.walkTopDown().filter { it.extension == "iso" }.toList())
        assertTrue(root.walkTopDown().none { it.name.endsWith(".partial") })
    }
    @Test fun nestedFolderAdditionAndRemovalKeepsNamesAndSourceFiles() = fixture { root, iso ->
        val add = File(root, "folder").apply { mkdir() }; File(add, "empty").mkdir(); File(add, "file.dat").writeText("new")
        val p = IsoProject.open(iso); p.addFolder(add, "EXTRA")
        val output = p.rebuild(root, "EDITED", {}, { false })
        assertTrue(IsoProject.open(output).items().any { it.directory && it.path == "EXTRA/EMPTY" })
        assertEquals(3, p.remove(listOf("EXTRA"))); assertEquals("new", File(add, "file.dat").readText())
    }
    @Test fun cliListsAndEditsAndReportsInvalidArguments() = fixture { root, iso ->
        val output = ByteArrayOutputStream(); val err = ByteArrayOutputStream()
        assertEquals(0, cli(arrayOf("list", "--iso", iso.path), PrintStream(output), PrintStream(err)))
        assertTrue(output.toString().contains("DATA/OLD.DAT"))
        output.reset()
        assertEquals(0, cli(arrayOf("edit", "--iso", iso.path, "--output", root.path, "--remove", "DATA"), PrintStream(output), PrintStream(err)))
        assertTrue(File(output.toString().trim()).isFile)
        assertEquals(1, cli(arrayOf("edit", "--unknown", "value"), PrintStream(output), PrintStream(err)))
    }
    @Test fun changedSourceStopsRebuildAndRecoveryTouchesOnlyOwnedPartial() = fixture { root, iso ->
        val p = IsoProject.open(iso); iso.appendBytes(byteArrayOf(1))
        assertThrows(IllegalArgumentException::class.java) { p.rebuild(root, "EDITED", {}, { false }) }
        val other = File(root, "custom.iso.partial").apply { writeText("keep") }
        val job = File(root, "PS2-ISO-build-${java.util.UUID.randomUUID()}").apply { mkdir() }
        File(job, "owner").writeText("PS2 ISO Builder editor v1\n")
        val partial = File(job, "PS2-Edited.iso.partial").apply { writeText("incomplete") }
        assertEquals(1, IsoProject.pending(root).size); IsoProject.recover(root)
        assertFalse(partial.exists()); assertEquals("keep", other.readText()); assertTrue(iso.isFile)
    }
}
