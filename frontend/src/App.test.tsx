// @vitest-environment jsdom
import { act } from 'react'
import { createRoot, type Root } from 'react-dom/client'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

;(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true

const h = vi.hoisted(() => ({
  session: { email: 'a@demo.test', userId: 'u' } as unknown,
  emit: (_: unknown) => {},
  farms: [] as unknown[],
}))

vi.mock('./lib/auth', async (original) => ({
  ...(await original<object>()),
  getSession: () => Promise.resolve(h.session),
  onAuthStateChange: (listener: (s: unknown) => void) => { h.emit = listener; return () => {} },
}))
vi.mock('./api/client', async (original) => {
  const real = await original<{ api: object }>()
  const answers: Record<string, () => Promise<unknown>> = {
    farms: () => Promise.resolve(h.farms),
    bootstrap: () => Promise.resolve({ farms: [], organizations: [] }),
  }
  // every other call stays pending: these tests only need the frame around the pages
  return { ...real, api: new Proxy(real.api, { get: (_, name: string) => answers[name] ?? (() => new Promise(() => {})) }) }
})
vi.mock('./components/setup/CodeStep', () => { throw new Error('offline') })

import App from './App'

let root: Root
let host: HTMLDivElement
const settle = async () => { for (let i = 0; i < 5; i++) await act(() => new Promise((r) => setTimeout(r, 20))) }
const render = async () => {
  await act(async () => root.render(<App startLocale="en" />))
  await settle()
}

beforeEach(() => {
  localStorage.clear()
  location.hash = ''
  host = document.body.appendChild(document.createElement('div'))
  root = createRoot(host)
})
afterEach(() => { act(() => root.unmount()); host.remove() })

describe('App', () => {
  it('keeps the chosen language after signing out and in again', async () => {
    h.farms = [{ id: 'f', name: 'Farm', role: 'owner', organizationId: 'o', timezone: 'Asia/Jakarta' }]
    await render()
    const toggle = [...host.querySelectorAll('button')].find((b) => b.textContent?.trim() === 'ID')!
    await act(async () => toggle.click())
    await settle()
    expect(document.documentElement.lang).toBe('id')

    await act(async () => h.emit(null))
    await settle()
    await act(async () => h.emit(h.session))
    await settle()

    expect(document.documentElement.lang).toBe('id')
  })

  it('shows a way back when the setup screen cannot be downloaded', async () => {
    h.farms = []
    const quiet = vi.spyOn(console, 'error').mockImplementation(() => {})
    await render()
    expect(host.querySelector('button')).not.toBeNull()
    quiet.mockRestore()
  })
})
