# Live Watcher for Windows

适用于 x64 版 Windows 10（内部版本 19041 及以上）和 Windows 11。下载并双击 [1.0.6.2 安装器](https://github.com/GuZhengSVT/Live-Watcher/releases/download/v1.0.6/Live-Watcher-1.0.6.2-Windows-x64-Setup.exe)，在「选定安装位置」页面输入路径或点击「浏览」。请选择当前账户可写的空目录或已有的 Live Watcher 安装目录。安装包包含 .NET、Windows App SDK 和 Rust 核心。此安装器未签名。

## 使用

- 点击「添加 UP 主」，输入 UID、个人空间或直播间地址。侧栏红点表示正在直播，划线铃铛表示关闭了该主播的提醒。
- 点击直播画面或标题进入直播间。点击侧栏主播、未开播头像，或从直播卡片「…」菜单选择「主播详情与提醒」，在主窗口内打开主播详情页。
- 详情页显示直播预览、个人简介和近期日程。提醒开关立即保存，点击「周表」查看该主播的订阅。通过头像旁的「…」菜单取消关注。点击返回箭头或按 Alt + ← 回到上一级，返回列表时恢复之前的滚动位置。
- 侧栏与内容区的滚动条只在滚动时显示，停止后约 0.65 秒自动隐藏。
- 「时间线」支持 HTTPS 和 webcal 日历。已有订阅从时间线的「显示与管理订阅」调整。
- 「设置」可以修改检测间隔、全局分区、声音、开机启动、配色和字号，或导入、导出跨平台 JSON。
- 关闭主窗口会收起到系统托盘，继续检测。点击托盘图标可打开窗口，右键可以打开置顶小组件、立即检测或退出。退出进程后停止检测。开播通知采用 Windows 托盘通知，显示及声音受系统通知设置影响。
- WebDAV 与[其他平台](../README.md#webdav-同步)共用 v1 配置。首次使用已有远端配置时选择「下载远端」，这会替换本机配置。密码经 Windows 当前用户数据保护后保存在本机。不建议在 HTTP 明文连接中使用密码。

更新和卸载前请从托盘选择「退出」。首次安装默认目录为 `%LOCALAPPDATA%\Programs\LiveWatcher`，升级时自动填入上次安装位置。更换目录时建议先从 Windows「已安装的应用」卸载旧版，避免旧目录残留。卸载保留 `%LOCALAPPDATA%\LiveWatcher` 下的用户配置和周表。需要移除 WebDAV 凭据时，先在设置中清除连接。

## 构建和测试

在 Windows x64 上准备 PowerShell 7、.NET 10 SDK、Rust 1.95+、LLVM-MinGW x64 UCRT 和 NSIS 3 Unicode。将 dotnet、cargo、LLVM-MinGW 的 bin 和 makensis.exe 所在目录加入当前终端 PATH。在仓库根目录运行以下命令。

```powershell
rustup target add x86_64-pc-windows-gnullvm
./windows/build.ps1
./windows/tests/icons.ps1
python -X utf8 windows/tests/bridge.py
```

构建脚本生成 `windows/dist/release/` 和 `windows/dist/Live-Watcher-1.0.6.2-Windows-x64-Setup.exe`。仅重新打包可加 `-PackageOnly`。Python 3 测试调用实际发布的 DLL，在临时目录中验证配置读写和本地 WebDAV 冲突处理。

Windows 的 `native` 目录提供 UTF-8 C 接口，C# 按顺序在工作线程调用。Android JNI 和 Windows 共用 `shared/commands`，Windows 和 Linux 共用 `shared/rust/src/webdav.rs`。界面和托盘代码仅在本目录内。

更换 macOS 原始图标后，可运行 `./windows/packaging/icons.ps1` 重新生成 Windows 多尺寸 ICO 和标题栏图标。`windows/tests/icons.ps1` 从发布的 EXE 中提取图标，检查各尺寸的透明边距和圆角。
