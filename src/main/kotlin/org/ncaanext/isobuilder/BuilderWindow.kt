// SPDX-License-Identifier: GPL-3.0-or-later
package org.ncaanext.isobuilder

import com.armsx2.next.NextIsoBuilder
import java.awt.*
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.io.File
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.*
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener
import javax.swing.filechooser.FileNameExtensionFilter
import javax.swing.table.DefaultTableModel
import javax.swing.table.TableRowSorter

class BuilderWindow : JFrame("PS2 ISO Builder — $VERSION") {
    private var project: IsoProject? = null
    private var rows = emptyList<IsoProject.Item>()
    private val tableModel = object : DefaultTableModel(arrayOf("ISO path", "Type", "Size", "Change"), 0) { override fun isCellEditable(row: Int, column: Int) = false }
    private val table = JTable(tableModel)
    private val original = JTextField(); private val installer = JTextField(); private val output = JTextField()
    private val label = JTextField("PS2_EDITED", 20)
    private val status = JLabel("Open a PS2 DVD ISO to inspect and edit its files.")
    private val progressBar = JProgressBar(0, 100)
    private val cancel = JButton("Cancel operation")
    private var cancellation = AtomicBoolean(false)
    private var busy = false; private var closeAfter = false
    private val allActions = mutableListOf<JComponent>()
    private val projectActions = mutableListOf<JComponent>()
    init {
        defaultCloseOperation = DO_NOTHING_ON_CLOSE
        minimumSize = Dimension(850, 640); size = Dimension(1080, 760); setLocationRelativeTo(null)
        val root = JPanel(BorderLayout(12, 12)).apply { border = BorderFactory.createEmptyBorder(18, 20, 18, 20) }
        contentPane = root
        root.add(JPanel(BorderLayout(0, 6)).apply {
            add(JLabel("PS2 ISO Builder").apply { font = font.deriveFont(Font.BOLD, 25f) }, BorderLayout.NORTH)
            add(JLabel("Browse • extract • add • remove • replace • rebuild"), BorderLayout.SOUTH)
        }, BorderLayout.NORTH)
        val tabs = JTabbedPane(); tabs.addTab("ISO editor / folder builder", editor()); tabs.addTab("Create NCAA NEXT", ncaa())
        root.add(tabs, BorderLayout.CENTER)
        root.add(JPanel(BorderLayout(8, 8)).apply {
            add(status, BorderLayout.NORTH)
            add(progressBar.apply { isStringPainted = true; string = "Ready" }, BorderLayout.CENTER)
            add(cancel.apply { isEnabled = false; addActionListener { cancellation.set(true); text = "Cancelling…"; isEnabled = false } }, BorderLayout.EAST)
        }, BorderLayout.SOUTH)
        addWindowListener(object : WindowAdapter() { override fun windowClosing(e: WindowEvent) {
            if (busy) { if (confirm("Cancel the current operation and close after cleanup?")) { closeAfter = true; cancellation.set(true) }; return }
            if (canDiscard()) dispose()
        } })
        updateEnabled()
    }
    private fun button(text: String, needsProject: Boolean = false, action: () -> Unit): JButton = JButton(text).apply {
        allActions += this; if (needsProject) projectActions += this
        addActionListener { try { action() } catch (e: Exception) { error(e.message ?: e.toString()); refresh() } }
    }
    private fun editor(): JPanel = JPanel(BorderLayout(8, 8)).apply {
        border = BorderFactory.createEmptyBorder(12, 12, 12, 12)
        val search = JTextField(24)
        add(JPanel(BorderLayout(8, 8)).apply {
            add(button("Open ISO…") {
                if (canDiscard()) choose(false, "Open PS2 DVD ISO", "iso")?.let { file ->
                    runJob("Reading ISO", { _, _ -> IsoProject.open(file) }) { loaded -> displayProject(loaded) }
                }
            }, BorderLayout.WEST)
            add(button("Create from folder�") {
                if (canDiscard()) choose(true, "Choose prepared game folder containing SYSTEM.CNF")?.let { folder ->
                    runJob("Reading prepared game folder", { _, _ -> IsoProject.fromFolder(folder) }) { loaded -> displayProject(loaded) }
                }
            }, BorderLayout.SOUTH)
            add(search.apply { toolTipText = "Filter paths" }, BorderLayout.CENTER)
            add(JLabel("Filter paths"), BorderLayout.EAST)
        }, BorderLayout.NORTH)
        val sorter = TableRowSorter(tableModel); table.rowSorter = sorter; table.autoResizeMode = JTable.AUTO_RESIZE_LAST_COLUMN
        table.columnModel.getColumn(0).preferredWidth = 520; table.rowHeight = 24
        search.document.addDocumentListener(object : DocumentListener {
            fun change() { sorter.rowFilter = if (search.text.isBlank()) null else RowFilter.regexFilter("(?i)" + java.util.regex.Pattern.quote(search.text), 0) }
            override fun insertUpdate(e: DocumentEvent) = change(); override fun removeUpdate(e: DocumentEvent) = change(); override fun changedUpdate(e: DocumentEvent) = change()
        })
        add(JScrollPane(table), BorderLayout.CENTER)
        add(JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            add(JPanel(FlowLayout(FlowLayout.LEFT, 6, 4)).apply {
                add(button("Extract selected…", true) { val paths = selected(); val folder = choose(true, "Extract into a new subfolder") ?: return@button
                    runJob("Extracting", { p, c -> project!!.extract(paths, folder, p, c) }) { result -> revealResult("Extracted files", result) }
                })
                add(button("Add file…", true) { val file = choose(false, "Choose file to add") ?: return@button
                    val path = ask("Destination path inside ISO", (selectedFolder() + "/" + file.name).trimStart('/')) ?: return@button
                    project!!.add(file, path); refresh()
                })
                add(button("Add folder…", true) { val folder = choose(true, "Choose folder to add") ?: return@button
                    val path = ask("Destination folder inside ISO", (selectedFolder() + "/" + folder.name).trimStart('/')) ?: return@button
                    project!!.addFolder(folder, path); refresh()
                })
                add(button("Replace file…", true) { val paths = selected(); require(paths.size == 1 && rows.first { it.path == paths[0] }.directory.not()) { "Select one file to replace." }
                    val file = choose(false, "Choose replacement for ${paths[0]}") ?: return@button
                    if (confirm("Replace ${paths[0]} in the edit plan?\nThe source ISO will remain unchanged.")) { project!!.add(file, paths[0], true); refresh() }
                })
                add(button("Remove…", true) { val paths = selected()
                    if (confirm("Remove ${paths.size} selected entries and any files inside selected folders from the rebuilt image?\nThe source ISO will remain unchanged.")) { project!!.remove(paths); refresh() }
                })
                add(button("Rename…", true) { val paths = selected(); require(paths.size == 1) { "Select one file or folder." }
                    ask("New ISO path", paths[0])?.let { project!!.renamed(paths[0], it); refresh() }
                })
            })
            add(JPanel(FlowLayout(FlowLayout.LEFT, 6, 4)).apply {
                add(JLabel("Volume label:")); add(label.also { allActions += it; projectActions += it })
                add(button("Save rebuilt ISO…", true) {
                    val folder = choose(true, "Choose output folder — a new ISO will be created") ?: return@button
                    if (confirm("Rebuild into a separate ISO?\nFile locations (LBAs) will change. Games with fixed-LBA checks or special layouts may require game-specific tools.\nYour source ISO and replacement files will remain unchanged.")) {
                        val volume = label.text.trim()
                        runJob("Creating edited ISO", { p, c -> project!!.rebuild(folder, volume, p, c) }) { file -> revealResult("Rebuilt ISO verified", file) }
                    }
                })
                add(button("Recover interrupted build…") { recover() })
            })
            add(JLabel("Select multiple rows to extract or remove. Extract files, edit them with your preferred tool, then replace them."))
        }, BorderLayout.SOUTH)
    }
    private fun ncaa(): JPanel = JPanel(BorderLayout(12, 12)).apply {
        border = BorderFactory.createEmptyBorder(18, 18, 18, 18)
        val fields = JPanel().apply { layout = BoxLayout(this, BoxLayout.Y_AXIS) }
        fields.add(JLabel("NCAA NEXT - original ISO + patch ZIP or legacy installer"))
        fields.add(Box.createVerticalStrut(15))
        fun field(title: String, value: JTextField, directory: Boolean, extension: String? = null) {
            fields.add(JPanel(BorderLayout(8, 5)).apply {
                maximumSize = Dimension(Int.MAX_VALUE, 65)
                add(JLabel(title), BorderLayout.NORTH); add(value.also { allActions += it }, BorderLayout.CENTER)
                add(button("Browse…") { choose(directory, title, extension)?.let { value.text = it.absolutePath } }, BorderLayout.EAST)
            }); fields.add(Box.createVerticalStrut(12))
        }
        field("Original NCAA Football 06 USA ISO", original, false, "iso")
        field("Patch ZIP (install.txt) or official installer ZIP", installer, false, "zip")
        field("Output folder (space required depends on selected release)", output, true)
        fields.add(JPanel(FlowLayout(FlowLayout.LEFT)).apply {
            add(button("Official installer download") { Desktop.getDesktop().browse(URI(com.armsx2.next.NextInstaller.DOWNLOAD_URL)) })
            add(button("Create NCAA NEXT ISO") {
                val source = File(original.text.trim()); val zip = File(installer.text.trim()); val folder = File(output.text.trim())
                runJob("Reading patch plan", { p, c -> com.armsx2.next.NextInstaller.review(source, zip, p, c) }) { review ->
                    val text = JTextArea(review.text, 24, 85).apply { isEditable = false; caretPosition = 0 }
                    if (JOptionPane.showConfirmDialog(this@BuilderWindow, JScrollPane(text), "Review patch changes", JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) {
                        runJob("Creating NCAA NEXT", { p, c -> com.armsx2.next.NextInstaller.build(source, zip, folder, p, c, review.token) }) { result -> revealResult("NCAA NEXT ISO verified", result) }
                    }
                }
            })
        })
        fields.add(JLabel("No BIOS required. Originals, saves and existing patched images are left in place."))
        add(fields, BorderLayout.NORTH)
    }
    private fun recover() {
        val folder = choose(true, "Choose interrupted build's output folder") ?: return
        val count = IsoProject.pending(folder).size + NextIsoBuilder.pending(folder).size
        if (count == 0) { JOptionPane.showMessageDialog(this, "No recognized interrupted jobs found."); return }
        if (confirm("Discard incomplete output/staging for $count recognized jobs?\nSource files and completed ISOs are retained.")) {
            runJob("Recovering", { _, _ -> IsoProject.recover(folder); NextIsoBuilder.discardInterrupted(folder) }) { status.text = "Interrupted jobs recovered. Sources and completed images retained." }
        }
    }
    private fun selected(): List<String> = table.selectedRows.map { rows[table.convertRowIndexToModel(it)].path }.also { require(it.isNotEmpty()) { "Select a file or folder first." } }
    internal fun displayProject(value: IsoProject) { project = value; label.text = value.label; refresh(); status.text = "${value.original.name} — ${rows.count { !it.directory }} files. Edits are held in memory." }
    private fun selectedFolder(): String = table.selectedRows.firstOrNull()?.let { rows[table.convertRowIndexToModel(it)].let { row -> if (row.directory) row.path else row.path.substringBeforeLast('/', "") } } ?: ""
    private fun refresh() { rows = project?.items().orEmpty(); tableModel.rowCount = 0; rows.forEach { tableModel.addRow(arrayOf(it.path, if (it.directory) "Folder" else "File", if (it.directory) "" else String.format(java.util.Locale.ROOT, "%.2f MiB", it.size / 1048576.0), it.change)) }; updateEnabled() }
    private fun updateEnabled() { allActions.forEach { it.isEnabled = !busy && (it !in projectActions || project != null) }; cancel.isEnabled = busy; cancel.text = "Cancel operation" }
    private fun confirm(text: String) = JOptionPane.showConfirmDialog(this, text, "PS2 ISO Builder", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION
    private fun canDiscard() = project?.dirty != true || confirm("Discard the current in-memory edit plan?\nYour source ISO is unchanged.")
    private fun ask(text: String, initial: String) = JOptionPane.showInputDialog(this, text, initial)?.trim()?.takeIf { it.isNotEmpty() }
    private fun error(text: String) { status.text = "Operation failed"; JOptionPane.showMessageDialog(this, text, "PS2 ISO Builder", JOptionPane.ERROR_MESSAGE) }
    private fun choose(directory: Boolean, title: String, extension: String? = null): File? {
        val chooser = JFileChooser().apply { dialogTitle = title; fileSelectionMode = if (directory) JFileChooser.DIRECTORIES_ONLY else JFileChooser.FILES_ONLY
            if (extension != null) fileFilter = FileNameExtensionFilter("${extension.uppercase()} files", extension) }
        return if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
    }
    private fun revealResult(title: String, file: File) {
        status.text = "$title: ${file.absolutePath}"; progressBar.value = 100; progressBar.string = "Complete"
        if (JOptionPane.showConfirmDialog(this, "$title\n${file.absolutePath}\n\nOpen the output folder?", "Complete", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) Desktop.getDesktop().open(if (file.isDirectory) file else file.parentFile)
    }
    private fun <T> runJob(message: String, work: ((NextIsoBuilder.Progress) -> Unit, () -> Boolean) -> T, complete: (T) -> Unit) {
        check(!busy); busy = true; cancellation = AtomicBoolean(false); updateEnabled(); progressBar.isIndeterminate = true; status.text = message
        object : SwingWorker<T, NextIsoBuilder.Progress>() {
            private var last = 0L; private var phase = ""
            override fun doInBackground(): T = work({ p -> val now = System.nanoTime(); if (p.phase != phase || now - last >= 100_000_000 || p.total > 0 && p.done == p.total) { publish(p); last = now; phase = p.phase } }, cancellation::get)
            override fun process(chunks: MutableList<NextIsoBuilder.Progress>) { val p = chunks.last(); status.text = p.phase + if (p.detail.isNotEmpty()) " — ${p.detail}" else ""
                progressBar.isIndeterminate = p.total <= 0; if (p.total > 0) { progressBar.value = (p.done * 100 / p.total).toInt().coerceIn(0, 100); progressBar.string = "${progressBar.value}%" } else progressBar.string = p.phase }
            override fun done() { busy = false; progressBar.isIndeterminate = false; updateEnabled()
                try { val result = get(); if (!closeAfter) complete(result) }
                catch (e: Exception) { val cause = e.cause ?: e; if (cause is java.io.InterruptedIOException) { status.text = "Cancelled. Source files unchanged."; progressBar.string = "Cancelled" } else if (!closeAfter) error(cause.message ?: cause.toString()) }
                if (closeAfter) dispose()
            }
        }.execute()
    }
}
