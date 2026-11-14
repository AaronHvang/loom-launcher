package com.leslie.tvhome.tv

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log

/**
 * Fengmi (峰米) laser TVs. The firmware ships droidlogic TV inputs but registers no
 * activity for the standard ACTION_VIEW passthrough URI ("unable to resolve Intent"),
 * so [AndroidAdapter.setInput] silently does nothing there. Fengmi's own player
 * (com.formovie.tvinput/.MainActivity) tunes a passthrough URI without permission
 * checks, so opening it explicitly with the input's passthrough URI is the one
 * working path (verified on FMProjA2, Android 9).
 */
class FormovieAdapter(ctx: Context) : AndroidAdapter(ctx) {
    override fun matches() = isFengmi() || installed("com.formovie.tvinput")

    /** Fengmi's firmware maps hardware volume 0-30 onto AudioManager 0-15, so its OSD shows 2× the level we read. */
    override val volumeDisplayScale: Int get() = 2

    /** Fengmi's player takes the passthrough URI straight to that HDMI port. */
    override fun setInput(i: Input) {
        val direct = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(i.uri))
        direct.setComponent(ComponentName("com.formovie.tvinput", "com.formovie.tvinput.MainActivity"))
        if (start(direct)) return
        // Fall back to Fengmi's own input picker rather than doing nothing.
        val picker = Intent().setComponent(ComponentName("com.formovie.fmmediaselect", "com.formovie.fmmediaselect.MainActivity"))
        if (!start(picker)) Log.w(TAG, "fengmi input fallback failed for ${i.uri}")
    }

    companion object {
        private const val TAG = "TvControls"
        fun isFengmi() = listOf(Build.MANUFACTURER, Build.BRAND).any { it.equals("Fengmi", true) }
    }
}
