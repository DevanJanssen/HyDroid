// Copyright (C) 2026 Hyprism Launcher
// SPDX-License-Identifier: GPL-3.0-only

import type { Config } from '@docusaurus/types'
import type * as Preset from '@docusaurus/preset-classic'
import { themes as prismThemes } from 'prism-react-renderer'
import path from 'node:path'
import repositoryLinks from './plugins/remark-repository-links'

const configuredBasePath = process.env.PAGES_BASE_PATH || '/Hyprism/docs'
const baseUrl = `/${configuredBasePath.replace(/^\/+|\/+$/g, '')}/`

const config: Config = {
  title: 'Hyprism Documentation',
  tagline: 'User and developer documentation for Hyprism Launcher',
  url: 'https://hyprism.org',
  baseUrl,
  favicon: 'img/hyprism-logo.svg',
  organizationName: 'hyprismteam',
  projectName: 'Hyprism Launcher',
  trailingSlash: true,
  onBrokenLinks: 'throw',
  // Public routes render the MDX modules through a custom component, so Docusaurus cannot statically match their TOC anchors
  onBrokenAnchors: 'ignore',
  markdown: {
    hooks: {
      onBrokenMarkdownLinks: 'throw'
    }
  },
  future: {
    v4: true
  },
  i18n: {
    defaultLocale: 'en',
    locales: ['en']
  },
  headTags: [
    {
      tagName: 'meta',
      attributes: {
        name: 'theme-color',
        content: '#0d0f13'
      }
    }
  ],
  presets: [
    [
      'classic',
      {
        docs: false,
        blog: false,
        pages: false,
        sitemap: {
          lastmod: 'date',
          changefreq: 'weekly',
          priority: 0.7,
          ignorePatterns: ['/__source/**', '/Hyprism/docs/__source/**'],
          filename: 'sitemap.xml'
        },
        theme: {
          customCss: './src/css/custom.css'
        }
      } satisfies Preset.Options
    ]
  ],
  plugins: [
    [
      '@docusaurus/plugin-content-docs',
      {
        id: 'source-en',
        path: 'content/en',
        routeBasePath: '__source/en',
        sidebarPath: false,
        beforeDefaultRemarkPlugins: [[repositoryLinks, { repositoryRoot: path.resolve(__dirname, '..') }]],
        showLastUpdateAuthor: false,
        showLastUpdateTime: false
      }
    ],
    './plugins/docs-pages/index.ts',
    './plugins/seo/index.ts'
  ],
  themeConfig: {
    colorMode: {
      defaultMode: 'dark',
      disableSwitch: true,
      respectPrefersColorScheme: false
    },
    navbar: {
      title: 'Hyprism Launcher',
      logo: {
        alt: 'Hyprism Launcher',
        href: baseUrl,
        src: 'img/hyprism-logo.svg'
      },
      items: [
        {
          href: 'https://hyprismteam.github.io/',
          label: 'Team',
          position: 'left'
        },
        {
          type: 'search',
          position: 'right'
        },
        {
          href: 'https://github.com/hyprismteam/Hyprism',
          label: 'GitHub',
          position: 'right'
        }
      ]
    },
    footer: {
      style: 'dark',
      copyright: 'Hyprism Launcher documentation · GPL-3.0-only'
    },
    prism: {
      theme: prismThemes.github,
      darkTheme: prismThemes.dracula,
      additionalLanguages: ['csharp', 'powershell', 'bash', 'json', 'diff']
    }
  } satisfies Preset.ThemeConfig
}

export default config
