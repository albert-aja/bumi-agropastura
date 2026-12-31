import { renderToString } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import type { LotDetail, ProductionLot } from '../types/api'
import { LotsView } from './LotsPanel'

const sampleLots: ProductionLot[] = [
  {
    id: 'lot-1',
    lotCode: 'PALM-20261220-AABBCCDD',
    lotKind: 'crop_harvest',
    originDomain: 'palm_harvest',
    originEntityId: 'p1',
    productCode: 'OIL_PALM',
    quantity: 42,
    uomCode: 'bunch',
    rejectedQuantity: 2,
    weightKg: null,
    grade: 'A',
    status: 'quarantined',
    quarantineReason: 'PHI_HOLD',
    quarantineReleasedAt: null,
    quarantineReleaseReason: null,
    harvestedOn: '2026-12-20',
    sourceBlockId: 'b1',
    sourceBlockCode: 'B-01',
    sourceZoneId: 'z1',
    sourceZoneCode: 'Z-01',
    sourceBatchId: null,
    sourceGroupId: null,
    sourceGroupCode: null,
    correctsLotId: null,
    voidedAt: null,
    createdAt: '2026-12-20T01:00:00Z',
    invHeld: false,
  },
  {
    id: 'lot-0',
    lotCode: 'PALM-20261220-00112233',
    lotKind: 'crop_harvest',
    originDomain: 'palm_harvest',
    originEntityId: 'p0',
    productCode: 'OIL_PALM',
    quantity: 38,
    uomCode: 'bunch',
    rejectedQuantity: 0,
    weightKg: 760,
    grade: 'B',
    status: 'voided',
    quarantineReason: null,
    quarantineReleasedAt: null,
    quarantineReleaseReason: null,
    harvestedOn: '2026-12-20',
    sourceBlockId: 'b1',
    sourceBlockCode: 'B-01',
    sourceZoneId: 'z1',
    sourceZoneCode: 'Z-01',
    sourceBatchId: null,
    sourceGroupId: null,
    sourceGroupCode: null,
    correctsLotId: null,
    voidedAt: '2026-12-20T02:00:00Z',
    createdAt: '2026-12-20T00:30:00Z',
    invHeld: false,
  },
]

const sampleDetail: LotDetail = {
  lot: sampleLots[0],
  upstream: [
    {
      id: 'e1',
      parentLotId: 'lot-0',
      parentLotCode: 'PALM-20261220-00112233',
      childLotId: 'lot-1',
      childLotCode: 'PALM-20261220-AABBCCDD',
      relationType: 'correction',
      sourceDomain: 'palm_harvest',
      sourceEventId: 'p1',
      quantity: 42,
      uomCode: 'bunch',
      createdAt: '2026-12-20T02:00:00Z',
    },
  ],
  downstream: [],
}

describe('LotsView SSR', () => {
  for (const locale of ['en', 'id'] as const) {
    it(`renders list, trace links, unweighed dash, and manager controls (${locale})`, () => {
      const html = renderToString(
        <LotsView
          locale={locale}
          canManage
          lots={sampleLots}
          detail={sampleDetail}
          statusFilter=""
          kindFilter=""
          fromDate=""
          toDate=""
          error=""
          backfillResult={null}
          releaseReason=""
          busy={false}
          onStatusFilter={() => {}}
          onKindFilter={() => {}}
          onFromDate={() => {}}
          onToDate={() => {}}
          onSelectLot={() => {}}
          onReleaseReason={() => {}}
          onRelease={() => {}}
          onBackfill={() => {}}
        />,
      )
      expect(html).not.toMatch(/lots\.(heading|help|empty|filter|status|kind|col|quarantine|release|backfill|trace)/)
      expect(html).toContain('PALM-20261220-AABBCCDD')
      expect(html).toContain('PALM-20261220-00112233')
      expect(html).toContain('PHI_HOLD')
      expect(html).toContain('—')
      expect(html).toContain(locale === 'en' ? 'Release hold' : 'Lepas karantina')
      expect(html).toContain(locale === 'en' ? 'Backfill historical harvests' : 'Isi ulang lot panen lama')
    })

    it(`hides manager controls for field operators (${locale})`, () => {
      const html = renderToString(
        <LotsView
          locale={locale}
          canManage={false}
          lots={sampleLots}
          detail={sampleDetail}
          statusFilter=""
          kindFilter=""
          fromDate=""
          toDate=""
          error=""
          backfillResult={null}
          releaseReason=""
          busy={false}
          onStatusFilter={() => {}}
          onKindFilter={() => {}}
          onFromDate={() => {}}
          onToDate={() => {}}
          onSelectLot={() => {}}
          onReleaseReason={() => {}}
          onRelease={() => {}}
          onBackfill={() => {}}
        />,
      )
      expect(html).not.toMatch(/lots\.(heading|help|empty|filter|status|kind|col|quarantine|release|backfill|trace)/)
      expect(html).not.toContain(locale === 'en' ? 'Release hold' : 'Lepas karantina')
      expect(html).not.toContain(locale === 'en' ? 'Backfill historical harvests' : 'Isi ulang lot panen lama')
    })
  }
})
