// SPDX-License-Identifier: GPL-3.0-or-later
package org.ncaanext.isobuilder

import com.armsx2.next.*
import org.junit.Assert.*
import org.junit.Test
import java.io.*
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PatchManifestTest {
    private fun sha(bytes: ByteArray) = NextIso9660.hex(MessageDigest.getInstance("SHA-256").digest(bytes))
    private fun fixture(work: (File, File) -> Unit) {
        val root = Files.createTempDirectory("ps2-manifest-").toFile()
        try {
            val source = File(root, "source.iso")
            val files = mapOf("SYSTEM.CNF" to "BOOT2 = cdrom0:\\SLUS_212.14;1\r\n", "SLUS_212.14" to "base ELF", "DATA/OLD.DAT" to "old", "ONLINE/OLD.DAT" to "online")
            source.outputStream().use { out -> NextIso9660.write(ByteArray(32768), files.map { (path, text) -> val bytes = text.toByteArray(); NextIso9660.Content(path, bytes.size.toLong(), sha(bytes)) { bytes.inputStream() } }, out, { _, _, _ -> }, { false }, "SOURCE") }
            work(root, source)
        } finally { root.deleteRecursively() }
    }
    private fun patch(root: File, manifest: String, payload: Map<String, String> = mapOf("files/ELF" to "patched ELF", "files/NEW.DAT" to "new"), prefix: String = ""): File {
        val archive = File(root, "patch.zip")
        ZipOutputStream(archive.outputStream()).use { zip ->
            (mapOf("install.txt" to manifest) + payload).forEach { (path, text) -> zip.putNextEntry(ZipEntry(prefix + path)); zip.write(text.toByteArray()); zip.closeEntry() }
        }; return archive
    }
    private val manifest = """
        [patch]
        format=1
        name=NCAA NEXT
        version=99.4
        [replace]
        SLUS_212.14=files/ELF
        [add]
        DATA/NEW.DAT=files/NEW.DAT
        [remove]
        DATA/OLD.DAT
        ONLINE/
    """.trimIndent()
    @Test fun patchOnlyZipReviewsAndBuildsAllOperationsWithoutTouchingOriginal() = fixture { root, source ->
        val before = sha(source.readBytes()); val zip = patch(root, manifest)
        val zipHash = sha(zip.readBytes()); val sentinel = File(root, "save.ps2").apply { writeText("save") }
        val review = NextInstaller.review(source, zip)
        assertTrue(review.manifest); assertEquals("NCAA NEXT 99.4", review.title)
        for (entry in listOf("REPLACE SLUS_212.14", "ADD DATA/NEW.DAT", "REMOVE DATA/OLD.DAT", "REMOVE ONLINE/")) assertTrue(review.text, review.text.contains(entry))
        val output = NextInstaller.build(source, zip, root, {}, { false }, review.token)
        FileInputStream(output).use { input ->
            val image = NextIso9660.inspect(input.channel)
            assertEquals(setOf("SYSTEM.CNF", "SLUS_212.14", "DATA/NEW.DAT"), image.files.keys)
            assertTrue(NextUdfBridge.matchesIso(input.channel))
            assertEquals("patched ELF", NextIso9660.stream(input.channel, image.files.getValue("SLUS_212.14")).readBytes().toString(Charsets.UTF_8))
        }
        assertEquals(before, sha(source.readBytes())); assertEquals(zipHash, sha(zip.readBytes())); assertEquals("save", sentinel.readText())
        assertTrue(NextInstaller.build(source, zip, root, {}, { false }, review.token) != output)
    }
    @Test fun wrapperBomCrLfAndOptionalChecksumsAreSupported() = fixture { root, source ->
        val checks = "\n[source-sha256]\nSLUS_212.14=${sha("base ELF".toByteArray()).uppercase()}\n[payload-sha256]\nfiles/ELF=${sha("patched ELF".toByteArray())}\n"
        val zip = patch(root, "\uFEFF" + (manifest + checks).replace("\n", "\r\n"), prefix = "release-folder/")
        val review = NextInstaller.review(source, zip)
        assertTrue(NextInstaller.build(source, zip, root, {}, { false }, review.token).isFile)
    }
    @Test fun mismatchedBaseHashStopsBeforeOutput() = fixture { root, source ->
        val zip = patch(root, manifest + "\n[source-sha256]\nSLUS_212.14=${"0".repeat(64)}")
        assertThrows(IllegalArgumentException::class.java) { NextInstaller.review(source, zip) }
        assertFalse(root.listFiles()!!.any { it.name.startsWith("PS2-ISO-build-") })
    }
    @Test fun mismatchedPayloadHashStopsBeforeOutput() = fixture { root, source ->
        val zip = patch(root, manifest + "\n[payload-sha256]\nfiles/ELF=${"0".repeat(64)}")
        val review = NextInstaller.review(source, zip)
        assertThrows(IllegalArgumentException::class.java) { NextInstaller.build(source, zip, root, {}, { false }, review.token) }
        assertFalse(root.listFiles()!!.any { it.name.startsWith("PS2-ISO-build-") })
    }
    @Test fun changedManifestInvalidatesPriorReview() = fixture { root, source ->
        val zip = patch(root, manifest); val review = NextInstaller.review(source, zip)
        patch(root, manifest.replace("99.4", "99.5"))
        assertThrows(IllegalArgumentException::class.java) { NextInstaller.build(source, zip, root, {}, { false }, review.token) }
        assertFalse(root.listFiles()!!.any { it.name.startsWith("PS2-ISO-build-") })
    }
    @Test fun changedPayloadInvalidatesReviewEvenWhenTargetsAndSizesMatch() = fixture { root, source ->
        val zip = patch(root, manifest); val review = NextInstaller.review(source, zip)
        patch(root, manifest, mapOf("files/ELF" to "changed ELF", "files/NEW.DAT" to "new"))
        assertThrows(IllegalArgumentException::class.java) { NextInstaller.build(source, zip, root, {}, { false }, review.token) }
        assertFalse(root.listFiles()!!.any { it.name.startsWith("PS2-ISO-build-") })
    }
    @Test fun unsafeUnknownDuplicateAndOverlappingDeclarationsAreRejected() {
        val invalid = listOf(
            "[patch]\nname=x\nformat=2\n[remove]\nDATA/OLD.DAT",
            "[patch]\nname=x\n[run]\ncmd=anything",
            "[patch]\nname=x\n[replace]\n../ELF=files/ELF",
            "[patch]\nname=x\n[replace]\nSLUS_212.14=../ELF",
            "[patch]\nname=x\n[replace]\nSLUS_212.14=C:/ELF",
            "[patch]\nname=x\n[replace]\nSLUS_212.14=files/ELF\nslus_212.14=other",
            "[patch]\nname=x\n[add]\nDATA/NEW.DAT=files/NEW.DAT\n[remove]\nDATA/",
            "[patch]\nname=x\n[replace]\nSLUS_212.14=files/ELF\n[remove]\nSLUS_212.14",
            "[patch]\nname=x\n[remove]\nDATA/*.DAT",
            "[patch]\nname=x\n[remove]\nDATA/OLD.DAT\n[payload-sha256]\nunused=${"0".repeat(64)}"
        )
        assertThrows(Exception::class.java) { PatchManifest.read(byteArrayOf(0xFF.toByte())) }
        assertThrows(IllegalArgumentException::class.java) { PatchManifest.read(ByteArray(1024 * 1024 + 1)) }
        invalid.forEach { text -> assertThrows(text, Exception::class.java) { PatchManifest.read(text.toByteArray()) } }
    }
    @Test fun missingPayloadWrongTargetsAndBootRemovalAreRejectedBeforeOutput() = fixture { root, source ->
        val invalid = listOf(manifest.replace("files/ELF", "files/MISSING"), manifest.replace("DATA/NEW.DAT=", "DATA/OLD.DAT="), manifest.replace("SLUS_212.14=", "MISSING.ELF="), manifest.replace("ONLINE/", "ONLINE"), manifest + "\nSYSTEM.CNF")
        assertThrows(Exception::class.java) { PatchManifest.read(byteArrayOf(0xFF.toByte())) }
        assertThrows(IllegalArgumentException::class.java) { PatchManifest.read(ByteArray(1024 * 1024 + 1)) }
        invalid.forEach { text ->
            val zip = patch(root, text)
            assertThrows(Exception::class.java) { NextInstaller.review(source, zip) }
            assertFalse(root.listFiles()!!.any { it.name.startsWith("PS2-ISO-build-") })
        }
    }
    @Test fun multipleManifestsAndZipTraversalAreRejected() = fixture { root, source ->
        for (extra in listOf("nested/install.txt", "../OUTSIDE")) {
            val zip = patch(root, manifest, mapOf(extra to manifest))
            assertThrows(IllegalArgumentException::class.java) { NextInstaller.review(source, zip) }
        }
    }
    @Test fun cancellationLeavesNoCompletedOrPartialImage() = fixture { root, source ->
        val zip = patch(root, manifest); var stop = false
        assertThrows(InterruptedIOException::class.java) { NextInstaller.build(source, zip, root, { if (it.phase == "Writing ISO") stop = true }, { stop }) }
        assertEquals(listOf(source), root.walkTopDown().filter { it.extension == "iso" }.toList())
        assertTrue(root.walkTopDown().none { it.name.endsWith(".partial") })
    }
    @Test fun commandLineReviewAndApprovedBuildWork() = fixture { root, source ->
        val zip = patch(root, manifest); val text = ByteArrayOutputStream(); val errors = ByteArrayOutputStream()
        assertEquals(0, cli(arrayOf("review", "--original", source.path, "--installer", zip.path), PrintStream(text), PrintStream(errors)))
        val token = text.toString().substringAfter("Approval token: ").trim(); assertEquals(64, token.length)
        text.reset()
        assertEquals(0, cli(arrayOf("ncaa", "--original", source.path, "--installer", zip.path, "--output", root.path, "--approval", token), PrintStream(text), PrintStream(errors)))
        assertTrue(File(text.toString().trim()).isFile)
    }
}
