# Loom Launcher 源码包说明

| 项目 | 值 |
|---|---|
| 产品名 | Loom Launcher（原 Tigris，3.0.00 起改名） |
| 版本 | versionName `3.0.00` / versionCode `30` |
| 包名 | `com.leslie.tvhome` |
| 入口 | `com.leslie.tvhome/.HomeActivity` |
| 主代码 | `app/src/main/java` 67 个 Kotlin 文件 / 14,994 行 |
| 单元测试 | `app/src/test` 27 个文件，152 条用例 |
| 目标机 | 峰米 Formovie FMProjA2，Android 9（SDK 28），1920×1080 |

## 目录

```
app/                应用模块（java / res / assets / AndroidManifest.xml）
gradle/             Gradle wrapper 与版本目录
docs/               设计、视觉与实现文档
website/            官网静态站点
optional-assets/    可选素材（开场动画等，可由手机端按需下载）
dist/               已构建的安装包
tools/ .github/ webos/   构建脚本、CI 与 webOS 相关文件
AGENTS.md README.md README.en.md THIRD_PARTY_NOTICES.md LICENSE
```

## 构建

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-21.jdk/Contents/Home \
ANDROID_HOME=$HOME/Library/Android/sdk \
./gradlew :app:assembleGuardRelease :app:testGuardDebugUnitTest
```

产物：`app/build/outputs/apk/guard/release/app-guard-release.apk`。
首次构建需在仓库根目录创建 `local.properties`，写入 `sdk.dir=<本机 Android SDK 路径>`（本包未附带该文件）。

## 已附带安装包

`dist/LoomLauncher-desktop-3.0.00-vc30-slim10-r8.apk`

- 体积 2,414,100 B，md5 `03ff8a4378eff85172cb0aa002e09acc`
- R8 压缩版，含三层守护心跳（`GuardJob`，job 24101，15 分钟周期、persisted）
- 已修复「进入系统设置被自动退回」：看门狗按「包 + 活动类」判定原厂桌面，只认 `FallbackHome`

## 作者与归属

- **上游项目：Tigris**（<https://github.com/lesnolie/Tigris>，MIT），作者 lesnolie。本 fork
  继承其 tvOS 风格桌面、Liquid Glass 视觉理念、dock、tile grid、守护协议骨架、TV 厂商
  适配层等。
- **本 fork（v3.0.00）作者：aaronhuang**。独立完成的模块：
  - Top Shelf 全部来源（`Shelf.kt` / `ShelfJson.kt`）——极空间 Emby、QQ音乐官方媒体会话、
    网页电视、自研 XTune（`com.qqmusictv.tv`）媒体会话、自研 Bolt IPTV（`io.opentv.live`）
    Provider 随机台 + `ProviderBridge`、自定义 JSON feed。
  - XTune 桌面内嵌歌词滚动（`HomeActivity.kt` 内 `shelfLyric*` / `updateLyricView` 系列）。
  - Bolt IPTV Top Shelf 内嵌 MPEG-TS 直播流播放（`HomeActivity.kt` 内 `boltPlayer` /
    `stopBoltStream`）。
  - 守护心跳与恢复链（`KeeperService.kt`、`HomeWatchdog.kt`、`BootIntroGate.kt`、
    `ServiceRecovery.kt`）——针对本机 Formovie FMProjA2 Android 9 的精确
    `FallbackHome` 原厂桌面识别。
  - 液态玻璃整套渲染管线独立重写（`ControlCenter.kt`、`Glass.kt`、`GlassMaterial.kt`、
    `GlassInk.kt`、`GlassSurface.kt`、`MovingGlass.kt`、`DockGlassFallback.kt`）——仅视觉
    理念参考 kubai-liquid-glass skill 的少数数值，像素循环、着色、动画全部自写。

逐文件归属与行数统计见 `THIRD_PARTY_NOTICES.md`。

## 说明

- 本包不含构建产物（`build/`、`app/build/`、`.gradle/`、`.kotlin/`）、IDE 配置与 `local.properties`。
- 代码归属口径（原创 / 借鉴逐文件统计、APK 构成）见 `THIRD_PARTY_NOTICES.md`。
- `README.md` / `README.en.md` / `docs/` 为 3.0.00 之前撰写，正文仍沿用旧名 Tigris、旧站点链接，未随改名一并改写。
