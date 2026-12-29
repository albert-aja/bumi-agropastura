import { describe, expect, it } from 'vitest'
import { renderToString } from 'react-dom/server'
import { HarvestEnhancementsSection } from './HarvestEnhancementsSection'
import { PeatWaterTableCard } from './PeatWaterTableCard'

describe('HarvestEnhancementsSection', () => {
  it('renders advisories, mill comparison, CSV link, and settlement reconciliation', () => {
    const html = renderToString(
      <HarvestEnhancementsSection
        farmId="farm-1"
        from="2026-12-01"
        to="2026-12-31"
        canReconcileSettlements={true}
        comparisons={[
          {
            millId: 'mill-1',
            millName: 'PKS Sawit Jaya',
            ticketCount: 4,
            totalNetKg: 32000,
            totalDeductionKg: 1600,
            avgGradingCutPct: 5.0,
            totalFreightIdr: 800000,
            totalTaxIdr: 180000,
            totalGrossAmountIdr: 72000000,
            totalExpectedNetIdr: 71020000,
            netEffectivePricePerKg: 2219.375,
          },
        ]}
        settlements={[
          {
            id: 'set-1',
            farmId: 'farm-1',
            millTicketId: 't-1',
            ticketNo: 'TKT-001',
            millName: 'PKS Sawit Jaya',
            bankReference: 'TRF-20261215-01',
            settledOn: '2026-12-15',
            expectedNetIdr: 17500000,
            receivedIdr: 17450000,
            varianceIdr: -50000,
            status: 'short',
            notes: null,
            recordedBy: 'u-1',
            createdAt: '2026-12-15T10:00:00Z',
          },
        ]}
        advisories={{
          staleBunchWeights: [
            {
              zoneId: 'z-1',
              zoneCode: 'Z-A1',
              blockId: 'b-1',
              blockCode: 'BLK-A',
              lastEffectiveFrom: '2026-08-01',
              daysSinceSample: 120,
              thresholdDays: 90,
            },
          ],
          overdueHarvestRounds: [
            {
              blockId: 'b-2',
              blockCode: 'BLK-B',
              plantingYear: 2016,
              lastHarvestDate: '2026-12-01',
              daysSinceHarvest: 28,
              thresholdDays: 14,
            },
          ],
          bunchWeightStaleDays: 90,
          harvestRoundOverdueDays: 14,
        }}
        ticketOptions={[{ id: 't-1', ticketNo: 'TKT-001', millName: 'PKS Sawit Jaya' }]}
        blocks={[{ id: 'b-1', code: 'BLK-A' }]}
      />,
    )

    expect(html).toContain('PKS Sawit Jaya')
    expect(html).toContain('TRF-20261215-01')
    expect(html).toContain('Management record only')
    expect(html).toContain('fruit-deliveries.csv')
    expect(html).toContain('Z-A1')
    expect(html).toContain('BLK-B')
    expect(html).toContain('Short')
  })
})

describe('PeatWaterTableCard', () => {
  it('renders depth readings and advisory status badges', () => {
    const html = renderToString(
      <PeatWaterTableCard
        farmId="farm-1"
        blocks={[{ id: 'b-1', code: 'BLK-PEAT-1' }]}
        selectedBlockId="b-1"
        onSelectBlock={() => {}}
        logs={[
          {
            id: 'p-1',
            farmId: 'farm-1',
            blockId: 'b-1',
            blockCode: 'BLK-PEAT-1',
            measuredOn: '2026-12-20',
            waterTableDepthCm: 48.5,
            piezometerCode: 'PZ-01',
            notes: null,
            advisoryExceeded: true,
            advisoryThresholdCm: 40.0,
            recordedBy: 'u-1',
            createdAt: '2026-12-20T08:00:00Z',
          },
          {
            id: 'p-2',
            farmId: 'farm-1',
            blockId: 'b-1',
            blockCode: 'BLK-PEAT-1',
            measuredOn: '2026-12-10',
            waterTableDepthCm: 32.0,
            piezometerCode: 'PZ-01',
            notes: null,
            advisoryExceeded: false,
            advisoryThresholdCm: 40.0,
            recordedBy: 'u-1',
            createdAt: '2026-12-10T08:00:00Z',
          },
        ]}
      />,
    )

    expect(html).toContain('48.5 cm')
    expect(html).toContain('32 cm')
    expect(html).toContain('PZ-01')
    expect(html).toContain('Advisory: &gt; threshold')
    expect(html).toContain('Within limit')
  })
})
