# Live Watcher Android 墨水屏版

面向低端墨水屏与老版本 Android 设备的独立移植版（参考设备：汉王 PA6 · RK3566 / Android 11 / 2 GB RAM / 256 灰阶墨水屏）。纯 Kotlin 与原生 Android Views 实现，无 Compose、Miuix 或 Rust 原生动态库依赖，支持 **Android 8.0 (API 26) 及以上**，全架构通用 APK。

[下载 Live Watcher 1.0.6 墨水屏版 APK](https://github.com/GuZhengSVT/Live-Watcher/releases/download/v1.0.6/Live-Watcher-1.0.6-Android-EInk.apk)

## 特性与墨水屏优化

- **[WebDAV 同步](../README.md#webdav-同步)** 支持与其他客户端同步五项配置，密码由 Android Keystore 保护。反色、翻页、纯文字模式和看板选项留在本机。
- **高对比黑白视图**：默认白底纯黑描边界面，禁用过渡动画、水波纹、阴影与渐变模糊；支持在设置中切换「高对比反色模式（黑底白字）」与 12–22 pt 步进字号。
- **桌面看板（桌搭模式）**：大号时钟、直播中主播、7 天内近期日程，横屏自动切换左右分栏，支持屏幕常亮与全屏沉浸展示。
- **离散翻页与硬件按键**：支持音量键（+/-）、翻页键或方向键切换分页；提供「清残」按钮及可配置的自动全刷清残影周期。
- **低内存灰度图与纯文字省流模式**：图片自动降采样并转为 `RGB_565` 灰阶图，严格限制内存（3 MB）与磁盘缓存（12 MB）；可在设置中一键开启「纯文字省流模式」停止一切图片下载。
- **完整功能与配置互通**：涵盖直播检测、ICS 周表订阅与时间线、全局与单主播分区提醒、后台 WorkManager 定期检测，以及与 macOS、Arch Linux、Android 13+ 完全互通的 JSON 导入导出。
- **直播间与个人空间** 在「设置 → B 站链接打开方式」可选择已安装的 BiliPai、哔哩哔哩或其他兼容客户端，默认优先官方客户端。所选应用无法接收某类链接时，会尝试其他客户端，最后用浏览器打开。此偏好仅保存在本机。直播间还可通过离线二维码在手机上打开。

## 构建

安装 JDK 21 与 Android SDK，在 `android-eink/` 目录下运行：

```sh
JAVA_HOME=/opt/homebrew/opt/openjdk@21 ANDROID_HOME=/opt/homebrew/share/android-commandlinetools ./gradlew :app:assembleRelease
```
