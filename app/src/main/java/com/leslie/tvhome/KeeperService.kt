/**
 * @author aaronhuang
 * Loom Launcher v3.0.00 原创实现。常驻前台通知 + 守护心跳（GuardJob 15 min 周期、persisted、
 * 多层恢复链路），针对本固件（峰米 Formovie FMProjA2 Android 9）的守护恢复策略全部自写，
 * 非 Tigris / Aerial 移植。
 */
package com.leslie.tvhome

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.UserManager
import android.provider.Settings
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Keeps the launcher process alive, cleans memory when the TV goes to
 * standby (the remote's power key only turns the screen off) and on a timer.
 */
class KeeperService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var prefs: Prefs
    @Volatile private var screenEvent = 0

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val event = ++screenEvent
            if (i.action == Intent.ACTION_SCREEN_ON) {
                // Coming back from standby is the cheapest moment to prove the guard still works:
                // the firmware may have reaped the process or dropped the accessibility binding
                // while the screen was off. Repair here instead of waiting for the next job tick.
                main.post {
                    runCatching { Guard.rebindIfStalled(this@KeeperService) }
                    runCatching { HomeWatchdog.start(this@KeeperService) }
                }
                GuardLog.writeLater(this@KeeperService, "screen on: guard re-check")
                return
            }
            if (i.action != Intent.ACTION_SCREEN_OFF) return
            if (prefs.shutdownOnPowerKey && prefs.adbAuthorized) {
                worker.execute {
                    LocalAdb.shutdownFromPowerButton(applicationContext) {
                        screenEvent == event && prefs.shutdownOnPowerKey
                    }
                }
            } else if (prefs.cleanOnStandby) {
                runClean(spareForeground = false)
            }
        }
    }

    /** Xiaomi switches ADB debugging off on wake; with [Prefs.keepAdb] it goes straight back on. */
    private val adbObserver = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) = Guard.ensureAdb(this@KeeperService)
    }

    private val periodic = object : Runnable {
        override fun run() {
            runClean(spareForeground = true)
            // The in-process timer is the second line of defence: it dies with the process, so it
            // only has to keep the guard honest while we are alive.
            runCatching { Guard.rebindIfStalled(this@KeeperService) }
            runCatching { HomeWatchdog.start(this@KeeperService) }
            GuardLog.writeLater(this@KeeperService, "periodic guard re-check")
            schedule()
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, I18n.text(R.string.i18n_keeperservice_001), NotificationManager.IMPORTANCE_MIN))
        startForeground(1, Notification.Builder(this, CH)
            .setSmallIcon(R.drawable.ic_memory)
            .setContentTitle(I18n.text(R.string.i18n_keeperservice_002))
            .setContentText(I18n.text(R.string.i18n_keeperservice_003))
            .build())
        registerReceiver(screenOff, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        })
        contentResolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ADB_ENABLED), false, adbObserver)
        Guard.ensure(this)
        // 手机管理页随守护服务常驻，电视在播任何 App 时地址都能打开。
        Thread { runCatching { PhoneServer.start(this) } }.start()
        // START_STICKY may revive us without rebinding the enabled accessibility service.
        main.postDelayed({ Guard.rebindIfStalled(this) }, 5_000)
        schedule()
        // Re-arm the cross-process heartbeat: a force-stop or a firmware clean also drops pending
        // jobs, and this is the only entry point that survives us being reaped during standby.
        GuardJob.schedule(this)
        GuardLog.writeLater(this, "keeper up")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_RESCHEDULE) schedule()
        return START_STICKY
    }

    private fun schedule() {
        main.removeCallbacks(periodic)
        val h = prefs.cleanIntervalHours
        if (h > 0) main.postDelayed(periodic, h * 3_600_000L)
    }

    private fun runClean(spareForeground: Boolean) {
        val pm = getSystemService(PowerManager::class.java)
        val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tvhome:clean").apply { acquire(30_000) }
        worker.execute {
            try {
                val fg = if (spareForeground) Cleaner.foregroundPackage(this) else null
                Cleaner.clean(this, fg, automatic = true)
            } finally {
                if (wl.isHeld) wl.release()
            }
        }
    }

    override fun onDestroy() {
        screenEvent++
        unregisterReceiver(screenOff)
        contentResolver.unregisterContentObserver(adbObserver)
        main.removeCallbacksAndMessages(null)
        worker.shutdown()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CH = "keeper"
        const val ACTION_RESCHEDULE = "reschedule"

        fun start(ctx: Context, action: String? = null) {
            ctx.startForegroundService(Intent(ctx, KeeperService::class.java).setAction(action))
        }
    }
}

/**
 * System-level heartbeat for the home guard.
 *
 * Removing the update chain also removed the only JobScheduler entry point this app had
 * (`Updates`, job 24001, every six hours). That job was incidentally waking the process, which is
 * what re-ran `Guard.ensure`, `Guard.rebindIfStalled` and `HomeWatchdog.start` after the firmware
 * reaped us during standby. Without it a killed process never came back, so Home stayed on the
 * stock launcher until the app was opened by hand. This job is that heartbeat, owned by the guard
 * and nothing else: four idempotent calls, no network, no user-visible effect.
 */
class GuardJob : JobService() {
    override fun onStartJob(params: JobParameters?): Boolean {
        val c = applicationContext
        Thread {
            val wasBound = HomeGuardService.isRunning
            // A running job proves the process is alive; starting the keeper is best effort on
            // Android 8+ background limits, so a refusal must not abort the repair below.
            runCatching { KeeperService.start(c) }
            val ensured = runCatching { Guard.ensure(c) }.getOrDefault(false)
            runCatching { Guard.rebindIfStalled(c) }
            runCatching { HomeWatchdog.start(c) }
            GuardLog.write(c, "tick bound=$wasBound ensure=$ensured")
            jobFinished(params, false)
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean = true

    companion object {
        private const val JOB_ID = 24101
        private const val PERIOD_MS = 15 * 60 * 1000L

        fun schedule(c: Context) {
            val scheduler = c.getSystemService(JobScheduler::class.java) ?: return
            if (scheduler.getPendingJob(JOB_ID) != null) return
            val info = JobInfo.Builder(JOB_ID, ComponentName(c, GuardJob::class.java))
                .setPeriodic(PERIOD_MS)
                .setPersisted(true)
                .build()
            runCatching { scheduler.schedule(info) }
                .onSuccess { GuardLog.write(c, "heartbeat armed: ${PERIOD_MS / 60_000} min") }
                .onFailure { GuardLog.write(c, "heartbeat failed: $it") }
        }
    }
}

/**
 * Ring buffer of guard events in `filesDir/guard.log`.
 *
 * Logcat dies with the TV, which is exactly when a lost Home key has to be explained. The last
 * [MAX_LINES] events stay on disk so the timeline survives a power-off.
 */
object GuardLog {
    private const val MAX_LINES = 200
    private val stamp = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    fun write(c: Context, message: String) {
        runCatching {
            val file = File(c.filesDir, "guard.log")
            val line = stamp.format(Date()) + " " + message
            val kept = (if (file.exists()) file.readLines() else emptyList()).takeLast(MAX_LINES - 1)
            file.writeText((kept + line).joinToString("\n") + "\n")
        }
    }

    /** Same as [write], off the caller's thread: broadcast and timer callbacks land on main. */
    fun writeLater(c: Context, message: String) {
        val app = c.applicationContext
        Thread { write(app, message) }.start()
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val action = i.action
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_LOCKED_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        Log.i("TigrisBoot", "onReceive: action=$action")

        // Boot completed + unlocked: bring the keeper and the guard up, and let the guard decide
        // whether to take Home (it looks at what is in front first, so HDMI-CEC is left alone).
        fun revive() {
            KeeperService.start(c)
            GuardJob.schedule(c)
            GuardLog.writeLater(c, "boot revive: $action")
            // Formovie (Android 9) only binds non-directBootAware accessibility services once the
            // user is unlocked; its early attempt logs "Ignoring non-encryption-aware service" and
            // never retries. Clearing and re-writing the same value forces AccessibilityManagerService
            // to re-evaluate and bind, which is what actually calls onServiceConnected here.
            runCatching {
                Guard.bootRevive = true
                val me = ComponentName(c, HomeGuardService::class.java).flattenToString()
                val resolver = c.contentResolver
                Settings.Secure.putString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, "")
                Settings.Secure.putString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, me)
                Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
                Log.i("TigrisGuard", "touched accessibility list after boot")
            }.onFailure { Log.w("TigrisBoot", "touch failed", it) }
            Guard.ensure(c)
            if (action == Intent.ACTION_BOOT_COMPLETED) HomeGuardService.onBootCompleted()
        }

        if (Guard.isUserUnlocked(c)) { revive(); return }
        // Direct Boot: credential storage is still locked. Poll for unlock instead of giving up, so
        // the firmware's boot window is still caught on this TV.
        val handler = Handler(Looper.getMainLooper())
        val startedAt = SystemClock.elapsedRealtime()
        val poll = object : Runnable {
            override fun run() {
                val unlocked = runCatching {
                    c.getSystemService(UserManager::class.java).isUserUnlocked
                }.getOrDefault(false)
                if (unlocked) {
                    revive()
                } else if (SystemClock.elapsedRealtime() - startedAt < 120_000) {
                    handler.postDelayed(this, 3_000)
                } else {
                    revive() // fallback: try anyway after the boot window
                }
            }
        }
        handler.post(poll)
    }
}
