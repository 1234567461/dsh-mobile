# DSH Mobile

把 DeepSeek Harness（DSH）搬到手机上的原生 Android 启动器。

不用 Termux 手敲命令，不用浏览器套壳：图形界面管环境，proot 在 App 私有目录里跑 Ubuntu 24.04，
桌宠「鲸鱼娘」实时跟着 Agent 的状态换表情。

> 单 APK 同时支持 32/64 位 ARM，包内不含任何 `.so`，`aapt dump badging` 不会出现 `native-code` 行。

## 它解决什么问题

电脑上装 DSH 是 `npm i -g dsh` 一行的事，手机上却要：装 Termux、换源、装 proot-distro、
拉 rootfs、处理动态链接库、再记一堆 proot 参数。DSH Mobile 把这整套流程收进图形界面，
点一次按钮就能得到干净的 Ubuntu 环境，以及在里面装好的 Node 与 dsh。

## 与同类项目的差异

| | DSH Go 1.7.0 | DSHBox 1.6.1 | **DSH Mobile** |
| --- | --- | --- | --- |
| 本地 Linux 运行时 | Ubuntu + Node | Debian 13 + Node 24 | Ubuntu 24.04 + Node 20，proot 自包含 |
| ABI 覆盖 | arm64 | arm64 | **arm64 + armhf（32/64 通用）** |
| 首次上手 | 需命令行 | 需命令行 | 图形化向导，全程进度日志 |
| 桌宠 | Deepy / 鲸鱼娘（Live2D） | 无 | 鲸鱼娘（纯 Canvas 矢量，不依赖素材包） |
| 手机操控 | 无障碍，三档确认 | Pilot | 无障碍，敏感界面强制拦截 |
| 供应商 | DeepSeek 为主 | DeepSeek 为主 | 7 个预设 + 任意自定义 OpenAI 兼容端点 |
| 插件 | 三档市场 | 无 | 精选 9 个，一键复制安装命令 |
| 额外模块 | — | 终端 / 文件 | 终端、文件、审批、定时任务、记忆库、工作流、工具箱 |
| 许可 | AGPL-3.0 | 未标注 | MIT |

## 功能

五个底部页签：**主页 / 会话 / 工具 / 设置**，外加桌宠悬浮层。

- **本地运行时**：一键把 proot 与依赖从 assets 落到私有目录，下载 Ubuntu base rootfs 并解包，
  然后进 rootfs 装 Node 与 dsh。下载两个镜像自动切换（清华 TUNA → 官方 cdimage）。
- **双通道终端**：本机 proot shell 与远程主机 SSH，同一个界面，输出逐行回传。
- **三区域文件管理**：本机私有目录、rootfs 内部、远程路径，支持读写与跳转。
- **多供应商**：DeepSeek 官方、硅基流动、火山方舟、OpenRouter、Moonshot、本地 Ollama、自定义。
- **审批中心**：Agent 动手前先过你这一关，允许 / 拒绝都会写回状态。
- **定时任务**：按间隔跑固定指令，`WorkManager` 与 `AlarmManager` 兜底，完成推摘要。
- **记忆库**：长期偏好自动注入系统提示，不需要每次重说。
- **工作流**：把多步指令串成一条技能，一键跑完并汇总每一步结果。
- **工具箱**：表达式计算器（递归下降，零第三方依赖）、记账、待办。
- **健康自检**：CPU 架构、ABI 兼容性、proot 是否落地、悬浮窗 / 无障碍权限、存储、当前模型、累计用量。
- **外观工作室**：5 套强调色、3 档画质、液态玻璃开关（开启前会先问「当前画质够不够用」）。
- **无障碍手机操控**：读屏、点按、滑动、返回、主页、输入；命中「支付 / 密码 / 验证码」等敏感词直接拒绝。

## 安装

去 Releases 下载 `DSH-Mobile-vX.Y.Z-universal.apk`，直接安装。

- 系统要求：Android 7.0（API 24）及以上，ARM 32 位或 64 位。
- x86 设备可以安装并正常使用远程 / 直连功能，但本地运行时不可用（proot 只有 ARM 版二进制）。
- 首次启动会给引导，按提示依次点：准备环境 → 下载 rootfs → 安装 dsh。

## 从源码构建

```bash
# 1. 拉 proot 二进制（仓库不放二进制，现场从 Termux 仓库取）
./tools/fetch-proot.sh

# 2. 配签名（可选，不配就用 debug 签名）
cp keystore.properties.example keystore.properties
# 编辑 storeFile / storePassword / keyAlias / keyPassword

# 3. 编译
./build.sh
# 或手动：
# gradle :app:assembleRelease
```

环境要求：JDK 17、Android SDK platform 33 + build-tools 33.0.2、Gradle 7.6.4。

产物：`app/build/outputs/apk/release/app-release.apk`。

## 为什么单个 APK 就能 32/64 通用

App 主体是纯 Kotlin/Java，没有任何 native 库，所以系统对 ABI 没有要求。
真正需要区分架构的只有 proot：它以资产形式随包分发，运行时按 `Build.SUPPORTED_ABIS`
选 `arm64/` 或 `arm/`，`LD_LIBRARY_PATH` 指向对应目录，不经过 Android 的 so 加载器。
rootfs 同理：64 位设备拉 `ubuntu-base-24.04.4-base-arm64.tar.gz`，32 位拉 `-armhf` 版本。

## 本地运行时的工作方式

```
App 私有目录/
├── rt/arm64/            proot + libtalloc + libandroid-shmem + libandroid-support + libtermux-exec
├── rt/arm/
├── rt/bootstrap.sh      进 rootfs 后执行的引导脚本
└── ubuntu/              Ubuntu 24.04 rootfs（解包后 ~200MB+）
```

执行一条命令时的 proot 参数：

```
proot --link2symlink -0 \
  -r <rootfs> \
  -b /dev -b /proc -b /sys -b /system -b <filesDir>:/host-home \
  -w /root \
  /usr/bin/env -i HOME=/root PATH=... /bin/sh -lc "<command>"
```

`--link2symlink` 让 rootfs 里的硬链接退化为符号链接，绕过 Android 文件系统对硬链接的限制；
`-0` 伪造 root 身份，让 `apt` 不抱怨权限。解包器是自己写的（`rt/TarExtractor.kt`），
支持 GNU longname、pax header、符号链接与权限位，不依赖外部 `tar`。

## 目录结构

```
app/src/main/java/com/dsh/mobile/
├── MainActivity.kt          五页签宿主
├── DashboardFragment.kt     主页：状态卡 + 快捷入口
├── SessionsFragment.kt      会话列表
├── ChatActivity.kt          对话（含流式回复）
├── ToolsFragment.kt         工具聚合
├── SettingsFragment.kt      设置（含环境初始化向导）
├── TerminalActivity.kt      双通道终端
├── FilesActivity.kt         三区域文件管理
├── PhoneControlActivity.kt  无障碍手机操控
├── ToolboxActivity.kt       计算器 / 记账 / 待办
├── WorkflowActivity.kt      工作流编排
├── ThemeActivity.kt         外观工作室
├── SimpleListActivity.kt    供应商 / 审批 / 定时 / 记忆 / 插件 / 健康
├── LocalRuntime.kt          proot 落地 + rootfs 下载解包 + 命令执行
├── PetService.kt            桌宠悬浮窗前台服务
├── PetFragment.kt           桌宠嵌入页
├── DshA11yService.kt        无障碍通道
├── ReplyEngine.kt           回复引擎（本地规则 / 远程 / 直连）
├── Providers.kt             供应商预设与切换
├── SessionStore.kt / Store.kt / Prefs.kt
├── Scheduler.kt / TaskReceiver.kt
├── ui/PetView.kt            纯 Canvas 桌宠
├── ui/GlassCard.kt          液态玻璃容器
└── rt/TarExtractor.kt       纯 Kotlin tar 解包
```

## 已知限制

- 本地运行时只支持 ARM（32/64）。x86 / 模拟器请用远程或直连模式。
- 首次装 dsh 需要约 200MB 下载与 3–10 分钟，取决于网络与机器。
- 无障碍操控默认拦截支付 / 密码 / 验证码类界面，这是设计选择，不可关闭。
- 液态玻璃依赖 `RenderEffect`，Android 12 以下自动降级为实色卡片。
- proot 在部分厂商 ROM 上会被「后台限制」杀，需要在系统设置里给 App 加白名单。

## 致谢

- [Termux](https://github.com/termux/termux-app) 提供的 proot 与依赖二进制。
- [proot-distro](https://github.com/termux/proot-distro) 的目录布局与参数思路。
- [DeepSeek Harness](https://github.com/deepseek-ai) 与社区项目 DSH Go / DSHBox 的功能对照。

## 许可

MIT，见 [LICENSE](LICENSE)。
