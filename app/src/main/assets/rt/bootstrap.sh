#!/system/bin/sh
# DSH Mobile 引导脚本（在 proot/Ubuntu 内执行）
# Node 由 App 侧直接解压到 /opt/node；这里只用 npm 装 DSH，再手工补原生模块
set -e
# 出错时把行号和命令打出来，否则只有一个退出码 1，根本不知道死在哪
trap 'echo "× 引导脚本第 $LINENO 行失败（退出码 $?）：$BASH_COMMAND"' EXIT
export DEBIAN_FRONTEND=noninteractive
export PATH=/opt/node/bin:/usr/local/bin:/usr/local/sbin:/usr/sbin:/usr/bin:/sbin:/bin
export LD_LIBRARY_PATH=/opt/node/lib${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}
export npm_config_loglevel=error

SPEC="${DSH_SPEC}"
[ -z "$SPEC" ] && SPEC="@deepseek-ai/dsh@latest"
DSH_ROOT=/opt/node/lib/node_modules/@deepseek-ai/dsh
ARCH="$(node -p process.arch 2>/dev/null || echo unknown)"
PLAT="$(node -p "process.platform+'-'+process.arch" 2>/dev/null || echo linux-unknown)"

if [ ! -x /opt/node/bin/node ]; then
  echo "==> [1/3] 没有可用的 Node（App 侧直装失败）"
  exit 2
fi
echo "==> [1/3] Node $(/opt/node/bin/node -v 2>&1 | head -1) · $PLAT"

npm config set registry https://registry.npmmirror.com
npm config set fetch-retries 4
npm config set fetch-timeout 180000
npm config set fund false
npm config set audit false
npm rm -g dsh >/dev/null 2>&1 || true

# ---- 原生模块修补 ---------------------------------------------------------
# koffi：主包里没有 .node，靠可选依赖 @koromix/koffi-<platform>。它自己的
# install 脚本找不到预编译就去现场编译（找 CMake，手机必失败），所以这里不靠它：
# 能 require 就过，不能就手动 npm pack 补，再不行整体换 3.5.0（32 位 ARM 只有它有）。
# koffi 的 package.json 没在 exports 里，不能直接 require.resolve('koffi/package.json')，
# 只好先解析主入口再往上找到最近的 package.json。
koffi_dir() {
  MAIN=$(node -p "require.resolve('koffi',{paths:['$DSH_ROOT']})" 2>/dev/null) || return 1
  D=$(dirname "$MAIN")
  while [ "$D" != "/" ] && [ ! -f "$D/package.json" ]; do D=$(dirname "$D"); done
  [ -f "$D/package.json" ] || return 1
  echo "$D"
}

fix_koffi() {
  DIR=$(koffi_dir) || return 1
  [ -z "$DIR" ] && return 1
  PKG="$DIR/package.json"
  if node -e "require('$DIR')" >/dev/null 2>&1; then
    echo "√ koffi 原生模块可用（$(node -p "require('$PKG').version") · $PLAT）"
    return 0
  fi
  VER=$(node -p "require('$PKG').version")
  TARGET="$(dirname "$DIR")/@koromix/koffi-$PLAT"
  TD=/tmp/koffi-pb
  rm -rf "$TD" && mkdir -p "$TD" "$TARGET"
  echo "→ koffi $VER 缺 $PLAT 预编译，手动补"
  if npm pack "@koromix/koffi-$PLAT@$VER" --pack-destination "$TD" >/dev/null 2>&1; then
    TGZ=$(ls "$TD"/*.tgz 2>/dev/null | head -1)
    if [ -n "$TGZ" ] && tar xzf "$TGZ" -C "$TARGET" --strip-components=1 &&
       node -e "require('$DIR')" >/dev/null 2>&1; then
      echo "√ koffi 预编译已补上（$VER）"
      return 0
    fi
  fi
  echo "→ 这个版本没有 $PLAT 预编译，整体换成 koffi 3.5.0"
  rm -rf "$TD" && mkdir -p "$TD"
  if npm pack koffi@3.5.0 --pack-destination "$TD" >/dev/null 2>&1 &&
     npm pack "@koromix/koffi-$PLAT@3.5.0" --pack-destination "$TD" >/dev/null 2>&1; then
    rm -rf "$DIR" && mkdir -p "$DIR"
    tar xzf "$TD/koffi-3.5.0.tgz" -C "$DIR" --strip-components=1
    rm -rf "$TARGET" && mkdir -p "$TARGET"
    ATGZ=$(ls "$TD"/koromix-*.tgz 2>/dev/null | head -1)
    if [ -n "$ATGZ" ] && tar xzf "$ATGZ" -C "$TARGET" --strip-components=1 &&
       node -e "require('$DIR')" >/dev/null 2>&1; then
      echo "√ koffi 3.5.0 + $PLAT 预编译已就位"
      return 0
    fi
  fi
  echo "！koffi 仍然不可用，FFI 相关功能会报错"
  return 1
}

# node-pty：官方 prebuilds 有 linux-arm64/x64，没有 linux-arm（32 位）。
# App 侧已内置一个交叉编译好的 pty.node，这里拷进去。
fix_node_pty() {
  if node -e "require('node-pty',{paths:['$DSH_ROOT']})" >/dev/null 2>&1; then
    echo "√ node-pty 原生模块可用"
    return 0
  fi
  SRC=/opt/node/lib/node-pty-linux-arm.node
  [ -f "$SRC" ] || return 1
  n=0
  for d in $(find /opt/node/lib/node_modules -type d -name node-pty -path "*node_modules*" 2>/dev/null); do
    mkdir -p "$d/prebuilds/linux-arm"
    if cp "$SRC" "$d/prebuilds/linux-arm/pty.node" 2>/dev/null; then
      chmod 644 "$d/prebuilds/linux-arm/pty.node"
      n=$((n + 1))
    fi
  done
  [ "$n" -eq 0 ] && return 1
  echo "→ 已为 $n 处 node-pty 补上 linux-arm 预编译"
  return 0
}

# node-pty 的 spawn-helper 需要执行位（原本由装脚本负责）
# 注意：set -e 下 `[ -f x ] && chmod` 在文件不存在时返回 1，会直接把整个脚本干掉。
# Linux 版 node-pty 根本没有 spawn-helper（只有 macOS 有），所以必须兜 `|| true`。
fix_spawn_helper() {
  for p in "$DSH_ROOT"/node_modules/node-pty/prebuilds/linux-*/spawn-helper; do
    if [ -f "$p" ]; then
      chmod 755 "$p" 2>/dev/null || true
    fi
  done
  return 0
}

# ---- 安装 ---------------------------------------------------------------
echo "==> [2/3] 安装 DSH（${SPEC}）"
echo "→ 约 600 个依赖，第一次会慢（3–10 分钟）"
# 直接跳过安装脚本：koffi / node-pty 的脚本在手机上只会尝试现场编译然后失败，
# 原生模块由上面的 fix_* 手动补预编译，快且可控。
if npm install -g "${SPEC}" --ignore-scripts --prefer-offline --no-audit --no-fund --engine-strict=false; then
  echo "√ npm 安装完成（原生模块由本地补丁接管）"
else
  echo "！跳过脚本安装也失败了，改常规安装重试"
  npm install -g "${SPEC}" --no-audit --no-fund --engine-strict=false
  echo "√ npm 安装完成"
fi
# dsh plugin 底层调用 pnpm；Node 自带 npm 但不带 pnpm，这里顺手装上
echo "→ 安装 pnpm（插件管理需要）"
# 锁定 10.34.10：12.x 起改发平台二进制、不含 linux-arm（32 位 ARM 必败）；10.x 是纯 JS，32/64 位通用
npm install -g pnpm@10.34.10 --ignore-scripts --no-audit --no-fund || echo "！pnpm 未装上，插件市场会不可用"
ln -sf /opt/node/bin/pnpm /usr/local/bin/pnpm 2>/dev/null || true

# 装完之后的补丁阶段不再用 set -e：这些补丁失败不应该让整次安装判负
set +e
echo "→ 补原生模块（koffi）"
fix_koffi
echo "→ 补原生模块（node-pty）"
fix_node_pty || echo "！node-pty 缺原生模块，终端类插件会起不来"
fix_spawn_helper

echo "==> [3/3] 校验"
if [ -x /opt/node/bin/dsh ]; then
  ln -sf /opt/node/bin/dsh /usr/local/bin/dsh 2>/dev/null || true
fi
if command -v dsh >/dev/null 2>&1; then
  echo "√ dsh 位置：$(command -v dsh)"
  dsh --version || true
else
  echo "× 没有生成 dsh 命令"
  exit 3
fi
if [ -z "$DEEPSEEK_API_KEY" ]; then
  echo "！没有检测到 DeepSeek API Key：dsh 能启动，但模型目录会是空的。"
  echo "  去 App 的 设置 → 直连模型 填 Key，再重新打开 dsh。"
fi
echo "==> 引导完成"
