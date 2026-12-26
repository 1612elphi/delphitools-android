package com.delphi.delphitools.settings

import android.app.Activity
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import com.delphi.delphitools.MainActivity
import com.delphi.delphitools.R
import com.delphi.delphitools.shell.ShellStores
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

private const val TAG = "BackgroundJob"

/**
 * dt-ios BackgroundJob: a job the person started, from its first step to its end. A foreground service keeps it running
 * after the app leaves the screen, with its progress, the time left and Cancel in a notification; without permission for
 * notifications it runs unseen. It also holds the screen, plays the sound and sends the notification at the end.
 * Main thread, except [report]. [onStop] cancels the work: Cancel in the notification, or the system's time limit.
 * A [download] of a model lets the screen sleep and ends without a sound or a notification.
 * [media]: the job converts audio or video, which has its own service type from Android 15.
 */
class BackgroundJob(context: Context, private val file: String, private val onStop: () -> Unit, internal val download: Boolean = false, internal val media: Boolean = false) {
    private val application = context.applicationContext as Application

    // latest recent is open
    private val tool = ShellStores.of(application).recentTools.firstOrNull()
    internal val title = if (download) "Downloading model" else tool?.name ?: "delphitools"
    internal val icon = if (download) R.drawable.pencil_download else tool?.icon ?: R.drawable.pencil_hourglass
    private val release = if (download) ({}) else JobEffects.hold()
    private val main = Handler(Looper.getMainLooper())
    private val samples = ArrayDeque<Pair<Long, Double>>()
    private var submitted = false
    private var over = false

    @Volatile
    internal var fraction = 0.0
        private set
    internal var timeLeft: String? = null
        private set
    internal val text get() = listOfNotNull(timeLeft?.let { "$it left" }, file).joinToString(" · ")

    private val tick = object : Runnable {
        override fun run() {
            submit()
            estimate()
            JobService.refresh()
            main.postDelayed(this, TICK_MS)
        }
    }

    // no later service start
    private val leaving = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityPaused(activity: Activity) = submit()
        override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    init {
        application.registerActivityLifecycleCallbacks(leaving)
        main.postDelayed(tick, DELAY_MS)
    }

    /** 0 to 1; a lower value than before is ignored. Any thread. */
    fun report(value: Double) {
        fraction = max(fraction, value.coerceIn(0.0, 1.0))
    }

    fun end(outcome: JobEffects.Outcome) {
        if (over) return
        over = true
        main.removeCallbacks(tick)
        application.unregisterActivityLifecycleCallbacks(leaving)
        release()
        if (!download) JobEffects.ended(application, outcome, title, icon)
        if (submitted) JobService.remove(this)
    }

    internal fun stop() {
        onStop()
        end(JobEffects.Outcome.Cancelled)
    }

    private fun submit() {
        if (submitted || over) return
        submitted = true
        JobService.add(application, this)
    }

    private fun estimate() {
        val now = SystemClock.elapsedRealtime()
        val fraction = fraction
        // model load skews rate
        if (fraction <= 0.15 || samples.lastOrNull()?.let { now - it.first < SAMPLE_MS } == true) return
        while (samples.size > 5) samples.removeFirst()
        samples.addLast(now to fraction)
        val (time, start) = samples.first()
        timeLeft(start, fraction, (now - time) / 1000.0)?.let { timeLeft = timeText(it) }
    }

    companion object {
        // skip quick exports
        private const val DELAY_MS = 1500L
        private const val TICK_MS = 1000L
        private const val SAMPLE_MS = 5000L

        /** Seconds left at the rate from [start] to [fraction]; rounded up to ten seconds under a minute, else to minutes. Null without progress. */
        internal fun timeLeft(start: Double, fraction: Double, elapsed: Double): Int? {
            if (fraction <= start || elapsed <= 0) return null
            val left = (1 - fraction) / (fraction - start) * elapsed
            if (left >= 86_400) return null
            val step = if (left < 60) 10.0 else 60.0
            return max(step, ceil(left / step) * step).toInt()
        }

        internal fun timeText(seconds: Int): String = when {
            seconds < 60 -> "$seconds sec"
            seconds < 3600 -> "${seconds / 60} min"
            else -> "${(seconds / 3600.0).roundToInt()} hr"
        }
    }
}

/** The foreground service of every running [BackgroundJob]; its notification shows the latest one. */
class JobService : Service() {
    private var wake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = this
        wake = getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "delphitools:job")?.apply {
            acquire(WAKE_LIMIT_MS)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == CANCEL) jobs.lastOrNull()?.stop()
        val job = jobs.lastOrNull()
        if (job == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        // refused once in background
        runCatching { startForeground(NOTIFICATION, notification(job), types()) }.onFailure {
            Log.w(TAG, "no foreground service", it)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    // api 35: six-hour limit
    override fun onTimeout(startId: Int, fgsType: Int) {
        jobs.toList().forEach(BackgroundJob::stop)
        stopSelf()
    }

    override fun onDestroy() {
        running = null
        shown = null
        wake?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }

    private fun notification(job: BackgroundJob): Notification {
        val percent = (job.fraction * 100).toInt()
        shown = Triple(job, percent, job.text)
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val cancel = PendingIntent.getService(this, 0, Intent(this, JobService::class.java).setAction(CANCEL), PendingIntent.FLAG_IMMUTABLE)
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(job.icon)
            .setContentTitle(job.title)
            .setContentText(job.text)
            .setContentIntent(open)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(R.drawable.pencil_x, "Cancel", cancel)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            builder.setStyle(NotificationCompat.ProgressStyle().setProgress(percent)).setRequestPromotedOngoing(true).setShortCriticalText("$percent%")
        } else {
            builder.setProgress(100, percent, percent == 0)
        }
        return builder.build()
    }

    companion object {
        private const val CHANNEL = "running-jobs"
        private const val NOTIFICATION = 2
        private const val CANCEL = "cancel"
        private const val WAKE_LIMIT_MS = 6 * 3_600_000L
        private val jobs = mutableListOf<BackgroundJob>()
        private var running: JobService? = null
        private var shown: Triple<BackgroundJob, Int, String>? = null

        private fun types() = jobs.fold(0) { types, job ->
            types or if (job.media && Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            }
        }

        internal fun add(context: Context, job: BackgroundJob) {
            context.getSystemService(NotificationManager::class.java)
                ?.createNotificationChannel(NotificationChannel(CHANNEL, "Running jobs", NotificationManager.IMPORTANCE_LOW))
            jobs += job
            // no start from background
            runCatching { context.startService(Intent(context, JobService::class.java)) }.onFailure { Log.w(TAG, "no service", it) }
        }

        internal fun remove(job: BackgroundJob) {
            jobs -= job
            if (jobs.isEmpty()) running?.stopSelf() else refresh()
        }

        internal fun refresh() {
            val service = running ?: return
            val job = jobs.lastOrNull() ?: return
            if (shown == null || shown == Triple(job, (job.fraction * 100).toInt(), job.text)) return
            service.getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION, service.notification(job))
        }
    }
}
