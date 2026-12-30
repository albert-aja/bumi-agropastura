// @vitest-environment jsdom
import { act } from 'react'
import { createRoot, type Root } from 'react-dom/client'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

const api = vi.hoisted(() => ({ updateProfile: vi.fn() }))
vi.mock('../../api/client', () => ({ api }))
const { default: DisplayNameDialog } = await import('./DisplayNameDialog')

;(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true
let root: Root
let host: HTMLDivElement
const onSaved = vi.fn()
const onClose = vi.fn()
beforeEach(async () => {
  api.updateProfile.mockReset().mockImplementation(async (b: { displayName: string }) => ({ userId: 'u', displayName: b.displayName }))
  onSaved.mockReset()
  onClose.mockReset()
  host = document.body.appendChild(document.createElement('div'))
  root = createRoot(host)
  await act(async () => root.render(<DisplayNameDialog locale="en" initial="Budi" onSaved={onSaved} onClose={onClose} />))
})
afterEach(async () => { await act(async () => root.unmount()); host.remove() })

const type = (value: string) => act(async () => {
  const input = document.querySelector('input')!
  Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(input, value)
  input.dispatchEvent(new Event('input', { bubbles: true }))
})
const save = () => act(async () => Array.from(document.querySelectorAll('button')).find((b) => b.textContent === 'Save')!.click())

describe('display name dialog', () => {
  it('saves the trimmed name and closes', async () => {
    await type('  Sari  ')
    await save()
    expect(api.updateProfile).toHaveBeenCalledWith({ displayName: 'Sari' })
    expect(onSaved).toHaveBeenCalledWith('Sari')
    expect(onClose).toHaveBeenCalled()
  })

  it('refuses a blank or overlong name', async () => {
    for (const bad of ['   ', 'a'.repeat(81)]) {
      await type(bad)
      await save()
      expect(document.body.textContent).toContain('Enter 1 to 80 characters.')
    }
    expect(api.updateProfile).not.toHaveBeenCalled()
  })

  it('stays open and shows the server message on failure', async () => {
    api.updateProfile.mockRejectedValue(new Error('nope'))
    await save()
    expect(document.body.textContent).toContain('nope')
    expect(onClose).not.toHaveBeenCalled()
  })
})
