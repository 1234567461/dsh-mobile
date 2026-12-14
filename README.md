# DSH Mobile

把 DeepSeek Harness 搬到手机上：一个 Android 启动器，用 proot + Linux rootfs 在本地跑真实环境，不需要 root、不需要 Termux。

UI 是纯 Kotlin + Canvas 实现，`>_` 图标、桌宠、启动动画都是自己画的；安装包不含任何 `.so`，同一个 APK 在 32 位与 64 位设备都能装。

## 当前版本：1.0.3

| 能力 | 1.0.1 | 1.0.3 |
| --- | --- | --- |
| 页签切换 | 点一下就卡死/崩 | 已修（根因是导航回调里回写选中态，无限递归） |
| 启动过程 | 白屏硬切 | `>_` 描边书写动画 + 品牌淡入 + 淡出转场 |
| 首次使用 | 无向导，直接进主页 | 5 步向导：发行版 → 镜像 → 组件 → 文件访问 → 执行 |
| 安装过程 | 只有黑屏等待 | 进度条 + 实时日志 + 常驻通知 + **停止按钮** |
| Linux 文件 | 看不见手机文件 | proot 挂载 /sdcard、Download、DCIM 等，可自选 |
| 插件 | 只能复制命令 | 在 proot 里真装，日志实时回传，可中途停止 |
| 崩溃排查 | 什么也看不到 | 未捕获异常落盘，下次启动弹窗可复制 |
| 应用图标 | 部分 ROM 显示空白 | 改纯实色描边，兼容旧启动器 |

## 它到底做什么

1. **本地运行时**：向导把 proot（Termux 同源 5.1.107）写进 App 私有目录，下载 Ubuntu base rootfs 并解包，然后在 proot 里装基础工具、Node、dsh CLI。全程不 root。
2. **32/64 位自适应**：`Build.SUPPORTED_ABIS` 判断架构，64 位拉 `arm64` 版 proot 和 `ubuntu-base-*-arm64`，32 位拉 `arm` 版与 `armhf` rootfs。
3. **外部目录挂载**：`Mounts` 探测宿主目录，`-b host:guest` 传为 proot 参数，客端在 `/mnt/phone`、`/mnt/download` 等处可见。
4. **随时可停**：`LocalRuntime.cancel()` 置标志 + `Process.destroy()`；下载循环、tar 解包（每 256 块检查一次）都会响应；前台通知与服务处理也挂「停止」动作。
5. **远程与直连**：不想装本地环境也能用 —— 远程主机模式与直连 API 模式都在，向导里可以选「以后再说」。

## 构建

需要 JDK 17、Android SDK 33、Gradle 7.6.4。

```bash
# 1. 拉取 proot 二进制（仓库不存二进制，需现场下载）
./tools/fetch-proot.sh

# 2. 配置签名（可选，没有则用 debug 签名）
cp keystore.properties.example keystore.properties

# 3. 编译
gradle :app:assembleRelease
# 产物：app/build/outputs/apk/release/app-release.apk
```

`app/src/main/assets/rt/` 下的 proot 与依赖库由 `tools/fetch-proot.sh` 自动拉取，`.gitignore` 已排除。

## 目录

```
app/src/main/java/com/dsh/mobile/
  SplashActivity.kt        启动页，动画结束后决定去向导还是主页
  SetupWizardActivity.kt   5 步初始化向导
  MainActivity.kt          底部导航容器（注意：导航回调里绝不能回写选中态）
  LocalRuntime.kt          proot 安装、rootfs 下载解包、bootstrap、命令执行、插件安装
  Mounts.kt                外部目录探测与挂载选择
  RuntimeService.kt        前台服务 + 常驻通知 + 停止入口
  CrashCatcher.kt          未捕获异常落盘与下次启动回显
  rt/TarExtractor.kt       纯 Kotlin tar 解包（支持可取消）
  ui/SplashView.kt         Canvas 绘制的启动动画
  ui/PetView.kt            桌宠
```

## 已知边界

- proot 只提供 ARM 版：x86/x86_64 设备无法使用本地运行时（会明确提示，可走远程/直连）。
- 镜像源是硬编码的三个（清华 TUNA / 阿里云 / Ubuntu 官方），选中的源失败会自动回落，但落回用的 URL 未做逐条连通性校验。
- rootfs 装在 App 私有目录，卸载应用会一起删掉；占用约 250–400 MB。
- 无障碍服务与悬浮窗权限需要用户手动授予，应用内不会绕过系统的授权流程。

## 许可

MIT，见 `LICENSE`。
