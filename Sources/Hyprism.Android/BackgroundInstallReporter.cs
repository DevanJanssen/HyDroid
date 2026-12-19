// Copyright (C) 2026 Hyprism Launcher
// SPDX-License-Identifier: GPL-3.0-only

using Hyprism.Core.Application.Progress;
using Hyprism.Core.Models;

namespace Hyprism.Desktop.Android;

/// <summary>
/// Keeps the launcher alive while an operation downloads or installs the game, also with the screen off
/// or another app in front.
/// </summary>
internal sealed class BackgroundInstallReporter(ProgressReporter inner) : IProgressReporter
{
    private readonly Lock _gate = new();
    private int _operations;

    public event Action<ProgressUpdateMessage>? DownloadProgressChanged
    {
        add => inner.DownloadProgressChanged += value;
        remove => inner.DownloadProgressChanged -= value;
    }

    public event Action<OperationErrorMessage>? OperationErrorOccurred
    {
        add => inner.OperationErrorOccurred += value;
        remove => inner.OperationErrorOccurred -= value;
    }

    public IDisposable BeginOperation(string instanceId)
    {
        var scope = inner.BeginOperation(instanceId);
        lock (_gate)
            _operations++;
        return new Operation(this, scope);
    }

    public void ReportDownloadProgress(string stage, int progress, string messageKey, object[]? args = null, long downloaded = 0, long total = 0, string? instanceId = null)
    {
        inner.ReportDownloadProgress(stage, progress, messageKey, args, downloaded, total, instanceId);
        if (stage is not ("download" or "install"))
            return;
        lock (_gate)
        {
            if (_operations > 0)
                KeepAlive.SetInstallPercent(Math.Clamp(progress, 0, 100));
        }
    }

    public void ReportError(string type, string message, string? technical = null, string? instanceId = null)
        => inner.ReportError(type, message, technical, instanceId);

    private void End()
    {
        lock (_gate)
        {
            if (--_operations == 0)
                KeepAlive.SetInstallPercent(KeepAlive.NotInstalling);
        }
    }

    private sealed class Operation(BackgroundInstallReporter owner, IDisposable scope) : IDisposable
    {
        private int _disposed;

        public void Dispose()
        {
            if (Interlocked.Exchange(ref _disposed, 1) != 0)
                return;
            scope.Dispose();
            owner.End();
        }
    }
}
