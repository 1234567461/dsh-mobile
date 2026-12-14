#!/system/bin/sh
# DSH Mobile 本地环境引导脚本（在 proot/Ubuntu 内执行）
# 由 App 传入 DSH_PKG 与 NODE_MAJOR
set -e

echo "==> [1/5] 更新软件源"
export DEBIAN_FRONTEND=noninteractive
apt-get update -y

echo "==> [2/5] 安装基础工具"
apt-get install -y --no-install-recommends curl ca-certificates xz-utils git unzip

echo "==> [3/5] 安装 Node.js ${NODE_MAJOR}"
if ! command -v node >/dev/null 2>&1; then
  curl -fsSL "https://deb.nodesource.com/setup_${NODE_MAJOR}.x" | bash -
  apt-get install -y nodejs
fi
node -v
npm -v

echo "==> [4/5] 安装 DSH（${DSH_PKG}）"
npm install -g "${DSH_PKG}" || npm install -g dsh

echo "==> [5/5] 校验"
command -v dsh && dsh --version || echo "dsh 未在 PATH 中，请在设置里指定启动命令"
echo "==> 引导完成"
