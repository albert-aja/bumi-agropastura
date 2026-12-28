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

    const en = new ErrorBoundary({ locale: 'en', resetKey: 'v1', children: null })
    en.state = { hasError: true, message: 'Boom' }
    const enHtml = renderToString(<>{en.render()}</>)
    expect(enHtml).toContain('Something went wrong in this view')
    expect(enHtml).toContain('Reload view')
    expect(enHtml).toContain('Boom')

    const id = new ErrorBoundary({ locale: 'id', resetKey: 'v1', children: null })
    id.state = { hasError: true, message: 'Boom' }
    const idHtml = renderToString(<>{id.render()}</>)
    expect(idHtml).toContain('Terjadi kesalahan pada tampilan ini')
    expect(idHtml).toContain('Muat ulang tampilan')
  })
})
