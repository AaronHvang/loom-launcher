# Loom Launcher v3.0.00 — 安装指南（峰米 Android TV）

> 给 AI Agent（豆包）的安装脚本。所有路径已固定，直接执行即可。
> 包名 `com.leslie.tvhome`，主入口 `.HomeActivity`。

---

## ① 产物与工具链（绝对路径）

| 项 | 路径 / 值 |
|---|---|
| **APK**（本次最新，guard flavor，已编好） | `/Users/aaronhuang/Documents/Trae-CN/loom-launcher/app/build/outputs/apk/guard/debug/app-guard-debug.apk` |
| 项目根 | `/Users/aaronhuang/Documents/Trae-CN/loom-launcher` |
| adb | `/Users/aaronhuang/Library/Android/sdk/platform-tools/adb` |
| Java | `/usr/bin/java` （openjdk 21） |
| Gradle Wrapper | gradle 9.8.1（首次构建自动下载） |

> 如 APK 不存在或需要重新构建：`./gradlew :app:assembleGuardDebug`（在项目根执行）
> 产物固定路径就是上面那个文件名，不会漂移。

---

## ② 为什么选 guard flavor（峰米关键）

峰米 Android TV 固件上 **standard flavor 的 HOME intent-filter 被系统 FallbackHome 抢占**（`com.android.tv.settings/.system.FallbackHome`），`cmd package set-home-activity` 会直接报
`java.lang.IllegalArgumentException: cannot be home on user 0`。

**guard flavor** 不依赖 HOME intent-filter——完全靠 `HomeGuardService`（无障碍）监听 HOME 键，拦截后 startActivity 回到 Loom。

---

## ③ 一键安装（全部命令按顺序执行）

```bash
# === 变量 ===
PROJECT=/Users/aaronhuang/Documents/Trae-CN/loom-launcher
APK="$PROJECT/app/build/outputs/apk/guard/debug/app-guard-debug.apk"
ADB=/Users/aaronhuang/Library/Android/sdk/platform-tools/adb

# === 0. 启动 adb server ===
$ADB start-server

# === 1. 连接新电视（把 <TV_IP> 换成新电视的局域网 IP）===
$ADB connect <TV_IP>:5555
$ADB devices -l    # 应该看到 device 状态，不是 unauthorized

# === 2. 重新构建（可选，APK 已存在可跳过）===
cd "$PROJECT" && ./gradlew :app:assembleGuardDebug 2>&1 | tail -5

# === 3. 安装（覆盖）===
$ADB install -r "$APK"    # 成功时输出 "Success"

# === 4. 清旧配置 ===
$ADB shell settings delete secure default_home
$ADB shell settings delete system default_home

# === 5. 启用无障碍守护（HOME 键拦截 + 媒体通知）===
$ADB shell settings put secure enabled_accessibility_services \
  "com.leslie.tvhome/com.leslie.tvhome.HomeGuardService:com.leslie.tvhome/com.leslie.tvhome.RevivalListener"

# === 6. 允许媒体通知监听（XTune/Bolt IPTV shelf 需要）===
$ADB shell cmd notification allow_listener com.leslie.tvhome/com.leslie.tvhome.RevivalListener

# === 7. force-stop 残留进程，重启 launcher ===
$ADB shell am force-stop com.leslie.tvhome
$ADB shell am start -n com.leslie.tvhome/.HomeActivity
sleep 4

# === 8. 验证 HomeGuardService 已注册 ===
$ADB shell dumpsys accessibility 2>&1 | grep -c "HomeGuardService"
# 期望输出 >= 1；如果是 0，跳到步骤 9 reboot

# === 9. [可选] 如果 accessibility manager 没加载 → reboot ===
$ADB shell reboot
$ADB wait-for-device
sleep 30   # 等电视启动完成
$ADB shell dumpsys accessibility 2>&1 | grep "HomeGuardService"
# 期望看到 Service[label=主屏幕守护, ...]

# === 10. HOME 键测试 ===
$ADB shell input keyevent 3    # 模拟遥控器 HOME
sleep 2
$ADB exec-out screencap -p > /tmp/loom_verify.png
# 检查 /tmp/loom_verify.png → 应该是 Loom 桌面，不是 FallbackHome

# === 11. 零 crash 检查 ===
$ADB logcat -d 2>&1 | grep -iE "AndroidRuntime.*FATAL|ClassNotFoundException.*leslie" | tail -5
# 期望：空输出
```

---

## ④ 验收标准（全部满足才算成功）

| # | 检查点 | 验证方法 |
|---|---|---|
| 1 | Loom 桌面起来了 | screenshot 能看到 Emby shelf + dock 图标 |
| 2 | HOME 键回到 Loom | `input keyevent 3` 后截图仍是 Loom（不是 FallbackHome） |
| 3 | HomeGuardService 已注册 | `dumpsys accessibility` 里有 "HomeGuardService" |
| 4 | 无障碍 services 设置 | `settings get secure enabled_accessibility_services` 返回包含 `com.leslie.tvhome/com.leslie.tvhome.HomeGuardService` |
| 5 | RevivalListener 已启用 | `cmd notification allow_listener` 无报错 |
| 6 | 零 crash | logcat 里没有 FATAL / ClassNotFoundException |

---

## ⑤ 常见问题

| 现象 | 原因 | 解法 |
|---|---|---|
| `set-home-activity ... cannot be home` | FallbackHome 抢 HOME intent-filter | 用 guard flavor，**不要**用 standard flavor |
| HOME 键还是跳 FallbackHome | HomeGuardService 没注册到 accessibility manager | 步骤 9 `adb reboot` 让系统重新加载 |
| `cmd notification allow_listener` 报错 | 部分 Android TV 固件不支持 | 跳过，XTune/Bolt shelf 会显示为静态图 |
| `adb devices` 显示 unauthorized | 新电视没开过 USB 调试 | 开发者选项里开 ADB，弹窗点允许 |
| `adb connect` 连不上 | IP 变了 / 不在同一 Wi-Fi | 电视设置里找网络信息，重新 connect |

---

## ⑥ 版本信息

| 项 | 值 |
|---|---|
| versionName | 3.0.00 |
| versionCode | 30 |
| targetSdk | 37 |
| minSdk | 21 |
| flavor | guard（无障碍守护版） |
| Build commit | 80283c6 (2026-11-15) |
| 已知适配设备 | 峰米 FMProjA2（jerry / Android 9 / API 28）|
