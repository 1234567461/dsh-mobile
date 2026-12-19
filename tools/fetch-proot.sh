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

fetch() { # $1=arch(termux: aarch64/arm)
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

  # termux-exec 里的 LD_PRELOAD 库，proot 会用到
  curl -fsSL -o "$TMP/termux-exec.deb" "$BASE/t/termux-exec/termux-exec_1:2.5.0-1_${want}.deb" || \
    echo "!! termux-exec 下载失败，可忽略（部分设备不预载也能跑）"
  [ -f "$TMP/termux-exec.deb" ] && dpkg-deb -x "$TMP/termux-exec.deb" "$TMP/x_$want" || true

  cp -L "$TMP/x_$want/data/data/com.termux/files/usr/lib/libtalloc.so.2.5.0" "$ASSETS/$dest/libtalloc.so.2"
  cp -L "$TMP/x_$want/data/data/com.termux/files/usr/lib/libandroid-shmem.so" "$ASSETS/$dest/" 2>/dev/null || \
    cp -L "$TMP/x_$want/data/data/com.termux/files/usr/lib/libandroid-shmem.so.0" "$ASSETS/$dest/libandroid-shmem.so" 2>/dev/null || true
  cp -L "$TMP/x_$want/data/data/com.termux/files/usr/lib/libandroid-support.so" "$ASSETS/$dest/" 2>/dev/null || true
  cp -L "$TMP/x_$want/data/data/com.termux/files/usr/bin/proot" "$ASSETS/$dest/proot"
  cp -L "$TMP/x_$want/data/data/com.termux/files/usr/lib/libtermux-exec.so" "$ASSETS/$dest/" 2>/dev/null || true

  # proot 5.1.107 起真正的入口是 libexec/proot/loader：没有它 proot 起不来（execve 失败）
  cp -L "$TMP/x_$want/data/data/com.termux/files/usr/libexec/proot/loader" "$ASSETS/$dest/loader" 2>/dev/null || \
    echo "!! loader 缺失：proot 将无法启动"
  if [ "$want" = "aarch64" ]; then
    cp -L "$TMP/x_$want/data/data/com.termux/files/usr/libexec/proot/loader32" "$ASSETS/$dest/loader32" 2>/dev/null || true
  fi

  chmod 644 "$ASSETS/$dest"/* || true
  chmod 755 "$ASSETS/$dest/proot" "$ASSETS/$dest/loader" 2>/dev/null || true
  ls -l "$ASSETS/$dest"
}

for a in $ARCHS; do fetch "$a"; done
echo "==> 完成。注意：assets/rt 下的二进制不要提交进仓库（已在 .gitignore 里排除）。"
# ---------------------------------------------------------------
# 2) 把二进制同时铺到 jniLibs：Android 10 起私有目录（files/）不允许 exec，
#    只有 apk 的 lib 目录能执行，所以 proot 必须以 libproot.so 的形式随包安装。
#    libtalloc.so.2 不符合 lib*.so 命名，改叫 libtalloc2.so，运行时再复制回原名。
# ---------------------------------------------------------------
JNI="$ROOT/app/src/main/jniLibs"
for d in "$ASSETS"/*; do
  abi="$(basename "$d")"
  case "$abi" in
    arm64) abi="arm64-v8a" ;;
    arm)   abi="armeabi-v7a" ;;
    lib|pty) continue ;;
  esac
  mkdir -p "$JNI/$abi"
  [ -f "$d/proot" ] && cp "$d/proot" "$JNI/$abi/libproot.so"
  [ -f "$d/libtalloc.so.2" ] && cp "$d/libtalloc.so.2" "$JNI/$abi/libtalloc2.so"
  [ -f "$d/loader" ] && cp "$d/loader" "$JNI/$abi/libproot_loader.so"
  [ -f "$d/loader32" ] && cp "$d/loader32" "$JNI/$abi/libproot_loader32.so"
  for lib in libandroid-shmem.so libandroid-support.so libtermux-exec.so; do
    [ -f "$d/$lib" ] && cp "$d/$lib" "$JNI/$abi/$lib"
  done
  chmod 755 "$JNI/$abi/libproot.so" 2>/dev/null || true
  echo "==> jniLibs/$abi: $(ls "$JNI/$abi" | tr '\n' ' ')"
done

# ---------------------------------------------------------------
# 3) 鲸鱼娘立绘与图标（仓库不存大图，现场取）
# ---------------------------------------------------------------
IMGDIR="$ROOT/app/src/main/res/drawable-nodpi"
mkdir -p "$IMGDIR"
[ -f "$IMGDIR/pet_whale.png" ] || curl -fsSL -o "$IMGDIR/pet_whale.png" \
  "https://aka.doubaocdn.com/s/23jUcQA4vX" || echo "!! 桌宠立绘下载失败，桌宠会回退到内置矢量绘制"
[ -f "$IMGDIR/ic_launcher_whale.png" ] || curl -fsSL -o "$IMGDIR/ic_launcher_whale.png" \
  "https://aka.doubaocdn.com/s/CQwBX1YxtT" || echo "!! 图标下载失败，图标会回退到矢量 >_"
echo "==> 完成。"

# ---------------------------------------------------------------
# 4) Node 侧依赖：32 位 ARM 专用
#    - libatomic.so.1：node armv7l 需要，base rootfs 里没有
#    - node-pty 的 pty.node：官方 prebuilds 没有 linux-arm，仓库里放 base64（tools/prebuilt/）
# ---------------------------------------------------------------
LIBA="$ASSETS/lib/armhf"
mkdir -p "$LIBA"
if [ ! -f "$LIBA/libatomic.so.1" ] && [ -f "$ROOT/tools/prebuilt/libatomic.so.1.b64" ]; then
  base64 -d "$ROOT/tools/prebuilt/libatomic.so.1.b64" > "$LIBA/libatomic.so.1"
fi
if [ ! -f "$LIBA/libatomic.so.1" ]; then
  curl -fsSL -o "$TMP/libatomic.deb" \
    "https://mirrors.tuna.tsinghua.edu.cn/ubuntu-ports/pool/main/g/gcc-14/libatomic1_14-20240412-0ubuntu1_armhf.deb" && \
    dpkg-deb -x "$TMP/libatomic.deb" "$TMP/la" && \
    cp -L "$TMP/la/usr/lib/arm-linux-gnueabihf/libatomic.so.1" "$LIBA/libatomic.so.1"
fi

PTY="$ASSETS/pty/armhf"
mkdir -p "$PTY"
if [ ! -f "$PTY/node-pty.node" ] && [ -f "$ROOT/tools/prebuilt/node-pty.node.b64" ]; then
  base64 -d "$ROOT/tools/prebuilt/node-pty.node.b64" > "$PTY/node-pty.node"
fi
ls -l "$LIBA" "$PTY" 2>/dev/null || true
