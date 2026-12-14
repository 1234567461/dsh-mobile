#!/usr/bin/env bash
# 拉取 proot 及其依赖（Termux 官方仓库的二进制），解包到 assets/rt/<abi>/
# 仓库里不放二进制：一是体积，二是这些是 GPL/LGPL 组件，让使用者自己取更干净。
set -e

ARCHS="${1:-arm64 arm}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ASSETS="$ROOT/app/src/main/assets/rt"
BASE="https://packages.termux.dev/apt/termux-main/pool/main"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

fetch() { # $1 = termux arch (aarch64 / arm)
  local want="$1" dest
  if [ "$want" = "aarch64" ]; then dest="arm64"; else dest="arm"; fi
  mkdir -p "$ASSETS/$dest"
  echo "==> $want -> assets/rt/$dest"

  local pkgs=(
    "liba/libandroid-shmem/libandroid-shmem_0.7"
    "liba/libandroid-support/libandroid-support_29-1"
    "libt/libtalloc/libtalloc_2.5.0"
    "p/proot/proot_5.1.107.105"
  )
  for p in "${pkgs[@]}"; do
    local file="$(basename "$p")_${want}.deb"
    curl -fsSL -o "$TMP/$file" "$BASE/${p}_${want}.deb"
    dpkg-deb -x "$TMP/$file" "$TMP/x_$want"
  done

  curl -fsSL -o "$TMP/termux-exec.deb" \
    "$BASE/t/termux-exec/termux-exec_1:2.5.0-1_${want}.deb" || \
    echo "!! termux-exec 下载失败，可忽略"
  [ -f "$TMP/termux-exec.deb" ] && dpkg-deb -x "$TMP/termux-exec.deb" "$TMP/x_$want" || true

  cp -L "$TMP/x_$want/data/data/com.termux/files/usr/bin/proot" "$ASSETS/$dest/proot"
  cp -L "$TMP/x_$want/data/data/com.termux/files/usr/lib/libtalloc.so.2.5.0" "$ASSETS/$dest/libtalloc.so.2"
  cp -L "$TMP/x_$want/data/data/com.termux/files/usr/lib/libandroid-shmem.so" "$ASSETS/$dest/" || true
  cp -L "$TMP/x_$want/data/data/com.termux/files/usr/lib/libandroid-support.so" "$ASSETS/$dest/" || true
  cp -L "$TMP/x_$want/data/data/com.termux/files/usr/lib/libtermux-exec.so" "$ASSETS/$dest/" || true

  chmod 644 "$ASSETS/$dest"/* || true
  chmod 755 "$ASSETS/$dest/proot" || true
  ls -l "$ASSETS/$dest"
}

for a in $ARCHS; do fetch "$a"; done
echo "==> 完成。assets/rt 下的二进制已在 .gitignore 中排除，不要提交。"
