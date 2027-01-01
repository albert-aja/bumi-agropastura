// @vitest-environment jsdom
import { act } from 'react'
import { createRoot, type Root } from 'react-dom/client'
import { afterEach, describe, expect, it, vi } from 'vitest'

const api = vi.hoisted(() => ({ closeCropBatch: vi.fn(), closeAnimalGroup: vi.fn() }))
vi.mock('../../api/client', async (original) => ({ ...(await original<object>()), api }))
const { default: CloseCycleDialog } = await import('./CloseCycleDialog')

;(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true

let root: Root | undefined
let box: HTMLDivElement
afterEach(() => { act(() => root?.unmount()); box?.remove(); document.body.innerHTML = ''; vi.resetAllMocks() })

const onClosed = vi.fn()

async function open(type: 'batch' | 'herd', placedOn: string | null = '2026-01-01') {
  box = document.body.appendChild(document.createElement('div'))
  root = createRoot(box)
  await act(async () => {
    root!.render(<CloseCycleDialog farmId="f1" type={type} subjectId="s1" label="G1" placedOn={placedOn}
      timeZone="Asia/Jakarta" locale="en" onClosed={onClosed} />)
  })
  await act(async () => { document.querySelector('button')!.click() })
}
const field = (name: string) => document.querySelector<HTMLInputElement>(`input[name="${name}"]`)
const submit = () => document.querySelector<HTMLButtonElement>('button[type="submit"]')!
const type = (el: HTMLInputElement, value: string) => act(() => {
  Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(el, value)
  el.dispatchEvent(new Event('input', { bubbles: true }))
})

describe('CloseCycleDialog', () => {
  it('says closing cannot be undone and locks the targets', async () => {
    await open('batch')
    expect(document.body.textContent).toContain('cannot be undone')
    expect(document.body.textContent).toContain('targets are locked')
    expect(field('soldWeightKg')).toBeNull()
  })

  it('asks a flock for sold weight, and for the placement date only when it is missing', async () => {
    await open('herd')
    expect(field('soldWeightKg')).not.toBeNull()
    expect(field('placedOn')).toBeNull()
    act(() => root!.unmount())
    document.body.innerHTML = ''
    await open('herd', null)
    expect(field('placedOn')).not.toBeNull()
  })

  it('keeps the entered values and shows why closing was refused', async () => {
    api.closeAnimalGroup.mockRejectedValue(new Error('heads are left in this flock'))
    await open('herd')
    await type(field('soldWeightKg')!, '812.5')
    await act(async () => { submit().click() })
    expect(document.body.textContent).toContain('heads are left in this flock')
    expect(field('soldWeightKg')!.value).toBe('812.5')
    expect(onClosed).not.toHaveBeenCalled()
  })

  it('sends one request for a double click', async () => {
    let done: (v: unknown) => void = () => {}
    api.closeCropBatch.mockReturnValue(new Promise((resolve) => { done = resolve }))
    await open('batch')
    await act(async () => { submit().click(); submit().click() })
    expect(api.closeCropBatch).toHaveBeenCalledTimes(1)
    expect(api.closeCropBatch.mock.calls[0][3]).toBeTruthy()
    await act(async () => { done({}) })
    expect(onClosed).toHaveBeenCalledTimes(1)
  })
})
