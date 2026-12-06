# Loom Launcher

A tvOS-inspired launcher for Android TV, featuring a Liquid Glass Dock, adaptive Top Shelf content, a translucent Control Center, photographic wallpapers, and a photo-frame screensaver.

**Sample site:** [37ny4ivnxuxpq9qy7td.traesite.cn](https://37ny4ivnxuxpq9qy7td.traesite.cn/)

---

## Which APK should I install?

| TV / platform | First choice | When to switch |
|---|---|---|
| Sony BRAVIA / Stock Android TV / Google TV | **Standard** | Guard only if firmware blocks HOME registration |
| Xiaomi Box / Redmi TV / PatchWall | **Guard** | OEM HOME steals focus — Guard flavor is required |
| TCL / VIDAA / Coocaa | **Guard** | Firmware rejects third-party HOME category |
| Formovie FMProjA2 (Android 9) | **Guard** | Verified on-device |
| Other Android 9+ boxes | Try Standard first | Fall back to Guard if HOME is intercepted |

> **Why two builds?** Standard declares `CATEGORY_HOME` so the system HOME key routes directly to us. Guard has no HOME declaration — it uses AccessibilityService + UsageStatsManager to silently retake focus, which is the only option on Chinese TV skins that block third-party HOME registration.

---

## v3.0.00 highlights

### XTune / Bolt IPTV adaptive Top Shelf

Move focus to the XTune or Bolt IPTV tile on the Dock — the top half switches instantly:

- **XTune (com.qqmusictv.tv)** — MediaSession artwork + lyric marquee
- **Bolt IPTV (io.opentv.live)** — Random channel MPEG-TS streamed directly into the Top Shelf ExoPlayer

Release APK ships with these two sources only. Debug builds also expose Zspace, Bilibili, Douyu etc. for development convenience.

### HOME-key takeover architecture

Three-layer defense covering all major Chinese TV firmware:

1. **HOME role** — Standard flavor declares `CATEGORY_HOME`; the system resolver routes HOME directly to us.
2. **HomeGuardService** — AccessibilityService watches `TYPE_WINDOW_STATE_CHANGED` and pulls focus back the instant a stock HOME appears.
3. **RevivalListener** — Xiaomi's firmware force-stops all third-party apps during standby; the NotificationListenerService gets auto-rebound by the system and restarts us.

Verified on: Xiaomi PatchWall / TCL / VIDAA / Coocaa Android 11 / Formovie FMProjA2 / Sony BRAVIA.

### Liquid Glass v2

Pure-CPU baked liquid glass — every glass panel is a static bitmap, zero GPU pressure.

### Formovie FMProjA2 patches

- HomeWatchdog — standalone UsageStatsManager watchdog that keeps running even if AccessibilityService dies.
- Guard rebind — write-empty-then-write-back on `ENABLED_ACCESSIBILITY_SERVICES` to force a fresh bind.
- bootRevive — FallbackHome starts during boot animation before AccessibilityService connects; take HOME directly after bind instead of waiting for a window event.

---

## Install

```bash
# Standard flavor
adb install loom-v3.0.00-standard.apk

# Guard flavor (plus one-time permissions)
adb install loom-v3.0.00-guard.apk
adb shell settings put secure enabled_accessibility_services com.leslie.tvhome/com.leslie.tvhome.HomeGuardService
adb shell settings put secure accessibility_enabled 1
adb shell appops set com.leslie.tvhome WRITE_SECURE_SETTINGS allow
adb shell appops set com.leslie.tvhome GET_USAGE_STATS allow
```

---

## License

MIT License. See `LICENSE` and `THIRD_PARTY_NOTICES.md` for upstream attribution.

Package: `com.leslie.tvhome` (overwrite-install compatible)
Android minSdk: 28 (Android 9)
Target: 34 (Android 14)
