// @vitest-environment jsdom
import { act } from 'react'
import { createRoot } from 'react-dom/client'
import { describe, expect, it, vi } from 'vitest'
import type { Farm } from '../types/api'

const api = vi.hoisted(() => {
  const answers: Record<string, unknown> = {
    livestockAnimals: [{ id: 'a1', tag: 'T-1', sex: 'female', status: 'active', groupId: 'g1' }],
    livestockMatings: [{ id: 'm1', damId: 'a1', sireId: null, bredOn: '2026-11-01', method: 'ai', expectedDueOn: null }],
  }
  const calls: Record<string, unknown> = {}
  return new Proxy(calls, {
    get: (target, name: string) => (target[name] ??= vi.fn().mockResolvedValue(answers[name] ?? [])),
  })
})
vi.mock('../api/client', async (original) => ({ ...(await original<object>()), api }))
const { default: LivestockOperations } = await import('./LivestockOperations')
const { ToastProvider } = await import('./ui/Toast')

;(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true

describe('pregnancy check form', () => {
  it('starts with no result and no method chosen', async () => {
    const host = document.body.appendChild(document.createElement('div'))
    const root = createRoot(host)
    const farm = { id: 'f1', role: 'supervisor', timezone: 'Asia/Jakarta' } as Farm
    await act(async () => root.render(<ToastProvider><LivestockOperations farm={farm} locale="en" /></ToastProvider>))

    const select = (label: string) => [...host.querySelectorAll('label')]
      .find((node) => node.textContent?.startsWith(label))!.querySelector('select')!
    for (const label of ['Result', 'Check method']) {
      expect(select(label).value).toBe('')
      expect(select(label).required).toBe(true)
    }
    await act(async () => root.unmount())
    host.remove()
  })
})
