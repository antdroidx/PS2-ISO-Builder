package org.ps2isobuilder.android

import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import com.armsx2.next.NextIso9660
import com.armsx2.next.NextIsoRecipe
import com.armsx2.next.NextUdfBridge
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.ncaanext.isobuilder.IsoProject
import java.io.*
import java.security.MessageDigest
import java.util.UUID

class EditorDeviceTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private fun grant() {
        for (command in listOf("appops set ${context.packageName} MANAGE_EXTERNAL_STORAGE allow", "pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS"))
            android.os.ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.readBytes() }
    }
    private fun activity(): MainActivity { grant(); return instrumentation.startActivitySync(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity }
    private fun await() { val deadline = System.currentTimeMillis() + 600_000; while (Jobs.busy && System.currentTimeMillis() < deadline) Thread.sleep(50); assertFalse("Operation timed out", Jobs.busy); assertNull(Jobs.error, Jobs.error) }
    private fun sha(file: File): String { val hash = MessageDigest.getInstance("SHA-256"); file.inputStream().use { stream -> val buffer = ByteArray(1024 * 1024); while (true) { val n = stream.read(buffer); if (n < 0) break; hash.update(buffer, 0, n) } }; return NextIso9660.hex(hash.digest()) }
    @Test fun serviceEditExtractAndSourcePreservation() {
        val screen = activity(); val root = File(context.cacheDir, "editor-${UUID.randomUUID()}").apply { mkdir() }
        try {
            val content = mapOf("SYSTEM.CNF" to "BOOT2 = cdrom0:\\SLUS_212.14;1\r\n".toByteArray(), "SLUS_212.14" to "elf fixture".toByteArray(), "DATA/OLD.DAT" to "old".toByteArray())
            val original = File(root, "original.iso")
            FileOutputStream(original).use { output -> NextIso9660.write(ByteArray(32768), content.map { (path, bytes) -> NextIso9660.Content(path, bytes.size.toLong(), NextIso9660.hex(MessageDigest.getInstance("SHA-256").digest(bytes))) { bytes.inputStream() } }, output, { _, _, _ -> }, { false }, "DEVICE", setOf("EMPTY")) }
            val originalHash = sha(original); val sentinel = File(root, "save.ps2").apply { writeText("preserve") }
            Jobs.start(context, "open") { putExtra("iso", original.path) }; await()
            val replacement = File(root, "replacement.dat").apply { writeText("updated") }
            instrumentation.runOnMainSync {
                Jobs.project!!.add(replacement, "SLUS_212.14", true)
                Jobs.project!!.remove(listOf("DATA")); Jobs.project!!.add(replacement, "NEW/FILE.DAT"); Jobs.project!!.renamed("NEW", "CHANGED")
            }
            Jobs.start(context, "save") { putExtra("output", root.path); putExtra("label", "DEVICE_EDITED") }; await()
            val output = File(Jobs.result!!); assertTrue(output.isFile)
            FileInputStream(output).use { input ->
                val image = NextIso9660.inspect(input.channel); assertEquals("DEVICE_EDITED", image.label)
                assertEquals(setOf("SYSTEM.CNF", "SLUS_212.14", "CHANGED/FILE.DAT"), image.files.keys)
                assertTrue("Empty folder retained", "EMPTY" in image.directories); assertTrue(NextUdfBridge.matchesIso(input.channel))
                assertEquals("updated", NextIso9660.stream(input.channel, image.files.getValue("CHANGED/FILE.DAT")).readBytes().toString(Charsets.UTF_8))
            }
            Jobs.start(context, "extract") { putExtra("output", root.path); putStringArrayListExtra("paths", arrayListOf("CHANGED")) }; await()
            assertEquals("updated", File(Jobs.result!!, "CHANGED/FILE.DAT").readText())
            assertEquals(originalHash, sha(original)); assertEquals("preserve", sentinel.readText())
        } finally { instrumentation.runOnMainSync { screen.finish() }; Jobs.project = null; root.deleteRecursively() }
    }
    @Test fun folderServiceCreatesVerifiedIsoWithoutSourceImage() {
        val screen = activity(); val root = File(context.cacheDir, "folder-${UUID.randomUUID()}").apply { mkdir() }
        try {
            val folder = File(root, "prepared").apply { mkdir() }
            File(folder, "SYSTEM.CNF").writeText("BOOT2 = cdrom0:\\SLUS_212.14;1\r\n")
            File(folder, "SLUS_212.14").writeText("prepared ELF fixture")
            File(folder, "EMPTY").mkdir()
            val before = sha(File(folder, "SLUS_212.14"))
            Jobs.start(context, "folder") { putExtra("folder", folder.path) }; await()
            assertTrue(Jobs.project!!.fromFolder)
            Jobs.start(context, "save") { putExtra("output", root.path); putExtra("label", "FOLDER_TEST") }; await()
            FileInputStream(File(Jobs.result!!)).use { input ->
                val image = NextIso9660.inspect(input.channel)
                assertEquals(setOf("SYSTEM.CNF", "SLUS_212.14"), image.files.keys)
                assertTrue("EMPTY" in image.directories); assertTrue(NextUdfBridge.matchesIso(input.channel))
            }
            assertEquals(before, sha(File(folder, "SLUS_212.14")))
        } finally { instrumentation.runOnMainSync { screen.finish() }; Jobs.project = null; root.deleteRecursively() }
    }
    @Test fun manifestReviewServiceAndApprovedBuildPreserveSources() {
        val screen = activity(); val root = File(context.cacheDir, "manifest-${UUID.randomUUID()}").apply { mkdir() }
        try {
            val folder = File(root, "source").apply { mkdir() }
            File(folder, "SYSTEM.CNF").writeText("BOOT2 = cdrom0:\\SLUS_212.14;1\r\n")
            File(folder, "SLUS_212.14").writeText("base ELF")
            File(folder, "OLD.DAT").writeText("old")
            val source = IsoProject.fromFolder(folder).rebuild(root, "BASE", {}, { false })
            val before = sha(source); val zipFile = File(root, "patch.zip")
            java.util.zip.ZipOutputStream(zipFile.outputStream()).use { zip ->
                mapOf("install.txt" to "[patch]\nformat=1\nname=Device Patch\nversion=Future\n[replace]\nSLUS_212.14=files/ELF\n[add]\nNEW.DAT=files/NEW\n[remove]\nOLD.DAT\n", "files/ELF" to "patched ELF", "files/NEW" to "new").forEach { (path, text) ->
                    zip.putNextEntry(java.util.zip.ZipEntry(path)); zip.write(text.toByteArray()); zip.closeEntry()
                }
            }
            Jobs.start(context, "review") { putExtra("original", source.path); putExtra("installer", zipFile.path); putExtra("output", root.path) }; await()
            val review = requireNotNull(Jobs.review)
            assertTrue(review.manifest); assertTrue(review.text.contains("REMOVE OLD.DAT")); assertNull(Jobs.result)
            Jobs.start(context, "ncaa") { putExtra("original", source.path); putExtra("installer", zipFile.path); putExtra("output", root.path); putExtra("approval", review.token) }; await()
            val output = File(Jobs.result!!)
            FileInputStream(output).use { input ->
                val image = NextIso9660.inspect(input.channel)
                assertEquals(setOf("SYSTEM.CNF", "SLUS_212.14", "NEW.DAT"), image.files.keys)
                assertTrue(NextUdfBridge.matchesIso(input.channel))
                assertEquals("patched ELF", NextIso9660.stream(input.channel, image.files.getValue("SLUS_212.14")).readBytes().toString(Charsets.UTF_8))
            }
            assertEquals(before, sha(source))
        } finally { instrumentation.runOnMainSync { screen.finish() }; Jobs.project = null; Jobs.review = null; root.deleteRecursively() }
    }
    @Test fun bundledRecipeMatchesPinnedRelease() {
        val data = requireNotNull(javaClass.getResourceAsStream("/next-iso-v17.1.tsv")).use { it.readBytes() }
        val recipe = NextIsoRecipe.read(data); assertEquals(82, recipe.outputs.size); assertEquals(19, recipe.overlay.size)
    }
    @Test fun optionalFullSizeEditorWithBackgroundAndCancellation() {
        val input = InstrumentationRegistry.getArguments().getString("fullIso")
        assumeTrue("Explicit local full-disc fixture", input != null)
        val screen = activity(); val root = File("/storage/emulated/0/Download/PS2-ISO-BUILDER-QA").apply { mkdirs() }
        try {
            val source = File(input!!); val before = sha(source)
            Jobs.start(context, "open") { putExtra("iso", source.path) }; await()
            val add = File(context.cacheDir, "phone-note.txt").apply { writeText("Android editor fixture\n") }
            instrumentation.runOnMainSync { Jobs.project!!.add(add, "QA/PHONE.TXT") }
            Jobs.start(context, "save") { putExtra("output", root.path); putExtra("label", "ANDROID_QA") }
            val deadline = System.currentTimeMillis() + 60_000
            while (Jobs.busy && !Jobs.status.startsWith("Hashing") && System.currentTimeMillis() < deadline) Thread.sleep(50)
            assertTrue("Cancellation must happen during an active hash pass", Jobs.busy)
            context.startService(Intent(context, BuildService::class.java).setAction("cancel")); await()
            assertTrue(Jobs.status, Jobs.status.startsWith("Cancelled"))
            Jobs.start(context, "save") { putExtra("output", root.path); putExtra("label", "ANDROID_QA") }
            instrumentation.runOnMainSync { screen.moveTaskToBack(true) }
            await(); val output = File(Jobs.result!!); assertTrue(output.isFile)
            FileInputStream(output).use { assertTrue(NextUdfBridge.matchesIso(it.channel)); assertEquals(83, NextIso9660.inspect(it.channel).files.size) }
            assertEquals(before, sha(source))
            File(root, "created-path.txt").writeText(output.path)
            println("ANDROID_FULL_OUTPUT=${output.path}")
            println("ANDROID_FULL_SHA256=${sha(output)}")
        } finally { instrumentation.runOnMainSync { screen.finish() }; Jobs.project = null }
    }
}
