// Copyright (C) 2026 Hyprism Launcher
// SPDX-License-Identifier: GPL-3.0-only

using Android.Content;
using Hyprism.Core.Infrastructure;

namespace Hyprism.Desktop.Android;

/// <summary>
/// Runs KeepAliveService (Java/) while the game installs or a login waits for the browser. Without it
/// Android freezes or ends the launcher once other apps are in front.
/// </summary>
internal static class KeepAlive
{
    public const int NotInstalling = -1;
    private static readonly Lock Gate = new();
    private static int _percent = NotInstalling;
    private static int _logins;

    public static void SetInstallPercent(int percent)
    {
        lock (Gate)
        {
            if (percent == _percent)
                return;
            _percent = percent;
            Update();
        }
    }

    public static IDisposable BeginLogin()
    {
        lock (Gate)
        {
            _logins++;
            Update();
        }
        return new Login();
    }

    private static void Update()
    {
        try
        {
            var context = global::Android.App.Application.Context;
            var intent = new Intent();
            intent.SetComponent(new ComponentName(context.PackageName!, "org.hyprism.game.KeepAliveService"));
            intent.PutExtra("org.hyprism.game.PERCENT", _percent);
            intent.PutExtra("org.hyprism.game.LOGIN", _logins > 0);
            context.StartForegroundService(intent);
        }
        catch (Java.Lang.RuntimeException ex)
        {
            // The work still finishes while the launcher stays open.
            Logger.Warning("Android", $"The launcher may stop in the background: {ex.Message}");
        }
    }

    private sealed class Login : IDisposable
    {
        private int _disposed;

        public void Dispose()
        {
            if (Interlocked.Exchange(ref _disposed, 1) != 0)
                return;
            lock (Gate)
            {
                _logins--;
                Update();
            }
        }
    }
}
