# Live Watcher Android

Android 13 及以上，支持 arm64-v8a 真机和 x86_64 模拟器。直播查询、开播判断、分区规则、ICS 周表和配置格式与 Arch Linux 版共用 [Rust 核心](../shared/rust/)。界面使用 Kotlin、Jetpack Compose 和 [Miuix](https://compose-miuix-ui.github.io/miuix/)。

## 安装

下载 [Live Watcher 1.0.6 标准版 APK](https://github.com/GuZhengSVT/Live-Watcher/releases/download/v1.0.6/Live-Watcher-1.0.6-Android.apk) 后打开安装。支持 Android 13 及以上，安装包包含 arm64-v8a 和 x86_64。可覆盖安装此前使用相同签名的版本。

## 使用

- 在「关注」中输入 B 站 UID、个人空间或直播间链接。点击直播卡片、小部件直播条目或开播通知，可直达对应直播间。
- 在「设置 → B 站链接打开方式」选择已安装的 BiliPai、哔哩哔哩或其他兼容客户端。直播间和个人空间共用这个选择，默认优先官方客户端。所选应用未安装或无法接收某类链接时，会尝试其他客户端，均不可用时显示提示。此偏好仅保存在本机。
- 在「时间线」订阅 HTTPS 或 webcal 周表。可关联主播、切换周次、查看已结束日程和管理订阅。
- 在「设置 → [WebDAV 同步](../README.md#webdav-同步)」中同步关注、提醒、外观和周表。连接凭据由 Android Keystore 保护。原有 JSON 文件导入导出仍可用于选择性合并。
- 在「设置 → 桌面小部件」选择 2×2、4×2 或 4×4。HyperOS 桌面也可双指捏合，打开「小部件 → 安卓小部件」查找 **Live Watcher**。部分版本将「安卓小部件」放在「全部」或搜索页底部。应用里的小部件页面会显示系统注册和桌面固定能力。小部件沿用 macOS 的日间和深色样式，显示主播头像、直播标题与同接。多个直播间可用左右箭头翻页。 [小米原生小部件添加指南](https://dev.mi.com/xiaomihyperos/documentation/detail?pId=1588)
- 在「设置 → 外观」选择纯色、高斯模糊或液态玻璃。应用内导航栏采样后方的界面内容，小部件使用自身底图制作磨砂或折射，壁纸由桌面进程绘制。
- 添加桌面小部件时会请求一次检测，并由 Android 调度后续检测。关闭应用界面后，系统会按需运行检测、更新小部件，并按现有规则发送开播提醒。请允许应用通知。周期检测最短间隔为 15 分钟，省电策略可能延后执行。通过系统「强行停止」应用会暂停检测，重新打开应用后可恢复。 [Android 后台任务调度](https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work)

## 构建

安装 JDK 21、Rust 1.95 或更新版本及 Android SDK。确保 `cargo` 在 `PATH` 中，并通过 `ANDROID_HOME` 或 `android/local.properties` 中的 `sdk.dir` 指定 SDK。

```sh
rustup target add aarch64-linux-android x86_64-linux-android
sdkmanager "platforms;android-37.2" "build-tools;37.0.0" "ndk;28.2.13676358" "platform-tools"
cd android
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Gradle 从仓库根目录的 Cargo 工作区为两个 ABI 编译 [JNI 桥接层](native/) 及其共享核心，并打包到 APK。发布构建使用 `./gradlew :app:assembleRelease`，生成的 APK 需签名后才能安装。为让已安装设备接收更新，后续安装包需使用同一应用签名。
