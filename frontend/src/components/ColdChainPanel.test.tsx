import { describe, expect, it } from 'vitest'
import { renderToStaticMarkup } from 'react-dom/server'
import { ColdChainPanel } from './ColdChainPanel'

describe('ColdChainPanel', () => {
  it('renders heat load, MKT, defrost badge, shrink, and unit cost', () => {
    const html = renderToStaticMarkup(
      <ColdChainPanel
        farmId="f1"
        locale="en"
        initialTab="physics"
        heatLoad={{
          coldRoomId: 'r1',
          calcDate: '2026-12-28',
          runId: 'run-hl',
          qTransW: 1824,
          qInfW: 410,
          qEquipW: 300,
          qProductDayKwh: 42.5,
          qProductPeakW: 2361,
          qDefrostKwh: 4,
          qDailyKwh: 107.3,
          requiredCapacityW: 5961,
          peakPulldownW: 4895,
          installedCapacityW: 4000,
          dailyUtilizationPct: 149,
          peakUtilizationPct: 122,
          ambientEnthalpyKjKg: 82.1,
          roomEnthalpyKjKg: 4.5,
          flags: ['REFRIGERATION_CAPACITY_SHORT'],
          incomplete: false,
          missing: [],
          placeholder: true,
        }}
        storage={{
          coldRoomId: 'r1',
          calcDate: '2026-12-28',
          runId: 'run-st',
          mktC: 3.85,
          tempMinObservedC: 2.0,
          tempMaxObservedC: 7.0,
          rhMeanPct: 88,
          doorOpenTotalMin: 12,
          defrostExcursionHours: 1,
          nonDefrostExcursionHours: 0,
          totalShrinkKg: 0.2,
          shrinkPostings: [],
          flags: ['DEFROST_CYCLE_NORMAL'],
          incomplete: false,
          missing: [],
        }}
        unitCost={{
          coldRoomId: 'r1',
          calcDate: '2026-12-28',
          runId: 'run-uc',
          energyCost: 150000,
          maintenanceCost: 50000,
          laborCost: 100000,
          totalDailyCost: 300000,
          totalMassKg: 400,
          avgCostPerKgDay: 750,
          currency: 'IDR',
          lotAllocations: [],
          flags: [],
          incomplete: false,
          missing: [],
        }}
      />
    )
    expect(html).toContain('Daily refrigeration capacity short')
    expect(html).toContain('Defrost cycle normal')
    expect(html).toContain('Placeholder spec pending refrigeration review')
    expect(html).toContain('Mean Kinetic Temp (MKT)')
    expect(html).toContain('300,000 IDR')
  })

  it('masks unit cost to em-dash when null (below manager)', () => {
    const html = renderToStaticMarkup(
      <ColdChainPanel
        farmId="f1"
        locale="id"
        initialTab="physics"
        unitCost={{
          coldRoomId: 'r1',
          calcDate: '2026-12-28',
          runId: null,
          energyCost: null,
          maintenanceCost: null,
          laborCost: null,
          totalDailyCost: null,
          totalMassKg: 400,
          avgCostPerKgDay: null,
          currency: 'IDR',
          lotAllocations: [],
          flags: [],
          incomplete: false,
          missing: [],
        }}
      />
    )
    expect(html).toContain('Biaya ruang dingin harian')
    expect(html).toContain('—')
  })
})
