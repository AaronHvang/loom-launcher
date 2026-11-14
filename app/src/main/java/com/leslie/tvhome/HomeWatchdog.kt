/**
 * @author aaronhuang
 * Loom Launcher v3.0.00 原创实现。看门狗：只按「包 + 具体 Activity 类名」精确识别原厂桌面
 * FallbackHome，不会误伤进入系统设置等正常路径，自写，非 Tigris / Aerial 移植。
 */
package com.leslie.tvhome

import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log

/**
 * Brings Tigris back when the stock home reaches the front, without the accessibility service.
 *
 * This firmware pins Home on its own FallbackHome: a third-party apk that declares HOME is not even
 * returned by a HOME query, and `set-home-activity` rejects it, so declaring HOME cannot help. The
 * guard is the only thing that puts Tigris on the Home key, and it is fragile here: once the
 * accessibility binding goes DEAD the enabled setting stays written but the manager reports
 * `services:{}` and nothing short of a reboot revives it.
 *
 * So the notification listener (which Android rebinds right after its process dies) also drives this
 * poll: it reads which window reached the foreground from usage stats, and if that is the stock home
 * it starts Tigris itself. Background activity starts are still allowed on Android 9, so this path
 * keeps working when the guard cannot.
 */
object HomeWatchdog {
    private const val TAG = "TigrisGuard"
    private const val POLL_MS = 1_500L
    private const val HOME_REFRESH_MS = 60_000L
    private const val FRONT_LOOKBACK_MS = 60_000L
    private const val BRING_BACK_GAP_MS = 2_000L

    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var app: Context? = null
    /**
     * Launcher screens, keyed by package, valued by the activities that really are the launcher.
     *
     * Package alone is not enough on this firmware: a HOME query returns `com.android.tv.settings`,
     * because the only HOME candidate it ships is `FallbackHome`. Matching the package alone made
     * every real settings screen look like "the stock launcher came back", so the watchdog yanked
     * the user out of system settings within a poll or two. Compare the component, exactly like
     * `HomeGuardService` already does.
     */
    private var homes: Map<String, Set<String>> = emptyMap()
    private var homesAt = Long.MIN_VALUE / 2
    private var lastBringAt = Long.MIN_VALUE / 2

    /** While set, the stock launcher is somewhere the user chose to be; leave it alone. */
    @Volatile
    private var allowStockUntil = 0L

    fun start(ctx: Context) {
        app = ctx.applicationContext
        if (running) return
        running = true
        handler.postDelayed(poll, POLL_MS)
    }

    /** Seconds-by-the-hour style grace, matching what the guard's own stock visit gets. */
    fun allowStock(ms: Long) {
        allowStockUntil = SystemClock.uptimeMillis() + ms
    }

    /** The user is back on Tigris, so an earlier leave-the-stock-launcher grace no longer applies. */
    fun onHomeResumed() {
        allowStockUntil = 0L
    }

    private val poll = object : Runnable {
        override fun run() {
            handler.postDelayed(this, POLL_MS)
            val ctx = app ?: return
            if (!Guard.guardOn(ctx) || !Guard.isUserUnlocked(ctx)) return
            if (HomeActivity.inFront) return
            if (ctx.getSystemService(PowerManager::class.java)?.isInteractive != true) return
            if (SystemClock.uptimeMillis() < allowStockUntil) return
            refreshHomes(ctx)
            val (pkg, cls, at) = front(ctx) ?: return
            val launcherScreens = homes[pkg] ?: return
            // Empty class list would mean the query only gave us a package; keep the old, coarse
            // behaviour there so a firmware we have not seen yet still gets covered.
            if (launcherScreens.isNotEmpty() && cls !in launcherScreens) return
            // Only act on a stock-home window that came to the front after our last attempt, so
            // the repeated usage events that lag behind the relaunch cannot loop the screen.
            if (at <= lastBringAt) return
            val now = SystemClock.uptimeMillis()
            if (now - lastBringAt < BRING_BACK_GAP_MS) return
            lastBringAt = now
            Log.i(TAG, "stock home $pkg/$cls in front without the guard; bringing Tigris back")
            runCatching { ctx.startActivity(HomeActivity.bringBack(ctx)) }
                .onFailure { Log.w(TAG, "could not bring the home screen back", it) }
        }
    }

    private fun refreshHomes(ctx: Context) {
        val now = SystemClock.uptimeMillis()
        if (homes.isNotEmpty() && now - homesAt < HOME_REFRESH_MS) return
        homesAt = now
        val pm = ctx.packageManager
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val listed = runCatching {
            pm.queryIntentActivities(home, PackageManager.MATCH_DEFAULT_ONLY)
                .map { it.activityInfo.packageName to it.activityInfo.name }
        }.getOrDefault(emptyList())
        val resolved = runCatching {
            pm.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
        }.getOrNull()?.let { listOf(it.packageName to it.name) }.orEmpty()
        val found = (listed + resolved)
            .filter { it.first != ctx.packageName }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, classes) -> classes.toSet() }
        // A HOME query can miss launchers that a firmware starts by component instead of by filter;
        // fold the catalogue in so the watchdog agrees with the guard about what counts as stock.
        val catalogue = StockHomeCatalog.lowPriorityHomes + StockHomeCatalog.unfilteredHomes
            .mapValues { (_, activities) -> activities.firstOrNull().orEmpty() }
        val merged = found.toMutableMap()
        catalogue.forEach { (pkg, cls) ->
            if (cls.isNotEmpty()) merged[pkg] = merged[pkg].orEmpty() + cls
        }
        homes = merged
    }

    private fun front(ctx: Context): Triple<String, String, Long>? {
        if (!Guard.usageStatsAllowed(ctx)) return null
        return runCatching {
            val stats = ctx.getSystemService(UsageStatsManager::class.java) ?: return null
            val end = System.currentTimeMillis()
            val events = stats.queryEvents(end - FRONT_LOOKBACK_MS, end) ?: return null
            var last: Triple<String, String, Long>? = null
            val event = android.app.usage.UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                @Suppress("DEPRECATION")
                if (event.eventType == android.app.usage.UsageEvents.Event.MOVE_TO_FOREGROUND &&
                    !event.className.isNullOrEmpty()
                ) {
                    last = Triple(event.packageName, event.className, event.timeStamp)
                }
            }
            last
        }.getOrNull()
    }
}
