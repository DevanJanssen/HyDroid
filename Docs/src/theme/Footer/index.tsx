// Copyright (C) 2026 Hyprism Launcher
// SPDX-License-Identifier: GPL-3.0-only

import Link from '@docusaurus/Link'
import useBaseUrl from '@docusaurus/useBaseUrl'
import React from 'react'
import { labels } from '../../labels'

export default function Footer() {
  const docsUrl = useBaseUrl('/')
  const logoUrl = useBaseUrl('/img/hyprism-logo.svg')

  return (
    <footer className="hyprism-footer">
      <div className="hyprism-footer-inner">
        <a
          className="hyprism-footer-cta"
          href="https://hyprismteam.github.io/"
          target="_blank"
          rel="noreferrer"
        >
          <span>
            {labels.footer.teamSite}
            <span className="hyprism-accent">.</span>
          </span>
          <span className="hyprism-footer-arrow" aria-hidden="true">↗</span>
        </a>
        <div className="hyprism-footer-bottom">
          <Link className="hyprism-footer-brand" to={docsUrl}>
            <img src={logoUrl} alt="" width="25" height="25" />
            <span>Hyprism Launcher</span>
          </Link>
          <span className="hyprism-footer-meta">{labels.footer.license}</span>
          <nav className="hyprism-footer-links" aria-label={labels.docsLabel}>
            <a href="https://github.com/hyprismteam/Hyprism" target="_blank" rel="noreferrer">
              {labels.footer.repository}
            </a>
            <a href="#main">{labels.footer.backToTop} ↑</a>
          </nav>
        </div>
      </div>
    </footer>
  )
}
