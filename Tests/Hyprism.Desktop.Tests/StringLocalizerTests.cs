// Copyright (C) 2026 Hyprism Launcher
// SPDX-License-Identifier: GPL-3.0-only

using System.Globalization;
using Hyprism.Desktop.Localization;
using Xunit;

namespace Hyprism.Desktop.Tests;

public sealed class StringLocalizerTests
{
    [Fact]
    public void AvailableLanguages_AreDiscoveredFromEmbeddedLocales()
    {
        var localizer = new StringLocalizer("en-US");

        Assert.Equal("en-US", Assert.Single(localizer.AvailableLanguages).Key);
        Assert.Equal("English", localizer.AvailableLanguages["en-US"]);
    }

    [Theory]
    [InlineData("xx-XX")]
    [InlineData("ru-RU")]
    public void Constructor_UnsupportedCode_FallsBackToEnglish(string language)
    {
        using var culture = new CultureScope();

        var localizer = new StringLocalizer(language);

        Assert.Equal("en-US", localizer.CurrentLanguage);
        Assert.Equal("News", localizer["dock.news"]);
    }

    [Theory]
    [InlineData("en-US", "Profile type")]
    public void ProfileStatistics_UseProfileTypeLabel(string language, string expected)
    {
        using var culture = new CultureScope();
        var localizer = new StringLocalizer(language);

        Assert.Equal(expected, localizer["profiles.editor"]);
        Assert.NotEqual("startup.loading.title", localizer["startup.loading.title"]);
        Assert.NotEqual("startup.loading.content", localizer["startup.loading.content"]);
        Assert.NotEqual("startup.loading.ready", localizer["startup.loading.ready"]);
    }

    [Theory]
    [InlineData("en-US", "Sign in")]
    public void ProfileWizardSignInActionUsesConciseLocalizedLabel(
        string language,
        string expected)
    {
        using var culture = new CultureScope();
        var localizer = new StringLocalizer(language);

        Assert.Equal(expected, localizer["profiles.wizard.loginHytale"]);
    }

    [Theory]
    [InlineData("en-US", "Illustrations provided by Icons8", "Animated materials", "Animated icons provided by Lordicon")]
    public void AboutPage_ProvidesVisualAttribution(
        string language,
        string expectedIllustrationsHint,
        string expectedLabel,
        string expectedHint)
    {
        using var culture = new CultureScope();
        var localizer = new StringLocalizer(language);

        Assert.Equal(
            expectedIllustrationsHint,
            localizer["settings.aboutSettings.creditsHint"]);
        Assert.Equal(expectedLabel, localizer["settings.aboutSettings.lordicon"]);
        Assert.Equal(expectedHint, localizer["settings.aboutSettings.lordiconHint"]);
    }

    [Theory]
    [InlineData("en-US", "Built with")]
    public void AboutPage_LocalizesBuiltWithLabel(string language, string expected)
    {
        using var culture = new CultureScope();
        var localizer = new StringLocalizer(language);

        Assert.Equal(expected, localizer["settings.aboutSettings.builtWith"]);
    }

    private sealed class CultureScope : IDisposable
    {
        private readonly CultureInfo _culture = CultureInfo.CurrentCulture;
        private readonly CultureInfo _uiCulture = CultureInfo.CurrentUICulture;

        public void Dispose()
        {
            CultureInfo.CurrentCulture = _culture;
            CultureInfo.CurrentUICulture = _uiCulture;
        }
    }
}
