// @vitest-environment jsdom
import { act, useState } from 'react'
import { createRoot, type Root } from 'react-dom/client'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { loadOverview } from '../lib/overview'
import { useHtmlLang } from '../lib/htmlLang'
import type { Locale } from '../i18n'
import type { Farm, FarmOverview } from '../types/api'

const api = vi.hoisted(() => ({
  workOrders: vi.fn(), members: vi.fn(), equipment: vi.fn(), crews: vi.fn(), equipmentLogs: vi.fn(),
}))
vi.mock('../api/client', () => ({ api: new Proxy(api, { get: (t, k: string) => (t as Record<string, unknown>)[k] ?? (() => Promise.resolve([])) }) }))
const { Modal } = await import('./ui')
const { default: ApiForm } = await import('./ApiForm')
const { WorkPage } = await import('./FieldDataPages')

;(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true
let root: Root
let host: HTMLDivElement
beforeEach(() => { host = document.body.appendChild(document.createElement('div')); root = createRoot(host) })
afterEach(async () => { await act(async () => root.unmount()); host.remove() })

const render = (node: React.ReactNode) => act(async () => root.render(node))
const button = (text: string) => Array.from(document.querySelectorAll('button')).find((b) => b.textContent === text)!
const click = (el: HTMLElement) => act(async () => el.click())
const press = (key: string, shiftKey = false) => act(async () => {
  document.activeElement!.dispatchEvent(new KeyboardEvent('keydown', { key, shiftKey, bubbles: true }))
})

describe('dialog focus', () => {
  function Screen() {
    const [open, setOpen] = useState(false)
    return (
      <>
        <button onClick={() => setOpen(true)}>Open</button>
        {open && <Modal title="T" closeLabel="Close" onClose={() => setOpen(false)}><button>Last</button></Modal>}
      </>
    )
  }
  it('keeps Tab inside, closes on Escape and returns focus to the trigger', async () => {
    await render(<Screen />)
    button('Open').focus()
    await click(button('Open'))
    expect(document.activeElement).toBe(button('Close'))
    await press('Tab', true)
    expect(document.activeElement).toBe(button('Last'))
    await press('Tab')
    expect(document.activeElement).toBe(button('Close'))
    await press('Escape')
    expect(document.querySelector('[role="dialog"]')).toBeNull()
    expect(document.activeElement).toBe(button('Open'))
  })
})

describe('html lang', () => {
  function Page({ locale }: { locale: Locale }) { useHtmlLang(locale); return null }
  it('follows the language switch', async () => {
    await render(<Page locale="id" />)
    expect(document.documentElement.lang).toBe('id')
    await render(<Page locale="en" />)
    expect(document.documentElement.lang).toBe('en')
  })
})

describe('hold release', () => {
  it('sends nothing until the confirmation is accepted', async () => {
    const send = vi.fn(() => Promise.resolve())
    await render(<ApiForm prefix="manure.field" fields={[]} locale="en" confirm={() => 'Release it?'} onSubmit={send} />)
    await click(button('Save'))
    expect(document.body.textContent).toContain('Release it?')
    await click(button('Cancel'))
    expect(send).not.toHaveBeenCalled()
    await click(button('Save'))
    await click(button('Confirm'))
    expect(send).toHaveBeenCalledTimes(1)
  })
})

describe('work order labels', () => {
  it('shows status and priority in Indonesian, not the stored codes', async () => {
    for (const fn of Object.values(api)) fn.mockResolvedValue([])
    api.workOrders.mockResolvedValue([{ id: 'w1', title: 'Fix pipe', status: 'in_progress', priority: 'high',
      zoneId: null, targetName: null, assignedTo: null, dueDate: null, checklist: [] }])
    await render(<WorkPage farm={{ id: 'f', role: 'manager' } as Farm} zones={[]} locale="id" />)
    const cells = Array.from(document.querySelectorAll('td')).map((td) => td.textContent)
    expect(cells).toContain('Tinggi')
    expect(cells).toContain('Sedang dikerjakan')
    expect(cells).not.toContain('in_progress')
    expect(cells).not.toContain('high')
  })
})

describe('farm overview load', () => {
  const overview = { farmId: 'f', zones: [{ id: 'z' }], alerts: [{ id: 'a' }] } as unknown as FarmOverview
  it('takes zones and alerts from one request', async () => {
    const fetch = vi.fn(() => Promise.resolve(overview))
    const loaded = await loadOverview('f', fetch)
    expect(fetch).toHaveBeenCalledTimes(1)
    expect(loaded.alerts).toEqual([{ id: 'a', farmId: 'f' }])
    expect(loaded.hiddenAlertsFarm).toBeNull()
  })
  it('marks alerts that were not sent as unknown, not as none', async () => {
    const loaded = await loadOverview('f', () => Promise.resolve({ ...overview, alerts: null }))
    expect(loaded.hiddenAlertsFarm).toBe('f')
  })
})
