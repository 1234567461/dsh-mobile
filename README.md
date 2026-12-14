# DSH Mobile

把 DeepSeek Harness 搬到手机上：一个 Android 启动器，用 proot + Linux rootfs 在本地跑真实环境，不需要 root。

形象是 **鲿鱼娘** —— DeepSeek 的同人拟人化形象：蓝色渐变长发、头顶呆毛、白色蕾丝女仆头巾、鲿鱼鳍状耳朵、深蓝女仆装与白围裙、身后一条大鲿尾，主食白饭，傲娇嘴甜，管用户叫「鱼片」。她本来就是 DeepSeek 的「蓝色大肥鱼」，放在 DSH 上正好。

## 当前版本：1.0.4

| 问题 | 之前 | 现在 |
| --- | --- | --- |
| proot 跑不起来 | `error=13 Permission denied` | 已修，改从 nativeLibraryDir 执行 |
| 页签切换 | 点一下就卡死/崩 | 已修（导航回调里回写选中态造成无限递归） |
| 启动过程 | 白屏硬切 | `>_` 描边书写动画 + 品牌淡入 + 淡出转场 |
| 首次使用 | 无向导 | 5 步向导：发行版 → 镜像 → 组件 → 文件访问 → 执行 |
| 安装过程 | 只有黑屏等待 | 进度条 + 实时日志 + 常驻通知 + **停止按钮** |
| Linux 文件 | 看不见手机文件 | 挂载 /sdcard、Download、DCIM 等，可自选 |
| 插件 | 只能复制命令 | 在 proot 里真装，日志实时回传，可中途停 |
| 应用图标 | 空白 / `>_` | 鲿鱼娘捧着碗吃白饭 |
| 桌宠 | 纯矢量小生物 | 鲿鱼娘立绘，呼吸缩放 + 上下轻浮 |

## 为什么 proot 要放在 lib 目录

Android 10 起，SELinux 不再允许 `untrusted_app` 执行 `app_data_file` —— 也就是 `/data/user/0/<包名>/files` 下的任何二进制。把 proot 解到那里再 `chmod +x` 没有任何用，`ProcessBuilder.start()` 直接 `error=13 Permission denied`。

官方允许执行的只剩 apk 自己的 lib 目录（`apk_data_file`）。所以这里把 proot 改名成 `libproot.so` 放进 `jniLibs`，`useLegacyPackaging = true` + `android:extractNativeLibs="true"` 让它真的被解压到 `nativeLibraryDir`，运行时从那里执行。
依赖库（`libtalloc.so.2` 等）只需 mmap、不需执行，仍可以放私有目录。

## 构建

需要 JDK 17、Android SDK 33、Gradle 7.6.4。

```bash
# 1. 拉 proot 二进制 + 生成 jniLibs + 取形象图
./tools/fetch-proot.sh

# 2. 配置签名（可选，没有则用 debug 签名）
cp keystore.properties.example keystore.properties

# 3. 编译
gradle :app:assembleRelease
# 产物：app/build/outputs/apk/release/app-release.apk
```

## 目录

```
app/src/main/java/com/dsh/mobile/
  SplashActivity.kt        启动页，动画结束后决定去向导还是主页
  SetupWizardActivity.kt   5 步初始化向导
  MainActivity.kt          底部导航容器（导航回调里绝不能回写选中态）
  LocalRuntime.kt          proot 安装、rootfs 下载解包、bootstrap、命令执行、插件安装
  Mounts.kt                外部目录探测与挂载选择
  RuntimeService.kt        前台服务 + 常驻通知 + 停止入口
  CrashCatcher.kt          未捕获异常落盘与下次启动回显
  rt/TarExtractor.kt       纯 Kotlin tar 解包（支持可取消）
  ui/SplashView.kt         Canvas 绘制的启动动画
  ui/PetView.kt            桌宠（优先画鲿鱼娘立绘）
app/src/main/jniLibs/<abi>/  proot 以 libproot.so 形式随包安装
```

## 已知边界

- proot 只有 ARM 版：x86/x86_64 设备装不上本地运行时（会明确提示，可走远程/直连）。
- 镜像源硬编码三个（清华 TUNA / 阿里云 / Ubuntu 官方），选中的源失败会自动回落。实测清华与阿里云对 ubuntu-base 归档会返回 403，实际回落到了 Ubuntu 官方源（25 MB），能用但国内偏慢。
- rootfs 装在 App 私有目录，卸载应用会一起删掉；占用约 250–400 MB。
- 无障碍服务与悬浮窗权限需用户手动授予。

## 许可

MIT，见 `LICENSE`。形象同人二创遵循社区惯例，仅用于个人使用。
