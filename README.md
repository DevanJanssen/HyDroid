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

## Play with a controller

Connect a controller, or use the built-in one on a handheld. The on-screen controls turn off by themselves.

The controller also works in the launcher. When the launcher opens, the instance you played last is selected, so press **A** to launch it.

| Button | Action |
| --- | --- |
| D-pad or left stick | Move the selection |
| **A** | Select |
| **B** | Go back, or close a menu or dialog |
| **LB** and **RB** | Change the page: **Instances**, **News**, **Profiles**, **Settings** |

In the game, to change the resolution, battery mode and other device settings, touch the screen. The settings button appears at the top for five seconds. Drag it to move it. In the settings, **LB** and **RB** change the section, the D-pad moves, **A** selects, and **B** closes.

## Use a second screen

On a device with two screens, such as the AYN Thor, the second screen has three tabs:

- **Map:** the map around you with the compass at the top and your coordinates on the right. The map also shows the day and time, the biome, the frame rate, and a zoom from 0.5x to 4x.
- **Inventory:** your character, armor, and items. Tap an item and then a slot to move it, or drag it there. **Quick** moves the selected item between the inventory and the hotbar, or puts armor on. **Split** moves half of it to a free slot, **Drop** drops it, and **Sort** sorts the inventory.
- **Settings:** render distance, field of view, brightness, volume, and other options. Render distance and field of view change after a restart of the game.

**Hotbar** in the **Settings** tab chooses where the hotbar is: **Classic** (main screen), or the top or bottom of the second screen. Tap a slot there to select it.

The map, inventory, and hotbar work in worlds that run on your own device, not on online servers.

Select **All options...** to open the full settings. **Second screen** there turns parts of the map page on or off. The game's own compass is hidden while the **Map** tab shows it.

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
