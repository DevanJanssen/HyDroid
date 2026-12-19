// Copyright (C) 2026 Hyprism Launcher
// SPDX-License-Identifier: GPL-3.0-only

import { usePluginData } from '@docusaurus/useGlobalData'

export type NavigationItem =
  | Readonly<{
      type: 'link'
      label: string
      route: string
      position: number
    }>
  | Readonly<{
      type: 'category'
      label: string
      icon?: string
      position: number
      items: NavigationItem[]
    }>

export type SearchEntry = Readonly<{
  description: string
  route: string
  text: string
  title: string
}>

type DocsData = Readonly<{
  navigation: NavigationItem[]
  search: SearchEntry[]
}>

export function useDocsData(): DocsData {
  return usePluginData('hyprism-docs') as DocsData
}

export function routeToUrl(route: string): string {
  return route ? `/${route}/` : '/'
}
