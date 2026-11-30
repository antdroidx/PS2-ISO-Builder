package org.ps2isobuilder.android

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.*
import android.widget.*
import com.armsx2.next.NextIsoBuilder
import org.ncaanext.isobuilder.IsoProject
import java.io.File

class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var body: LinearLayout
    private lateinit var editor: LinearLayout
    private lateinit var ncaa: LinearLayout
    private lateinit var source: TextView
    private lateinit var status: TextView
    private lateinit var permission: Button
    private lateinit var progress: ProgressBar
    private lateinit var list: ListView
    private lateinit var search: EditText
    private lateinit var label: EditText
    private lateinit var cancel: Button
    private val actions = mutableListOf<Pair<View, Boolean>>()
    private var displayed: IsoProject? = null
    private var rows = emptyList<IsoProject.Item>()
    private var wasBusy = false
    private var seenResult: String? = null
    private var shownReview: String? = null
    private var seenError: String? = null
    private var originalFile: File? = null
    private var installerFile: File? = null
    private var outputFolder: File? = null
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun text(value: String, size: Float = 15f) = TextView(this).apply { text = value; textSize = size; setTextColor(Color.rgb(232, 242, 245)); setPadding(0, dp(5), 0, dp(5)) }
    private fun button(title: String, project: Boolean = false, action: () -> Unit) = Button(this).apply {
        text = title; isAllCaps = false; minHeight = dp(46)
        actions += this to project
        setOnClickListener { guard(action) }
    }
    private fun guard(action: () -> Unit) { try { action() } catch (e: Exception) { showError(e.message ?: e.toString()) } }
    private fun row(vararg buttons: View) = LinearLayout(this).apply { buttons.forEach { addView(it, LinearLayout.LayoutParams(0, -2, 1f)) } }
    private fun accessible() = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager() else checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    private fun requestAccess() {
        if (Build.VERSION.SDK_INT >= 30) startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
        else requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE), 2)
    }
    private fun pick(folder: Boolean, extensions: Set<String> = emptySet(), writable: Boolean = folder, selected: (File) -> Unit) {
        if (!accessible()) { requestAccess(); return }
        FileBrowser.pick(this, folder, extensions, writable) { guard { selected(it) } }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) onBackInvokedDispatcher.registerOnBackInvokedCallback(0) { requestExit() }
        seenResult = savedInstanceState?.getString("seenResult"); seenError = savedInstanceState?.getString("seenError")
        originalFile = savedInstanceState?.getString("original")?.let(::File)
        installerFile = savedInstanceState?.getString("installer")?.let(::File)
        outputFolder = savedInstanceState?.getString("output")?.let(::File)
        body = column().apply { setPadding(dp(16), dp(12), dp(16), dp(12)) }; setContentView(body)
        if (Build.VERSION.SDK_INT >= 30) body.setOnApplyWindowInsetsListener { _, insets -> val bars = insets.getInsets(WindowInsets.Type.systemBars()); body.setPadding(dp(16) + bars.left, dp(8) + bars.top, dp(16) + bars.right, dp(8) + bars.bottom); insets }
        else body.fitsSystemWindows = true
        body.addView(LinearLayout(this).apply {
            addView(text("PS2 ISO Builder", 25f), LinearLayout.LayoutParams(0, -2, 1f))
            addView(button("About") {
                val version = packageManager.getPackageInfo(packageName, 0).versionName
                AlertDialog.Builder(this@MainActivity).setTitle("PS2 ISO Builder $version")
                    .setItems(arrayOf("GNU GPL license", "Third-party notices", "Patch ZIP guide", "Example install.txt", "Source repository")) { _, index ->
                        if (index == 4) startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/antdroidx/PS2-ISO-Builder")))
                        else {
                            val content = assets.open(arrayOf("LICENSE", "THIRD_PARTY_NOTICES.md", "PATCH_FORMAT.md", "install.txt")[index]).bufferedReader().use { it.readText() }
                            AlertDialog.Builder(this@MainActivity).setTitle(if (index < 2) "Licenses" else "Patch ZIP format").setView(ScrollView(this@MainActivity).apply { addView(text(content, 13f)) }).setPositiveButton("Close", null).show()
                        }
                    }.setNegativeButton("Close", null).show()
            })
        })
        permission = button("Grant file access — internal storage / SD") { requestAccess() }; body.addView(permission)
        body.addView(row(button("ISO editor") { editor.visibility = View.VISIBLE; ncaa.visibility = View.GONE }, button("NCAA NEXT") { editor.visibility = View.GONE; ncaa.visibility = View.VISIBLE }))
        editor = editorPage(); ncaa = ncaaPage().apply { visibility = View.GONE }
        body.addView(editor, LinearLayout.LayoutParams(-1, 0, 1f)); body.addView(ncaa, LinearLayout.LayoutParams(-1, 0, 1f))
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }; body.addView(progress)
        status = text(Jobs.status, 13f).apply { setTextIsSelectable(true); maxLines = 4 }; body.addView(status)
        cancel = Button(this).apply { text = "Cancel operation"; isAllCaps = false; setOnClickListener { Jobs.cancel.set(true); isEnabled = false } }; body.addView(cancel)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 3)
        refresh(); tick()
        savedInstanceState?.getString("volume")?.let(label::setText)
        savedInstanceState?.getString("filter")?.let(search::setText)
    }
    private fun editorPage() = column().apply {
        source = text("Edits are in memory. Saving creates a new ISO; the source is retained.", 13f); addView(source)
        addView(button("Open ISO") {
            fun open() { pick(false, setOf("iso")) { file -> Jobs.start(this@MainActivity, "open") { putExtra("iso", file.absolutePath) } } }
            if (Jobs.project?.dirty == true) confirm("Discard the current in-memory edit plan? The source ISO is unchanged.") { open() } else open()
        })
        addView(button("Create from folder") {
            fun openFolder() { pick(true, writable = false) { folder -> Jobs.start(this@MainActivity, "folder") { putExtra("folder", folder.absolutePath) } } }
            if (Jobs.project?.dirty == true) confirm("Discard the current in-memory edit plan? Source files are unchanged.") { openFolder() } else openFolder()
        })
        search = EditText(this@MainActivity).apply { hint = "Filter ISO paths"; textSize = 15f; setSingleLine() }
        search.addTextChangedListener(object : TextWatcher { override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}; override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { refresh() }; override fun afterTextChanged(s: Editable?) {} }); addView(search)
        list = ListView(this@MainActivity).apply { choiceMode = ListView.CHOICE_MODE_MULTIPLE }; addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        addView(row(
            button("Extract", true) { val paths = selected(); pick(true) { folder -> Jobs.start(this@MainActivity, "extract") { putExtra("output", folder.path); putStringArrayListExtra("paths", ArrayList(paths)) } } },
            button("Add file", true) { pick(false) { file -> prompt("Path inside ISO", (destination() + "/" + file.name).trimStart('/')) { path -> Jobs.project!!.add(file, path); refresh() } } },
            button("Add folder", true) { pick(true, writable = false) { folder -> prompt("Folder path inside ISO", (destination() + "/" + folder.name).trimStart('/')) { path -> Jobs.start(this@MainActivity, "add-folder") { putExtra("folder", folder.path); putExtra("destination", path) } } } } ))
        addView(row(
            button("Replace", true) { val paths = selected(); require(paths.size == 1 && rows.first { it.path == paths[0] }.directory.not()) { "Select one file." }; pick(false) { file -> confirm("Replace ${paths[0]} in the edit plan? The source ISO is retained.") { Jobs.project!!.add(file, paths[0], true); refresh() } } },
            button("Remove", true) { val paths = selected(); confirm("Remove ${paths.size} selected entries and any files inside selected folders from the rebuilt image? The original ISO is retained.") { Jobs.project!!.remove(paths); refresh() } },
            button("Rename", true) { val paths = selected(); require(paths.size == 1) { "Select one file or folder." }; prompt("New ISO path", paths[0]) { path -> Jobs.project!!.renamed(paths[0], path); refresh() } } ))
        label = EditText(this@MainActivity).apply { hint = "Volume label"; setSingleLine(); textSize = 14f; setText("PS2_EDITED") }; actions += label to true; addView(label)
        addView(row(button("Save rebuilt ISO", true) {
            val volume = label.text.toString().trim()
            require(volume.matches(Regex("[A-Z0-9_]{1,30}"))) { "Use 1–30 uppercase letters, numbers or underscores for the label." }
            pick(true) { folder -> confirm("Create a separate rebuilt ISO? File locations (LBAs) change; some games require game-specific tools. The original and replacement files are retained.") { Jobs.start(this@MainActivity, "save") { putExtra("output", folder.path); putExtra("label", volume) } } }
        }, button("Recover…") { recover() }))
    }
    private fun ncaaPage() = column().apply {
        addView(text("Create NCAA NEXT", 21f)); addView(text("Select your source ISO and a patch ZIP containing install.txt, or a legacy official installer ZIP. Review additions, replacements and removals before building. No ImgBurn or BIOS required."))
        val original = text(originalFile?.path ?: "Original ISO: not selected", 13f); addView(original)
        addView(button("Choose original ISO") { pick(false, setOf("iso")) { originalFile = it; original.text = it.path } })
        val installer = text(installerFile?.path ?: "Installer ZIP: not selected", 13f); addView(installer)
        addView(button("Choose patch / installer ZIP") { pick(false, setOf("zip")) { installerFile = it; installer.text = it.path } })
        addView(button("Official installer download") { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(com.armsx2.next.NextInstaller.DOWNLOAD_URL))) })
        val output = text(outputFolder?.path ?: "Output folder: not selected", 13f); addView(output)
        addView(button("Choose output folder") { pick(true) { outputFolder = it; output.text = it.path } })
        addView(button("Review patch and create ISO") {
            val source = requireNotNull(originalFile) { "Select the original ISO." }; val zip = requireNotNull(installerFile) { "Select a patch or installer ZIP." }; val folder = requireNotNull(outputFolder) { "Select the output folder." }
            Jobs.review = null; shownReview = null
            Jobs.start(this@MainActivity, "review") { putExtra("original", source.path); putExtra("installer", zip.path); putExtra("output", folder.path) }
        })
        addView(text("Originals, existing images and saves are never replaced. You can leave this screen while the foreground operation runs.", 13f))
    }
    private fun recover() { pick(true) { folder -> val count = IsoProject.pending(folder).size + NextIsoBuilder.pending(folder).size
        if (count == 0) Toast.makeText(this, "No recognized interrupted jobs found.", Toast.LENGTH_LONG).show()
        else confirm("Discard incomplete output/staging for $count recognized jobs? Sources and completed images are retained.") { Jobs.start(this, "recover") { putExtra("output", folder.path) } }
    } }
    private fun selected(): List<String> = rows.indices.filter { list.isItemChecked(it) }.map { rows[it].path }.also { require(it.isNotEmpty()) { "Select files or folders first." } }
    private fun destination(): String = rows.indices.firstOrNull { list.isItemChecked(it) }?.let { if (rows[it].directory) rows[it].path else rows[it].path.substringBeforeLast('/', "") }.orEmpty()
    private fun refresh() {
        if (!::list.isInitialized) return
        rows = Jobs.project?.items().orEmpty().filter { it.path.contains(search.text.toString(), true) }
        list.clearChoices(); list.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_multiple_choice, rows.map { (if (it.directory) "[Folder] " else "") + it.path + if (!it.directory) "\n${it.size} bytes · ${it.change}" else "" })
        source.text = Jobs.project?.let { "${it.original.name} · ${it.items().count { row -> !row.directory }} files\nEdits in memory; source retained." } ?: "Open an ISO. Extract files to edit externally, then replace them."
    }
    private fun prompt(title: String, initial: String, action: (String) -> Unit) { val field = EditText(this).apply { setText(initial); setSingleLine() }
        AlertDialog.Builder(this).setTitle(title).setView(field).setNegativeButton("Cancel", null).setPositiveButton("Apply") { _, _ -> guard { action(field.text.toString().trim()) } }.show()
    }
    private fun confirm(message: String, action: () -> Unit) { AlertDialog.Builder(this).setTitle("PS2 ISO Builder").setMessage(message).setNegativeButton("Cancel", null).setPositiveButton("Continue") { _, _ -> guard(action) }.show() }
    private fun showError(message: String) { AlertDialog.Builder(this).setTitle("Operation failed").setMessage(message).setPositiveButton("OK", null).show() }
    private val poll = Runnable { tick() }
    private fun tick() {
        if (Jobs.busy) { seenResult = null; seenError = null }
        permission.visibility = if (accessible()) View.GONE else View.VISIBLE
        actions.forEach { (view, needsProject) -> view.isEnabled = !Jobs.busy && (!needsProject || Jobs.project != null) }
        cancel.visibility = if (Jobs.busy) View.VISIBLE else View.GONE; cancel.isEnabled = Jobs.busy && !Jobs.cancel.get()
        progress.isIndeterminate = Jobs.busy && Jobs.progress < 0; if (Jobs.progress >= 0) progress.progress = Jobs.progress
        if (status.text.toString() != Jobs.status) status.text = Jobs.status
        if (displayed !== Jobs.project) { displayed = Jobs.project; label.setText(displayed?.label ?: "PS2_EDITED"); refresh() }
        if (wasBusy && !Jobs.busy) refresh()
        if (!Jobs.busy && Jobs.error != null && Jobs.error != seenError) { seenError = Jobs.error; showError(Jobs.error!!) }
        if (!Jobs.busy && Jobs.result != null && Jobs.result != seenResult) { seenResult = Jobs.result
            AlertDialog.Builder(this).setTitle("Complete").setMessage(Jobs.result).setPositiveButton("Done", null).setNeutralButton("Copy path") { _, _ -> getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Output path", Jobs.result)) }.show()
        }
        val review = Jobs.review
        if (!Jobs.busy && Jobs.error == null && review != null && shownReview != review.token) {
            shownReview = review.token
            val original = Jobs.reviewOriginal; val installer = Jobs.reviewInstaller; val output = Jobs.reviewOutput
            AlertDialog.Builder(this).setTitle("Review patch changes")
                .setView(ScrollView(this).apply { addView(text(review.text, 13f).apply { setPadding(dp(16), dp(8), dp(16), dp(8)) }) })
                .setOnCancelListener { Jobs.review = null }
                .setNegativeButton("Cancel") { _, _ -> Jobs.review = null }
                .setPositiveButton("Create ISO") { _, _ -> guard {
                    Jobs.review = null
                    Jobs.start(this, "ncaa") { putExtra("original", original); putExtra("installer", installer); putExtra("output", output); putExtra("approval", review.token) }
                } }.show()
        }
        wasBusy = Jobs.busy; handler.postDelayed(poll, 250)
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("seenResult", seenResult); outState.putString("seenError", seenError)
        outState.putString("original", originalFile?.path); outState.putString("installer", installerFile?.path); outState.putString("output", outputFolder?.path)
        outState.putString("volume", label.text.toString()); outState.putString("filter", search.text.toString())
        super.onSaveInstanceState(outState)
    }
    override fun onDestroy() { handler.removeCallbacks(poll); super.onDestroy() }
    override fun onStart() { super.onStart(); if (::status.isInitialized) { handler.removeCallbacks(poll); tick() } }
    override fun onStop() { handler.removeCallbacks(poll); super.onStop() }
    private fun requestExit() {
        if (Jobs.busy) confirm("The operation continues in the foreground notification. Leave this screen?") { finish() }
        else if (Jobs.project?.dirty == true) confirm("Close and discard the in-memory edit plan? The source ISO is unchanged.") { Jobs.project = null; finish() }
        else finish()
    }
    @Deprecated("Legacy back handling") override fun onBackPressed() = requestExit()
}
