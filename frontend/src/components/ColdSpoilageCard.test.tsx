// @vitest-environment jsdom
import { act } from 'react'
import { createRoot } from 'react-dom/client'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { en } from '../i18n/en'
import { id as indonesian } from '../i18n/id'

const api = vi.hoisted(() => ({
  coldLots: vi.fn(), coldLotMovements: vi.fn(), lossReviews: vi.fn(), addColdLotMovement: vi.fn(),
}))
const upload = vi.hoisted(() => vi.fn())
vi.mock('../api/client', async (original) => ({ ...(await original<object>()), api }))
vi.mock('../lib/uploadAttachment', () => ({ uploadAttachment: upload }))
const { default: ColdSpoilageCard } = await import('./ColdSpoilageCard')
const { ApiError } = await import('../api/client')

;(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true

const lot = (lotId: string) => ({ id: lotId, lotCode: lotId.toUpperCase(), productName: 'Beef', currentBalanceKg: 50 })
const movement = (lotId: string) => ({
  id: `m-${lotId}`, lotId, coldRoomId: `room-${lotId}`, movementType: 'CHILL_IN', movedAt: '2026-12-30T02:00:00Z',
  quantityKg: 50, reason: `note-${lotId}`,
})

async function mount() {
  const host = document.body.appendChild(document.createElement('div'))
  const root = createRoot(host)
  await act(async () => root.render(<ColdSpoilageCard farmId="f" locale="en" />))
  const set = async (selector: string, value: string) => act(async () => {
    const node = host.querySelector(selector) as HTMLInputElement
    Object.getOwnPropertyDescriptor(Object.getPrototypeOf(node), 'value')!.set!.call(node, value)
    node.dispatchEvent(new Event(node.tagName === 'SELECT' ? 'change' : 'input', { bubbles: true }))
  })
  const attach = async () => act(async () => {
    const node = host.querySelector('form input[type="file"]') as HTMLInputElement
    Object.defineProperty(node, 'files', { configurable: true, value: [new File(['x'], 'a.jpg', { type: 'image/jpeg' })] })
    node.dispatchEvent(new Event('change', { bubbles: true }))
  })
  const save = async () => act(async () => { host.querySelector('form')!.requestSubmit() })
  const close = async () => { await act(async () => root.unmount()); host.remove() }
  return { host, set, attach, save, close }
}

describe('ColdSpoilageCard', () => {
  beforeEach(() => {
    vi.resetAllMocks()
    api.coldLots.mockResolvedValue([lot('a'), lot('b')])
    api.coldLotMovements.mockImplementation(async (_f: string, lotId: string) => [movement(lotId)])
    api.lossReviews.mockResolvedValue([])
    api.addColdLotMovement.mockResolvedValue({})
  })

  it('does not attach a failed photo to the next spoilage', async () => {
    upload.mockRejectedValue(new Error('offline'))
    const ui = await mount()
    await ui.set('select', 'a')
    await ui.set('input[type="number"]', '2')
    await ui.set('form input[maxlength="500"]', 'warm')
    await ui.attach()
    await ui.save()
    await ui.set('input[type="number"]', '3')
    await ui.set('form input[maxlength="500"]', 'warm again')
    await ui.save()
    expect(api.addColdLotMovement).toHaveBeenCalledTimes(2)
    expect(upload).toHaveBeenCalledTimes(1)
    await ui.close()
  })

  it('ignores a slow reply for a lot that is no longer chosen', async () => {
    let late: (rows: unknown[]) => void = () => {}
    api.coldLotMovements.mockImplementation((_f: string, lotId: string) =>
      lotId === 'a' ? new Promise((done) => { late = done }) : Promise.resolve([movement('b')]))
    const ui = await mount()
    await ui.set('select', 'a')
    await ui.set('select', 'b')
    await act(async () => late([movement('a')]))
    expect(ui.host.textContent).toContain('note-b')
    expect(ui.host.textContent).not.toContain('note-a')
    await ui.close()
  })

  it('says when the lots cannot be read, and stays hidden without access', async () => {
    api.coldLots.mockRejectedValue(new Error('server down'))
    const failed = await mount()
    expect(failed.host.textContent).toContain('server down')
    await failed.close()
    api.coldLots.mockRejectedValue(new ApiError(403, 'access denied'))
    const denied = await mount()
    expect(denied.host.textContent).toBe('')
    await denied.close()
  })

  it('names every movement type in both languages', () => {
    for (const type of ['PROCESS_OUT', 'CHILL_IN', 'SHRINK_ADJ', 'DISPATCH_OUT', 'RETURN_IN', 'REVERSAL', 'SPOILAGE_OUT']) {
      expect(en).toHaveProperty([`loss.movement.${type}`])
      expect(indonesian).toHaveProperty([`loss.movement.${type}`])
    }
  })
})
