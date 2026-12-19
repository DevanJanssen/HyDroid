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
        if (!hasFocus)
            return;
        HideSystemBars();
        (Content as Hyprism.Desktop.Shell.MainView)?.ResumeGamepadSelection();
    }

    /// <summary>Whether a gamepad is connected or built in.</summary>
    public static bool HasGamepad()
        => (InputDevice.GetDeviceIds() ?? []).Any(id =>
            InputDevice.GetDevice(id)?.Sources.HasFlag(InputSourceType.Gamepad) == true);

    /// <summary>
    /// Gives the gamepad buttons the keys the launcher already understands: A activates, B goes back
    /// and the shoulders change the page. The D-pad and left stick arrive as arrow keys.
    /// </summary>
    public override bool DispatchKeyEvent(KeyEvent? e)
    {
        if (e is null)
            return base.DispatchKeyEvent(e);

        var (key, meta) = e.KeyCode switch
        {
            Keycode.ButtonA => (Keycode.DpadCenter, MetaKeyStates.None),
            Keycode.ButtonB => (Keycode.Escape, MetaKeyStates.None),
            Keycode.ButtonL1 => (Keycode.PageUp, MetaKeyStates.CtrlOn | MetaKeyStates.CtrlLeftOn),
            Keycode.ButtonR1 => (Keycode.PageDown, MetaKeyStates.CtrlOn | MetaKeyStates.CtrlLeftOn),
            _ => (Keycode.Unknown, MetaKeyStates.None)
        };
        if (key == Keycode.Unknown)
            return base.DispatchKeyEvent(e);

        base.DispatchKeyEvent(new KeyEvent(
            e.DownTime, e.EventTime, e.Action, key, e.RepeatCount, meta, e.DeviceId, 0, e.Flags, e.Source));
        return true;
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
