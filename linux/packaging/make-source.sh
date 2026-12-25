#!/usr/bin/env bash
# make-source.sh — 生成 live-watcher 的本地源码包，并按需调用 makepkg。
#
# 用法（在 linux/packaging/ 目录下执行）：
#   ./make-source.sh              生成 tarball，然后运行 makepkg --force --cleanbuild
#   ./make-source.sh --no-build   只生成 tarball，不构建
#   ./make-source.sh --nocheck    生成并构建，跳过 check()
#   ./make-source.sh <其他参数>   其余参数原样传给 makepkg
#
# 产物：
#   live-watcher-$pkgver.tar.gz       PKGBUILD 中 source=() 指向的文件
#   live-watcher-rs-$pkgver.tar.gz    同一文件的别名（硬链接），便于辨认内容
#   live-watcher-$pkgver-$pkgrel-*.pkg.tar.*  （执行构建时由 makepkg 生成）
#
# tarball 内只有一个顶层目录 live-watcher-rs/，包含 Cargo 工作区、
# Linux 应用和打包文件、共享 Rust 核心及工作区成员 Android JNI。
# 根目录的许可证和第三方声明随源码包分发，供 package() 安装。
#
# 注意：sha256sums 使用 SKIP，因此这些 tarball 只适合本地打包，不对外分发。

set -euo pipefail

script_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
repo_root="$(cd -- "$script_dir/../.." && pwd)"

die() {
  printf 'make-source.sh: %s\n' "$*" >&2
  exit 1
}

pkgver="$(sed -n 's/^pkgver=//p' "$script_dir/PKGBUILD" | head -n 1)"
[[ -n "$pkgver" ]] || die "无法从 PKGBUILD 读取 pkgver"
[[ -f "$repo_root/Cargo.toml" && -f "$repo_root/Cargo.lock" ]] \
  || die "在 $repo_root 找不到 Cargo.toml/Cargo.lock"
[[ -f "$repo_root/LICENSE" ]] || die "缺少 $repo_root/LICENSE，package() 无法安装许可证"

licenses=(LICENSE)
if [[ -f "$repo_root/THIRD-PARTY-NOTICES.md" ]]; then
  licenses+=(THIRD-PARTY-NOTICES.md)
fi

build=1
makepkg_args=()
for arg in "$@"; do
  case "$arg" in
    --no-build) build=0 ;;
    *) makepkg_args+=("$arg") ;;
  esac
done

tarball="$script_dir/live-watcher-$pkgver.tar.gz"
alias_tarball="$script_dir/live-watcher-rs-$pkgver.tar.gz"
stage="$(mktemp -d -- "$script_dir/.source-stage.XXXXXXXX")"

cleanup() {
  rm -rf -- "$stage"
}
trap cleanup EXIT

printf '==> 准备源码暂存目录 %s\n' "$stage"
mkdir -p "$stage/live-watcher-rs"

# 保留 Cargo 成员间的相对路径，只归档构建、测试和打包所需的源码。
COPYFILE_DISABLE=1 tar -C "$repo_root" --exclude='.DS_Store' --exclude='._*' -cf - \
  Cargo.toml Cargo.lock "${licenses[@]}" \
  shared/rust shared/commands windows/native android/native linux/Cargo.toml linux/README.md linux/src \
  linux/packaging/PKGBUILD linux/packaging/make-source.sh linux/packaging/live-watcher.desktop \
  linux/packaging/live-watcher.svg linux/packaging/live-watcher.png \
  | tar -C "$stage/live-watcher-rs" -xf -

printf '==> 生成 %s\n' "$(basename -- "$tarball")"
COPYFILE_DISABLE=1 tar -C "$stage" -czf "$stage/${tarball##*/}" live-watcher-rs
mv -f -- "$stage/${tarball##*/}" "$tarball"
ln -f -- "$tarball" "$alias_tarball"

printf '==> 源码包内容（顶层与关键文件）：\n'
tar -tzf "$tarball" | awk -F/ 'NF<=2 {print}' | sed -n '1,20p'
printf '    文件总数：%s\n' "$(tar -tzf "$tarball" | wc -l)"
printf '    大小：%s\n' "$(du -h -- "$tarball" | cut -f1)"

if ((!build)); then
  printf '\n==> 已跳过构建。下一步：\n    cd %q && makepkg --force --cleanbuild\n' "$script_dir"
  exit 0
fi

if command -v makepkg >/dev/null 2>&1; then
  printf '\n==> 运行 makepkg --force --cleanbuild\n'
  cd -- "$script_dir"
  makepkg --force --cleanbuild "${makepkg_args[@]}"
else
  printf '\n==> 未找到 makepkg（非 Arch 系统？）。请在 Arch 上执行：\n'
  printf '    cd %q && makepkg --force --cleanbuild\n' "$script_dir"
  exit 0
fi
