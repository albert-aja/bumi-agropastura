import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { DigestSchedulesView } from './DigestSchedulesSection'
import { StockTable } from './InventoryPanel'
import { MorningPmPrompts } from './MorningPmPrompts'
import { SprayComplianceFields, SprayComplianceSummary } from './SprayComplianceFields'
import { WhatIfPresetsBar, applyPresetParams } from './WhatIfPresetsBar'

describe('Domain Follow-Up #1: Company Analytics & ISPO/RSPO Operational Records', () => {
  it('renders WhatIfPresetsBar with saved presets and applies params cleanly', () => {
    const html = renderToStaticMarkup(
      <WhatIfPresetsBar
        locale="en"
        presets={[{
          id: 'p1',
          organizationId: 'o1',
          name: 'Drought Case',
          params: { waterCostDeltaPct: 25, feedCostDeltaPct: 10, priceDeltaPct: -5, yieldDeltaPct: -10, includeOrgFarms: true },
          notes: 'El Nino scenario',
          createdBy: 'u1',
          createdAt: '2026-12-29T00:00:00Z',
        }]}
        selectedId="p1"
        onSelect={() => {}}
        onSave={() => {}}
        onArchive={() => {}}
      />,
    )
    expect(html).toContain('Drought Case')
    expect(html).toContain('Save current as preset')
    expect(html).toContain('Archive preset')

    expect(applyPresetParams({
      waterCostDeltaPct: 25,
      feedCostDeltaPct: 10,
      priceDeltaPct: -5,
      yieldDeltaPct: -10,
      includeOrgFarms: false,
    })).toEqual({
      waterPct: '25',
      feedPct: '10',
      pricePct: '-5',
      yieldPct: '-10',
      includeOrg: false,
    })
  })

  it('renders DigestSchedulesView with skipped_no_smtp delivery status', () => {
    const html = renderToStaticMarkup(
      <DigestSchedulesView
        locale="en"
        schedules={[{
          id: 's1',
          organizationId: 'o1',
          farmId: null,
          farmName: null,
          name: 'Morning Ops Digest',
          format: 'pdf',
          cadence: 'weekly',
          sendHourLocal: 7,
          dayOfWeek: 1,
          recipientEmails: ['ops@example.com'],
          enabled: true,
          lastSentAt: '2026-12-28T00:05:00Z',
          createdBy: 'u1',
          createdAt: '2026-12-01T00:00:00Z',
          lastDeliveryStatus: 'skipped_no_smtp',
        }]}
        deliveries={[{
          id: 'd1',
          scheduleId: 's1',
          sentAt: '2026-12-28T00:05:00Z',
          status: 'skipped_no_smtp',
          errorMessage: 'SMTP not configured',
        }]}
        onCreate={() => {}}
        onToggle={() => {}}
        onRunNow={() => {}}
        onDelete={() => {}}
      />,
    )
    expect(html).toContain('Morning Ops Digest')
    expect(html).toContain('PDF')
    expect(html).toContain('skipped_no_smtp')
    expect(html).toContain('SMTP not configured')
  })

  it('renders MorningPmPrompts for high-risk machines only', () => {
    const html = renderToStaticMarkup(
      <MorningPmPrompts
        locale="en"
        machines={[
          {
            equipmentId: 'e1', code: 'TR-01', name: 'Tractor 1', category: 'tractor', location: 'Block A',
            logCount: 5, spanDays: 90, sufficientHistory: true, latestHours: 1200, hoursInWindow: 300,
            breakdownCount: 3, repairCount: 2, maintenanceCount: 0, currentlyDown: true,
            estimatedDowntimeHours: 24, daysSinceLastMaintenance: 95, riskScore: 80, riskLevel: 'high',
            reasonCodes: ['CURRENTLY_DOWN', 'FREQUENT_BREAKDOWNS'],
          },
          {
            equipmentId: 'e2', code: 'SP-02', name: 'Sprayer 2', category: 'sprayer', location: 'Block B',
            logCount: 4, spanDays: 60, sufficientHistory: true, latestHours: 200, hoursInWindow: 40,
            breakdownCount: 0, repairCount: 0, maintenanceCount: 1, currentlyDown: false,
            estimatedDowntimeHours: 0, daysSinceLastMaintenance: 10, riskScore: 0, riskLevel: 'low',
            reasonCodes: [],
          },
        ]}
      />,
    )
    expect(html).toContain('TR-01')
    expect(html).toContain('Currently down')
    expect(html).not.toContain('SP-02')
  })

  it('renders SprayComplianceFields and SprayComplianceSummary with legacy null safety', () => {
    const formHtml = renderToStaticMarkup(
      <SprayComplianceFields
        locale="en"
        ppe={{ mask: true, gloves: true, boots: false, goggles: false, apron: true }}
        reiHours="12"
        onPpeChange={() => {}}
        onReiChange={() => {}}
      />,
    )
    expect(formHtml).toContain('PPE checklist (ISPO/RSPO)')
    expect(formHtml).toContain('REI (hours)')

    const activeHtml = renderToStaticMarkup(
      <SprayComplianceSummary
        locale="en"
        treatment={{
          id: 't1', zoneId: 'z1', productName: 'Herbicide A',
          appliedAt: '2026-12-29T06:00:00Z', appliedDate: '2026-12-29',
          phiDays: 14, phiUntilDate: '2027-01-12', notes: null,
          invLotId: null, invLotCode: null, invLedgerId: null, quantityUsed: null, uomCode: null,
          ppeChecklist: { mask: true, gloves: true, boots: true, goggles: false, apron: false },
          reiHours: 12,
          reentryAllowedAt: '2026-12-29T18:00:00Z',
          reiActive: true,
        }}
      />,
    )
    expect(activeHtml).toContain('Mask, Gloves, Boots')
    expect(activeHtml).toContain('REI active')

    const legacyHtml = renderToStaticMarkup(
      <SprayComplianceSummary
        locale="en"
        treatment={{
          id: 't2', zoneId: 'z1', productName: 'Legacy Spray',
          appliedAt: '2026-01-01T06:00:00Z', appliedDate: '2026-01-01',
          phiDays: 7, phiUntilDate: '2026-01-08', notes: null,
          invLotId: null, invLotCode: null, invLedgerId: null, quantityUsed: null, uomCode: null,
          ppeChecklist: null, reiHours: null, reentryAllowedAt: null, reiActive: false,
        }}
      />,
    )
    expect(legacyHtml).toContain('No REI set')
    expect(legacyHtml).toContain('—')
  })

  it('renders StockTable low-stock badge and em-dash for missing threshold', () => {
    const html = renderToStaticMarkup(
      <StockTable
        locale="en"
        stock={[
          { itemId: 'i1', code: 'NPK-1', name: 'NPK Blend', uomCode: 'kg', onHand: 10, expired: 6, reserved: 0, available: 4, reorderThreshold: 5, lowStock: true },
          { itemId: 'i2', code: 'SEED-1', name: 'Rice Seed', uomCode: 'kg', onHand: 20, expired: 0, reserved: 0, available: 20, reorderThreshold: null, lowStock: false },
        ]}
      />,
    )
    expect(html).toContain('Low stock')
    expect(html).toContain('5 kg')
    expect(html).toContain('—')
  })
})
