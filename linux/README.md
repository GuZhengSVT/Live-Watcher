# Live Watcher（Linux / Arch 移植版）

Live Watcher 是一款 macOS 菜单栏应用，用来跟踪 B 站主播的直播状态。本目录是它的
Linux 移植：界面使用 **egui / eframe 0.37（glow/OpenGL 后端）**，托盘使用
**ksni**（StatusNotifierItem），通知走 **notify-rust**，HTTP 通过
**reqwest + rustls**。不需要登录 B 站，只读取公开接口。二进制名为
`live-watcher`，版本 1.0.6，许可证 GPL-3.0-or-later。

GUI 与托盘位于本目录的 `src/`。核心逻辑（主播模型、B 站公开接口、ICS 周表、
配置读写、通知规则）位于与 Android 共用的 [Rust 核心](../shared/rust/)。

## 安装

下载 [Arch Linux x86_64 1.0.6-2 安装包](https://github.com/GuZhengSVT/Live-Watcher/releases/download/v1.0.6/live-watcher-1.0.6-2-x86_64.pkg.tar.zst)，执行：

```sh
sudo pacman -U live-watcher-1.0.6-2-x86_64.pkg.tar.zst
```

已安装 WebDAV 预发布包 1.0.6-2 的用户无需重复安装。使用 1.0.6-1 的用户可通过上面的命令升级，获得 WebDAV 同步功能。

## 已实现功能

- **分栏导航与搜索**：左侧栏包含「正在直播」「全部关注」「时间线」与关注的 UP 主列表（可随时折叠）；顶部工具栏支持按 UP 主昵称、直播标题、UID、直播间号或日程内容即时搜索。
- **关注、直播卡片与主播详情**：输入 UID、个人空间链接或直播间链接添加关注；定时检测（15–3600 秒）与「立即检测」；直播中的 UP 主置顶为无边框 16:9 预览卡片，显示直播徽章、同接与已播时长；未开播与轮播主播以头像网格展示，点击可进入主播详情页（查看简介、直达直播间/B 站动态/周表、开关开播提醒与近期两周日程）。
- **开播提醒**：freedesktop 通知；支持全局分区规则与单主播覆盖，支持关闭声音；首次添加已开播的主播不会补发提醒。
- **周表与时间线**：导入 HTTPS / webcal ICS 订阅，关联主播或作为独立订阅；按本机时区以彩色日历条汇总，支持红线当前时间指示、切换周、展开已结束日程、显示/隐藏来源、管理订阅、失败时保留上次缓存。
- **WebDAV 同步与配置备份**：支持通过 WebDAV 在 macOS、Android、Android 墨水屏版和 Linux 间同步配置（安装 `libsecret` 并启用桌面密钥环后可自动保存密码）；也支持与各平台互通的 JSON 配置文件选择性导入导出。
- **外观**：跟随系统 / 日间 / 黑暗，五套配色圆点选择器（奶绿、纯白、纯黑、Claude、冬季），字号 12–22 pt，选择纯白/纯黑会同步切换模式。
- **托盘**：StatusNotifierItem 菜单（打开窗口、正在直播的主播、立即检测、设置、退出）。
- **桌面小组件替代**：独立浮动窗口，小 / 中 / 大三档（单场直播的中型窗口提供精选横排布局，小尺寸与列表项支持头像直播状态标识），只显示正在直播的主播，支持翻页与点击进入直播间。
- **中文界面**：自动通过 fontconfig 寻找 CJK 字体（MiSans、Noto Sans CJK、文泉驿等）。

## 与 macOS 版对照

| 功能 | macOS 版 | Linux（本移植） |
| --- | --- | --- |
| 关注、定时/手动检测 | 菜单栏 + 主窗口分栏 | StatusNotifierItem 托盘 + egui 分栏主窗口 |
| 直播列表、详情页、已播时长 | SwiftUI | egui 无边框卡片、头像网格与主播详情页 |
| 开播通知 | UserNotifications | notify-rust（org.freedesktop.Notifications） |
| 分区规则（全局 + 单主播） | 支持 | 支持 |
| 周表 / 时间线 | HTTPS、webcal、按周与彩色日程汇总 | 相同，ICS 解析在 core |
| 外观 | 3 模式、5 配色圆点、12–22 pt | 相同 |
| 桌面小组件 | WidgetKit 小/中/大 | 浮动窗口（小/中/大），X11 下可置顶 |
| WebDAV 同步 | 支持（钥匙串保存密码） | 支持（`libsecret` / `secret-tool` 保存密码） |
| 配置导入与导出 | Live Watcher JSON 配置格式 | 同一格式，可双向迁移 |
| 菜单栏 | NSStatusItem | StatusNotifierItem 托盘 |
| 登录 | 无 | 无 |

## 依赖

- **构建**：Rust 1.95 或更新、Cargo，以及 Arch 的 `base-devel`（gcc/ld/pkg-config）；
  Arch 可安装 `rust` 与 `base-devel`，也可使用已配置好工具链的 `rustup`。
- **运行**：`glibc`、`gcc-libs`、`fontconfig`、`freetype2`、`glib2`、`libxkbcommon`、
  `libxkbcommon-x11`、`wayland`、`libx11`、`libxcb`、`libxcursor`、`libxext`、
  `libxfixes`、`libxinerama`、`libxi`、`libxrandr`、`libxrender`、`libglvnd`、
  `mesa`、`xdg-utils`、`ca-certificates`（与 PKGBUILD 的 `depends` 一致）；
  建议安装 `libsecret`（保存 WebDAV 密码到桌面密钥环）、`noto-fonts-cjk`、通知守护进程和 StatusNotifier 宿主。

## 构建

需要 Rust 1.95 或更新与 Cargo。Arch 上安装 `rust` 与 `base-devel` 即可；
运行依赖见下方「Arch 打包」。以下构建命令以仓库根目录为工作目录。

```sh
cargo build -p live-watcher --release --locked
./target/release/live-watcher
```

如果 `~/.cargo` 不可写（只读环境或 CI），把 Cargo 缓存指到可写位置：

```sh
CARGO_HOME="$PWD/.cargo-home" cargo build -p live-watcher --release --locked
```

## 运行

启动后显示主窗口，桌面提供 StatusNotifier 宿主时会注册托盘图标。
X11 或 XWayland 下，有托盘时关闭主窗口会收起窗口并继续检测，可从托盘菜单重新打开或退出。
原生 Wayland 下可以最小化窗口继续检测，关闭窗口会退出。浮动小组件的置顶可通过合成器的窗口规则设置。

Wayland 会话提供 XWayland 和托盘宿主时，可通过下列命令启用关闭到托盘。

```sh
env -u WAYLAND_DISPLAY -u WAYLAND_SOCKET live-watcher
```

### 命令行

| 参数 | 行为 |
| --- | --- |
| （无） | 启动图形界面 |
| `--help` | 打印用法与路径说明 |
| `--version` | 打印版本 |
| `--check` | 应用退出后可在终端检测一次所有关注并保存，输出状态与直播间链接 |
| `--doctor` | 检查配置目录、CJK 字体、深色偏好、通知服务、D-Bus、托盘、B 站接口 |
| `--smoke` | 创建窗口并渲染两秒后退出，用于安装后验证 OpenGL/字体/绘制链路 |

## 数据与缓存路径

遵循 XDG 约定；环境变量未设置时回退到 `~/.config` 和 `~/.cache`。

| 用途 | 路径 |
| --- | --- |
| 关注列表、偏好设置 | `$XDG_CONFIG_HOME/live-watcher/station.json` |
| 周表订阅与缓存 | `$XDG_CONFIG_HOME/live-watcher/schedules.json` |
| 时间线中隐藏的来源 | `$XDG_CONFIG_HOME/live-watcher/timeline-hidden.json` |
| WebDAV 地址、用户名及同步记录 | `$XDG_CONFIG_HOME/live-watcher/webdav.json` |
| 主播头像缓存 | `$XDG_CACHE_HOME/live-watcher/avatars/` |

`station.json` 的字段（snake_case 房间字段、2001-01-01 起的秒数时间戳）与
macOS 版一致，可以把 macOS 的 `station.json` 直接复制到上表路径完成迁移；
`schedules.json` 同样是 macOS 版的记录数组。写入使用临时文件 + rename，
崩溃不会留下写坏的配置。

## 与 macOS 交换配置

在「设置 → [WebDAV 同步](../README.md#webdav-同步)」中配置同步。安装 `libsecret` 并启用桌面密钥环后，应用通过 `secret-tool` 保存密码。密钥环不可用时，密码只在本次运行期间有效。

打开「设置 → 导入与导出」，填入配置文件路径。导出时选择项目，并指定一个新文件名。导入时先读取文件，再勾选要应用的项目。macOS 和 Android 导出的 JSON 可在此直接导入，Arch 导出的 JSON 也可在另外两个平台的设置中导入。

关注以 UID 合并，已关注的主播保留当前观测状态。导入的周表以链接合并并保留较新的缓存。新导入主播的首次成功检测只记录状态，后续开播按提醒规则通知。

## Arch Linux 打包

打包文件在 `packaging/`：

| 文件 | 作用 |
| --- | --- |
| `PKGBUILD` | 包名 `live-watcher`，从本地源码包构建 |
| `make-source.sh` | 生成 `live-watcher-1.0.6.tar.gz`（顶层 `live-watcher-rs/`）并调用 makepkg |
| `live-watcher.desktop` | 桌面入口 |
| `live-watcher.svg` / `live-watcher.png` | 棕色卡通鱿鱼图标（板栗 Q 版，256×256） |

```sh
cd linux/packaging
./make-source.sh            # 生成源码包并构建/测试/打包
./make-source.sh --no-build # 只生成源码包
sudo pacman -U live-watcher-1.0.6-2-x86_64.pkg.tar.zst
```

`source` 指向本地 tarball，因此 `sha256sums=('SKIP')`，仅用于本地打包；
对外分发时应改为固定版本的远程源码包并填写真实校验和。

PKGBUILD 声明的运行时依赖：`glibc`、`gcc-libs`、`fontconfig`、`freetype2`、`glib2`、
`libxkbcommon`、`libxkbcommon-x11`、`wayland`、`libx11`、`libxcb`、`libxcursor`、
`libxext`、`libxfixes`、`libxinerama`、`libxi`、`libxrandr`、`libxrender`、
`libglvnd`、`mesa`、`xdg-utils`、`ca-certificates`。这些 X11/Wayland 库由
winit/glutin 在运行时 dlopen；可选安装 `libsecret`（用 `secret-tool` 保存 WebDAV 密码到桌面密钥环）、`noto-fonts-cjk`（CJK 字体）、通知守护进程
（dunst / mako）和 GNOME 的 AppIndicator 扩展（KDE 自带 StatusNotifier 宿主）。

PKGBUILD 使用 `options=(!lto)`：makepkg 默认的 lto 选项会向 CFLAGS/LDFLAGS
注入 `-flto=auto`，导致 ring（rustls 的加密后端）在链接期报
`undefined symbol: ring_core_*`；Rust 侧已由 release profile 的 thin LTO 负责。

## 验证与测试

以下验证命令以仓库根目录为工作目录。

```sh
cargo test --workspace --locked
cargo test -p livewatcher-core --test bilibili_live -- --ignored --nocapture  # 联网冒烟
./target/release/live-watcher --doctor  # 环境自检
./target/release/live-watcher --check   # 真实检测一次
./target/release/live-watcher --smoke   # 界面渲染自检
```

测试覆盖：关注输入解析、直播状态排序、新开播判定、全局/单主播分区规则、
旧版 station.json 兼容、轮播/失联/错过开播、同接与画面帧不跨轮次复用、
小组件分页、ICS 时区与 DST、全天/重复/取消事件、周范围、订阅去重与持久化。

## 已知限制与差异

1. **桌面小组件**使用应用自己的浮动窗口，支持 X11 置顶及 Wayland 合成器窗口规则。
2. **菜单栏**：使用 freedesktop StatusNotifierItem，外观由桌面面板决定；
   没有 SNI 宿主时托盘图标不显示。
3. **通知**：依赖 `org.freedesktop.Notifications`，没有守护进程时提醒被丢弃，
   不影响检测本身；声音是否播放由通知守护进程决定。
4. **系统外观**：通过 `gsettings` / KDE 配置 / `GTK_THEME` 粗略检测，
   不支持的桌面回退为日间。可用 `LIVE_WATCHER_FORCE_DARK=1` 强制深色。
5. **配置文件使用锁**。同一配置目录只由一个图形实例或一次命令行检测写入。
6. 打开直播间/动态使用 `xdg-open` 与默认浏览器，而不是 `NSWorkspace`。

## 许可证与第三方

本项目原创代码采用 **GPL-3.0-or-later**（Copyright © 2026 GuZhengSVT），
完整文本见仓库根目录的 [LICENSE](../LICENSE)。第三方 Rust crate 各自遵循
其许可证（多为 MIT / Apache-2.0），不受本项目 GPL 覆盖；macOS 版使用的
swift-calendar-kit、swift-chrono-kit 不参与本移植。B 站接口返回的头像、
直播封面与画面归相应权利人所有，程序只做展示与本地缓存。
