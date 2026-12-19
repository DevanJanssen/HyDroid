<!--
Copyright (C) 2026 Hyprism Launcher
SPDX-License-Identifier: GPL-3.0-only
-->

# Backlog

## Shadows still look wrong

Seen on an AYN Thor with Hytale 0.8.3 and the lowest shadow quality.

- Drawing the shadow map at full size (`gl_tune.c`) gave clean edges, but the problem is not fully solved.
- Before that change, a view straight down near rocks showed dark, blocky patches on the grass that matched no object.
- Next step: capture the fault on screen, then compare with other shadow quality settings and with the ambient occlusion pass, which also filters the shadows between frames.

## Torch light stops at a straight edge

Seen on an AYN Thor with Hytale 0.8.3: the light of a torch ends at a hard line instead of fading out, like a square around the player.

- The line matches the end of the first depth slice of the game's light grid (16 x 8 x 24 clusters, `uLightGridTexture`). The next slices do list the light, but show no light.
- The translated light shader reads correctly, and a test on the Adreno 740 read the grid format (`GL_RG16UI` through `isampler3D`) without errors.
- The light list (`uLightIndicesOrDataBufferTexture`) is not resized while playing, so a stale buffer size is not the cause.
- Next step: use `HYPRISM_SHADER_REPLACE` to show the light index, position, and radius that the shader reads in the second slice.

## More on the second screen

The second screen shows the map, inventory, and settings of local worlds (`SecondScreenView.java`).

- Online servers need another source for the map and inventory, because HyDroid cannot add a plugin there.
- The character is the picture that the game saves for its menu. It does not show armor that is put on.
- Frame generation and reach around have no known setting in the game. Leave them out unless they can really work.
