// Copyright (C) 2026 Hyprism Launcher
// SPDX-License-Identifier: GPL-3.0-only

using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.Primitives;
using Avalonia.Input;
using Avalonia.Interactivity;
using Avalonia.Threading;
using Avalonia.VisualTree;

namespace Hyprism.Desktop.Controls;

/// <summary>
/// Moves the selection with the arrow keys, which is how a gamepad's D-pad and left stick arrive.
/// Avalonia's own directional focus also reaches screens that are hidden only by opacity or hit
/// testing and the page behind an open dialog, so the launcher picks the next control itself.
/// </summary>
public sealed class DirectionalNavigation
{
    /// <summary>Marks a focusable control that is not one of the standard input controls.</summary>
    public const string TargetClass = "navigationTarget";

    private static readonly TimeSpan SettleInterval = TimeSpan.FromMilliseconds(150);
    private const int SettleAttempts = 12;

    private readonly TopLevel _topLevel;
    private readonly Func<Control?> _defaultTarget;
    private readonly Func<int, bool> _changePage;
    private readonly List<WeakReference<Control>> _history = [];
    private Point? _lastPosition;
    private int _settleGeneration;

    /// <param name="topLevel">The window or view whose keys are handled.</param>
    /// <param name="defaultTarget">The control to select when nothing is, such as Play.</param>
    /// <param name="changePage">Opens the next (1) or previous (-1) page, if there is one.</param>
    public DirectionalNavigation(TopLevel topLevel, Func<Control?> defaultTarget, Func<int, bool> changePage)
    {
        _changePage = changePage;
        _topLevel = topLevel;
        _defaultTarget = defaultTarget;
        topLevel.AddHandler(InputElement.KeyDownEvent, OnKeyDown, RoutingStrategies.Tunnel,
            handledEventsToo: true);
        topLevel.AddHandler(InputElement.KeyUpEvent, OnKeyUp, RoutingStrategies.Tunnel, handledEventsToo: true);
        topLevel.AddHandler(InputElement.PointerPressedEvent, OnPointerPressed, RoutingStrategies.Tunnel,
            handledEventsToo: true);
        topLevel.AddHandler(InputElement.GotFocusEvent, OnGotFocus, handledEventsToo: true);
    }

    /// <summary>Whether the last input came from the keys rather than a touch or the mouse.</summary>
    public static bool IsActive { get; private set; }

    /// <summary>The method for restoring focus, which keeps the outline visible while keys are in use.</summary>
    public static NavigationMethod RestoreMethod =>
        IsActive ? NavigationMethod.Directional : NavigationMethod.Unspecified;

    public void Detach()
    {
        _settleGeneration++;
        _topLevel.RemoveHandler(InputElement.KeyDownEvent, OnKeyDown);
        _topLevel.RemoveHandler(InputElement.KeyUpEvent, OnKeyUp);
        _topLevel.RemoveHandler(InputElement.PointerPressedEvent, OnPointerPressed);
        _topLevel.RemoveHandler(InputElement.GotFocusEvent, OnGotFocus);
    }

    /// <summary>Selects the default control, waiting for a running screen transition.</summary>
    public void SelectDefault()
    {
        IsActive = true;
        _lastPosition = null;
        Settle(back: false, force: true);
    }

    /// <summary>Returns to the last selected control when nothing is selected.</summary>
    public void Resume()
        => Settle(back: true);

    private void OnPointerPressed(object? sender, PointerPressedEventArgs args)
    {
        IsActive = false;
        _settleGeneration++;
    }

    private void OnGotFocus(object? sender, RoutedEventArgs args)
    {
        // Dialogs and wizards focus themselves when they open by their own, such as after a download.
        if (IsActive && args.Source is Control control && !IsTarget(control))
            Settle(back: false);
    }

    private void OnKeyUp(object? sender, KeyEventArgs args)
    {
        // Space activates on release. The screen it opens has nothing selected yet.
        if (args.Key is Key.Space or Key.Enter && IsActive)
            Settle(back: false);
    }

    private void OnKeyDown(object? sender, KeyEventArgs args)
    {
        if (args.Key == Key.Escape && IsActive)
        {
            // Also after an open menu has handled the key to close itself.
            Settle(back: true);
            return;
        }

        if (args.Handled)
            return;

        // The shoulder buttons of a gamepad. Scroll viewers would take these keys first when bubbling.
        if (args is { KeyModifiers: KeyModifiers.Control, Key: Key.PageUp or Key.PageDown })
        {
            args.Handled = true;
            if (ReferenceEquals(GetScope(), _topLevel) && _changePage(args.Key == Key.PageDown ? 1 : -1))
                SelectDefault();
            return;
        }

        if (args.KeyModifiers != KeyModifiers.None || ToDirection(args.Key) is not { } direction)
            return;

        var focused = _topLevel.FocusManager?.GetFocusedElement() as Control;
        if (OwnsKey(focused, direction))
            return;

        IsActive = true;
        _settleGeneration++;
        args.Handled = true;
        var scope = GetScope();
        var targets = GetTargets(scope);
        if (focused is null || !targets.Contains(focused))
        {
            Select(GetEntry(scope, targets, back: false));
            return;
        }

        Move(scope, focused, targets, direction);
    }

    private static NavigationDirection? ToDirection(Key key) => key switch
    {
        Key.Up => NavigationDirection.Up,
        Key.Down => NavigationDirection.Down,
        Key.Left => NavigationDirection.Left,
        Key.Right => NavigationDirection.Right,
        _ => null
    };

    /// <summary>Text, sliders and an open list keep the arrows they need.</summary>
    private static bool OwnsKey(Control? focused, NavigationDirection direction)
    {
        var horizontal = direction is NavigationDirection.Left or NavigationDirection.Right;
        return focused switch
        {
            TextBox { AcceptsReturn: true, Text.Length: > 0 } => true,
            TextBox { Text.Length: > 0 } => horizontal,
            Slider => horizontal,
            ComboBox { IsDropDownOpen: true } or ComboBoxItem => true,
            _ => false
        };
    }

    private void Move(Visual scope, Control from, List<Control> targets, NavigationDirection direction)
    {
        var origin = GetBounds(from);
        var vertical = direction is NavigationDirection.Up or NavigationDirection.Down;
        var viewer = from.FindAncestorOfType<ScrollViewer>();
        var inViewer = viewer is null
            ? null
            : FindNearest(targets.Where(target => viewer.IsVisualAncestorOf(target)), from, origin, direction);

        if (vertical)
        {
            // A long text between two controls is read by scrolling, not skipped.
            var far = inViewer is not null && viewer is not null &&
                      Gap(origin, GetBounds(inViewer), direction) > viewer.Bounds.Height;
            if ((inViewer is null || far) && Scroll(viewer, direction))
                return;
        }

        // Up and down stay in their column: the rows below Play come before the sidebar beside it, also
        // when they are still scrolled out of sight.
        var next = inViewer ?? (vertical && ReferenceEquals(scope, _topLevel)
            ? FindNearest(targets.Where(target => IsAligned(origin, GetBounds(target))), from, origin, direction)
            : FindNearest(targets.Where(IsInView), from, origin, direction));
        if (next is not null)
            Select(next);
        else if (vertical)
            Scroll(scope.GetVisualDescendants().OfType<ScrollViewer>()
                .Where(IsReachable)
                .MaxBy(candidate => candidate.Bounds.Width * candidate.Bounds.Height), direction);
    }

    private static bool Scroll(ScrollViewer? viewer, NavigationDirection direction)
    {
        if (viewer is null)
            return false;

        var step = viewer.Viewport.Height * (direction == NavigationDirection.Up ? -0.4 : 0.4);
        var offset = Math.Clamp(viewer.Offset.Y + step, 0, Math.Max(0, viewer.Extent.Height - viewer.Viewport.Height));
        if (Math.Abs(offset - viewer.Offset.Y) < 1)
            return false;

        viewer.Offset = viewer.Offset.WithY(offset);
        return true;
    }

    private Control? FindNearest(
        IEnumerable<Control> targets,
        Control from,
        Rect origin,
        NavigationDirection direction)
    {
        Control? best = null;
        var bestScore = double.MaxValue;
        foreach (var target in targets)
        {
            if (ReferenceEquals(target, from))
                continue;

            var bounds = GetBounds(target);
            var gap = Gap(origin, bounds, direction);
            // A row and the buttons inside it overlap, so there the centers decide.
            if (gap < -4 && !((origin.Contains(bounds) || bounds.Contains(origin)) &&
                              Gap(CenterOf(origin), CenterOf(bounds), direction) > 4))
                continue;

            var vertical = direction is NavigationDirection.Up or NavigationDirection.Down;
            var cross = vertical
                ? Distance(origin.Left, origin.Right, bounds.Left, bounds.Right)
                : Distance(origin.Top, origin.Bottom, bounds.Top, bounds.Bottom);
            // Sideways means the same row first; another row counts only when it is close by.
            if (!vertical && cross > origin.Height + gap)
                continue;

            var centers = vertical
                ? Math.Abs(origin.Center.X - bounds.Center.X)
                : Math.Abs(origin.Center.Y - bounds.Center.Y);
            var score = Math.Max(0, gap) + cross * 3 + centers * 0.1;
            if (score >= bestScore)
                continue;

            best = target;
            bestScore = score;
        }

        return best;
    }

    private static bool IsAligned(Rect origin, Rect bounds)
        => Distance(origin.Left, origin.Right, bounds.Left, bounds.Right) <= 0;

    private static Rect CenterOf(Rect bounds) => new(bounds.Center, default(Size));

    private static double Gap(Rect from, Rect to, NavigationDirection direction) => direction switch
    {
        NavigationDirection.Up => from.Top - to.Bottom,
        NavigationDirection.Down => to.Top - from.Bottom,
        NavigationDirection.Left => from.Left - to.Right,
        _ => to.Left - from.Right
    };

    private static double Distance(double fromStart, double fromEnd, double toStart, double toEnd)
        => Math.Max(0, Math.Max(toStart - fromEnd, fromStart - toEnd));

    private void Settle(bool back, bool force = false)
    {
        var generation = ++_settleGeneration;
        var attempts = 0;
        DispatcherTimer.Run(() =>
        {
            if (generation != _settleGeneration)
                return false;

            var scope = GetScope();
            var targets = GetTargets(scope);
            var focused = _topLevel.FocusManager?.GetFocusedElement() as Control;
            if (focused is not null && !targets.Contains(focused))
                focused = null;
            // A dialog can open a moment after the press, so a valid selection is checked again.
            if (!force && focused?.Classes.Contains(":focus-visible") == true ||
                ((force ? null : focused) ?? GetEntry(scope, targets, back)) is not { } entry)
                return ++attempts < SettleAttempts;

            Select(entry);
            return false;
        }, SettleInterval);
    }

    /// <summary>Where the selection starts on a screen that has nothing selected.</summary>
    private Control? GetEntry(Visual scope, List<Control> targets, bool back)
    {
        if (!ReferenceEquals(scope, _topLevel))
            return targets.FirstOrDefault();

        if (back)
        {
            for (var index = _history.Count - 1; index >= 0; index--)
            {
                if (_history[index].TryGetTarget(out var previous) && targets.Contains(previous))
                    return previous;
            }

            // Lists mark the instance or profile that was open.
            if (targets.FirstOrDefault(target => target.Classes.Contains("managed")) is { } current)
                return current;
        }

        if (_lastPosition is { } position)
            return targets.Where(IsInView).MinBy(target => Point.Distance(GetBounds(target).Center, position));

        return _defaultTarget() is { } target && targets.Contains(target)
            ? target
            : targets.FirstOrDefault(IsInView);
    }

    private void Select(Control? target)
    {
        if (target is null)
            return;

        // A closed popup returns focus without the outline, which a control gets only when focus arrives.
        if (target.IsFocused && !target.Classes.Contains(":focus-visible"))
            _topLevel.FocusManager?.Focus(null);
        target.Focus(NavigationMethod.Directional);
        // Page scroll viewers ignore focus changes, and combo boxes swallow their own request.
        if (target.GetVisualParent<Control>() is { } parent)
            parent.BringIntoView(target.Bounds.Inflate(new Thickness(0, 24)));
        _lastPosition = GetBounds(target).Center;
        _history.RemoveAll(entry => !entry.TryGetTarget(out var control) || ReferenceEquals(control, target));
        _history.Add(new WeakReference<Control>(target));
        if (_history.Count > 32)
            _history.RemoveAt(0);
    }

    /// <summary>The open menu or dialog, which keeps the selection until it closes.</summary>
    private Visual GetScope()
        => _topLevel.GetVisualDescendants()
               .Where(visual => visual is OverlayModal { IsOpen: true } ||
                                visual is StyledElement element &&
                                (element.Classes.Contains("uiPopupSurface") || element.Name == "OnboardingScreen"))
               .LastOrDefault(visual => IsReachable(visual) && GetTargets(visual).Count > 0)
           ?? _topLevel;

    private static List<Control> GetTargets(Visual scope)
        => scope.GetVisualDescendants().OfType<Control>().Where(IsTarget).ToList();

    private static bool IsTarget(Control control)
        => (control is Button or TextBox or ComboBox or Slider or ListBoxItem ||
            control.Classes.Contains(TargetClass)) &&
           control is { Focusable: true, IsEffectivelyEnabled: true } &&
           control.Bounds is { Width: > 0, Height: > 0 } &&
           IsReachable(control);

    private static bool IsReachable(Visual visual)
        => visual.IsEffectivelyVisible &&
           visual.GetSelfAndVisualAncestors().All(ancestor =>
               ancestor.Opacity > 0.01 && ancestor is not InputElement { IsHitTestVisible: false });

    private bool IsInView(Control control)
    {
        var bounds = GetBounds(control);
        if (!new Rect(_topLevel.Bounds.Size).Intersects(bounds))
            return false;

        return control.GetVisualAncestors().OfType<ScrollViewer>()
            .All(viewer => GetBounds(viewer).Intersects(bounds));
    }

    private Rect GetBounds(Visual visual)
        => visual.TransformToVisual(_topLevel) is { } matrix
            ? new Rect(visual.Bounds.Size).TransformToAABB(matrix)
            : default;
}
