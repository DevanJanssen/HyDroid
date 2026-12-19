<!--
Copyright (C) 2026 Hyprism Launcher
SPDX-License-Identifier: GPL-3.0-only
-->

<div align="center">

<img src="docs/media/logo.png" width="360" alt="Hytale: Out of the Breach logo">

# HyDroid

**Play Hytale natively on Android, with your own account.**

This fork is made with [Claude](https://claude.com/claude-code).

### [Download from Releases](https://github.com/DevanJanssen/HyDroid/releases)

<img src="docs/media/evolution/14-lighting-fixed.jpg" width="820" alt="A Hytale forest on Android with sunlight and tree shadows">

</div>

HyDroid runs the official macOS arm64 version of Hytale directly on your device's processor, without a CPU emulator. Local worlds, online servers, touch controls and gamepads are supported.

> [!IMPORTANT]
> No game files are included. The app signs in with your Hytale account and downloads the game from Hytale's servers. HyDroid is a work in progress and is not affiliated with Hypixel Studios.

## Requirements

- An ARM64 device with Android 11 or later. The original project was tested on a Galaxy S23.
- A Hytale account.
- About 6.5 GB of free storage while installing.

## Install

1. Download the APK from [Releases](https://github.com/DevanJanssen/HyDroid/releases) and install it.
2. Open **Hytale**, go to **Profiles**, choose **Create New Profile** and sign in.
3. Open **Instances**, select **Hytale** and tap **Install**. You can turn the screen off or use other apps while it installs.
4. Tap **Launch**. The first start takes a little longer.

To get updates automatically, add `https://github.com/DevanJanssen/HyDroid` to [Obtainium](https://github.com/ImranR98/Obtainium).

> [!WARNING]
> HyDroid cannot be installed over HytaleMobile because the two are signed with different keys. Uninstalling HytaleMobile also deletes its game files and local worlds, so back up your worlds first.

## Screenshots

| Touch controls | Combat |
|:---:|:---:|
| <img src="docs/media/evolution/20-touch-controls-bindings.jpg" alt="Touch controls with the action and controller label on each button"> | <img src="docs/media/evolution/19-skeleton-fight.jpg" alt="Fighting a Skeleton Fighter"> |

## Known issues

- Exploring new land is heavy while the server generates it. Pre-generating the world helps.
- Signing in through the phone's browser can hang on Cloudflare's check.
- The game closes with *Broken pipe* if the local server stops.

## Development

- [Build and release guide](Docs/content/en/development/android.mdx)
- [How it works](Docs/content/en/architecture/android.mdx)

## Credits and license

HyDroid is a fork of [HytaleMobile](https://github.com/BelmanteGu/HytaleMobile) by [Projeto Belmante](https://www.youtube.com/@belmante), which is built on the [Hyprism](https://github.com/hyprismteam/Hyprism) launcher. The touch controls are inspired by the YouTube channel [Zhondre](https://www.youtube.com/@Zhondre).

The code is licensed under [GPL-3.0](LICENSE). Other components keep their own licenses, listed in the [third-party notices](THIRD_PARTY_NOTICES.md). Hytale and its logo are © Hypixel Studios.
