import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { en } from '../../i18n/en'
import { id as idDict } from '../../i18n/id'
import type {
  Counterparty,
  PartnerAssetOption,
  Partnership,
  PartnershipAdvance,
  PartnershipReturn,
  PartnershipSettlement,
  PartnershipSummary,
} from '../../types/api'
import { PartnershipTabView } from './PartnershipTab'

const summary: PartnershipSummary = {
  activeAgreementCount: 2,
  partnerOperatedBlockCount: 1,
  partnerOperatedHerdCount: 1,
  partnerOperatedPondCount: 0,
  settlementCount: 2,
  totalAdvancesIdr: 2400000,
  totalGrossReturnsIdr: 10400000,
  netPartnerEntitlementIdr: 6000000,
  pricesMasked: false,
}

const counterparties: Counterparty[] = [
  {
    id: 'cp-1',
    farmId: 'f-1',
    code: 'PTN-01',
    name: 'Kelompok Tani Harapan',
    partyKind: 'partner',
    taxId: null,
    contactName: 'Budi',
    phone: null,
    email: null,
    address: null,
    paymentTermsDays: 14,
    active: true,
    notes: null,
    createdAt: '2026-01-01T00:00:00Z',
  },
]

const partnerships: Partnership[] = [
  {
    id: 'p-1',
    farmId: 'f-1',
    agreementCode: 'KMT-PLASMA-01',
    scheme: 'inti_plasma',
    partnerId: 'cp-1',
    partnerCode: 'PTN-01',
    partnerName: 'Kelompok Tani Harapan',
    assetType: 'block',
    assetId: 'b-1',
    assetCode: 'BLK-A',
    assetName: 'Block A',
    commodityCode: 'CORN_DRY',
    startDate: '2026-01-01',
    endDate: '2026-06-30',
    buybackUnitPriceIdr: 5200,
    buybackUomCode: 'kg',
    partnerProfitSharePct: null,
    partnerOffspringSharePct: null,
    offspringSplitRule: null,
    status: 'active',
    notes: null,
    createdAt: '2026-01-01T00:00:00Z',
  },
]

const assets: PartnerAssetOption[] = [
  {
    assetType: 'block',
    assetId: 'b-1',
    code: 'BLK-A',
    name: 'Block A',
    ownershipMode: 'inti_plasma',
    partnerId: 'cp-1',
    partnerName: 'Kelompok Tani Harapan',
  },
]

const advances: PartnershipAdvance[] = [
  {
    id: 'a-1',
    farmId: 'f-1',
    partnershipId: 'p-1',
    advanceCode: 'ADV-01',
    category: 'saprodi',
    itemName: 'NPK Fertilizer',
    quantity: 100,
    uomCode: 'kg',
    unitValueIdr: null,
    totalValueIdr: null,
    issuedOn: '2026-01-10',
    voidsAdvanceId: null,
    voided: false,
    notes: null,
    createdAt: '2026-01-10T00:00:00Z',
  },
]

const returns: PartnershipReturn[] = [
  {
    id: 'r-1',
    farmId: 'f-1',
    partnershipId: 'p-1',
    returnCode: 'RET-01',
    returnKind: 'harvest_buyback',
    recordedOn: '2026-04-20',
    productCode: 'CORN_DRY',
    quantity: 1000,
    uomCode: 'kg',
    unitPriceIdr: 5200,
    grossValueIdr: 5200000,
    offspringTotalHead: null,
    offspringPartnerHead: null,
    offspringOwnerHead: null,
    voidsReturnId: null,
    voided: false,
    notes: null,
    createdAt: '2026-04-20T00:00:00Z',
  },
]

const settlements: PartnershipSettlement[] = [
  {
    id: 's-1',
    farmId: 'f-1',
    partnershipId: 'p-1',
    settlementCode: 'STL-01',
    periodStart: '2026-01-01',
    periodEnd: '2026-04-30',
    scheme: 'inti_plasma',
    advanceCount: 1,
    returnCount: 1,
    unpricedItemCount: 1,
    totalAdvancesIdr: null,
    totalGrossReturnsIdr: 5200000,
    netProfitIdr: null,
    partnerProfitSharePct: null,
    partnerShareIdr: null,
    ownerShareIdr: null,
    netPartnerEntitlementIdr: null,
    offspringTotalHead: 0,
    offspringPartnerHead: 0,
    offspringOwnerHead: 0,
    supersedesSettlementId: null,
    notes: null,
    createdAt: '2026-05-01T00:00:00Z',
  },
]

describe('PartnershipTabView', () => {
  it('renders unpriced warning and em-dash for missing settlement amounts', () => {
    const html = renderToStaticMarkup(
      <PartnershipTabView
        locale="en"
        isManager={true}
        summary={summary}
        partnerships={partnerships}
        assets={assets}
        counterparties={counterparties}
        selectedId="p-1"
        subTab="settlements"
        advances={advances}
        returns={returns}
        settlements={settlements}
        error={null}
      />,
    )
    expect(html).toContain('KMT-PLASMA-01')
    expect(html).toContain('1 unpriced')
    expect(html).toContain('—')
    expect(html).toContain('zero banking transfers')
  })

  it('masks prices and hides settlements tab for non-managers', () => {
    const html = renderToStaticMarkup(
      <PartnershipTabView
        locale="id"
        isManager={false}
        summary={{ ...summary, totalAdvancesIdr: null, totalGrossReturnsIdr: null, netPartnerEntitlementIdr: null, pricesMasked: true }}
        partnerships={[{ ...partnerships[0], buybackUnitPriceIdr: null }]}
        assets={assets}
        counterparties={counterparties}
        selectedId="p-1"
        subTab="advances"
        advances={advances}
        returns={returns}
        settlements={[]}
        error={null}
      />,
    )
    expect(html).toContain('hanya dapat dilihat oleh manajer')
    expect(html).not.toContain('Penyelesaian Manajemen')
    expect(html).toContain('NPK Fertilizer')
  })

  it('maintains 100% EN/ID key parity for com.kemitraan.* keys', () => {
    const enKeys = Object.keys(en).filter((k) => k.startsWith('com.kemitraan.') || k === 'com.tab.partnerships' || k === 'com.kind.partner').sort()
    const idKeys = Object.keys(idDict).filter((k) => k.startsWith('com.kemitraan.') || k === 'com.tab.partnerships' || k === 'com.kind.partner').sort()
    expect(enKeys).toEqual(idKeys)
  })
})
