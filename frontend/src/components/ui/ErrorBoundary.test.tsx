import { renderToString } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import ErrorBoundary from './ErrorBoundary'

describe('ErrorBoundary', () => {
  it('renders children when healthy', () => {
    const html = renderToString(
      <ErrorBoundary locale="en" resetKey="v1">
        <div>Safe content</div>
      </ErrorBoundary>,
    )
    expect(html).toContain('Safe content')
  })

  it('derives error state and renders calm EN/ID recovery screen', () => {
    expect(ErrorBoundary.getDerivedStateFromError(new Error('Boom'))).toEqual({
      hasError: true,
      message: 'Boom',
    })

    const en = new ErrorBoundary({ locale: 'en', resetKey: 'v1', onBackToToday: () => {}, children: null })
    en.state = { hasError: true, message: 'Boom' }
    const enHtml = renderToString(<>{en.render()}</>)
    expect(enHtml).toContain('Something went wrong in this view')
    expect(enHtml).toContain('Reload view')
    expect(enHtml).toContain('Back to Today')
    expect(enHtml).toContain('Boom')

    const id = new ErrorBoundary({ locale: 'id', resetKey: 'v1', onBackToToday: () => {}, children: null })
    id.state = { hasError: true, message: 'Boom' }
    const idHtml = renderToString(<>{id.render()}</>)
    expect(idHtml).toContain('Terjadi kesalahan pada tampilan ini')
    expect(idHtml).toContain('Muat ulang tampilan')
    expect(idHtml).toContain('Kembali ke Hari Ini')

    // Navigating to a new view (resetKey change) clears the error state
    let cleared: Partial<{ hasError: boolean; message: string }> | null = null
    en.setState = (next) => { cleared = next as Partial<{ hasError: boolean; message: string }> }
    en.componentDidUpdate({ locale: 'en', resetKey: 'v0', children: null })
    expect(cleared).toEqual({ hasError: false, message: '' })
  })
})
