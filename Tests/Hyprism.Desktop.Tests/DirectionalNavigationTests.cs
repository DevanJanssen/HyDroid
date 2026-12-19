// Copyright (C) 2026 Hyprism Launcher
// SPDX-License-Identifier: GPL-3.0-only

using Avalonia.Controls;
using Avalonia.Headless;
using Avalonia.Headless.XUnit;
using Avalonia.Input;
using Avalonia.Media.Imaging;
using Avalonia.VisualTree;
using Hyprism.Desktop.Controls;
using Hyprism.Desktop.Platform;
using Hyprism.Desktop.Shell;
using Xunit;

namespace Hyprism.Desktop.Tests;

public sealed class DirectionalNavigationTests
{
    [AvaloniaTheory]
    [InlineData(1280, 800)]
    [InlineData(833, 468)]
    public async Task StartsOnPlayAndReachesEveryPage(int width, int height)
    {
        using var httpClient = new HttpClient();
        using var viewModel = MainWindowViewModelFactory.Create(httpClient);
        viewModel.BeginStartupLoading();
        var window = new MainWindow { Width = width, Height = height, DataContext = viewModel };
        PlatformActions.HasGamepad = static () => true;
        try
        {
            window.Show();
            viewModel.CompleteStartupLoading();

            await Until(() => Focused(window) is Button button &&
                              ReferenceEquals(button.Command, viewModel.Instances.RunManagedInstanceCommand),
                "Play to be selected", window);
            Render(window, $"{width}-start");

            foreach (var page in new[] { "news", "profiles", "settings" })
            {
                Press(window, Key.PageDown, PhysicalKey.PageDown, RawInputModifiers.Control);
                await Until(() => viewModel.CurrentPage == page && Focused(window) is { IsEffectivelyVisible: true },
                    page, window);
                await Task.Delay(400, TestContext.Current.CancellationToken);
                Render(window, $"{width}-{page}");
                var seen = Walk(window);
                Assert.True(seen.Count >= 3, $"{page} reached {seen.Count} controls");
                TestContext.Current.TestOutputHelper?.WriteLine(page + ": " + string.Join(" | ", seen));
            }
        }
        finally
        {
            PlatformActions.HasGamepad = static () => false;
            window.Close();
        }
    }

    [AvaloniaTheory]
    [InlineData(1280, 800)]
    [InlineData(833, 468)]
    public async Task MenuAndDialogKeepTheSelectionUntilTheyClose(int width, int height)
    {
        using var httpClient = new HttpClient();
        using var viewModel = MainWindowViewModelFactory.Create(httpClient);
        var window = new MainWindow { Width = width, Height = height, DataContext = viewModel };
        try
        {
            window.Show();
            var instance = viewModel.Instances.AllInstances[0];
            await Until(() => Target(window, "InstanceMoreTarget") is { Bounds.Width: > 0 }, "the list", window);
            var more = Target(window, "InstanceMoreTarget")!;
            // The row and the button inside it are both reachable.
            more.GetVisualParent()!.GetVisualChildren().OfType<Button>().First().Focus(NavigationMethod.Directional);
            Press(window, Key.Right, PhysicalKey.ArrowRight);
            Assert.Same(more, Focused(window));
            Press(window, Key.Space, PhysicalKey.Space);
            Assert.True(instance.IsMenuOpen);
            await Until(() => Focused(window) is Button button && button.Classes.Contains("managerCompactMenuAction"),
                "the menu to take the selection", window);
            await Task.Delay(400);
            Render(window, "menu");
            Press(window, Key.Escape, PhysicalKey.Escape);
            await Until(() => ReferenceEquals(Focused(window), more) && more.Classes.Contains(":focus-visible"),
                "the menu button to take the selection back", window);
            await Task.Delay(400);
            Render(window, "menu-closed");
            Press(window, Key.Space, PhysicalKey.Space);
            await Until(() => Focused(window) is Button button && button.Classes.Contains("managerCompactMenuAction"),
                "the menu to take the selection again", window);
            for (var step = 0; step < 6; step++)
            {
                Press(window, Key.Down, PhysicalKey.ArrowDown);
                Assert.Contains("managerCompactMenuAction", Focused(window)!.Classes);
            }

            // The last entry deletes the instance, which asks for confirmation first.
            Press(window, Key.Space, PhysicalKey.Space);
            await Until(() => Dialog(window) is { } dialog && Focused(window) is Button button &&
                              dialog.IsVisualAncestorOf(button), "the dialog to take the selection", window);
            foreach (var (key, physical) in Arrows.Concat(Arrows))
            {
                Press(window, key, physical);
                Assert.True(Dialog(window)!.IsVisualAncestorOf(Focused(window)!));
            }
            Render(window, "dialog");

            Press(window, Key.Escape, PhysicalKey.Escape);
            await Until(() => Dialog(window) is null && Focused(window) is { IsEffectivelyVisible: true },
                "the page to take the selection back", window);
        }
        finally
        {
            window.Close();
        }
    }

    private static readonly (Key, PhysicalKey)[] Arrows =
    [
        (Key.Up, PhysicalKey.ArrowUp), (Key.Down, PhysicalKey.ArrowDown),
        (Key.Left, PhysicalKey.ArrowLeft), (Key.Right, PhysicalKey.ArrowRight)
    ];

    /// <summary>Visits what the arrows reach from the current control, as a person would.</summary>
    private static List<string> Walk(Window window)
    {
        var seen = new List<string>();
        var visited = new HashSet<Control>();
        var queue = new Queue<Control>();
        if (Focused(window) is { } first)
            queue.Enqueue(first);
        while (queue.TryDequeue(out var control) && visited.Count < 80)
        {
            if (!visited.Add(control))
                continue;
            seen.Add($"{control.GetType().Name}:{control.Name ?? string.Join('.', control.Classes)}");
            foreach (var (key, physical) in Arrows)
            {
                control.Focus(NavigationMethod.Directional);
                Press(window, key, physical);
                if (Focused(window) is { } next)
                    queue.Enqueue(next);
            }
        }

        return seen;
    }

    private static Control? Focused(Window window)
        => window.FocusManager?.GetFocusedElement() as Control;

    private static Control? Target(Window window, string name)
        => window.GetVisualDescendants().OfType<Control>().FirstOrDefault(control => control.Name == name);

    private static OverlayModal? Dialog(Window window)
        => window.GetVisualDescendants().OfType<OverlayModal>().FirstOrDefault(modal => modal.IsOpen);

    private static void Press(
        Window window,
        Key key,
        PhysicalKey physical,
        RawInputModifiers modifiers = RawInputModifiers.None)
    {
        window.KeyPress(key, modifiers, physical, null);
        window.KeyRelease(key, modifiers, physical, null);
        Avalonia.Threading.Dispatcher.UIThread.RunJobs();
    }

    private static async Task Until(Func<bool> condition, string description, Window window)
        => await AvaloniaTestWait.UntilAsync(condition, $"{description}; selected {Focused(window)} {string.Join(' ', Focused(window)?.Classes ?? [])}");

    private static void Render(Window window, string name)
    {
        if (Environment.GetEnvironmentVariable("HYPRISM_NAVIGATION_RENDER_DIR") is { Length: > 0 } directory)
            window.CaptureRenderedFrame()!.Save(Path.Combine(directory, $"{name}.png"), PngBitmapEncoderOptions.Default);
    }
}
