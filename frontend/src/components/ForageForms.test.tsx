import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import type { Farm, ForageBudget, PaddockRest } from '../types/api'
import { ForageForms } from './ForageForms'

const paddocks: PaddockRest[] = [
  {
    blockId: 'b1',
    blockCode: 'P-1',
    blockName: 'North',
    lastExitedOn: null,
    daysRested: 5,
    restTargetDays: null,
    status: 'NO_HISTORY',
    residualForageKgDmHa: null,
    occupied: true,
  },
]
const budgets: ForageBudget[] = [
  {
    blockId: 'b1',
    blockCode: 'P-1',
    measuredOn: '2027-01-01',
    measurementAgeDays: 1,
    usableKgDm: 1200,
    dailyNeedKgDm: null,
    daysLeft: null,
    missing: 'NO_NEED',
    minResidualKgDmHa: 1500,
  },
]

describe('ForageForms', () => {
  it('shows current minimum and — for missing daily need to managers with Clear button', () => {
    const html = renderToStaticMarkup(
      <ForageForms
        farm={{ id: 'f1', role: 'manager', timezone: 'Asia/Jakarta' } as Farm}
        paddocks={paddocks}
        budgets={budgets}
        groups={[]}
        locale="en"
        onSaved={() => {}}
      />,
    )
    expect(html).toContain('Current minimum')
    expect(html).toContain('1,500 kg DM/ha')
    expect(html).toContain('Current daily need')
    expect(html).toContain('—')
    expect(html).toContain('Clear minimum')
  })

  it('hides manager minimum controls from supervisor and all forms from field_operator', () => {
    const sup = renderToStaticMarkup(
      <ForageForms
        farm={{ id: 'f1', role: 'supervisor', timezone: 'Asia/Jakarta' } as Farm}
        paddocks={paddocks}
        budgets={budgets}
        groups={[]}
        locale="en"
        onSaved={() => {}}
      />,
    )
    expect(sup).not.toContain('Clear minimum')

    const op = renderToStaticMarkup(
      <ForageForms
        farm={{ id: 'f1', role: 'field_operator', timezone: 'Asia/Jakarta' } as Farm}
        paddocks={paddocks}
        budgets={budgets}
        groups={[]}
        locale="en"
        onSaved={() => {}}
      />,
    )
    expect(op).toBe('')
  })
})
