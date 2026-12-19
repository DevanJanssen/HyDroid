// Copyright (C) 2026 Hyprism Launcher
// SPDX-License-Identifier: GPL-3.0-only

package org.hyprism.game;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The phone options of the game, kept in the game's own process and changed from the in-game panel
 * (GameSettingsPanel). Resolution, battery mode and lighter textures are read when the game starts,
 * so changing them asks for a restart; the control size and the pre-generation apply at once.
 */
final class GameSettings {
    /** The 3D view heights the panel offers; 0 keeps the game's own render scale. */
    static final int[] RESOLUTIONS = { 0, 540, 480, 360, 240 };

    /** Where the hotbar is: in the game, or at the top or the bottom of the second display. */
    static final int HOTBAR_CLASSIC = 0, HOTBAR_TOP = 1, HOTBAR_BOTTOM = 2;

    /** Whole numbers in the game's own Settings.json, which it reads when it starts. */
    static final String VIEW_DISTANCE = "ViewDistance", FIELD_OF_VIEW = "FieldOfView";

    private static int startedHeight = -1;
    private static boolean startedBattery, startedHalf;

    private GameSettings() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("game-settings", Context.MODE_PRIVATE);
    }

    static int renderHeight(Context c) {
        return prefs(c).getInt("renderHeight", 0);
    }

    static boolean batterySaver(Context c) {
        return prefs(c).getBoolean("batterySaver", false);
    }

    static boolean halfTextures(Context c) {
        return prefs(c).getBoolean("halfTextures", false);
    }

    static boolean pregenerate(Context c) {
        return prefs(c).getBoolean("pregenerate", true);
    }

    /** The map, inventory and settings on a second display (SecondScreen). */
    static boolean secondScreen(Context c) {
        return prefs(c).getBoolean("secondScreen", true);
    }

    /** The compass on the second display; the game's own is hidden while it shows there. */
    static boolean secondCompass(Context c) {
        return prefs(c).getBoolean("secondCompass", true);
    }

    static boolean secondMarkers(Context c) {
        return prefs(c).getBoolean("secondMarkers", true);
    }

    static boolean secondBiome(Context c) {
        return prefs(c).getBoolean("secondBiome", true);
    }

    static boolean secondCoordinates(Context c) {
        return prefs(c).getBoolean("secondCoordinates", true);
    }

    static int hotbarPlace(Context c) {
        return prefs(c).getInt("hotbarPlace", HOTBAR_CLASSIC);
    }

    static void setHotbarPlace(Context c, int place) {
        prefs(c).edit().putInt("hotbarPlace", place).apply();
    }

    private static File gameSettings(Context c) {
        return new File(c.getExternalFilesDir(null), "UserData/Settings.json");
    }

    private static Pattern gamePattern(String name) {
        return Pattern.compile("(\"" + name + "\"\\s*:\\s*)(\\d+)");
    }

    /** One of the game's own settings: the value chosen here, or else the game's. 0 if there is none. */
    static int gameValue(Context c, String name) {
        int chosen = prefs(c).getInt(name, 0);
        if (chosen > 0)
            return chosen;
        try {
            Matcher m = gamePattern(name).matcher(new String(Files.readAllBytes(gameSettings(c).toPath()), StandardCharsets.UTF_8));
            return m.find() ? Integer.parseInt(m.group(2)) : 0;
        } catch (IOException e) {
            return 0;
        }
    }

    /** Waits for the next start: the open game would overwrite its file. */
    static void setGameValue(Context c, String name, int value) {
        prefs(c).edit().putInt(name, value).apply();
    }

    /** Puts the chosen values in the game's file, once, so the game's own menu can change them after. */
    static void applyGameValues(Context c) {
        File file = gameSettings(c);
        try {
            if (!file.isFile())
                return;
            String json = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8), old = json;
            for (String name : new String[] { VIEW_DISTANCE, FIELD_OF_VIEW }) {
                int value = prefs(c).getInt(name, 0);
                if (value > 0)
                    json = gamePattern(name).matcher(json).replaceFirst("$1" + value);
            }
            if (!json.equals(old))
                ServerSetup.writeText(file, json);
            prefs(c).edit().remove(VIEW_DISTANCE).remove(FIELD_OF_VIEW).apply();
        } catch (IOException e) {
            android.util.Log.w("HytaleSetup", "could not change the game's settings: " + e);
        }
    }

    /** Bedrock-style touch: a tap anywhere uses or places at the crosshair, holding breaks or attacks. */
    static boolean touchAim(Context c) {
        return prefs(c).getBoolean("touchAim", false);
    }

    /** Scale of the touch controls, 0.6 to 1.6. */
    static float controlSize(Context c) {
        return Math.max(0.6f, Math.min(1.6f, prefs(c).getFloat("controlSize", 1f)));
    }

    static void setRenderHeight(Context c, int height) {
        prefs(c).edit().putInt("renderHeight", height).apply();
    }

    static void setBatterySaver(Context c, boolean on) {
        prefs(c).edit().putBoolean("batterySaver", on).apply();
    }

    static void setHalfTextures(Context c, boolean on) {
        prefs(c).edit().putBoolean("halfTextures", on).apply();
    }

    static void setPregenerate(Context c, boolean on) {
        prefs(c).edit().putBoolean("pregenerate", on).apply();
    }

    static void setSecondScreen(Context c, boolean on) {
        prefs(c).edit().putBoolean("secondScreen", on).apply();
    }

    static void setSecondCompass(Context c, boolean on) {
        prefs(c).edit().putBoolean("secondCompass", on).apply();
    }

    static void setSecondMarkers(Context c, boolean on) {
        prefs(c).edit().putBoolean("secondMarkers", on).apply();
    }

    static void setSecondBiome(Context c, boolean on) {
        prefs(c).edit().putBoolean("secondBiome", on).apply();
    }

    static void setSecondCoordinates(Context c, boolean on) {
        prefs(c).edit().putBoolean("secondCoordinates", on).apply();
    }

    static void setTouchAim(Context c, boolean on) {
        prefs(c).edit().putBoolean("touchAim", on).apply();
    }

    static void setControlSize(Context c, float size) {
        prefs(c).edit().putFloat("controlSize", size).apply();
    }

    /** Remembers what this run of the game started with, to tell later whether a restart is needed. */
    static void snapshot(Context c) {
        startedHeight = renderHeight(c);
        startedBattery = batterySaver(c);
        startedHalf = halfTextures(c);
    }

    static boolean restartNeeded(Context c) {
        return startedHeight >= 0
            && (renderHeight(c) != startedHeight || batterySaver(c) != startedBattery
                || halfTextures(c) != startedHalf || prefs(c).contains(VIEW_DISTANCE) || prefs(c).contains(FIELD_OF_VIEW));
    }
}
