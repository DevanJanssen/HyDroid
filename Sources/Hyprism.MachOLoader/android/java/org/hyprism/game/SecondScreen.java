// Copyright (C) 2026 Hyprism Launcher
// SPDX-License-Identifier: GPL-3.0-only

package org.hyprism.game;

import android.app.Presentation;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Display;
import android.view.View;
import android.view.WindowManager;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/**
 * The window on a second built-in or connected display, such as the AYN Thor's lower screen, with the
 * map, the inventory and the settings (SecondScreenView). The data comes from the world server's plugin (server/map, installed here as files/server/map.jar
 * only while there is such a display), so it exists for worlds that run on this device.
 */
final class SecondScreen implements DisplayManager.DisplayListener {
    private static final String TAG = "HytaleHost";

    private final HytaleActivity activity;
    private final File assets;
    private final DisplayManager displays;
    private Presentation window;
    private SecondScreenView view;
    private boolean started;

    SecondScreen(HytaleActivity activity, File gameDir) {
        this.activity = activity;
        assets = new File(gameDir, "Assets.zip");
        displays = activity.getSystemService(DisplayManager.class);
        installPlugin();
    }

    private Display display() {
        Display[] all = displays.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION);
        return all.length > 0 ? all[0] : null;
    }

    boolean available() {
        return display() != null;
    }

    void start() {
        started = true;
        displays.registerDisplayListener(this, new Handler(Looper.getMainLooper()));
        update();
    }

    void stop() {
        started = false;
        displays.unregisterDisplayListener(this);
        update();
    }

    /** Shows or closes the window to match the setting and the connected displays. */
    void update() {
        Display display = started && GameSettings.secondScreen(activity) ? display() : null;
        if (window != null && (display == null || window.getDisplay().getDisplayId() != display.getDisplayId())) {
            window.dismiss();
            window = null;
        }
        if (window != null)
            view.applySettings();
        if (window != null || display == null)
            return;
        Presentation next = new Presentation(activity, display);
        // Without focus the window still gets touches, and the buttons keep going to the game.
        next.getWindow().addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        next.getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        view = new SecondScreenView(next.getContext(), activity, new File(activity.getFilesDir(), "map.sock"), assets);
        next.setContentView(view);
        next.setOnDismissListener(d -> {
            if (window == next)
                window = null;
        });
        try {
            next.show();
            window = next;
        } catch (WindowManager.InvalidDisplayException e) {
            Log.w(TAG, "second screen unavailable: " + e);
        }
    }

    /** The world server loads the plugin when it starts, so a change counts from the next world on. */
    void installPlugin() {
        File jar = new File(activity.getFilesDir(), "server/map.jar");
        try {
            if (!GameSettings.secondScreen(activity) || !available()) {
                Files.deleteIfExists(jar.toPath());
                return;
            }
            jar.getParentFile().mkdirs();
            try (InputStream in = activity.getAssets().open("map.jar")) {
                Files.copy(in, jar.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            Log.w(TAG, "second screen plugin not installed: " + e);
        }
    }

    @Override public void onDisplayAdded(int id) {
        installPlugin();
        update();
    }

    @Override public void onDisplayRemoved(int id) {
        update();
    }

    @Override public void onDisplayChanged(int id) { }
}
