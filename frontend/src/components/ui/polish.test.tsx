import { renderToString } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { DateInput, SkeletonLoader, Spinner, ToastContainer, ToastProvider } from './index'

describe('UI polish primitives', () => {
  it('renders ToastContainer with accessible roles and dismiss button', () => {
    const html = renderToString(
      <ToastContainer
        locale="en"
        onDismiss={() => {}}
        items={[
          { id: 1, tone: 'success', message: 'Saved ok', durationMs: 3600 },
          { id: 2, tone: 'error', message: 'Denied 403', durationMs: 6000 },
        ]}
      />,
    )
    expect(html).toContain('aria-live="polite"')
    expect(html).toContain('role="status"')
    expect(html).toContain('Saved ok')
    expect(html).toContain('role="alert"')
    expect(html).toContain('Denied 403')
    expect(html).toContain('Dismiss notification')
  })

  it('renders ToastProvider children cleanly', () => {
    const html = renderToString(
      <ToastProvider locale="id">
        <div>Inside app</div>
      </ToastProvider>,
    )
    expect(html).toContain('Inside app')
  })

  it('shows localized EN/ID placeholder on empty DateInput and hides it when filled', () => {
    const enEmpty = renderToString(<DateInput locale="en" value="" onChange={() => {}} />)
    expect(enEmpty).toContain('YYYY-MM-DD · Select date')
    expect(enEmpty).toContain('is-empty')

    const idEmpty = renderToString(<DateInput locale="id" value="" onChange={() => {}} />)
    expect(idEmpty).toContain('TTTT-BB-HH · Pilih tanggal')

    const idFilled = renderToString(<DateInput locale="id" value="2026-12-29" onChange={() => {}} />)
    expect(idFilled).not.toContain('date-input-placeholder')
    expect(idFilled).not.toContain('is-empty')
  })

  it('renders accessible Spinner and SkeletonLoader', () => {
    const html = renderToString(
      <>
        <Spinner label="Loading farm" />
        <SkeletonLoader rows={2} label="Loading list" />
      </>,
    )
    expect(html).toContain('aria-label="Loading farm"')
    expect(html).toContain('aria-label="Loading list"')
    expect(html).toContain('class="spinner"')
    expect(html).toContain('class="skeleton"')
  })
})
