#!/usr/bin/env bash
# make-source.sh — 生成 live-watcher 的本地源码包，并按需调用 makepkg。
#
# 用法（在 rust/packaging/ 目录下执行）：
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
# tarball 内只有一个顶层目录 live-watcher-rs/，包含 rust/ 源码树
# （不含 target/、.cargo-home/、.git/ 和旧的 tarball），并从仓库根目录
# 复制 LICENSE 与 THIRD-PARTY-NOTICES.md，供 package() 安装。
#
# 注意：sha256sums 使用 SKIP，因此这些 tarball 只适合本地打包，不对外分发。

set -euo pipefail

script_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
rust_dir="$(cd -- "$script_dir/.." && pwd)"
repo_root="$(cd -- "$rust_dir/.." && pwd)"

die() {
  printf 'make-source.sh: %s\n' "$*" >&2
  exit 1
}

pkgver="$(sed -n 's/^pkgver=//p' "$script_dir/PKGBUILD" | head -n 1)"
[[ -n "$pkgver" ]] || die "无法从 PKGBUILD 读取 pkgver"
[[ -f "$rust_dir/Cargo.toml" && -f "$rust_dir/Cargo.lock" ]] \
  || die "在 $rust_dir 找不到 Cargo.toml/Cargo.lock"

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

# 复制 rust/ 源码树，排除构建缓存与打包产物；顶层目录重命名为 live-watcher-rs。
tar -C "$rust_dir" \
  --exclude='./target' \
  --exclude='./.cargo-home' \
  --exclude='./.git' \
  --exclude='./packaging/.source-stage' \
  --exclude='./packaging/.source-stage.*' \
  --exclude='./packaging/src' \
  --exclude='./packaging/pkg' \
  --exclude='./packaging/.cargo-home' \
  --exclude='./packaging/.build-cargo-home' \
  --exclude='./packaging/*.tar.gz' \
  --exclude='./packaging/*.pkg.tar.*' \
  -cf - . | tar -C "$stage/live-watcher-rs" -xf -

# 许可证与第三方声明位于仓库根目录，随源码包一起分发。
for extra in LICENSE THIRD-PARTY-NOTICES.md; do
  if [[ -f "$repo_root/$extra" ]]; then
    cp -- "$repo_root/$extra" "$stage/live-watcher-rs/$extra"
  elif [[ "$extra" == LICENSE ]]; then
    die "缺少 $repo_root/LICENSE，package() 无法安装许可证"
  fi
done

# 移除复制过程中可能带入的旧产物（保险起见）。
rm -f -- "$stage/live-watcher-rs/packaging/"*.tar.gz 2>/dev/null || true

printf '==> 生成 %s\n' "$(basename -- "$tarball")"
tar -C "$stage" -czf "$tarball" live-watcher-rs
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
