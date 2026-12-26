import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { buildBody } from '../lib/inventory'
import type { EquipmentCostSummary, InvCostSummary } from '../types/api'
import { EquipmentCostView } from './EquipmentCostSection'
import { InventoryCostView } from './InventoryCostSection'

const invSummary: InvCostSummary = {
  from: '2026-12-01',
  to: '2026-12-26',
  currency: 'IDR',
  knownStockValueIdr: 520000,
  unpricedLotCount: 1,
  stockIncomplete: true,
  knownIssuedCostIdr: 325000,
  unpricedIssueCount: 1,
  issuedIncomplete: true,
  items: [
    {
      itemId: 'i1', code: 'DSL', name: 'Diesel', category: 'fuel', uomCode: 'L',
      onHand: 30, pricedOnHand: 20, unpricedOnHand: 10, avgUnitCostIdr: 13000,
      knownValueIdr: 260000, totalValueIdr: null, incomplete: true,
    },
    {
      itemId: 'i2', code: 'FLT', name: 'Oil Filter', category: 'spare_part', uomCode: 'unit',
      onHand: 4, pricedOnHand: 4, unpricedOnHand: 0, avgUnitCostIdr: 50000,
      knownValueIdr: 200000, totalValueIdr: 200000, incomplete: false,
    },
  ],
  issuedByConsumer: [
    {
      referenceType: 'equipment', referenceId: 'eq-1', issueCount: 2,
      knownCostIdr: 325000, unpricedIssueCount: 0, totalCostIdr: 325000, incomplete: false,
    },
  ],
}

const eqSummary: EquipmentCostSummary = {
  from: '2026-12-01',
  to: '2026-12-26',
  currency: 'IDR',
  equipmentCount: 2,
  incompleteCount: 1,
  knownFuelCostIdr: 240000,
  knownRepairCostIdr: 100000,
  knownPartsCostIdr: 50000,
  knownTotalCostIdr: 390000,
  units: [
    {
      equipmentId: 'e1', code: 'TR-1', name: 'Tractor 1', category: 'tractor',
      totalFuelLitres: 20, hoursLogged: 10,
      knownFuelCostIdr: 240000, knownMaintenanceRepairCostIdr: 100000, knownPartsCostIdr: 0,
      knownTotalCostIdr: 340000, totalCostIdr: 340000, costPerHourIdr: 34000,
      unpricedLogCount: 0, unpricedIssueCount: 0, incomplete: false,
    },
    {
      equipmentId: 'e2', code: 'PM-1', name: 'Pump 1', category: 'pump',
      totalFuelLitres: 0, hoursLogged: null,
      knownFuelCostIdr: 0, knownMaintenanceRepairCostIdr: 0, knownPartsCostIdr: 50000,
      knownTotalCostIdr: 50000, totalCostIdr: null, costPerHourIdr: null,
      unpricedLogCount: 1, unpricedIssueCount: 0, incomplete: true,
    },
  ],
}

describe('H2 Slice 3 cost views', () => {
  it('allows optional zero unitCostIdr on receipts and omits blank', () => {
    const base = { itemId: 'i', binId: 'b', lotCode: 'L1', quantity: '10' }
    expect(buildBody('receipts', { ...base, unitCostIdr: '' })).toEqual({ itemId: 'i', binId: 'b', lotCode: 'L1', quantity: 10 })
    expect(buildBody('receipts', { ...base, unitCostIdr: '0' })).toEqual({ itemId: 'i', binId: 'b', lotCode: 'L1', quantity: 10, unitCostIdr: 0 })
    expect(buildBody('receipts', { ...base, unitCostIdr: '-5' })).toBeNull()
  })

  it('renders inventory cost view in EN and ID with incomplete badges and no raw keys', () => {
    for (const locale of ['en', 'id'] as const) {
      const html = renderToStaticMarkup(<InventoryCostView summary={invSummary} locale={locale} />)
      expect(html).toContain('DSL')
      expect(html).toContain('FLT')
      expect(html).toContain(locale === 'id' ? 'Belum lengkap' : 'Incomplete')
      expect(html).not.toMatch(/inv\.cost\.(help|incomplete|valuationTitle|issuedTitle)/)
    }
  })

  it('renders equipment cost view in EN and ID with incomplete badges and no raw keys', () => {
    for (const locale of ['en', 'id'] as const) {
      const html = renderToStaticMarkup(<EquipmentCostView summary={eqSummary} locale={locale} />)
      expect(html).toContain('TR-1')
      expect(html).toContain('PM-1')
      expect(html).toContain(locale === 'id' ? 'Belum lengkap' : 'Incomplete')
      expect(html).not.toMatch(/work\.machineCosts\.(help|incomplete|title)/)
    }
  })
})
