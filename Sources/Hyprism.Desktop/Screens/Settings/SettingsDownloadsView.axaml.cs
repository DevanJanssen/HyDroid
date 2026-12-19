// Copyright (C) 2026 Hyprism Launcher
// SPDX-License-Identifier: GPL-3.0-only

using Avalonia.Controls;
using Avalonia.Input;

namespace Hyprism.Desktop.Screens.Settings;

public sealed partial class SettingsDownloadsView : UserControl
{
    public SettingsDownloadsView()
    {
        InitializeComponent();
    }

    public event Action<Border, MirrorSourceViewModel>? MirrorMenuToggled;

    // Handlers named in XAML must not be static: on Android a static one receives the wrong arguments.
    private void OnMirrorMenuPointerPressed(object? sender, PointerPressedEventArgs args)
        => args.Handled = true;

    private void OnToggleMirrorMenuPointerReleased(object? sender, PointerReleasedEventArgs args)
    {
        if (sender is Border { DataContext: MirrorSourceViewModel mirror } target)
            MirrorMenuToggled?.Invoke(target, mirror);

        args.Handled = true;
    }

    private void OnToggleMirrorMenuKeyDown(object? sender, KeyEventArgs args)
    {
        if (args.Key is not (Key.Space or Key.Enter) ||
            sender is not Border { DataContext: MirrorSourceViewModel mirror } target)
            return;

        MirrorMenuToggled?.Invoke(target, mirror);
        args.Handled = true;
    }
}
