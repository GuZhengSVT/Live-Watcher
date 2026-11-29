# Live Watcher

Live Watcher 是一款 macOS 菜单栏应用，用来查看关注的 B 站 UP 主是否开播、接收开播提醒和订阅主播周表。无需登录 B 站，通过UID或主页/直播间链接导入主播。

**0.1.3 测试版** · **macOS 14+ / Arch Linux**

[Arch Linux 0.1.3 安装包](https://github.com/GuZhengSVT/Live-Watcher/releases/tag/v0.1.3) · [macOS 0.1.2 DMG](https://github.com/GuZhengSVT/Live-Watcher/releases/tag/v0.1.2) · [使用说明](<使用说明.md>) · [开发说明](<开发说明.md>)

## 界面预览

![Live Watcher 主界面（奶绿 · 日间）：直播中的主播置顶，下方是其他关注](<Pictures/主界面-奶绿-日间.png>)

![外观设置：可切换日间、黑暗和跟随系统，配色菜单显示五种主题](<Pictures/外观切换.png>)

![深色桌面小组件实拍：显示正在直播的四位主播及其直播标题和同接](<Pictures/小组件-深色.png>)

## 已实现功能

- **直播状态**：通过 UID 或链接添加关注，定时或手动检测，正在直播的主播置顶，显示预览、标题、分区和同接，可直达直播间或 B 站动态。
- **开播提醒**：支持全局分区规则，也可为单个主播设置提醒。
- **周表订阅**：支持 HTTPS 和 webcal 日历链接，在时间线汇总日程。
- **外观**：支持日间、黑暗及跟随系统模式、五种配色和字号调整。
- **桌面小组件**：小、中、大三种尺寸，显示正在直播的主播。

## Arch Linux 移植版

Rust 版支持直播检测、开播提醒、ICS 周表和与 macOS `v0.1.2` 互通的配置文件。Arch 用户可从源码构建安装包。托盘和浮动小组件的窗口行为由桌面环境与显示协议决定。见 [Arch 使用与打包说明](rust/README.md)。

## 许可证

本项目原创代码采用 **GPL-3.0-or-later**（Copyright © 2026 GuZhengSVT），详见 [LICENSE](<LICENSE>)。第三方依赖和素材不在本项目的 GPL 授权范围内，详见 [第三方声明](<THIRD-PARTY-NOTICES.md>)。

## 额外声明
1. 本项目README.md图片中的主播与本项目无关，仅作软件展示用。
2. 本项目与Laplace花店无关。毕竟我也没有nth牌子😋
3. 我不是管人痴，我有自己的节奏😎
