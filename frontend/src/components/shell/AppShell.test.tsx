import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it, vi } from 'vitest'
import AppShell from './AppShell'

describe('AppShell mobile menu', () => {
  it('renders a collapsed menu button wired to main-nav and keeps search visible', () => {
    const html = renderToStaticMarkup(
      <AppShell
        view="Dashboard"
        onView={vi.fn()}
        onSearch={vi.fn()}
        farms={[]}
        farmId=""
        onFarm={vi.fn()}
        locale="en"
        onLocale={vi.fn()}
        email="u@example.com"
        role="supervisor"
        onSignOut={vi.fn()}
        alertCount={0}
        connected={true}
      >
        <div>body</div>
      </AppShell>,
    )
    expect(html).toContain('aria-expanded="false"')
    expect(html).toContain('aria-controls="main-nav"')
    expect(html).toContain('aria-label="Menu"')
    const searchBtn = html.match(/<button[^>]*quick-search-trigger[^>]*>/)?.[0] ?? ''
    expect(searchBtn).not.toBe('')
    expect(searchBtn).not.toContain('collapse-btn')
  })
})
