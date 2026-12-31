import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { PostProductionView, isGradingBalanced } from './PostProductionPanel'
import type { BulkHandoff, CoaRecord, PostProdSummary, ProcessingRun, RecallTrace, StorageUnit } from '../types/api'

const summary: PostProdSummary = {
  storageUnits: 1, totalStoredKg: 800, sensorAlertUnits: 1, gradingRuns: 0,
  processingRuns: 1, coaPassCount: 1, coaFailCount: 0, handoffsDispatched: 1,
}

const units: StorageUnit[] = [{
  id: 'u1', farmId: 'f1', code: 'CR-01', name: 'Cold Room 1', unitKind: 'cold_room',
  capacityKg: 5000, coldRoomId: 'c1', tankId: null, tempMinC: 2, tempMaxC: 6, rhMaxPct: 85,
  onHandKg: 800, activeLotCount: 1, latestTempC: 9.2, latestRhPct: 78, latestSensorAt: '2026-12-26T10:00:00Z',
  sensorOutOfRange: true, active: true,
}]

const proc: ProcessingRun[] = [{
  id: 'p1', farmId: 'f1', runCode: 'PRC-001', processType: 'milling', processedOn: '2026-12-26',
  totalInputKg: 1000, totalOutputKg: 800, lossKg: 200, yieldPct: 80, processingCostIdr: 500000,
  currency: 'IDR', inputCount: 1, outputCount: 1, notes: null,
}]

const coas: CoaRecord[] = [{
  id: 'coa1', farmId: 'f1', coaNumber: 'COA-2026-01', traceLotId: 'l2', lotCode: 'PRC-LOT-1',
  labName: 'Lab Agro Nusantara', testedOn: '2026-12-26', status: 'pass',
  moisturePct: 0.25, impuritiesPct: 0.05, ffaPct: 3.1, aflatoxinPpb: null, notes: null, correctsId: null, voided: false,
}]

const trace: RecallTrace = {
  rootLotId: 'l1', rootLotCode: 'RAW-001',
  upstream: [],
  downstream: [{ lotId: 'l2', lotCode: 'PRC-LOT-1', lotKind: 'bulk_processed', status: 'active', direction: 'downstream', depth: 1, quantity: 800, uomCode: 'kg', harvestedOn: '2026-12-26' }],
  affectedStorageCodes: ['CR-01'], affectedHandoffCodes: ['HO-001'], coaCount: 1,
}

const handoffs: BulkHandoff[] = [{
  id: 'h1', farmId: 'f1', handoffCode: 'HO-001', recipientName: 'PT Surya Boga Nusantara',
  dispatchedOn: '2026-12-26', vehiclePlate: 'B 1234 XX', sealNumber: 'SL-99', deliveryDocRef: 'DO-01',
  totalWeightKg: 800, coaId: 'coa1', coaNumber: 'COA-2026-01', totalValueIdr: 12000000,
  currency: 'IDR', status: 'dispatched', lotCount: 1, notes: null,
}]

describe('PostProductionView', () => {
  it('renders storage sensor alert badge and processing mass balance', () => {
    const storageHtml = renderToStaticMarkup(
      <PostProductionView locale="en" tab="storage" summary={summary} units={units} gradingRuns={[]} processingRuns={proc} coas={coas} recallTrace={null} handoffs={handoffs} canViewCost={true} />,
    )
    expect(storageHtml).toContain('CR-01')
    expect(storageHtml).toContain('Out of range')

    const procHtml = renderToStaticMarkup(
      <PostProductionView locale="en" tab="processing" summary={summary} units={units} gradingRuns={[]} processingRuns={proc} coas={coas} recallTrace={null} handoffs={handoffs} canViewCost={true} />,
    )
    expect(procHtml).toContain('PRC-001')
    expect(procHtml).toContain('80%')
  })

  it('renders CoA, recall trace, and PT Surya Boga Nusantara handoff in Indonesian', () => {
    const coaHtml = renderToStaticMarkup(
      <PostProductionView locale="id" tab="coa" summary={summary} units={units} gradingRuns={[]} processingRuns={proc} coas={coas} recallTrace={null} handoffs={handoffs} canViewCost={false} />,
    )
    expect(coaHtml).toContain('Lulus')

    const recHtml = renderToStaticMarkup(
      <PostProductionView locale="id" tab="recall" summary={summary} units={units} gradingRuns={[]} processingRuns={proc} coas={coas} recallTrace={trace} handoffs={handoffs} canViewCost={false} />,
    )
    expect(recHtml).toContain('PRC-LOT-1')
    expect(recHtml).toContain('HO-001')

    const hoHtml = renderToStaticMarkup(
      <PostProductionView locale="id" tab="handoffs" summary={summary} units={units} gradingRuns={[]} processingRuns={proc} coas={coas} recallTrace={null} handoffs={handoffs} canViewCost={false} />,
    )
    expect(hoHtml).toContain('PT Surya Boga Nusantara')
    expect(hoHtml).toContain('Terkirim')
  })

  it('validates grading mass balance accurately', () => {
    expect(isGradingBalanced('100', '10', [
      { grade: 'A', containerType: 'sack', packageCount: '2', quantityKg: '60' },
      { grade: 'B', containerType: 'sack', packageCount: '1', quantityKg: '30' },
    ])).toBe(true)
    expect(isGradingBalanced('100', '10', [
      { grade: 'A', containerType: 'sack', packageCount: '', quantityKg: '85' },
    ])).toBe(false)
    expect(isGradingBalanced('100', '0', [
      { grade: '', containerType: 'sack', packageCount: '', quantityKg: '100' },
    ])).toBe(false)
    expect(isGradingBalanced('0', '0', [
      { grade: 'A', containerType: 'sack', packageCount: '', quantityKg: '0' },
    ])).toBe(false)
  })
})
