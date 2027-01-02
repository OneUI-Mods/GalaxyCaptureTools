# Galaxy Capture Tools

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/GalaxyCaptureTools?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/GalaxyCaptureTools/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/GalaxyCaptureTools/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/GalaxyCaptureTools?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases/latest)
![Android 15+](https://img.shields.io/badge/Android-15%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](README.md) · [English](README.en.md) · [한국어](docs/README.ko.md) · [简体中文](docs/README.zh-CN.md) · [繁體中文](docs/README.zh-TW.md) · [Русский](docs/README.ru.md) · [Português (Brasil)](docs/README.pt-BR.md) · [Bahasa Indonesia](docs/README.id.md) · [Türkçe](docs/README.tr.md) · [Español](docs/README.es.md)

Galaxy Capture Tools is an experimental Vector module that extends screen recording and screenshots on stock Android and Samsung devices.

Android 15 (API 35) or later · 64-bit ARM (`arm64-v8a`) only · Latest signed release APKs are available from [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) or [GitHub Releases](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases).

## Features

### Recording area and rotation

- Keep the initial video dimensions and rotate the captured image by 90 degrees as the device rotates to reduce black bars.
- Ignore 180-degree orientation changes independently of black-bar correction.
- Choose an app or window from Samsung’s **Area to record** using the dedicated picker with recent apps, a full list, and search.
- Optionally lock recording to the selected main window.

### Audio

- When recording an app, capture audio from that app alone or from the whole device.
- Optionally include call playback in internal audio on both stock Android and Samsung recorders. This is off by default.
- Record media and microphone audio together or prioritize the microphone when using the speaker. You can also adjust recording volume in Samsung Capture.

### Capture controls and screenshots

- Adjust the recording toolbar, countdown, and duplicate mirroring icon on the right independently.
- Move Samsung’s recording indicator to the right and still tap it to stop recording. This option is designed for portrait mode and is off by default.
- Reduce the appearance of capture controls in recordings during rotation and in consecutive screenshots.
- Configure screenshot and screen recording restriction overrides separately. Both are off by default.
- Hide the screenshot toolbar in games or skip automatic analysis immediately after taking a screenshot.
- **Limit post-save screenshot analysis to 10% CPU** (requires root). Caps Samsung’s post-save analysis process to 10% of total CPU time across all cores using a power-efficient backoff monitor without steady-state subshell forks.
- Keep Samsung Capture or SystemUI’s screenshot process ready in memory to reduce startup work when taking a screenshot. Standby uses additional RAM.
- Automatically release unused GPU and graphics caches while keeping Samsung Capture in standby. When enabled, the cleanup routine identified by DexKit runs shortly after the toolbar closes.
- Changes sync between the app and Samsung Capture’s **Custom settings**.

Since v0.4.15, [Galaxy Glass Tools](https://github.com/OneUI-Mods/GalaxyGlassTools) manages the glass effect for capture controls. It imports your previous glass settings once.

## Requirements

Installation requires a 64-bit ARM (`arm64-v8a`) device running Android 15 (minSdk 35) or later. The app targets Android 17 (targetSdk 37). The module requires a supported root environment and Vector with libxposed API 102 support.

- **Galaxy devices on Android 15 and 16** can hide the screenshot toolbar in games and skip automatic analysis on compatible Samsung Capture versions. Android 16 also supports screen recording features where the required internal structure matches.
- On **Galaxy devices running Android 17 / One UI 9 or later**, the module applies each feature when the relevant structures in SystemUI, Samsung Capture, and the system framework match. There is no fixed list of models or build numbers. See the [Android 17 compatibility notes (Japanese)](docs/compatibility/android17.md) for verification details.

## Installation and use

1. Install the signed release APK from [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) or [GitHub Releases](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases). Updates to the same package can be installed in place.
2. Enable the module in Vector and select Android System, SystemUI, and Samsung Capture. For screenshot features alone on Android 15 or 16, select Samsung Capture.
3. Perform a soft reboot to load the module into the system framework for the first time.
4. Turn on the master switch in the app and select the features you want. Settings apply to the next recording or screenshot. Check video and audio with a short test before an important recording.

In Samsung’s Settings app, you can also open **Advanced features → Screenshots and screen recordings → Custom settings**.

### Tabs and appearance

- **Shared** contains settings for both stock Android and Galaxy capture.
- **Galaxy** contains settings specific to Samsung Capture.
- **Status** shows the load status of each target and lets you reset crash protection.
- **About** lets you check the app version, toggle automatic startup and Material You, and view licenses.

In screenshot-only mode, the **Shared** tab and the automatic startup switch are hidden.

The app uses Material 3 colors throughout in light and dark modes. On supported devices, turn on **About → Material You** to match the app’s dynamic colors to your wallpaper. The default blue theme applies when the switch is off or the device does not support dynamic colors.

Open **About → Open-source licenses** to view licenses in full screen. **This app** shows the app’s MIT license, and **Open-source libraries** lists licenses for its dependencies. You can search the list and copy license text.

## Supported languages

The app supports all 10 languages below. On Android 13 and later, you can also set the app language independently of the system language via Android’s per-app language settings (**Settings → Apps → Galaxy Capture Tools → Language**).

- English (`en`)
- Japanese (`ja`)
- Korean (`ko`)
- Simplified Chinese (`zh-CN`)
- Traditional Chinese (`zh-TW`)
- Russian (`ru`)
- Portuguese (Brazil) (`pt-BR`)
- Indonesian (`id`)
- Turkish (`tr`)
- Spanish (`es`)

## Automatic startup after boot

Use **About → Start automatically after device boot**. The switch defaults to on if you have never set it. A saved off setting is preserved. Startup restores only the features you selected and leaves the master switch, permissions, and lock-screen restrictions unchanged. With startup off, supported apps can still load settings when opened.

## First unlock after boot

Settings preparation and initialization of hooks that use settings or saved discovery results wait for the first unlock after boot. The app listens for the system unlock event without polling or adding a resident service. Locking the screen again does not repeat initialization. Existing screen-off power-saving and security behavior is preserved.

## Compatibility after updates

After updating a target app, open Galaxy Capture Tools once, let preparation finish, then reopen the target app. No other OneUI Mods app is required.

DexKit 2.3.1 dynamically identifies where to apply each feature. Galaxy Capture Tools stores discovery results separately for each target app and reuses them while the target remains unchanged. A feature is skipped if its target cannot be identified uniquely. Compatibility with every OS or app update is not guaranteed.

## Stability and performance

- Cross-cutting improvements to DexKit discovery and crash protection (HostGuard / CrashGuard) harden discovery cache generations, runtime caches, native library loading, and settings provider fault handling.
- Optimizations to frequently executed paths on SystemUI’s main thread, audio and capture fallbacks, and the post-save screenshot CPU-limit monitor reduce unnecessary lookups and steady-state overhead.
- The release APK includes only `arm64-v8a` native libraries, uses R8 to shrink code and resources (`minifyEnabled` and `shrinkResources`), limits translations to the 10 supported locales with `localeFilters`, excludes unnecessary metadata, and uses V2/V3 signing. Together these reduce APK size and DEX memory use in target processes.

## Limitations

### Recording area and video

Rotation correction does not apply to Samsung’s **Part of screen** mode. Changes in aspect ratio unrelated to rotation may leave empty space to avoid cropping. When you leave a locked window, the recording shows black or the last frame to avoid displaying another app. Associated menus and popups may still appear.

Some DRM-protected content may still appear black even with a restriction override enabled.

### Call audio and recording scope

The switch under **Shared → Audio and status bar → Include call audio in internal audio** syncs with Samsung Capture’s **Custom settings → Audio** switch. Turning it on includes playback classified as call audio in internal audio. Turning it off excludes that playback. It defaults to off and takes effect on the next recording. The selected-app audio scope and microphone mode are preserved.

Call recording is experimental. Cellular calls, Bluetooth and other audio routes, and calls handled through custom app audio paths may be unavailable. Turning this switch off alone cannot exclude audio classified as media or speaker output picked up by the microphone.

Selected-app audio capture remains subject to that app’s playback capture restrictions. Adjusting the recording volume leaves the device’s playback volume unchanged.

## Disabling the module and crash protection

Turn off the master switch to stop all extensions while keeping individual settings. To disable the module completely, disable it in Vector and reload the target processes.

After repeated crashes, HostGuard suspends hooks in the affected process. Resolve the cause, select **Status → Reset crash protection**, then perform a soft reboot. Protection resets automatically when the module or target app version changes.

## Development and licenses

See the [developer guide (Japanese)](docs/development.md) and [build environment](docs/build-environment.md) for build instructions, architecture, and verification. Report problems through [Issues](https://github.com/OneUI-Mods/GalaxyCaptureTools/issues) with your device model, OS and target app versions, and steps to reproduce.

The app is released under the [MIT License](LICENSE). See the in-app or bundled third-party notices for dependency licenses. This is not an official Samsung app.

[OneUI Mods app catalog](https://github.com/OneUI-Mods)

## Support development

If this project helps you, consider supporting my work on [GitHub Sponsors](https://github.com/sponsors/ryuya0124).

[![Support development](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
