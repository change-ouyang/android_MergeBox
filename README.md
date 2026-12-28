# MergeBox · Android 双工具合并包

把 `android_network`（流量消耗器）与 `android_pstation`（P站看图）合并成单个 APK：
首页用 Material3 深色主题并列展示两个入口，点击进入各自功能页面；应用名 **MergeBox**，包名 `com.mergebox.app`。

## 功能

| 入口 | 来源 | 保留内容 |
|---|---|---|
| P站看图 | `android_pstation` | 作品 ID / 链接解析、多镜像并发探测、原图预览、保存相册、历史、剪贴板自动识别、`pstation://` 深链、IP 优选 |
| 流量消耗器 | `android_network` | 多线程测速 / 流量消耗、16 内置节点 + 自定义、咪咕动态节点解析、后台泵前台服务、息屏接管、通知与电池优化豁免、实时曲线、分享与外链 |

**检查更新统一迁移到首页**：冷启动静默检查，发现新版时只在 `MergeBox` 标题旁显示小绿点、不弹框打扰；点击右上角刷新按钮弹出新版本对话框，确认后下载 APK 并唤起系统安装器。两个子页面不再各自检查更新。
更新目标仓库配置在 `app/src/main/java/com/mergebox/app/data/UpdateChecker.kt` 的 `OWNER_REPO`（默认 `change-ouyang/android_MergeBox`，建好同名仓库后即可生效）。

## 架构

以 `android_pstation` 原生 Gradle/Compose 工程为基座，避免引入 Capacitor 运行时：

```
app/src/main/
├─ assets/public/          # 原 android_network/www 静态资源（未改动一行 JS）+ bridge.js
├─ java/com/mergebox/app/
│  ├─ HomeActivity.kt      # 首页宿主；剪贴板、深链入口
│  ├─ UpdateViewModel.kt   # 首页统一更新检查/下载
│  ├─ ui/HomeScreen.kt     # 双入口卡片 + 更新弹窗 + P站子页导航
│  ├─ ui/MainScreen.kt     # 原 P站 页面（已移除更新弹窗）
│  ├─ data/, dl/, util/    # 原 P站 数据与下载逻辑
│  └─ speed/               # 从 android_network 移植的原生部分
│     ├─ SpeedWebActivity.java      # WebView 宿主 + assets 映射 + 原生 HTTP 代理
│     ├─ SpeedBridge.java           # Capacitor 兼容桥（SpeedService / App / Share）
│     ├─ SpeedForegroundService.java# 前台服务 + 后台泵 + 息屏接管
│     └─ MiguSourceResolver.java    # 咪咕官方调度链解析
└─ AndroidManifest.xml
```

### 两个关键适配（让 `www/` 零改动）

1. **JS 兼容层**：`SpeedWebActivity` 加载 `index.html` 时在 `<head>` 注入 `bridge.js`，提供 `window.Capacitor` 兼容对象（`isNativePlatform` / `Plugins.SpeedService` / `App` / `Share`），把原 Capacitor 插件调用转发给 `SpeedBridge`。
   - `App.exitApp` 在合并包里只 `finish()` 流量消耗器页面，回到 MergeBox 首页；页面自身的 `shutdownBeforeExit` 会先停泵、停前台服务，不残留后台流量消耗。
   - `App.addListener("backButton", cb)` 由 `SpeedWebActivity.onBackPressed()` 触发，保留「先关浮层、无浮层再退出」行为。
2. **CORS / 流式代理**：`shouldInterceptRequest` 把 `https://mergebox.local/*` 映射到 assets，其余 `http(s)` 请求用原生 `HttpURLConnection` 透传请求头（含 `Range`、`Referer`）并以流式 `WebResourceResponse` 回传，附带 `Access-Control-Allow-Origin` 等头。等价于原 CapacitorHttp，且 `engine.js` 的 `fetch` 流式字节计量完全不受影响。

**安全配置**：`res/xml/network_security_config.xml` 沿用原配置，默认禁止明文，仅对 `miguvideo.com` 放行官方调度链所需的 http。

## 构建与出包

**push 不自动打包**：在 GitHub Actions 手动触发 `Build APK`（`workflow_dispatch`）：

| 输入项 | 作用 |
|---|---|
| `publish` 开 | 构建并发 Release（默认） |
| `release` 开 | 额外构建 release 包（需配置签名 secrets） |

- Debug 产物：`MergeBox-<major.minor.patch>.apk`，使用仓库内固定 `debug.keystore`（与 PStation 同一签名，指纹 `428adae5…4a24`），可反复覆盖安装同包名。
- 版本号由 [tools/next_version.py](tools/next_version.py) 按 `major.minor.patch` 三段（每段 0–99）进位计算：首次发版 `1.0.0`，`1.0.99 → 1.1.0`，`1.99.99 → 2.0.0`；`versionCode = major*10000 + minor*100 + patch` 随之严格递增。CI 读取并写回 `docs/version.json`，供下次计算与更新检查备用。
- 本地构建（需 Android SDK platform 34 + build-tools 34 + Gradle 8.7 + JDK 17）：
  ```
  gradle :app:testDebugUnitTest :app:assembleDebug
  ```

## 迁移说明

- 原两个项目 `android_network` / `android_pstation` 保持不动，合并包是独立新工程。
- 首页入口文案、主题色见 `ui/HomeScreen.kt` 与 `ui/Theme.kt`；应用图标目前复用 P站 图标，替换 `res/drawable/ic_launcher_foreground.xml`、`res/mipmap-anydpi-v26/ic_launcher.xml` 即可。
- `pstation://` 深链和剪贴板识别在首页生效；命中 pixiv 链接时自动进入 P站 页面。
- 为兼容原有数据，相册目录 `Pictures/PStation`、`pstation://` 深链 scheme、历史/镜像 IP 缓存的 SharedPreferences 名称均保持原样，代码里残留的这些字样属于刻意保留。
