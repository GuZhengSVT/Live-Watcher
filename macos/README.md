# Live Watcher macOS 使用说明

Live Watcher 支持 macOS 14 及以上。下载 [macOS 1.0.5 WebDAV 预发布版通用 DMG](https://github.com/GuZhengSVT/Live-Watcher/releases/download/v1.0.5-webdav.1/Live-Watcher-1.0.5-macOS-universal.dmg)，打开后将 **Live Watcher** 拖到 **Applications（应用程序）**。启动后，可从 macOS 菜单栏选择「打开 Live Watcher」进入主界面。

1.0.5 延续 Apple Development 签名，未经过 Apple 公证。若系统拦截首次启动，可查看 Apple 的说明。 [Apple 的安全设置说明](https://support.apple.com/guide/mac-help/open-a-mac-app-from-an-unidentified-developer-mh40616/mac)

[Android 使用说明](../android/README.md) · [Arch Linux 使用说明](../linux/README.md)

## 关注主播

点击主界面右上角的「添加 UP 主」，输入 B 站 UID，或粘贴个人空间、直播间链接。应用会定时检测直播状态，也可以点击右上角的「立即检测」手动刷新。

「全部关注」把正在直播的主播排在最上方。直播卡片显示最近直播画面、标题、分区和「同接」；没有可用画面时显示直播间封面。未开播或轮播中的主播归在「其他关注」，卡片上会显示公开个性签名。

点击**卡片主体**打开直播间，点击底部的**「动态」**打开该 UP 主的 B 站动态页。底部还可以打开**「周表」**，或从**「…」**菜单进入提醒设置。

> 主界面和小组件里的「同接」取自 B 站公开在线榜，不是人气值或累计观看人数；暂时读不到时显示「—」。直播画面是预览截图，不是实时播放。

## 周表和时间线

打开主播卡片的「周表」→「导入订阅」，粘贴 HTTPS 或 webcal 日历链接，即可把周表关联到该主播。可用[明前奶绿的示例周表](https://laplace.live/schedule.ics)试用。

主界面的「时间线」按本机时区汇总订阅，可用「显示主播」筛选，也能导入不关联主播的日历。默认优先显示本周正在进行和即将开始的日程，可展开已结束的日程或切换周次。

在「管理订阅」里可以更换链接、重新关联主播或取消订阅。应用运行时每 30 分钟刷新日程，离线时仍可查看上次同步的内容。

## 开播提醒

在「设置 → 检测与提醒」里，可调整检测间隔（15–3600 秒）、通知声音和全局分区规则，一级分区和二级分区可分别设置。也可通过主播卡片的「… → 提醒设置」为单个 UP 主覆盖全局分区规则。分区规则只影响通知，不隐藏直播卡片；自定义分区仍受全局通知和该主播的提醒开关控制。

提醒需要 macOS 的通知权限。关闭主窗口后，Live Watcher 仍在菜单栏检测。首次添加已经开播的主播时，不会补发开播提醒。

从 0.1.4 起，可在「设置 → 检测与提醒」开启「退出后继续检测」。如 macOS 要求批准，请在「系统设置 → 通用 → 登录项」允许 Live Watcher 后台运行。退出主应用后，后台助手会沿用检测间隔和提醒规则，发现开播时发送通知，并在直播状态变化时请求刷新小组件。后台检测在 Mac 登录且唤醒时运行。

## 外观

在「设置 → 外观」中，可以在「跟随系统」「日间」「黑暗」之间切换，选择奶绿、纯白、纯黑、Claude 风格或冬季配色，并把字号调为 12–22 pt。选择纯白或纯黑会分别切换到日间或黑暗模式。

## 配置导入导出

跨设备同步可使用「设置 → [WebDAV 同步](../README.md#webdav-同步)」。密码保存在本机钥匙串中。自动同步在主应用运行期间执行，退出后的后台检测助手不处理同步。

在「设置 → 配置导入导出」中，勾选要备份的项目，再点「导出所选项目…」保存 JSON 文件。关注的主播、主播单独提醒、全局检测与提醒、软件外观、周表订阅与时间线显示可以分别选择。

恢复时，点「选取配置文件…」，再勾选文件中要恢复的项目。关注按 UID 合并，周表按订阅链接合并，现有列表中其余条目会保留。勾选主播单独提醒时，文件中的设置会应用到已关注或本次一同导入的主播。周表备份包含订阅链接、主播关联、缓存日历与时间线显示状态。

## 桌面小组件

右键点击 macOS 桌面，选择「编辑小组件」，搜索 **Live Watcher**，再添加小、中或大尺寸的小组件。小组件只展示正在直播的主播，显示直播标题、主播名和「同接」。有多页时可用左右箭头切换；点击小尺寸卡片，或点击中、大尺寸里的直播条目，即可打开对应直播间。

小组件始终跟随系统外观。桌面显示由 macOS 调度，可能晚于后台检测和开播通知。

## 构建与测试

使用支持 Swift 6 的 Xcode 打开 [LiveWatcher.xcodeproj](LiveWatcher.xcodeproj)，选择 **Live Watcher** scheme。使用自己的证书构建时，在 Xcode 的签名设置中为主应用、小组件和后台助手选择同一个开发团队。后台助手与主应用使用相同的签名标识，以共用通知授权并请求刷新同一个小组件。

以下命令从仓库根目录构建通用应用。

```sh
xcodebuild -project macos/LiveWatcher.xcodeproj -scheme 'Live Watcher' \
  -destination 'generic/platform=macOS' -configuration Release \
  ARCHS='arm64 x86_64' ONLY_ACTIVE_ARCH=NO build
```

项目测试也从仓库根目录运行。

```sh
xcodebuild -project macos/LiveWatcher.xcodeproj -scheme 'Live Watcher' \
  -destination platform=macOS test
```

以下 B 站接口冒烟检查需要联网。

```sh
xcrun swiftc macos/Shared/Station.swift macos/Shared/Bilibili.swift \
  macos/Tests/BilibiliSmoke.swift -o /tmp/livewatcher-smoke-test
/tmp/livewatcher-smoke-test
```
