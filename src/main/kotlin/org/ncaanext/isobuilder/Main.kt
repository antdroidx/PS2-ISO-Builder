// SPDX-License-Identifier: GPL-3.0-or-later
package org.ncaanext.isobuilder

import com.armsx2.next.*
import java.io.File
import java.io.FileInputStream
import java.io.PrintStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.SwingUtilities
import javax.swing.UIManager
import kotlin.system.exitProcess

const val VERSION = "0.4.0"
fun recipe(): NextIsoRecipe = NextIsoRecipe.read(requireNotNull(IsoProject::class.java.getResourceAsStream("/next-iso-v17.1.tsv")).use { it.readBytes() })
fun createNcaa(original: File, installer: File, output: File, progress: (NextIsoBuilder.Progress) -> Unit, cancelled: () -> Boolean): File {
    return NextInstaller.build(original, installer, output, progress, cancelled)
}
val HELP = """
PS2 ISO Builder $VERSION — ISO9660/UDF DVD editor

No arguments: open the desktop interface.
  list    --iso game.iso
  extract --iso game.iso --output folder [--path DATA/FILE.DAT]...
  edit    --iso game.iso --output folder [--label PS2_EDITED]
          [--replace ISO/PATH=local-file] [--add ISO/PATH=local-file]
          [--add-folder ISO/FOLDER=local-folder] [--remove ISO/PATH]
          [--rename OLD/PATH=NEW/PATH]...
  review  --original game.iso --installer patch.zip
  ncaa    --original game.iso --installer patch.zip --output folder [--approval TOKEN]
  create  --folder prepared-game --output folder [--label PS2_DISC]
  recover --output folder
  --help | --version

Edits run in the order supplied. Save creates a new job folder and ISO; source
files are never overwritten. recover discards only recognized interrupted jobs.
Supports 2048-byte-sector PS2 DVD ISO9660 images with conventional uppercase names.
Rebuilding relocates files and can break games that depend on fixed LBAs.
No game, mod installer or BIOS is bundled. Patch ZIPs use install.txt; legacy installers use the mod/ layout,
independent of release number. Other layouts can use a prepared game folder.
""".trimIndent()

fun cli(args: Array<String>, out: PrintStream = System.out, err: PrintStream = System.err): Int {
    val cancelled = AtomicBoolean(false); val finished = CountDownLatch(1)
    val hook = Thread { cancelled.set(true); finished.await(10, TimeUnit.SECONDS) }
    Runtime.getRuntime().addShutdownHook(hook)
    try {
        if (args.contentEquals(arrayOf("--help"))) { out.println(HELP); return 0 }
        if (args.contentEquals(arrayOf("--version"))) { out.println("PS2 ISO Builder $VERSION"); return 0 }
        require(args.isNotEmpty() && args[0] in setOf("list", "extract", "edit", "create", "ncaa", "review", "recover")) { "Choose list, extract, edit, create, ncaa, review or recover. Use --help." }
        val command = args[0]; val options = mutableListOf<Pair<String, String>>()
        var i = 1
        while (i < args.size) { require(i + 1 < args.size && args[i].startsWith("--")) { "Each option needs a value." }; options += args[i] to args[i + 1]; i += 2 }
        val allowed = when (command) {
            "list" -> setOf("--iso")
            "extract" -> setOf("--iso", "--output", "--path")
            "edit" -> setOf("--iso", "--output", "--label", "--replace", "--add", "--add-folder", "--remove", "--rename")
            "create" -> setOf("--folder", "--output", "--label")
            "ncaa" -> setOf("--original", "--installer", "--output", "--approval")
            "review" -> setOf("--original", "--installer")
            else -> setOf("--output")
        }
        require(options.all { it.first in allowed }) { "Unsupported option for $command." }
        fun one(name: String, default: String? = null): String { val found = options.filter { it.first == name }; require(found.size <= 1) { "Duplicate $name" }; return found.singleOrNull()?.second ?: default ?: error("Missing $name") }
        fun file(name: String) = File(one(name))
        var phase = ""; var last = 0L
        val progress: (NextIsoBuilder.Progress) -> Unit = { p ->
            val now = System.nanoTime()
            if (p.phase != phase || now - last >= 500_000_000 || p.total > 0 && p.done == p.total) {
                err.println(p.phase + if (p.total > 0) " ${(100 * p.done / p.total).coerceIn(0, 100)}% — ${p.detail}" else "")
                phase = p.phase; last = now
            }
        }
        when (command) {
            "create" -> { val project = IsoProject.fromFolder(file("--folder")); out.println(project.rebuild(file("--output"), one("--label", project.label), progress, cancelled::get).canonicalPath) }
            "review" -> { val review = NextInstaller.review(file("--original"), file("--installer"), progress, cancelled::get); out.println(review.text); out.println("\nApproval token: ${review.token}") }
            "ncaa" -> out.println(NextInstaller.build(file("--original"), file("--installer"), file("--output"), progress, cancelled::get, if (options.any { it.first == "--approval" }) one("--approval") else null).canonicalPath)
            "recover" -> { val root = file("--output"); require(root.isDirectory); IsoProject.recover(root); NextIsoBuilder.discardInterrupted(root); out.println("Recognized interrupted jobs discarded; sources and completed images retained.") }
            else -> {
                val project = IsoProject.open(file("--iso"))
                when (command) {
                    "list" -> project.items().forEach { out.println("${if (it.directory) "directory" else "file"}\t${it.size}\t${it.path}") }
                    "extract" -> out.println(project.extract(options.filter { it.first == "--path" }.map { IsoProject.canonicalPath(it.second) }.ifEmpty { project.items().map { it.path } }, file("--output"), progress, cancelled::get).canonicalPath)
                    "edit" -> {
                        options.forEach { (key, value) ->
                            fun pair(): Pair<String, String> { val at = value.indexOf('='); require(at > 0 && at < value.lastIndex) { "$key needs ISO/PATH=value" }; return value.take(at) to value.substring(at + 1) }
                            when (key) {
                                "--add", "--replace" -> { val (path, local) = pair(); if (key == "--replace") require(project.contains(path)) { "Replacement path not found: $path" }; project.add(File(local), path, key == "--replace") }
                                "--add-folder" -> { val (path, local) = pair(); project.addFolder(File(local), path) }
                                "--remove" -> require(project.remove(listOf(value)) > 0) { "Removal path not found: $value" }
                                "--rename" -> { val (from, to) = pair(); project.renamed(from, to) }
                            }
                        }
                        err.println("Rebuilding changes file locations; test compatibility with your game.")
                        out.println(project.rebuild(file("--output"), one("--label", project.label), progress, cancelled::get).canonicalPath)
                    }
                }
            }
        }
        return 0
    } catch (e: java.io.InterruptedIOException) { err.println("Cancelled; source files unchanged."); return 130
    } catch (e: Exception) { err.println("Error: ${e.message}"); return 1
    } finally { finished.countDown(); runCatching { Runtime.getRuntime().removeShutdownHook(hook) } }
}
fun main(args: Array<String>) {
    if (args.isNotEmpty()) exitProcess(cli(args))
    SwingUtilities.invokeLater {
        runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
        BuilderWindow().isVisible = true
    }
}
