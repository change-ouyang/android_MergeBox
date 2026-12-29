# MergeBox

将「流量消耗器」与「P站看图」合并为单个 Android APK（包名 `com.mergebox.app`，统一暗色冰蓝主题）。

| 模块 | 主要功能 |
|---|---|
| 流量消耗器 | 多线程测速与流量消耗、内置 + 自定义节点、咪咕动态节点解析、后台前台服务与息屏接管、限速与预测、分享与外链 |
| P站看图 | 作品 ID / 链接解析、多镜像并发探测、原图缩放预览、保存相册、历史记录、剪贴板识别、`pstation://` 深链、IP 优选 |

- **统一更新检查**：首页冷启动静默检查（有新版亮蓝点与横幅），点刷新弹出更新框；下载支持并发测速选源与 4 路分片加速，目标仓库见 [UpdateChecker.kt](app/src/main/java/com/mergebox/app/data/UpdateChecker.kt)。

## 结构

```text
app/src/main/
├─ assets/public/        # 流量消耗器页面（index.html / theme.css / js / bridge.js）
├─ java/com/mergebox/app/
│  ├─ ui/                # Compose 界面（HomeScreen / MainScreen / PreviewScreen / Theme）
│  ├─ data/, dl/, util/  # P站解析、下载、IP 优选与更新检查
│  └─ speed/             # WebView 宿主、JS 桥接、前台服务与咪咕解析
└─ res/                  # 图标、颜色、动画与网络安全配置
```

## 构建与发版

在 GitHub Actions 手动触发 `Build APK`（`workflow_dispatch`），不随 push 自动打包：

- `publish`（默认开）：构建并发布 `MergeBox-<x.y.z>.apk` 到 Releases，写回 `docs/version.json`。
- `release`（默认关）：额外构建签名 release 包（需配置签名 secrets）。
- Debug 包使用仓库固定 `debug.keystore`，版本号由 [tools/next_version.py](tools/next_version.py) 按 `0–99` 三段进位递增，可覆盖安装。

本地构建（JDK 17 + Gradle 8.7 + Android SDK 34）：

```bash
gradle :app:testDebugUnitTest :app:assembleDebug
```

> 为兼容旧数据，相册目录 `Pictures/PStation`、`pstation://` 深链及原 SharedPreferences 名称保持不变。
