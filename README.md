# Live Watcher

Live Watcher 用来查看关注的 B 站 UP 主是否开播、接收开播提醒和订阅主播周表。无需登录 B 站，可通过 UID、个人空间或直播间链接添加关注。

**[WebDAV 预发布版](https://github.com/GuZhengSVT/Live-Watcher/releases/tag/v1.0.5-webdav.1)** · macOS 14+ / Android 13+ / Android 墨水屏版 8.0+ / Arch Linux x86_64

[macOS 通用 DMG](https://github.com/GuZhengSVT/Live-Watcher/releases/download/v1.0.5-webdav.1/Live-Watcher-1.0.5-macOS-universal.dmg) · [Android 标准版 APK](https://github.com/GuZhengSVT/Live-Watcher/releases/download/v1.0.5-webdav.1/Live-Watcher-1.0.5-Android.apk) · [Android 墨水屏版 APK](https://github.com/GuZhengSVT/Live-Watcher/releases/download/v1.0.5-webdav.1/Live-Watcher-1.0.5-Android-EInk.apk) · [Arch Linux x86_64 安装包](https://github.com/GuZhengSVT/Live-Watcher/releases/download/v1.0.5-webdav.1/live-watcher-1.0.6-2-x86_64.pkg.tar.zst)

macOS 与两版 Android 安装包内的版本号均为 1.0.5，Arch Linux 安装包为 1.0.6-2（二进制版本号 1.0.6）。

[1.0.5 发布说明](https://github.com/GuZhengSVT/Live-Watcher/releases/tag/v1.0.5) · [Arch 1.0.6 预发布说明](https://github.com/GuZhengSVT/Live-Watcher/releases/tag/v1.0.6) · [macOS 使用说明](macos/README.md) · [开发说明](<docs/开发说明.md>)

## 界面预览

### macOS

![Live Watcher 1.0.5 主界面，侧栏列出关注的 UP 主，右侧卡片展示正在直播的主播](<docs/screenshots/macos/主界面-1.0.5.png>)

![Live Watcher 1.0.5 外观设置，支持切换显示模式、配色和字号](<docs/screenshots/macos/外观设置-1.0.5.png>)

### Android

| 关注首页 | 主播详情 |
| --- | --- |
| <img src="docs/screenshots/android/关注首页-1.0.5.png" width="285" alt="Live Watcher Android 1.0.5 关注首页，显示双列直播卡片"> | <img src="docs/screenshots/android/主播详情-1.0.5.png" width="285" alt="Live Watcher Android 1.0.5 主播详情页，包含直播预览、开播提醒和周表入口"> |

## 已实现功能

- **直播状态**：通过 UID 或链接添加关注，定时或手动检测，正在直播的主播置顶，显示预览、标题、分区和同接，可直达直播间或 B 站动态。
- **开播提醒**：支持全局分区规则，也可为单个主播设置提醒。
- **周表订阅**：支持 HTTPS 和 webcal 日历链接，在时间线汇总日程。
- **外观**：支持日间、黑暗及跟随系统模式、五种配色和字号调整。
- **桌面小组件**：小、中、大三种尺寸，显示正在直播的主播。

## WebDAV 同步

macOS、Android、Android 墨水屏版和 Linux 都可以在「设置 → WebDAV 同步」中使用同一份配置。同步包含关注列表、单独提醒、全局检测与提醒、外观、周表订阅与时间线显示。设备专属选项和 WebDAV 凭据留在本机。

1. 在已有配置的设备上填写 WebDAV 目录、用户名和应用密码，点击「立即同步」。支持 `https://` 和 `http://`，可以指定端口。目录必须已存在，默认文件名为 `LiveWatcher-config.json`，也可以直接填写以 `.json` 结尾的完整文件地址。
2. 在其他设备上填写同一地址，选择「下载远端」并确认。**下载会替换本机的五项配置，之后取消关注和移除周表也会同步。** 如需合并两份不同的列表，请先用「导入导出」合并，再用「上传本机」更新远端。
3. 首次同步成功后，可开启「自动同步」并保存。桌面版在应用启动时和运行期间每 5 分钟同步，Android 两版在进入前台时和前台每 5 分钟同步。默认关闭。

「立即同步」会同步有改动的一端。首次遇到不同的远端配置，或两端都有改动时，应用会暂停同步。选择「上传本机」保留本机版本，选择「下载远端」保留远端版本。服务器未提供可用于防止覆盖的文件版本信息时，需手动确认上传。「清除连接」只移除本机的 WebDAV 设置和密码。

**建议使用 HTTPS。** HTTP 会明文传输账号、密码和配置，应用不会自动从 HTTPS 降级到 HTTP。切换协议、地址或用户名后请重新输入密码。

远端 JSON 包含周表链接与缓存日历，请使用私有目录。单个文件上限为 16 MiB。服务器需支持 GET 和 PUT，使用账号登录时需支持 Basic 认证。请直接填写最终地址，应用不会跟随重定向。

## Arch Linux 移植版

Rust 版支持直播检测、开播提醒、ICS 周表、WebDAV 同步以及与 macOS 和 Android 互通的配置文件。提供 x86_64 预构建安装包，也可从源码构建。托盘和浮动小组件的窗口行为由桌面环境与显示协议决定。见 [Arch 使用与打包说明](linux/README.md)。

## Android 移植版

Android 13+ 版本使用共享 Rust 核心和 Miuix，支持双列直播卡片、五套配色和 HyperOS 桌面小部件。高斯模糊、液态玻璃可在外观设置中切换，点击直播卡片或小部件可直达哔哩哔哩客户端。见 [Android 使用与构建说明](android/README.md)。

## Android 墨水屏版

面向低端墨水屏与老版本设备（Android 8.0+，参考设备为汉王 PA6 / Android 11 / 2 GB RAM），采用纯 Kotlin 与原生 Android Views 构建，提供黑白高对比界面、桌面看板、音量键翻页、一键清残影、纯文字省流模式、浏览器与扫码打开直播间，以及与其他平台完全互通的 JSON 配置导入导出。见 [Android 墨水屏版说明](android-eink/README.md)。

## 许可证

本项目原创代码采用 **GPL-3.0-or-later**（Copyright © 2026 GuZhengSVT），详见 [LICENSE](<LICENSE>)。第三方依赖和素材不在本项目的 GPL 授权范围内，详见 [第三方声明](<THIRD-PARTY-NOTICES.md>)。

## 额外声明
1. 本项目README.md图片中的主播与本项目无关，也不代表本人支持/力挺，仅作软件展示用。
2. 我不是管人痴，我有自己的节奏😎
3. hsm你再养我也是白字来的。
4. 我去！钱包自己在充值✋😩🤚
