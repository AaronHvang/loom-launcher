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

## 说明

- 本包不含构建产物（`build/`、`app/build/`、`.gradle/`、`.kotlin/`）、IDE 配置与 `local.properties`。
- 代码归属口径（原创 / 借鉴逐文件统计、APK 构成）见 `THIRD_PARTY_NOTICES.md`。
- `README.md` / `README.en.md` / `docs/` 为 3.0.00 之前撰写，正文仍沿用旧名 Tigris、旧站点链接，未随改名一并改写。
