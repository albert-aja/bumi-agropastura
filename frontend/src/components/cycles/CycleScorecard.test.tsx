// @vitest-environment jsdom
import { act } from 'react'
import { createRoot, type Root } from 'react-dom/client'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { CycleMetric, CycleScorecard as Card, CycleTargetsState } from '../../types/api'

const api = vi.hoisted(() => ({
  cycleScorecards: vi.fn(),
  reviseCycleScorecard: vi.fn(),
  cycleTargets: vi.fn(),
  saveCycleTargets: vi.fn(),
}))
vi.mock('../../api/client', async (original) => ({ ...(await original<object>()), api }))
const { default: CycleScorecard } = await import('./CycleScorecard')

;(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true

const row = (key: CycleMetric['key'], planned: number | null, actual: number | null, diff: number | null,
  verdict: CycleMetric['verdict'] = null, missing: string[] = []): CycleMetric =>
  ({ key, planned, actual, diff, verdict, missing })

const card = (over: Partial<Card> = {}): Card => ({
  id: 'r1', subjectType: 'aqua_cohort', subjectId: 'c1', label: 'POND-A1 · Catfish', revision: 1, reason: null,
  startedOn: '2027-03-01', endedOn: '2027-04-30',
  metrics: [
    row('duration_days', 60, 61, 1),
    row('yield_kg', 1000, 1100, 100, 'better'),
    row('survival_pct', 90, 85, -5, 'worse'),
    row('fcr', 1.2, 1.35, 0.15, 'worse'),
    row('unit_cost_idr', null, 18400, null),
  ],
  alerts: [{ code: 'AQUA_WATER_LIMIT', severity: 'CRITICAL', occurrences: 4, firstSeen: '2027-03-02', lastSeen: '2027-03-09' }],
  notes: ['labour_not_included', 'equipment_not_included'],
  automatic: true, createdAt: '2027-05-01T00:00:00Z', ...over,
})

let root: Root | undefined
let box: HTMLDivElement
afterEach(() => { act(() => root?.unmount()); box?.remove(); vi.resetAllMocks() })

async function render(cards: Card[], props: { locale?: 'en' | 'id'; canRevise?: boolean; closed?: boolean } = {}) {
  api.cycleScorecards.mockResolvedValue(cards)
  box = document.body.appendChild(document.createElement('div'))
  root = createRoot(box)
  await act(async () => {
    root!.render(<CycleScorecard farmId="f1" type="aqua_cohort" subjectId="c1" locale={props.locale ?? 'en'}
      canRevise={props.canRevise ?? false} />)
  })
  return box.textContent ?? ''
}

const button = (text: string) => [...box.querySelectorAll('button')].find((b) => b.textContent === text)

describe('CycleScorecard', () => {
  it('shows plan, result, difference and the verdict in words', async () => {
    const text = await render([card()])
    for (const part of ['Cycle result: POND-A1 · Catfish', 'Revision 1 · automatic', '1 Mar 2027 to 30 Apr 2027',
      '60 days', '61 days', '+1 day', '1,000 kg', '1,100 kg', '+100 kg', 'Better', '90%', '85%', '−5 pts', 'Worse',
      '1.20', '1.35', '+0.15', 'No target set', 'Rp 18,400', 'Labour is not included.',
      'Equipment is not included.', 'Critical · Pond water outside limit · 4 times']) {
      expect(text).toContain(part)
    }
  })

  it('renders in Indonesian', async () => {
    const text = await render([card()], { locale: 'id' })
    for (const part of ['Hasil siklus: POND-A1 · Catfish', '61 hari', '1.100 kg', 'Lebih baik', 'Lebih buruk',
      '1,35', 'Belum ada target', 'Rp 18.400', 'Kritis']) {
      expect(text).toContain(part)
    }
  })

  it('gives the reason for a missing result, never zero', async () => {
    const text = await render([card({ metrics: [row('yield_kg', 1000, null, null, null, ['no_harvest'])] })])
    expect(text).toContain('No harvest was recorded.')
    expect(text).not.toContain('0 kg ')
  })

  it('has no cost row when the server leaves it out', async () => {
    const text = await render([card({ metrics: [row('yield_kg', null, 5, null)] })])
    expect(text).not.toContain('Cost per kg')
  })

  it('says the result is being prepared and offers to create it', async () => {
    expect(await render([])).toContain('The result is being prepared.')
    expect(button('Create result')).toBeUndefined()
    act(() => root!.unmount())
    await render([], { canRevise: true })
    api.reviseCycleScorecard.mockResolvedValue(card())
    await act(async () => { button('Create result')!.click() })
    expect(api.reviseCycleScorecard).toHaveBeenCalledWith('f1', 'aqua_cohort', 'c1', null, expect.any(String))
  })

  it('needs a reason to update and hides the button without the right', async () => {
    await render([card()])
    expect(button('Update with newer data')).toBeUndefined()
    act(() => root!.unmount())
    await render([card()], { canRevise: true })
    await act(async () => { button('Update with newer data')!.click() })
    expect(button('Save new revision')!.disabled).toBe(true)
  })

  it('lets older revisions be picked', async () => {
    await render([card({ revision: 2, reason: 'late sale', automatic: false }), card()])
    expect(box.textContent).toContain('late sale')
    const picker = box.querySelector('select')!
    await act(async () => {
      picker.value = '1'
      picker.dispatchEvent(new Event('change', { bubbles: true }))
    })
    expect(box.textContent).toContain('Revision 1 · automatic')
    expect(box.textContent).not.toContain('late sale')
  })
})
