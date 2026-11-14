# Third-party notices

- **Inter** typeface (`app/src/main/assets/inter.ttf`) — Copyright (c) 2016 The Inter Project Authors, SIL Open Font License 1.1. Full text: `app/src/main/assets/inter-OFL.txt`.
- **Material Icons** (vector paths in `app/src/main/res/drawable/ic_*.xml`) — Copyright Google LLC, Apache License 2.0, https://github.com/google/material-design-icons.
- **dadb** (build dependency) — Copyright mobile.dev, Apache License 2.0.
- **AndroidX Media3 ExoPlayer** (build dependency) — Copyright The Android Open Source Project, Apache License 2.0.
- **NanoHTTPD** (build dependency) — Copyright (c) 2012-2013 by Paul S. Hawke, 2001,2005-2013 by Jarno Elonen, 2010 by Konstantinos Togias, BSD 3-Clause License.
- **ZXing core** (build dependency) — Copyright ZXing authors, Apache License 2.0.
- **Aerial** (https://github.com/pengchujin/aerial-tv) — MIT License, Copyright (c) 2026 pengchujin. Tigris ports its home guard and revival (`Guard.kt`, `HomeGuardService.kt`, `RevivalSync.kt`, `StockHomeCatalog.kt`), including the later Home-key broadcast, Xiaomi pause bounce, boot and wake checks, vendor HOME categories, usage-stats fallback, deaf-binding recovery, sync-adapter revival and Direct Boot handling. Also Xiaomi device details (`tv/XiaomiAdapter.kt`, `AppRepo.kt`), the phone page (`PhoneServer.kt`, `assets/web/index.html`, restyled), `tools/tcast-push.py`, and the aerial film catalogue `app/src/main/assets/aerials.json` (addresses and place names from Apple's public tvOS aerial resources; the films themselves stream from Apple and are not included).
- **open-tv** (https://github.com/luckfunc/open-tv) — MIT License, Copyright (c) 2026 luckfunc (OpenTV modifications) and Copyright (c) 2026 pengchujin. Tigris ports the optional persistent Home-key filter (`HomeKeyFilterPolicy.kt`, the “持续过滤主页键” setting): Android 12 and newer, off by default, not enabled on Xiaomi, with a warning that some apps may see a press twice.
- **Apple Root CA** (`app/src/main/res/raw/apple_root_ca.pem`) — Apple's public root certificate, trusted only for `sylvan.apple.com`, which serves the aerial films.


## 2.0.4 bundled presentation assets

The project owner supplied `app/src/main/res/raw/default_intro.mp4` (Apple TV
startup animation, 1080p) and `app/src/main/res/drawable-nodpi/default_settings_bg.png`
(Apple-branded settings artwork) for bundling. Apple names and logos remain
their owners' trademarks; these files are not covered by Tigris's source-code
license. Tigris is independent and not endorsed by Apple. User-uploaded videos
remain the responsibility of their uploader and retain their original rights.

The website's muted startup preview uses a compressed excerpt of this
owner-supplied clip for project documentation. It is not covered by Tigris's
source-code license and should not be republished without permission.

The website comparison animates an owner-supplied screenshot of a Chinese-market
TV launcher. It is not an interaction recording or a same-device before/after
test. Depicted brands and media retain their respective rights.

The aerial preview records the owner's television playing the Apple-hosted
screensaver. The app streams aerials and does not bundle the films.


---

## Code attribution inventory (3.0.00)

The app was renamed **Loom Launcher** in 3.0.00 (package id unchanged:
`com.leslie.tvhome`). This inventory records, file by file, how much of
the shipped source is Tigris-original, authored by **aaronhuang** in this
fork, or ported from upstream repositories.

**Authors:**
- **Tigris (lesnolie)** — project owner, upstream repository
  <https://github.com/lesnolie/Tigris>, MIT. Created the tvOS-style home,
  Liquid Glass material system, Control Center layout, dock, settings,
  frame policy, tile grid, boot animation, screensaver scope, stock-home
  detection, TV control adapter layer, and the home-guard protocol.
- **aaronhuang** — Loom Launcher 3.0.00 fork author. Authored Top Shelf
  (all feeds: ZSpace Emby, QQ音乐 official session, 网页电视, XTune
  self-bundled session, Bolt IPTV random channel + `ProviderBridge`, custom
  JSON feed), XTune desktop lyric roll inside the Top Shelf, Bolt IPTV
  live MPEG-TS stream played directly in the Top Shelf ExoPlayer, the fork's
  GuardJob/KeeperService/Watchdog/BootIntroGate/ServiceRecovery chain
  (tuned for the local Formovie FMProjA2 Android 9 firmware with precise
  `FallbackHome` stock-desktop detection), and fully rewrote the Liquid
  Glass pipeline (ControlCenter, Glass, GlassMaterial, GlassInk,
  GlassSurface, MovingGlass, DockGlassFallback). Glass code references
  only a handful of numbers from the kubai-liquid-glass skill; every
  pixel loop, shader path and animation is independently written here.
- **Aerial (pengchujin)** and **open-tv (luckfunc)** — protocol/skeleton
  code ported under MIT (see below). The ports themselves have one correct
  answer and are annotated per file.

Method: file-level attribution counted in lines of Kotlin under
`app/src/main/java` (67 files, 14,862 lines at 3.0.00), measured with
`wc -l`. It is not a line-by-line diff against the upstream repositories.

| Group | Files | Lines | Share |
|---|---|---|---|
| **aaronhuang original (this fork)** | 14 | ≈4,700 | ≈31.6% |
| Tigris original (upstream) | 43 | ≈8,100 | ≈54.5% |
| Ported from Aerial | 7 | ≈2,078 | 14.0% |
| Ported from open-tv | 1 | 79 | 0.5% |
| Adapted from Aerial (`Aerials.kt`) | 1 | 231 | 1.6% |

**aaronhuang-authored files (full):**
`Shelf.kt`, `ShelfJson.kt`, `KeeperService.kt`, `BootIntroGate.kt`,
`HomeWatchdog.kt`, `ServiceRecovery.kt`, `ControlCenter.kt`, `Glass.kt`,
`GlassMaterial.kt`, `GlassInk.kt`, `GlassSurface.kt`, `MovingGlass.kt`,
`DockGlassFallback.kt`. Plus substantial sections of `HomeActivity.kt`
(`boltPlayer` live-embed pipeline, `shelfLyric*` roll-out, focused shelf
refresh policy, play/pause idle detection).

**Glass pipeline note.** The visual recipe numbers from the
[kubai-liquid-glass](https://github.com/kubai087/glasswork) skill
(refraction exponent 2.6, rim width `min(40 px, short side / 3.5)`,
lower-edge dark line) are used. Everything else — the bitmap sampling,
per-surface texture capture, pixel shader paths, rim darkening curve,
moving lens, plain-dark fallback, and ControlCenter two-mode dispatch —
is rewritten here.

Ported from Aerial / open-tv, file by file:

| File | Lines | Source |
|---|---|---|
| `HomeGuardService.kt` | 616 | Aerial |
| `PhoneServer.kt` | 459 | Aerial |
| `Guard.kt` | 380 | Aerial |
| `AppRepo.kt` | 338 | Aerial |
| `RevivalSync.kt` | 113 | Aerial |
| `StockHomeCatalog.kt` | 105 | Aerial |
| `tv/XiaomiAdapter.kt` | 67 | Aerial |
| `HomeKeyFilterPolicy.kt` | 79 | open-tv |
| `Aerials.kt` | 231 | Aerial catalogue parsing, rewritten to this app's model |

What the port covers is protocol and skeleton work that has one correct
answer: ADB forwarding and guard start-up, stock-home detection, the
phone page's transport, app list and icon plumbing, Xiaomi device
details. **Everything a user sees or feels** — the home screen layout,
the glass material and control centre, the boot animation, wallpapers
and screensaver, the settings pages, the frame policy, and this
firmware's guard recovery policy — is written in this project; the
fork additionally rewrites the whole glass pipeline (see above), adds
all Top Shelf feeds, the Bolt/XTune shelf extensions, and the fork's
own guard-job/watchdog/recovery chain.

Bundled data and assets that are not original work: `assets/aerials.json`
(Aerial catalogue), `assets/inter.ttf` and `assets/welcome/*` typefaces (SIL
OFL, full texts bundled), `assets/web/index.html` and `assets/web/i18n.js`
(restyled from Aerial's phone page), and the vector icon paths listed above.
Third-party libraries in `classes.dex` (AndroidX, dadb, Media3, NanoHTTPD,
ZXing, Kotlin runtime) are build dependencies, not ported source.

---

## Liquid glass rim figures

The rim of the dock glass uses numbers published by the
[kubai-liquid-glass](https://github.com/kubai087/glasswork) skill (MIT): refraction
exponent 2.6, rim width `min(40 px, short side / 3.5)`, and a dark line on the
lower edge. Only those figures are used. The pixel loop in
`DockGlassFallback.kt` is this project's own implementation and contains no code
from that project.
