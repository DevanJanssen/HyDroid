// Copyright (C) 2026 Hyprism Launcher
// SPDX-License-Identifier: GPL-3.0-only

package org.hyprism.game;

import android.app.Application;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.util.Log;

/**
 * The app's Application. The launcher (Avalonia on .NET) starts only in the main process. The game
 * runs in the ":game" process, where .NET is never loaded: the Mach-O loader hosts the client's own
 * runtime there, and the launcher's would only cost memory and contend for its signal handlers. The
 * ":restart" process needs no .NET either, and its runtime provider is not in the manifest.
 */
public class HyprismApplication extends org.hyprism.launcher.MainApplication {
    @Override
    public void onCreate() {
        if (Application.getProcessName().equals(getPackageName())) {
            super.onCreate();
            return;
        }
        // Android hides the /proc entry of a process that is not debuggable, even from the app's other
        // processes. The world server (--client-pid) and RestartActivity look the game up there.
        try {
            Os.prctl(OsConstants.PR_SET_DUMPABLE, 1, 0, 0, 0);
        } catch (ErrnoException e) {
            Log.w("HytaleHost", "the game process stays hidden in /proc", e);
        }
    }
}
