// Copyright (C) 2026 Hyprism Launcher
// SPDX-License-Identifier: GPL-3.0-only

using Android.App;
using Android.Content.PM;
using Android.Views;
using Avalonia.Android;

namespace Hyprism.Desktop.Android;

[Activity(
    Label = "Hytale",
    Theme = "@style/HyprismTheme.NoActionBar",
    Icon = "@drawable/icon",
    MainLauncher = true,
    // One launcher window: a second one (opened from the icon or a notification while the first
    // lives) would take the shared view, which Avalonia refuses.
    LaunchMode = LaunchMode.SingleTask,
    ScreenOrientation = ScreenOrientation.SensorLandscape,
    // Split screen, another display or a gamepad must not restart the window during a login.
    ConfigurationChanges = ConfigChanges.Orientation | ConfigChanges.ScreenSize | ConfigChanges.UiMode |
        ConfigChanges.SmallestScreenSize | ConfigChanges.ScreenLayout | ConfigChanges.Density |
        ConfigChanges.Keyboard | ConfigChanges.KeyboardHidden | ConfigChanges.Navigation)]
public sealed class MainActivity : AvaloniaMainActivity
{
    public override void OnWindowFocusChanged(bool hasFocus)
    {
        base.OnWindowFocusChanged(hasFocus);
        if (hasFocus)
            HideSystemBars();
    }

    // The launcher fills the screen like the game: the status and navigation bars come back for a
    // moment on a swipe from the edge.
    private void HideSystemBars()
    {
        if (Window is null)
            return;
        Window.SetDecorFitsSystemWindows(false);
        var controller = Window.InsetsController;
        if (controller is null)
            return;
        controller.Hide(WindowInsets.Type.SystemBars());
        controller.SystemBarsBehavior = (int)WindowInsetsControllerBehavior.ShowTransientBarsBySwipe;
    }
}
