# DSH Mobile

把 DeepSeek Harness（DSH）装进口袋的 Android 客户端：**本地跑引擎、远程接管电脑、或直连模型**，三档随时切换。
一个 APK，32 位与 64 位设备都能装；桌宠、终端、文件、插件、审批、定时任务、记忆、工作流、手机操控、工具箱全在里面。

- 包名：`com.dsh.mobile`
- 版本：2.4.9（versionCode 38）
- 最低系统：Android 7.0（API 24），targetSdk 28
- 安装包：约 5 MB（不含 rootfs，rootfs 首次使用时下载）
- 协议：MIT
- 本项目是第三方客户端，与 DeepSeek 官方无隶属关系

---

## 1. 能力对照

对比对象取社区里最常被提起的三个客户端：DSH Go（1.7.0）、DSHBox（v1.6.1）、DSH Mobile（Google Play 遥控端）。

| 能力 | 本工程 | DSH Go | DSHBox | DSH Mobile |
|---|---|---|---|---|
| 32 位 ARM 安装 | ✅ 单包通用，装配 arm proot + armhf rootfs | ❌ 仅 arm64 | ❌ 仅 arm64 | 未标注 |
| 64 位 ARM 安装 | ✅ arm64 proot + arm64 rootfs | ✅ | ✅ | ✅ |
| 最低系统 | Android 7.0 | Android 8.0 | Android 10 | Android 7.0 |
| 本地 Linux 运行时 | proot + Ubuntu 24.04 | proot + Ubuntu + Node | proot + Debian 13 + Node 24 | 无（纯遥控） |
| 远程接管电脑 | ✅ HTTP 桥接（协议见第 5 节） | ✅ SSH / DSH Remote | ✅ 扫码配对 + 多设备 | ✅ 中继 + 端到端加密 |
| 直连模型、不依赖 DSH | ✅ 7 个供应商预设 + 无限自定义 | ✅ OpenAI / Anthropic 兼容 | 部分 | ❌ |
| 离线 GGUF 本地模型 | 🚧 规划中 | ✅ llama.cpp | ❌ | ❌ |
| 本机生图 | 🚧 规划中（预留 OpenAI Images 兼容入口） | ✅ stable-diffusion.cpp | ❌ | ❌ |
| 手机操控（无障碍） | ✅ 读屏 / 点按 / 滑动 / 返回 / 输入 / 按文字点击 | ✅ 三档确认 | ✅ 前台 + Shizuku + 虚拟屏 | ❌ |
| 敏感页面拦截 | ✅ 支付/密码/验证码关键词直接拒绝 | ✅ | ✅ 受保护应用名单 | ❌ |
| 桌宠 | ✅ 纯矢量自绘、6 状态、物理抛掷、悬浮窗 | ✅ Live2D | ❌ | ✅（可选） |
| 桌宠状态联动 | ✅ 思考/执行/开心/出错 | ✅ | — | — |
| 终端 | ✅ 宿主机 toybox + Ubuntu proot 双通道 | ✅ | ✅ 持久终端 | ❌ |
| 文件管理 | ✅ 工作区 / 共享区 / rootfs 三区域 | ✅ | ✅ 三区域 | 只读预览 |
| 插件市场 | ✅ 精选 9 个 + 自定义商城地址 | ✅ 商城三级筛选 | ✅ | ❌ |
| 审批中心 | ✅ 低/中/高风险 + 允许/拒绝 | ✅ 就地审批 | ✅ 审批拦截 | ✅ 审批卡 |
| 定时任务 | ✅ 间隔调度 + 完成推送 | ✅ | ✅ | ✅ |
| 长期记忆 | ✅ 键值记忆自动注入系统提示 | ✅ | 部分 | ✅ |
| 工作流 / 技能回放 | ✅ 多步串联、一键跑完 | ✅ 快车道技能 | ❌ | ✅ 交接模板 |
| 工具箱 | ✅ 计算器 / 记账 / 待办 | ✅ | ❌ | ✅ |
| 外观工作室 | ✅ 5 主题色 / 3 档画质 / 液态玻璃闸门 | ✅ 6 主题 4 图标 | 深/浅双主题 | 部分 |
| 健康自检 | ✅ ABI、proot、权限、存储、模型一次看清 | 部分 | ✅ 环境报告 | ❌ |
| 多主机 | ✅ 本机 + 远程（1 台）| ✅ 多主机 | ✅ 多设备分组 | ✅ 多电脑 |
| 语音输入 | 🚧 规划中（走系统识别器） | ✅ 离线识别 | ✅ | ✅ |

图例：✅ 已实现并编进本仓库 · 🚧 已留接口、尚未实现 · ❌ 对方没有或不支持。

> 说明：本仓库实现的是「启动器 + 工具台」层。真正的 Agent 循环在 DSH 引擎里（本地 rootfs 中的 `dsh`，或远程主机上的 DSH）。没有引擎时，App 仍可作为直连模型客户端、终端、文件管理器、桌宠和工具箱独立使用。

---

## 2. 三种运行形态

| 形态 | 走哪条链路 | 适用场景 |
|---|---|---|
| 本地（LOCAL） | App → proot/Ubuntu → `dsh` | 出门不带电脑，手机自己干活 |
| 远程（REMOTE） | App → `http://主机:端口/api/mobile/v1/chat` | 算力留在电脑，手机只做遥控 |
| 直连（DIRECT） | App → 任意 OpenAI 兼容接口 | 不想装引擎，填 Key 就能用 |

切换入口有两处：控制台顶部的分段控件、会话页右上角的模式徽标。

---

## 3. 目录结构

```
dsh-mobile/
├── app/src/main/
│   ├── java/com/dsh/mobile/
│   │   ├── MainActivity.kt          五页签容器
│   │   ├── DashboardFragment.kt     控制台：引擎、指标、画质、增强开关
│   │   ├── SessionsFragment.kt      会话列表
│   │   ├── ChatActivity.kt          对话：气泡、排队、状态联动
│   │   ├── ToolsFragment.kt         工具页入口
│   │   ├── SimpleListActivity.kt    供应商/审批/定时/记忆/插件/自检
│   │   ├── TerminalActivity.kt      双通道终端
│   │   ├── FilesActivity.kt         三区域文件浏览
│   │   ├── ToolboxActivity.kt       计算器 / 记账 / 待办
│   │   ├── PhoneControlActivity.kt  手机操控面板
│   │   ├── WorkflowActivity.kt      工作流（多步技能）
│   │   ├── ThemeActivity.kt         外观工作室
│   │   ├── PetFragment.kt           桌宠设置
│   │   ├── PetService.kt            桌宠悬浮窗 + 物理抛掷
│   │   ├── DshA11yService.kt        无障碍：读屏 / 点按 / 输入
│   │   ├── LocalRuntime.kt          proot + rootfs 装配与执行
│   │   ├── rt/TarExtractor.kt       纯 Kotlin tar 解包（pax/长文件名/软链）
│   │   ├── ReplyEngine.kt           三形态路由 + OpenAI 兼容客户端
│   │   ├── Providers.kt             供应商预设与持久化
│   │   ├── Store.kt                 审批 / 定时 / 记忆仓库
│   │   ├── Scheduler.kt             定时任务调度
│   │   ├── TaskReceiver.kt          任务执行 + 通知
│   │   ├── Prefs.kt                 配置中心
│   │   └── ui/GlassCard.kt, ui/PetView.kt
│   ├── assets/rt/
│   │   ├── arm64/  proot + libtalloc + libandroid-shmem + libandroid-support + libtermux-exec
│   │   ├── arm/    同上，32 位版本
│   │   └── bootstrap.sh   rootfs 内安装 Node + dsh
│   └── res/        深色玻璃风 UI、矢量图标、无障碍配置
├── keystore/       自签名 keystore（演示用，正式发布请换成自己的）
└── build.sh        一键构建
```

---

## 4. 构建

```bash
# 需要 JDK 17（AGP 7.4 的 jlink 要求）+ Android SDK（platform 33 / build-tools 33.0.2）
export ANDROID_HOME=/opt/android-sdk
./gradlew :app:assembleRelease     # 或：gradle :app:assembleRelease
```

产物：`app/build/outputs/apk/release/app-release.apk`（约 5 MB）。

在 Termux 里构建也可以：

```bash
pkg install openjdk-17 gradle android-sdk
sdkmanager "platforms;android-33" "build-tools;33.0.2"
gradle :app:assembleRelease
```

签名：`app/build.gradle` 里读的是 `keystore/dsh-release.jks`（口令 `dshmobile`）。正式分发前换成自己的：

```bash
keytool -genkeypair -keystore keystore/my-release.jks -alias my -keyalg RSA -keysize 2048 -validity 10000
```

---

## 5. 远程桥接协议（自己实现一个只要 20 行）

App 侧请求：

```http
POST /api/mobile/v1/chat
Content-Type: application/json

{"pair": "<配对码>", "message": "帮我看下构建日志"}
```

服务端返回任意一种即可：

```json
{"reply": "日志里有 3 处 warning。"}
```

```json
{"content": "…"}
```

电脑端最小实现（Node）：

```js
import http from 'node:http'
http.createServer((req, res) => {
  if (req.method !== 'POST' || req.url !== '/api/mobile/v1/chat') return res.writeHead(404).end()
  let body = ''
  req.on('data', c => body += c)
  req.on('end', async () => {
    const { pair, message } = JSON.parse(body)
    if (pair !== process.env.PAIR) return res.writeHead(401).end('bad pair')
    // 这里换成调用本机 dsh / 你的 agent
    res.writeHead(200, { 'Content-Type': 'application/json' })
    res.end(JSON.stringify({ reply: '收到：' + message }))
  })
}).listen(8788)
```

---

## 6. 本地运行时是怎么装配的

1. **proot 落地**：把 `assets/rt/<abi>/` 里的 proot 与 4 个依赖库复制到 `files/rt/<abi>/`，`proot` 置为可执行。
2. **rootfs**：从清华镜像或官方 cdimage 下载 `ubuntu-base-24.04*-base-arm64.tar.gz`（arm 设备用 armhf，约 30 MB），用仓库内自带的 tar 解包器解到 `files/ubuntu/`。解包器支持 pax 扩展头、GNU 长文件名、软链与硬链，并恢复可执行位。
3. **bootstrap**：`proot -0 -r files/ubuntu … /bin/sh /root/bootstrap.sh`，脚本里 `apt` 装 curl/git，NodeSource 装 Node 20，`npm i -g dsh`。
4. **执行**：之后所有命令都走 `LocalRuntime.exec()`，绑定 `/dev /proc /sys /system` 与 App 私有目录（映射为 `/host-home`）。

免 root、免 Termux，全部落在 App 沙箱内；卸载 App 即全部清除。

---

## 7. 权限说明

| 权限 | 用途 | 是否必需 |
|---|---|---|
| INTERNET / ACCESS_NETWORK_STATE | 下载 rootfs、调模型、连远程主机 | 直连/远程/本地装配时需要 |
| SYSTEM_ALERT_WINDOW | 桌宠悬浮窗 | 只开桌宠时 |
| FOREGROUND_SERVICE / POST_NOTIFICATIONS | 桌宠常驻、定时任务完成推送 | 可选 |
| 无障碍服务（BIND_ACCESSIBILITY_SERVICE） | 读屏、点按、输入 | 只在用手机操控时 |

数据全部在本机：会话、记忆、审批、任务写在 SharedPreferences 与私有目录；只有你配置的模型请求会带内容出去。**纯离线模式**打开后，App 不发任何外网请求。

---

## 8. 液态玻璃的开启闸门

玻璃效果每帧要多做一次模糊与高光合成。所以开关不是一键直开，而是先问两句：

1. 现在这套界面画质够用吗？
2. 这台机器的性能够用吗？

只有「不够用，想更精致」+「性能够用」同时成立才真正开启；其余情况会劝你先别折腾，并保持关闭。中低端机的默认状态是：标准画质、玻璃关闭。

---

## 9. 已知限制（请务必先看）

- **本项目只做了编译与静态校验，没有在真机上跑过。** UI 观感、proot 首次装配耗时、无障碍手势在各家 ROM 上的表现都需要你实测。
- **本地运行时只覆盖 ARM**（arm64 / armhf）。x86 与 x86_64 设备能装、能直连模型、能用工具，但 proot 跑不起来，会给出明确提示。
- **rootfs 下载约 30 MB，解压后 200 MB+，装 Node 再占 100 MB+**，建议留 1 GB 空间。
- 会话列表里内置了 3 条示例会话，用于先看界面；真实会话接上引擎后应替换为引擎的会话文件。
- 桌宠为纯矢量自绘，风格与官方 Live2D 不同；想要 Live2D 可在本机装 `dsh-whale-girl-live2d` 插件走 Web 界面。
- 未内置 GGUF 端侧推理与本机生图，路线图见下。

---

## 10. 路线图

- [ ] llama.cpp 端侧推理（GGUF，可导入模型）
- [ ] OpenAI Images 兼容生图入口
- [ ] 语音输入（系统识别器 + 离线听写）
- [ ] 多主机管理（分组、扫码配对、断线重连）
- [ ] 会话持久化换成本地 SQLite
- [ ] 悬浮球（任意界面唤起对话）
- [ ] 平板 / 横屏双栏布局

---

## 11. 协议

MIT。你可以任意改、任意分发、闭源商用也行；自签名 keystore 与示例密钥请自行替换。
