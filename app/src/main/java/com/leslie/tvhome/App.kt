package com.leslie.tvhome

import android.app.Application
import android.os.UserManager

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        ScreensaverScope.register(this)
        I18n.initialize(this)
        // Context only — no prefs access here, so it is safe before unlock. It must run even in
        // the direct-boot start, because onCreate runs once per process: skipping it left
        // Shelf.ctx null for the whole boot-time process and every context-backed shelf source
        // (极空间/媒体库、QQ音乐) silently returned empty until the process was restarted.
        Shelf.init(this)
        // The guard is directBootAware, so this app starts before the user is unlocked
        // (Formovie boots into FallbackHome with no credentials to unlock). SharedPreferences
        // live in credential-encrypted storage and throw until then; the system re-binds the
        // accessibility service after unlock, which runs onCreate again. Skipping here keeps
        // the early bind from crashing (a crash in onCreate means the guard never gets
        // onServiceConnected, and AccessibilityManagerService retries the bind forever).
        if (!getSystemService(UserManager::class.java).isUserUnlocked) return
        // The guard's own heartbeat. The removed update chain used to schedule a six-hour job, and
        // that was the only thing waking this process after standby; without it a reaped process
        // stayed dead and the Home key fell back to the stock launcher.
        GuardJob.schedule(this)
    }
}
