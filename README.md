# Live Watcher

Live Watcher 用来查看关注的 B 站 UP 主是否开播、接收开播提醒和订阅主播周表。无需登录 B 站，可通过 UID、个人空间或直播间链接添加关注。

**0.1.4 预发布** · **macOS 14+ / Android 13+** · **Arch Linux 0.1.3**

[macOS 通用 DMG](https://github.com/GuZhengSVT/Live-Watcher/releases/download/v0.1.4/Live-Watcher-0.1.4-macOS-universal.dmg) · [Android APK](https://github.com/GuZhengSVT/Live-Watcher/releases/download/v0.1.4/Live-Watcher-0.1.4-Android.apk) · [Arch Linux x86_64 安装包](https://github.com/GuZhengSVT/Live-Watcher/releases/download/v0.1.3/live-watcher-0.1.3-1-x86_64.pkg.tar.zst)

[发布说明](https://github.com/GuZhengSVT/Live-Watcher/releases/tag/v0.1.4) · [macOS 使用说明](macos/README.md) · [开发说明](<docs/开发说明.md>)

## 界面预览

### macOS

![Live Watcher 主界面（奶绿 · 日间）：直播中的主播置顶，下方是其他关注](<docs/screenshots/macos/主界面-奶绿-日间.png>)

![外观设置：可切换日间、黑暗和跟随系统，配色菜单显示五种主题](<docs/screenshots/macos/外观切换.png>)

![深色桌面小组件实拍：显示正在直播的四位主播及其直播标题和同接](<docs/screenshots/macos/小组件-深色.png>)

### Android

| 主界面 · 纯白日间 | HyperOS 桌面小部件 · 暗色 |
| --- | --- |
| <img src="docs/screenshots/android/Android-主页-纯白-日间.jpg" width="285" alt="Live Watcher Android 纯白主题主界面"> | <img src="docs/screenshots/android/Android-小组件-暗色.jpg" width="285" alt="Live Watcher 在 HyperOS 上的深色小部件，显示主播头像、直播标题和同接"> |

## 已实现功能

- **直播状态**：通过 UID 或链接添加关注，定时或手动检测，正在直播的主播置顶，显示预览、标题、分区和同接，可直达直播间或 B 站动态。
- **开播提醒**：支持全局分区规则，也可为单个主播设置提醒。
- **周表订阅**：支持 HTTPS 和 webcal 日历链接，在时间线汇总日程。
- **外观**：支持日间、黑暗及跟随系统模式、五种配色和字号调整。
- **桌面小组件**：小、中、大三种尺寸，显示正在直播的主播。

## Arch Linux 移植版

Rust 版支持直播检测、开播提醒、ICS 周表和与 macOS 和 Android 互通的配置文件。Arch 用户可从源码构建安装包。托盘和浮动小组件的窗口行为由桌面环境与显示协议决定。见 [Arch 使用与打包说明](linux/README.md)。

## Android 移植版

Android 13+ 测试版使用共享 Rust 核心和 Miuix，支持双列直播卡片、五套配色和按 macOS 样式设计的 HyperOS 桌面小部件。高斯模糊、液态玻璃可在外观设置中切换，点击直播卡片或小部件可直达哔哩哔哩客户端。见 [Android 使用与构建说明](android/README.md)。

## 许可证

本项目原创代码采用 **GPL-3.0-or-later**（Copyright © 2026 GuZhengSVT），详见 [LICENSE](<LICENSE>)。第三方依赖和素材不在本项目的 GPL 授权范围内，详见 [第三方声明](<THIRD-PARTY-NOTICES.md>)。

## 额外声明
1. 本项目README.md图片中的主播与本项目无关，仅作软件展示用。
2. 本项目与Laplace花店无关。毕竟我也没有nth牌子😋
3. 我不是管人痴，我有自己的节奏😎
