package org.ps2isobuilder.android

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.IBinder
import com.armsx2.next.NextIsoBuilder
import org.ncaanext.isobuilder.IsoProject
import java.io.File
import java.io.FileInputStream
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

object Jobs {
    @Volatile var review: com.armsx2.next.NextInstaller.Review? = null
    @Volatile var reviewOriginal: String? = null
    @Volatile var reviewInstaller: String? = null
    @Volatile var reviewOutput: String? = null
    @Volatile var project: IsoProject? = null
    @Volatile var busy = false
    @Volatile var status = "Open a PS2 DVD ISO. Changes stay in memory until you save a rebuilt copy."
    @Volatile var progress = -1
    @Volatile var result: String? = null
    @Volatile var error: String? = null
    @Volatile var request: String? = null
    var cancel = AtomicBoolean(false)
    @Synchronized fun start(context: Context, action: String, extras: Intent.() -> Unit = {}) {
        check(!busy) { "Finish or cancel the current operation first." }
        review = null; busy = true; status = "Starting…"; progress = -1; result = null; error = null
        cancel = AtomicBoolean(false); request = UUID.randomUUID().toString()
        try { context.startForegroundService(Intent(context, BuildService::class.java).setAction(action).putExtra("request", request).apply(extras)) }
        catch (e: Exception) { busy = false; request = null; throw e }
    }
}

class BuildService : Service() {
    private val worker = Executors.newSingleThreadExecutor()
    private var activeCancellation: AtomicBoolean? = null
    private var latestStartId = 0
    private var last = 0L; private var phase = ""
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("iso-jobs", "ISO operations", NotificationManager.IMPORTANCE_LOW))
    }
    private fun notification(): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val cancel = PendingIntent.getService(this, 1, Intent(this, BuildService::class.java).setAction("cancel"), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "iso-jobs").setSmallIcon(R.drawable.ic_builder).setContentTitle("PS2 ISO Builder")
            .setContentText(Jobs.status).setContentIntent(open).setOngoing(true)
            .setProgress(100, Jobs.progress.coerceAtLeast(0), Jobs.progress < 0)
            .addAction(Notification.Action.Builder(null, "Cancel", cancel).build()).build()
    }
    private fun update(p: NextIsoBuilder.Progress) {
        val now = System.nanoTime()
        if (p.phase == phase && now - last < 200_000_000 && (p.total <= 0 || p.done != p.total)) return
        last = now; phase = p.phase
        Jobs.status = p.phase + if (p.detail.isNotEmpty()) "\n${p.detail}" else ""
        Jobs.progress = if (p.total > 0) (p.done * 100 / p.total).toInt().coerceIn(0, 100) else -1
        getSystemService(NotificationManager::class.java).notify(22, notification())
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        if (intent?.action == "cancel") { Jobs.cancel.set(true); return START_NOT_STICKY }
        if (intent == null || intent.getStringExtra("request") != Jobs.request || !Jobs.busy) { stopSelf(); return START_NOT_STICKY }
        startForeground(22, notification())
        val cancellation = Jobs.cancel
        activeCancellation = cancellation
        worker.execute {
            try {
                fun path(key: String) = File(requireNotNull(intent.getStringExtra(key)) { "Missing $key" })
                val project = Jobs.project
                val output: File? = when (intent.action) {
                    "open" -> { Jobs.project = IsoProject.open(path("iso")); getSharedPreferences("builder", 0).edit().putString("lastIso", path("iso").absolutePath).apply(); null }
                    "folder" -> { Jobs.project = IsoProject.fromFolder(path("folder")); null }
                    "save" -> requireNotNull(project).rebuild(path("output"), requireNotNull(intent.getStringExtra("label")), ::update, cancellation::get)
                    "extract" -> requireNotNull(project).extract(requireNotNull(intent.getStringArrayListExtra("paths")), path("output"), ::update, cancellation::get)
                    "add-folder" -> { requireNotNull(project).addFolder(path("folder"), requireNotNull(intent.getStringExtra("destination"))); null }
                    "review" -> {
                        Jobs.review = null
                        val review = com.armsx2.next.NextInstaller.review(path("original"), path("installer"), ::update, cancellation::get)
                        Jobs.reviewOriginal = path("original").path; Jobs.reviewInstaller = path("installer").path; Jobs.reviewOutput = path("output").path
                        Jobs.review = review; null
                    }
                    "ncaa" -> {
                        com.armsx2.next.NextInstaller.build(path("original"), path("installer"), path("output"), ::update, cancellation::get, intent.getStringExtra("approval"))
                    }
                    "recover" -> { IsoProject.recover(path("output")); NextIsoBuilder.discardInterrupted(path("output")); null }
                    else -> error("Unknown operation")
                }
                Jobs.result = output?.absolutePath
                Jobs.status = when (intent.action) { "open", "folder" -> "Opened ${Jobs.project?.original?.name}"; "recover" -> "Interrupted jobs discarded; sources and completed ISOs retained."; "review" -> "Patch plan ready for review."; "add-folder" -> "Folder added to edit plan."; else -> "Complete\n${output?.absolutePath.orEmpty()}" }
                Jobs.progress = 100
            } catch (e: java.io.InterruptedIOException) { Jobs.status = "Cancelled. Source files are unchanged."; Jobs.progress = 0 }
            catch (e: Exception) { Jobs.error = e.message ?: e.javaClass.simpleName; Jobs.status = "Operation failed\n${Jobs.error}"; Jobs.progress = 0 }
            finally { android.os.Handler(mainLooper).post {
                synchronized(Jobs) {
                    Jobs.request = null; Jobs.busy = false
                    stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(latestStartId)
                }
            } }
        }
        return START_NOT_STICKY
    }
    override fun onTimeout(startId: Int, fgsType: Int) { Jobs.cancel.set(true); android.os.Handler(mainLooper).postDelayed({ stopSelf() }, 5000) }
    override fun onDestroy() { activeCancellation?.set(true); worker.shutdown(); super.onDestroy() }
}
