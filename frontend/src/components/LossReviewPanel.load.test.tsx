// @vitest-environment jsdom
import { act } from 'react'
import { createRoot } from 'react-dom/client'
import { describe, expect, it, vi } from 'vitest'

const api = vi.hoisted(() => ({ lossReviews: vi.fn() }))
vi.mock('../api/client', async (original) => ({ ...(await original<object>()), api }))
const { default: LossReviewPanel } = await import('./LossReviewPanel')

;(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true

describe('LossReviewPanel loading', () => {
  it('drops the skeleton on failure and the error after a good load', async () => {
    api.lossReviews.mockRejectedValueOnce(new Error('server down')).mockResolvedValue([])
    const host = document.body.appendChild(document.createElement('div'))
    const root = createRoot(host)
    await act(async () => root.render(<LossReviewPanel farmId="f" locale="en" />))
    expect(host.textContent).toContain('server down')
    expect(host.textContent).not.toContain('Loading')
    await act(async () => {
      const select = host.querySelector('select')!
      select.value = 'approved'
      select.dispatchEvent(new Event('change', { bubbles: true }))
    })
    expect(host.textContent).not.toContain('server down')
    expect(host.textContent).toContain('No losses here.')
    await act(async () => root.unmount())
    host.remove()
  })
})
