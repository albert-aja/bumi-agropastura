// @vitest-environment jsdom
import { act } from 'react'
import { createRoot, type Root } from 'react-dom/client'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { CycleTargetsState } from '../../types/api'

const api = vi.hoisted(() => ({ cycleTargets: vi.fn(), saveCycleTargets: vi.fn() }))
vi.mock('../../api/client', async (original) => ({ ...(await original<object>()), api }))
const { default: CycleTargetsForm } = await import('./CycleTargetsForm')

;(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true

const empty = { endOn: null, yieldKg: null, survivalPct: null, fcr: null }
const state = (over: Partial<CycleTargetsState> = {}): CycleTargetsState =>
  ({ current: empty, suggested: { ...empty, fcr: 1.4 }, locked: false, ...over })

let root: Root | undefined
let box: HTMLDivElement
afterEach(() => { act(() => root?.unmount()); box?.remove(); vi.resetAllMocks() })

async function render(data: CycleTargetsState, props: { canEdit?: boolean; canSeeCost?: boolean } = {}) {
  api.cycleTargets.mockResolvedValue(data)
  api.saveCycleTargets.mockResolvedValue(data)
  box = document.body.appendChild(document.createElement('div'))
  root = createRoot(box)
  await act(async () => {
    root!.render(<CycleTargetsForm farmId="f1" type="aqua_cohort" subjectId="c1" locale="en"
      canEdit={props.canEdit ?? true} canSeeCost={props.canSeeCost ?? false} />)
  })
}

const input = (name: string) => box.querySelector<HTMLInputElement>(`input[name="${name}"]`)
const submit = () => act(async () => { box.querySelector('form')!.requestSubmit() })

describe('CycleTargetsForm', () => {
  it('prefills from the profile and saves only when submitted', async () => {
    await render(state())
    expect(input('fcr')!.value).toBe('1.4')
    expect(box.textContent).toContain('from profile')
    expect(api.saveCycleTargets).not.toHaveBeenCalled()
    await submit()
    expect(api.saveCycleTargets).toHaveBeenCalledWith('f1', 'aqua_cohort', 'c1',
      { endOn: null, yieldKg: null, survivalPct: null, fcr: 1.4 })
  })

  it('asks for the cost target only when it may be seen', async () => {
    await render(state())
    expect(input('unitCostIdr')).toBeNull()
    act(() => root!.unmount())
    await render(state({ current: { ...empty, unitCostIdr: 18000 } }), { canSeeCost: true })
    expect(input('unitCostIdr')!.value).toBe('18000')
  })

  it('is read-only when locked and says when there is no target', async () => {
    await render(state({ current: { ...empty, yieldKg: 900 }, locked: true }))
    expect(box.querySelector('input')).toBeNull()
    expect(box.querySelector('button')).toBeNull()
    expect(box.textContent).toContain('900')
    expect(box.textContent).toContain('No target set')
    expect(box.textContent).not.toContain('from profile')
  })
})
