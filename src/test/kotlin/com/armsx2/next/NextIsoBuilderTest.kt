package com.armsx2.next

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.*
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class NextIsoBuilderTest {
    private fun sha(bytes: ByteArray) = NextIso9660.hex(MessageDigest.getInstance("SHA-256").digest(bytes))
    private val original = linkedMapOf("SYSTEM.CNF" to "BOOT2 = cdrom0:\\SLUS_212.14;1".toByteArray(), "SLUS_212.14" to "original".toByteArray(), "DATA/KEEP.DAT" to ByteArray(7000) { it.toByte() })
    private val mods = linkedMapOf("SLUS_212.14" to "modded".toByteArray(), "DATA/NEW.DAT" to "new asset".toByteArray())
    private fun entries(files: Map<String, ByteArray>) = files.map { NextIsoFile(it.key, it.value.size.toLong(), sha(it.value)) }
    private fun archive() = ByteArrayOutputStream().also { out -> ZipOutputStream(out).use { zip -> mods.forEach { (path, bytes) ->
        zip.putNextEntry(ZipEntry("installer/mod/$path").apply { time = 0 }); zip.write(bytes); zip.closeEntry()
    } } }.toByteArray()
    private fun recipe(zip: ByteArray = archive()) = NextIsoRecipe(entries(original), entries(mods), zip.size.toLong(), sha(zip))
    private fun source(root: File, files: Map<String, ByteArray> = original): File = File(root, "original.iso").apply {
        FileOutputStream(this).use { out -> NextIso9660.write(ByteArray(16 * 2048) { (it % 251).toByte() }, files.map { (path, bytes) ->
            NextIso9660.Content(path, bytes.size.toLong(), sha(bytes)) { bytes.inputStream() }
        }, out, { _, _, _ -> }, { false }) }
    }
    private fun fixture(block: (File, File) -> Unit) {
        val root = Files.createTempDirectory("next-iso-").toFile()
        try { block(root, source(root)) } finally { root.deleteRecursively() }
    }
    private fun builder() = NextIsoBuilder(recipe(), freeSpace = { Long.MAX_VALUE })

    @Test fun rebuildVerifiesFilesSystemAreaAndKeepsSource() = fixture { root, source ->
        val before = sha(source.readBytes())
        val output = FileInputStream(source).use { builder().build(it.channel, { archive().inputStream() }, root, {}, { false }) }
        assertEquals(before, sha(source.readBytes()))
        FileInputStream(output).use { input ->
            val image = NextIso9660.inspect(input.channel)
            val expected = original + mods
            assertEquals(expected.keys, image.files.keys)
            expected.forEach { (path, bytes) -> assertArrayEquals(bytes, NextIso9660.stream(input.channel, image.files.getValue(path)).readBytes()) }
            assertArrayEquals(source.readBytes().copyOfRange(0, 16 * 2048), NextIso9660.read(input.channel, 0, 16 * 2048))
        }
        assertTrue(NextIsoBuilder.pending(root).isEmpty()); assertFalse(File(output.parentFile, "payload").exists())
    }
    @Test fun wrongArchiveStopsBeforeCreatingAnyJob() = fixture { root, source ->
        assertThrows(IllegalArgumentException::class.java) { FileInputStream(source).use { builder().build(it.channel, { byteArrayOf(1).inputStream() }, root, {}, { false }) } }
        assertEquals(listOf("original.iso"), root.list()!!.toList())
    }
    @Test fun wrongOriginalExecutableIsRejected() = fixture { root, _ ->
        val wrong = source(root, original + ("SLUS_212.14" to "modified".toByteArray()))
        assertThrows(IllegalArgumentException::class.java) { FileInputStream(wrong).use { builder().inspect(it.channel) } }
    }
    @Test fun insufficientSpaceDoesNotOpenArchive() = fixture { root, source ->
        var opened = false
        assertThrows(IllegalArgumentException::class.java) { FileInputStream(source).use { NextIsoBuilder(recipe(), { 0 }).build(it.channel, { opened = true; archive().inputStream() }, root, {}, { false }) } }
        assertFalse(opened)
    }
    @Test fun cancellationDuringWritingDoesNotLeavePlayablePartialIso() = fixture { root, source ->
        var stop = false
        assertThrows(InterruptedIOException::class.java) { FileInputStream(source).use { builder().build(it.channel, { archive().inputStream() }, root, { if (it.phase == "Creating patched ISO") stop = true }, { stop }) } }
        assertTrue(NextIsoBuilder.pending(root).isEmpty()); assertEquals(1, root.walkTopDown().count { it.extension == "iso" })
    }
    private class ProcessDeath : Error()
    @Test fun interruptedBuildCanBeDiscardedWithoutTouchingUnrelatedFiles() = fixture { root, source ->
        val unrelated = File(root, "custom.iso.partial").apply { writeText("keep") }
        assertThrows(ProcessDeath::class.java) { FileInputStream(source).use { builder().build(it.channel, { archive().inputStream() }, root,
            { if (it.phase == "Creating patched ISO") throw ProcessDeath() }, { false }) } }
        assertEquals(1, NextIsoBuilder.pending(root).size)
        NextIsoBuilder.discardInterrupted(root)
        assertTrue(NextIsoBuilder.pending(root).isEmpty()); assertEquals("keep", unrelated.readText()); assertTrue(source.isFile)
    }
    @Test fun repeatedBuildsUseDifferentOutputs() = fixture { root, source ->
        val a = FileInputStream(source).use { builder().build(it.channel, { archive().inputStream() }, root, {}, { false }) }
        val b = FileInputStream(source).use { builder().build(it.channel, { archive().inputStream() }, root, {}, { false }) }
        assertNotEquals(a, b); assertArrayEquals(a.readBytes(), b.readBytes())
    }
    @Test fun validOriginalWithDifferentFileLocationsIsAccepted() = fixture { root, _ ->
        val reordered = linkedMapOf<String, ByteArray>().apply { original.entries.reversed().forEach { put(it.key, it.value) } }
        val image = source(root, reordered)
        val output = FileInputStream(image).use { builder().build(it.channel, { archive().inputStream() }, root, {}, { false }) }
        assertTrue(output.isFile)
        FileInputStream(output).use { assertEquals((original + mods).keys, NextIso9660.inspect(it.channel).files.keys) }
    }
    @Test fun truncatedVolumeAndBadEndianAreRejected() = fixture { root, source ->
        val bytes = source.readBytes(); bytes[16 * 2048 + 87] = (bytes[16 * 2048 + 87].toInt() xor 1).toByte()
        val bad = File(root, "bad.iso").apply { writeBytes(bytes) }
        assertThrows(IllegalArgumentException::class.java) { FileInputStream(bad).use { NextIso9660.inspect(it.channel) } }
        bad.writeBytes(ByteArray(18 * 2048))
        assertThrows(IllegalArgumentException::class.java) { FileInputStream(bad).use { NextIso9660.inspect(it.channel) } }
    }
    @Test fun pinnedRecipeContainsOnlyMetadata() {
        val r = NextIsoRecipe.read(javaClass.getResourceAsStream("/next-iso-v17.1.tsv")!!.readBytes())
        assertEquals(82, r.outputs.size); assertEquals(19, r.overlay.size)
        assertFalse(r.outputs.any { it.path.endsWith(".QKL") || it.path.endsWith(".BAT") })
    }
    @Test fun dvdRootDirectoryUsesLogicalLengthAndNativeDetectsDvd() = fixture { _, source ->
        FileInputStream(source).use {
            val pvd = NextIso9660.read(it.channel, 16L * 2048, 2048)
            val rootLength = java.nio.ByteBuffer.wrap(pvd, 166, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).int
            assertTrue(rootLength > 0 && rootLength < 2048)
            // Exact heuristic used by pinned RC4 InputIsoFile::tryIsoType after its 24-byte offset.
            val nativeCdMarker = (pvd[166].toInt() and 255) or ((pvd[167].toInt() and 255) shl 8)
            assertNotEquals(2048, nativeCdMarker)
            assertEquals(0L, source.length() % 2048)
        }
    }
    @Test fun legacyAuthoredCdMetadataIsRejectedBeforeBoot() = fixture { _, source ->
        FileInputStream(source).use { NextIso9660.validateAuthoredBootMedia(it.channel) }
        java.io.RandomAccessFile(source, "rw").use {
            it.seek(16L * 2048 + 166)
            it.write(byteArrayOf(0, 8, 0, 0, 0, 0, 8, 0))
        }
        assertThrows(IllegalArgumentException::class.java) { FileInputStream(source).use { NextIso9660.validateAuthoredBootMedia(it.channel) } }
    }
    @Test fun udfBridgeSharesIsoExtentsAndRejectsMissingOrCorruptMetadata() = fixture { _, source ->
        FileInputStream(source).use { assertTrue(NextUdfBridge.matchesIso(it.channel)) }
        // Optional CI export contains synthetic fixture bytes only; independently decoded by pycdlib.
        System.getenv("NEXT_UDF_AUDIT_FIXTURE")?.let {
            val destination = File(it)
            require(destination.name == "ps2-synthetic-udf.iso") { "Use the reserved synthetic fixture filename." }
            source.copyTo(destination, overwrite = true)
        }
        java.io.RandomAccessFile(source, "rw").use { it.seek(19L * 2048 + 1); it.write("BROKE".toByteArray()) }
        assertThrows(IllegalArgumentException::class.java) { FileInputStream(source).use { NextIso9660.validateAuthoredBootMedia(it.channel) } }
        java.io.RandomAccessFile(source, "rw").use {
            it.seek(19L * 2048 + 1); it.write("NSR02".toByteArray())
            it.seek(256L * 2048 + 8); it.write(0); it.write(0)
        }
        FileInputStream(source).use { assertFalse(NextUdfBridge.matchesIso(it.channel)) }
    }
    @Test fun udfHandlesEmptyFilesAndDirectoriesSpanningSectors() = fixture { root, _ ->
        val many = (1..100).associate { "DATA/FILE_${it.toString().padStart(3, '0')}.DAT" to byteArrayOf(it.toByte()) } + ("DATA/EMPTY.DAT" to byteArrayOf())
        val image = source(root, original + many)
        FileInputStream(image).use { assertTrue(NextUdfBridge.matchesIso(it.channel)) }
    }
    @Test fun completeUserSuppliedOriginalAndOfficialInstaller() {
        val original = System.getenv("NEXT_TEST_ORIGINAL_ISO")
        val installer = System.getenv("NEXT_TEST_INSTALLER_ZIP")
        val destination = System.getenv("NEXT_TEST_OUTPUT_DIR")
        assumeTrue("Optional user-supplied full-disc fixture", original != null && installer != null && destination != null)
        val r = NextIsoRecipe.read(javaClass.getResourceAsStream("/next-iso-v17.1.tsv")!!.readBytes())
        val zip = File(installer!!)
        val out = File(destination!!)
        val output = FileInputStream(File(original!!)).use { input ->
            NextIsoBuilder(r).build(input.channel, { zip.inputStream() }, out, {}, { false })
        }
        assertTrue(output.isFile)
    }
}
