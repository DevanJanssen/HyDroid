// Copyright (C) 2026 Hyprism Launcher
// SPDX-License-Identifier: GPL-3.0-only

using Avalonia.Headless.XUnit;
using Hyprism.Desktop.Screens.Settings;
using Hyprism.Desktop.Platform;
using Moq;
using System.Net;
using Xunit;

namespace Hyprism.Desktop.Tests;

public sealed class OAuthCallbackPageRendererTests
{
    [AvaloniaFact]
    public void SuccessfulPageUsesLauncherBrandingAndExplainsThatTheWindowCanClose()
    {
        var renderer = CreateRenderer("en-US");

        var html = renderer.Render(
            success: true,
            "Your official Hytale account is connected to Hyprism");

        Assert.Contains("<!doctype html>", html, StringComparison.OrdinalIgnoreCase);
        Assert.Contains("#08090a", html, StringComparison.OrdinalIgnoreCase);
        Assert.Contains("data:image/svg+xml;base64,", html, StringComparison.Ordinal);
        Assert.Contains("Authorization successful", html, StringComparison.Ordinal);
        Assert.Contains("official Hytale account", html, StringComparison.Ordinal);
        Assert.Contains("You can close this window", html, StringComparison.Ordinal);
        Assert.Contains("window.close()", html, StringComparison.Ordinal);
        Assert.Contains("@media (max-width: 520px)", html, StringComparison.Ordinal);
        Assert.Contains("<footer class=\"brand\">", html, StringComparison.Ordinal);
        Assert.Contains("width: min(100%, 260px)", html, StringComparison.Ordinal);
        Assert.Contains("alt=\"Hyprism\"", html, StringComparison.Ordinal);
        Assert.DoesNotContain("gradient(", html, StringComparison.Ordinal);
        Assert.DoesNotContain("class=\"card\"", html, StringComparison.Ordinal);
    }

    [AvaloniaFact]
    public void FailurePageEscapesMessageAndDoesNotAttemptToCloseTheWindow()
    {
        var renderer = CreateRenderer("en-US");

        var html = renderer.Render(success: false, "Failure <script>alert('x')</script>");

        Assert.Contains("Authorization failed", html, StringComparison.Ordinal);
        Assert.Contains("Failure &lt;script&gt;alert(&#39;x&#39;)&lt;/script&gt;", html, StringComparison.Ordinal);
        Assert.DoesNotContain("window.close()", html, StringComparison.Ordinal);
    }

    [AvaloniaTheory]
    [InlineData("en-US", "en-US", "Authorization successful", "Your official Hytale account", "You can close this window")]
    [InlineData("xx-XX", "en-US", "Authorization successful", "Your official Hytale account", "You can close this window")]
    public void SuccessfulPageUsesTheCurrentLauncherLanguage(
        string language,
        string expectedLanguage,
        string expectedTitle,
        string expectedMessage,
        string expectedHint)
    {
        var renderer = CreateRenderer(language);

        var html = renderer.Render(success: true, "Core fallback message");
        var decodedHtml = WebUtility.HtmlDecode(html);

        Assert.Contains(expectedTitle, decodedHtml, StringComparison.Ordinal);
        Assert.Contains(expectedMessage, decodedHtml, StringComparison.Ordinal);
        Assert.Contains(expectedHint, decodedHtml, StringComparison.Ordinal);
        Assert.Contains($"<html lang=\"{expectedLanguage}\">", html, StringComparison.Ordinal);
        Assert.DoesNotContain("Core fallback message", html, StringComparison.Ordinal);
    }

    private static OAuthCallbackPageRenderer CreateRenderer(string language)
    {
        var settings = new Mock<IDesktopSettingsStore>();
        settings.SetupGet(value => value.Language).Returns(language);
        return new OAuthCallbackPageRenderer(settings.Object);
    }
}
