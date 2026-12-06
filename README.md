# Loom Launcher

把 Android TV 的桌面换成 tvOS 26 的样子：沉底的 Liquid Glass Dock、Top Shelf 式顶部内容、毛玻璃控制中心、风景照片背景和相框屏保。

**样品站：** [37ny4ivnxuxpq9qy7td.traesite.cn](https://37ny4ivnxuxpq9qy7td.traesite.cn/)

---

## 下载哪个安装包？按电视系统和固件选择

| 设备 / 系统 | 先选哪个包 | 什么时候换另一种 |
|---|---|---|
| Sony BRAVIA Android TV / Google TV | **标准版 Standard** | HOME 被固件阻拦时换 Guard |
| 小米盒子 / 红米 TV / PatchWall | **守护版 Guard** | 原厂 HOME 抢焦点的机器必须 Guard |
| 雷鸟 TCL / VIDAA / 酷开 | **守护版 Guard** | 原生 HOME 无法接管的固件 |
| 峰米 Formovie Android 9 | **守护版 Guard** | 已在 FMProjA2 实机验证 |
| 其他 Android 9+ 盒子 | 先试 Standard 不行换 Guard | — |

> **为什么有两个包？** Standard 声明 `CATEGORY_HOME`，让系统 HOME 键直接跳进来。Guard 不声明 HOME，改用 AccessibilityService + UsageStatsManager 后台接管，对付那些禁止第三方 HOME 注册的国产固件。

---

## v3.0.00 新功能

### XTune / Bolt IPTV 自适应 Top Shelf

Dock 上的焦点移到 XTune 或 Bolt IPTV 图标时，上半屏自动切换：

- **XTune（com.qqmusictv.tv）** — MediaSession 正在播放的封面 + 歌词滚屏
- **Bolt IPTV（io.opentv.live）** — 随机频道 MPEG-TS 直接在上半屏 ExoPlayer 里直播

Release APK 只启用这两个源。Debug build 额外保留极空间 / B站 / 斗鱼等源方便调试。

### HOME 键接管架构

三层防线适配主流国产 TV 固件：

1. **HOME role** — Standard flavor 声明 `CATEGORY_HOME`，系统 resolver 直接路由
2. **HomeGuardService** — AccessibilityService 监听 `TYPE_WINDOW_STATE_CHANGED`，厂商 HOME 出现时立即拉回
3. **RevivalListener** — 小米固件待机 force-stop 我们后，NotificationListenerService 被系统 rebind 自动复活

已验证：小米 PatchWall / TCL / VIDAA / 酷开 Android 11 / 峰米 FMProjA2 / Sony BRAVIA

### Liquid Glass v2

纯 CPU 烘焙的液态玻璃，每块玻璃是静态位图，零 GPU 压力。

### 峰米 FMProjA2 专项补丁

- HomeWatchdog：独立 UsageStatsManager 看门狗，AccessibilityService 挂了也能继续跑
- Guard rebind 机制：写空 ENABLED_ACCESSIBILITY_SERVICES 再写回来触发 rebind
- bootRevive：开机动画期间 FallbackHome 已启动，AccessibilityService 绑上后直接 take HOME

---

## 安装

```bash
# Standard flavor（索尼 / 原生 Android TV）
adb install loom-v3.0.00-standard.apk

# Guard flavor（小米 / TCL / VIDAA / 峰米）
adb install loom-v3.0.00-guard.apk

# Guard 需要的一次性权限
adb shell settings put secure enabled_accessibility_services com.leslie.tvhome/com.leslie.tvhome.HomeGuardService
adb shell settings put secure accessibility_enabled 1
adb shell appops set com.leslie.tvhome WRITE_SECURE_SETTINGS allow
adb shell appops set com.leslie.tvhome GET_USAGE_STATS allow
```

---

## 许可证

MIT License. 详见 `LICENSE` 文件和 `THIRD_PARTY_NOTICES.md`（上游代码归属）。

Package name: `com.leslie.tvhome`（覆盖安装兼容）
Android minSdk: 28（Android 9）
Target: 34（Android 14）
