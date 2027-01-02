# Galaxy Capture Tools

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/GalaxyCaptureTools?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/GalaxyCaptureTools/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/GalaxyCaptureTools/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/GalaxyCaptureTools?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases/latest)
![Android 15+](https://img.shields.io/badge/Android-15%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [Русский](README.ru.md) · [Português (Brasil)](README.pt-BR.md) · [Bahasa Indonesia](README.id.md) · [Türkçe](README.tr.md) · [Español](README.es.md)

Galaxy Capture Tools 是一款实验性 Vector 模块，用于扩展 Android 原生与三星的屏幕录制和截屏功能。

Android 15（API 35）及以上 · 仅限 64 位 ARM（`arm64-v8a`） · 最新已签名正式版 APK 可从 [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) 或 [GitHub Releases](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases) 获取。

## 主要功能

### 录制区域与旋转

- 保持开始录制时的视频尺寸，并随设备旋转将画面旋转 90 度以减少黑边。
- 忽略 180 度倒置旋转的开关独立于黑边修正。
- 可从三星“要录制的区域”打开专用选择器，通过历史记录、完整列表和搜索选择应用或窗口。
- 可将录制锁定到所选的主窗口。

### 音频

- 录制单个应用时，可选择仅录制该应用音频或录制设备全部音频。
- Android 原生与三星录屏均支持在内部音频中包含通话播放音（默认关闭）。
- 支持同时录制媒体与麦克风，或在使用扬声器时优先麦克风；三星录屏还支持调节录音音量。

### 操作界面与截屏

- 可分别调整录制工具栏、倒计时以及右侧重复显示的投屏图标。
- 将三星录制指示条移至右侧后仍支持点击停止录制（适用于竖屏，默认关闭）。
- 减少录制中旋转画面或连续截屏时操作界面的入镜。
- 截屏与录屏限制解除可分别开关（默认均关闭）。
- 支持在游戏中隐藏截屏工具栏，或跳过截屏后的自动分析。
- **将保存后的截屏分析限制在 10% CPU**（需要 root 权限）：将三星保存后的截屏分析进程限制在全核总 CPU 时间的 10%，并通过避免常驻子 Shell 创建的省电退避监控降低开销。
- 可让 Samsung Capture 或 SystemUI 的截屏进程常驻内存待命，以减少截屏启动耗时（会增加内存占用）。
- 在保持 Samsung Capture 待命的同时，可在工具栏关闭后通过 DexKit 定位的清理逻辑自动释放无用 GPU/图形缓存。
- 与三星“屏幕截图和屏幕录制 → 自定义设置”保持同步。

自 v0.4.15 起，拍摄控件的毛玻璃效果改由 [Galaxy Glass Tools](https://github.com/OneUI-Mods/GalaxyGlassTools) 管理，并会自动迁移旧版设置一次。

## 系统要求

安装需要运行 Android 15（minSdk 35）及以上版本的 64 位 ARM（`arm64-v8a`）设备，目标 SDK 为 Android 17（targetSdk 37）。使用模块需要受支持的 root 环境及支持 libxposed API 102 的 Vector。

- **Android 15 / 16 的 Galaxy 设备**：在兼容版本的 Samsung Capture 上支持游戏中隐藏截屏工具栏与跳过自动分析；Android 16 在内部结构匹配时也支持屏幕录制功能。
- **Android 17 / One UI 9 及以上 Galaxy 设备**：不按机型或版本号硬编码限制，而是逐项匹配 SystemUI、Samsung Capture 与系统框架内部结构。验证情况请参阅 [Android 17 兼容性记录（日语）](compatibility/android17.md)。

## 安装与使用

1. 从 [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) 或 [GitHub Releases](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases) 安装已签名的正式版 APK。
2. 在 Vector 中启用模块，并勾选 Android 系统、SystemUI 与 Samsung Capture（在 Android 15/16 仅使用截屏功能时只需勾选 Samsung Capture）。
3. 首次加载至系统框架时请执行软重启。
4. 在应用内开启总开关并选择所需功能，变更从下一次录制或截屏生效。

也可以在三星设置中的**高级功能 → 屏幕截图和屏幕录制 → 自定义设置**中直接打开设置。

### 标签页与外观

- 提供**通用**、**Galaxy**、**状态**、**关于**四个标签页（仅截屏模式下隐藏通用标签页与自动启动开关）。
- 支持 Material 3 浅色/深色主题及 **Material You** 动态取色；在**关于 → 开源许可证**中可全屏检索并复制应用（MIT）与依赖库许可证。

## 支持语言

应用完整支持以下 10 种语言。在 Android 13 及以上系统中，还可通过系统内置的“应用语言”设置（设置 → 应用 → Galaxy Capture Tools → 语言）单独设置本应用语言。

- 英语（`en`）
- 日语（`ja`）
- 韩语（`ko`）
- 简体中文（`zh-CN`）
- 繁体中文（`zh-TW`）
- 俄语（`ru`）
- 葡萄牙语（巴西）（`pt-BR`）
- 印度尼西亚语（`id`）
- 土耳其语（`tr`）
- 西班牙语（`es`）

## 开机自动启动、首次解锁与更新兼容性

- **开机自动启动**默认开启，仅恢复已勾选功能，不改动总开关、权限或锁屏限制。
- 依赖设置和缓存分析结果的 Hook 会在**开机后首次解锁**时通过系统事件初始化，不轮询也不新增常驻服务。
- 更新目标应用后请先打开一次 Galaxy Capture Tools 完成准备，再重新打开目标应用。模块使用 DexKit 2.3.1 动态识别目标并按应用缓存结果，无法唯一识别的功能会自动跳过。

## 稳定性、轻量化与限制

- 全面优化了 DexKit 探索、崩溃保护（HostGuard / CrashGuard）、SystemUI 主线程热点路径、音频/录制回退逻辑以及保存后截屏 CPU 限制监控。
- 正式版 APK 仅含 `arm64-v8a` 与 10 种语言，启用 R8 压缩、排除冗余元数据并采用 V2/V3 签名，减少 APK 体积与目标进程 DEX 内存占用。
- 三星“部分屏幕”模式不应用旋转修正；部分 DRM 保护内容即使开启解除限制仍可能显示黑屏。
- 通话音频录制为实验性功能，蜂窝通话、蓝牙或其他音频通道及应用自定义音频路径可能无法录制。

## 停用与崩溃保护

关闭总开关可在保留单项设置的情况下暂停全部扩展；彻底停用请在 Vector 中禁用并重载目标进程。连续崩溃时 HostGuard 会暂停对应进程的 Hook，解决问题后在**状态 → 重置崩溃保护**并软重启即可恢复（模块或目标应用版本更新时自动重置）。

## 开发者信息与许可证

构建步骤、架构与验证方法请参阅[开发者指南（日语）](development.md)与[构建环境](build-environment.md)。反馈问题请前往 [Issues](https://github.com/OneUI-Mods/GalaxyCaptureTools/issues) 并附上设备型号、OS 与目标应用版本及复现步骤。

本应用基于 [MIT 许可证](../LICENSE) 发布，并非三星官方应用。

[OneUI Mods 应用目录](https://github.com/OneUI-Mods)

## 支持开发

如果这个项目对你有帮助，欢迎通过 [GitHub Sponsors](https://github.com/sponsors/ryuya0124) 支持我的开发工作。

[![支持开发](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
