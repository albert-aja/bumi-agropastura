import { useCallback, useEffect, useMemo, useState, type FormEvent } from 'react'
import { FileSpreadsheet, Handshake, Layers, PackagePlus, Receipt, Sprout } from 'lucide-react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { downloadCsv, type CsvRow } from '../../lib/csv'
import { farmTodayIso } from '../../lib/farmDate'
import { fmtDate, fmtNum } from '../../lib/locale'
import { makeIdempotencyKey } from '../../lib/wizard'
import type {
  Counterparty,
  Farm,
  OwnershipMode,
  PartnerAssetOption,
  Partnership,
  PartnershipAdvance,
  PartnershipReturn,
  PartnershipSettlement,
  PartnershipSummary,
} from '../../types/api'
import {
  Badge,
  Button,
  Card,
  EmptyState,
  KpiCard,
  Notice,
  SectionHeader,
  SegmentedTabs,
  TableCard,
  useToast,
} from '../ui'

export type PartnershipSubTab = 'advances' | 'returns' | 'settlements' | 'assets'

const msgOf = (e: unknown) => (e instanceof Error ? e.message : String(e))

function fmtMoney(v: number | null | undefined, locale: Locale): string {
  if (v === null || v === undefined) return '—'
  return `${fmtNum(v, locale, 0)} IDR`
}

function settlementsToCsvRows(agreement: Partnership, rows: PartnershipSettlement[]): CsvRow[] {
  return rows.map((s) => ({
    agreement_code: agreement.agreementCode,
    scheme: s.scheme,
    partner_code: agreement.partnerCode,
    partner_name: agreement.partnerName,
    settlement_code: s.settlementCode,
    period_start: s.periodStart,
    period_end: s.periodEnd,
    advance_count: s.advanceCount,
    return_count: s.returnCount,
    unpriced_item_count: s.unpricedItemCount,
    total_advances_idr: s.totalAdvancesIdr,
    total_gross_returns_idr: s.totalGrossReturnsIdr,
    net_profit_idr: s.netProfitIdr,
    partner_profit_share_pct: s.partnerProfitSharePct,
    partner_share_idr: s.partnerShareIdr,
    owner_share_idr: s.ownerShareIdr,
    net_partner_entitlement_idr: s.netPartnerEntitlementIdr,
    offspring_total_head: s.offspringTotalHead,
    offspring_partner_head: s.offspringPartnerHead,
    offspring_owner_head: s.offspringOwnerHead,
    supersedes_settlement_id: s.supersedesSettlementId,
    notes: s.notes,
  }))
}

export interface PartnershipTabViewProps {
  locale: Locale
  isManager: boolean
  summary: PartnershipSummary | null
  partnerships: Partnership[]
  assets: PartnerAssetOption[]
  counterparties: Counterparty[]
  selectedId: string
  subTab: PartnershipSubTab
  advances: PartnershipAdvance[]
  returns: PartnershipReturn[]
  settlements: PartnershipSettlement[]
  error: string | null
  onSelectPartnership?: (id: string) => void
  onSubTab?: (tab: PartnershipSubTab) => void
  onUpdateStatus?: (id: string, status: string) => void
  onVoidAdvance?: (adv: PartnershipAdvance) => void
  onVoidReturn?: (ret: PartnershipReturn) => void
  onSupersedeSettlement?: (s: PartnershipSettlement) => void
  onExportSettlements?: (agreement: Partnership) => void
  onSaveAssetOwnership?: (asset: PartnerAssetOption, mode: OwnershipMode, partnerId: string | null) => void
  agreementForm?: React.ReactNode
  advanceForm?: React.ReactNode
  returnForm?: React.ReactNode
  settlementForm?: React.ReactNode
}

/** Pure presentational view exported for SSR tests. */
export function PartnershipTabView({
  locale,
  isManager,
  summary,
  partnerships,
  assets,
  counterparties,
  selectedId,
  subTab,
  advances,
  returns,
  settlements,
  error,
  onSelectPartnership,
  onSubTab,
  onUpdateStatus,
  onVoidAdvance,
  onVoidReturn,
  onSupersedeSettlement,
  onExportSettlements,
  onSaveAssetOwnership,
  agreementForm,
  advanceForm,
  returnForm,
  settlementForm,
}: PartnershipTabViewProps) {
  const selected = partnerships.find((p) => p.id === selectedId) ?? null
  const partnerCount =
    (summary?.partnerOperatedBlockCount ?? 0)
    + (summary?.partnerOperatedHerdCount ?? 0)
    + (summary?.partnerOperatedPondCount ?? 0)

  const subTabs: { id: PartnershipSubTab; label: string }[] = [
    { id: 'advances', label: t(locale, 'com.kemitraan.subtab.advances') },
    { id: 'returns', label: t(locale, 'com.kemitraan.subtab.returns') },
    ...(isManager ? [{ id: 'settlements' as PartnershipSubTab, label: t(locale, 'com.kemitraan.subtab.settlements') }] : []),
    { id: 'assets', label: t(locale, 'com.kemitraan.subtab.assets') },
  ]

  const [assetDrafts, setAssetDrafts] = useState<Record<string, { mode: OwnershipMode; partnerId: string }>>({})
  const partnerOptions = useMemo(
    () => counterparties.filter((cp) => cp.active),
    [counterparties],
  )

  return (
    <div className="stack">
      <Notice tone="warn">{t(locale, 'com.kemitraan.disclaimer')}</Notice>
      {!isManager && <Notice tone="warn">{t(locale, 'com.kemitraan.masked')}</Notice>}
      {error && <Notice tone="error">{t(locale, 'com.error', { msg: error })}</Notice>}

      {summary && (
        <div className="kpi-grid">
          <KpiCard icon={Handshake} label={t(locale, 'com.kemitraan.kpi.active')} value={summary.activeAgreementCount} />
          <KpiCard icon={Layers} label={t(locale, 'com.kemitraan.kpi.assets')} value={partnerCount} />
          {isManager && (
            <>
              <KpiCard icon={PackagePlus} label={t(locale, 'com.kemitraan.kpi.advances')} value={fmtMoney(summary.totalAdvancesIdr, locale)} />
              <KpiCard icon={Sprout} label={t(locale, 'com.kemitraan.kpi.returns')} value={fmtMoney(summary.totalGrossReturnsIdr, locale)} />
              <KpiCard icon={Receipt} tone="ok" label={t(locale, 'com.kemitraan.kpi.entitlement')} value={fmtMoney(summary.netPartnerEntitlementIdr, locale)} />
            </>
          )}
        </div>
      )}

      {agreementForm}

      <SectionHeader title={t(locale, 'com.kemitraan.agreements')} />
      {partnerships.length === 0 ? (
        <EmptyState>{t(locale, 'com.kemitraan.empty')}</EmptyState>
      ) : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'com.kemitraan.agreementCode')}</th>
              <th>{t(locale, 'com.kemitraan.scheme')}</th>
              <th>{t(locale, 'com.kemitraan.partner')}</th>
              <th>{t(locale, 'com.kemitraan.asset')}</th>
              <th>{t(locale, 'com.kemitraan.commodity')}</th>
              <th>{t(locale, 'com.kemitraan.startDate')}</th>
              {isManager && <th>{t(locale, 'com.kemitraan.buybackPrice')}</th>}
              <th>{t(locale, 'com.kemitraan.profitSharePct')}</th>
              <th>{t(locale, 'com.status')}</th>
              {isManager && <th>{t(locale, 'com.actions')}</th>}
            </tr>
          </thead>
          <tbody>
            {partnerships.map((p) => {
              const isSelected = p.id === selectedId
              return (
                <tr key={p.id} className={isSelected ? 'row-selected' : undefined}>
                  <td>
                    <button
                      type="button"
                      className="link-button font-semibold"
                      onClick={() => onSelectPartnership?.(p.id)}
                    >
                      {p.agreementCode}
                    </button>
                  </td>
                  <td>
                    <Badge tone={p.scheme === 'inti_plasma' ? 'info' : 'warn'}>
                      {t(locale, `com.kemitraan.scheme.${p.scheme}`)}
                    </Badge>
                  </td>
                  <td>{p.partnerName}</td>
                  <td>
                    {t(locale, `com.kemitraan.assetType.${p.assetType}`)} · {p.assetCode ?? p.assetId}
                  </td>
                  <td>{p.commodityCode}</td>
                  <td>{fmtDate(p.startDate, locale)}</td>
                  {isManager && (
                    <td>
                      {p.buybackUnitPriceIdr !== null
                        ? `${fmtMoney(p.buybackUnitPriceIdr, locale)}${p.buybackUomCode ? ` / ${p.buybackUomCode}` : ''}`
                        : '—'}
                    </td>
                  )}
                  <td>{p.partnerProfitSharePct !== null ? `${fmtNum(p.partnerProfitSharePct, locale, 1)}%` : '—'}</td>
                  <td>
                    <Badge tone={p.status === 'active' ? 'ok' : p.status === 'settled' ? 'info' : 'neutral'}>
                      {t(locale, `com.kemitraan.status.${p.status}`)}
                    </Badge>
                  </td>
                  {isManager && (
                    <td>
                      <select
                        aria-label={t(locale, 'com.status')}
                        value={p.status}
                        onChange={(e) => onUpdateStatus?.(p.id, e.target.value)}
                      >
                        <option value="draft">{t(locale, 'com.kemitraan.status.draft')}</option>
                        <option value="active">{t(locale, 'com.kemitraan.status.active')}</option>
                        <option value="settled">{t(locale, 'com.kemitraan.status.settled')}</option>
                        <option value="terminated">{t(locale, 'com.kemitraan.status.terminated')}</option>
                      </select>
                    </td>
                  )}
                </tr>
              )
            })}
          </tbody>
        </TableCard>
      )}

      <div className="mt-2">
        <SegmentedTabs<PartnershipSubTab>
          label={t(locale, 'com.kemitraan.title')}
          value={subTab}
          onChange={(next) => onSubTab?.(next)}
          tabs={subTabs}
        />
      </div>

      {subTab !== 'assets' && !selected && (
        <EmptyState>{t(locale, 'com.kemitraan.selectPrompt')}</EmptyState>
      )}

      {subTab === 'advances' && selected && (
        <div className="stack">
          {advanceForm}
          {advances.length === 0 ? (
            <EmptyState>{t(locale, 'com.kemitraan.empty')}</EmptyState>
          ) : (
            <TableCard>
              <thead>
                <tr>
                  <th>{t(locale, 'com.kemitraan.advanceCode')}</th>
                  <th>{t(locale, 'com.kemitraan.issuedOn')}</th>
                  <th>{t(locale, 'com.kemitraan.category')}</th>
                  <th>{t(locale, 'com.kemitraan.itemName')}</th>
                  <th>{t(locale, 'com.qty')}</th>
                  {isManager && <th>{t(locale, 'com.kemitraan.unitValueIdr')}</th>}
                  {isManager && <th>{t(locale, 'com.kemitraan.totalValueIdr')}</th>}
                  <th>{t(locale, 'com.status')}</th>
                  {isManager && <th>{t(locale, 'com.actions')}</th>}
                </tr>
              </thead>
              <tbody>
                {advances.map((a) => (
                  <tr key={a.id}>
                    <td><strong>{a.advanceCode}</strong></td>
                    <td>{fmtDate(a.issuedOn, locale)}</td>
                    <td>{t(locale, `com.kemitraan.category.${a.category}`)}</td>
                    <td>{a.itemName}</td>
                    <td>{fmtNum(a.quantity, locale, 2)} {a.uomCode}</td>
                    {isManager && <td>{fmtMoney(a.unitValueIdr, locale)}</td>}
                    {isManager && <td>{fmtMoney(a.totalValueIdr, locale)}</td>}
                    <td>
                      {a.voidsAdvanceId
                        ? <Badge tone="neutral">{t(locale, 'com.kemitraan.reversal')}</Badge>
                        : a.voided
                          ? <Badge tone="warn">{t(locale, 'com.kemitraan.voided')}</Badge>
                          : <Badge tone="ok">{t(locale, 'com.active')}</Badge>}
                    </td>
                    {isManager && (
                      <td>
                        {!a.voidsAdvanceId && !a.voided && (
                          <Button variant="secondary" onClick={() => onVoidAdvance?.(a)}>
                            {t(locale, 'com.kemitraan.void')}
                          </Button>
                        )}
                      </td>
                    )}
                  </tr>
                ))}
              </tbody>
            </TableCard>
          )}
        </div>
      )}

      {subTab === 'returns' && selected && (
        <div className="stack">
          {returnForm}
          {returns.length === 0 ? (
            <EmptyState>{t(locale, 'com.kemitraan.empty')}</EmptyState>
          ) : (
            <TableCard>
              <thead>
                <tr>
                  <th>{t(locale, 'com.kemitraan.returnCode')}</th>
                  <th>{t(locale, 'com.kemitraan.recordedOn')}</th>
                  <th>{t(locale, 'com.kemitraan.returnKind')}</th>
                  <th>{t(locale, 'com.product')}</th>
                  <th>{t(locale, 'com.qty')}</th>
                  {isManager && <th>{t(locale, 'com.kemitraan.grossValueIdr')}</th>}
                  <th>{t(locale, 'com.kemitraan.offspringTotal')}</th>
                  <th>{t(locale, 'com.status')}</th>
                  {isManager && <th>{t(locale, 'com.actions')}</th>}
                </tr>
              </thead>
              <tbody>
                {returns.map((r) => (
                  <tr key={r.id}>
                    <td><strong>{r.returnCode}</strong></td>
                    <td>{fmtDate(r.recordedOn, locale)}</td>
                    <td>{t(locale, `com.kemitraan.returnKind.${r.returnKind}`)}</td>
                    <td>{r.productCode ?? '—'}</td>
                    <td>{r.quantity !== null ? `${fmtNum(r.quantity, locale, 2)} ${r.uomCode ?? ''}` : '—'}</td>
                    {isManager && <td>{fmtMoney(r.grossValueIdr, locale)}</td>}
                    <td>
                      {r.offspringTotalHead !== null
                        ? `${r.offspringTotalHead} (${r.offspringPartnerHead ?? 0} / ${r.offspringOwnerHead ?? 0})`
                        : '—'}
                    </td>
                    <td>
                      {r.voidsReturnId
                        ? <Badge tone="neutral">{t(locale, 'com.kemitraan.reversal')}</Badge>
                        : r.voided
                          ? <Badge tone="warn">{t(locale, 'com.kemitraan.voided')}</Badge>
                          : <Badge tone="ok">{t(locale, 'com.active')}</Badge>}
                    </td>
                    {isManager && (
                      <td>
                        {!r.voidsReturnId && !r.voided && (
                          <Button variant="secondary" onClick={() => onVoidReturn?.(r)}>
                            {t(locale, 'com.kemitraan.void')}
                          </Button>
                        )}
                      </td>
                    )}
                  </tr>
                ))}
              </tbody>
            </TableCard>
          )}
        </div>
      )}

      {subTab === 'settlements' && isManager && selected && (
        <div className="stack">
          {settlementForm}
          <div className="flex items-center justify-between">
            <SectionHeader title={t(locale, 'com.kemitraan.subtab.settlements')} />
            {settlements.length > 0 && (
              <Button variant="secondary" onClick={() => onExportSettlements?.(selected)}>
                <FileSpreadsheet size={16} /> {t(locale, 'com.kemitraan.exportCsv')}
              </Button>
            )}
          </div>
          {settlements.some((s) => s.unpricedItemCount > 0) && (
            <Notice tone="warn">{t(locale, 'com.kemitraan.unpricedWarning')}</Notice>
          )}
          {settlements.length === 0 ? (
            <EmptyState>{t(locale, 'com.kemitraan.empty')}</EmptyState>
          ) : (
            <TableCard>
              <thead>
                <tr>
                  <th>{t(locale, 'com.kemitraan.settlementCode')}</th>
                  <th>{t(locale, 'com.kemitraan.periodStart')}</th>
                  <th>{t(locale, 'com.kemitraan.periodEnd')}</th>
                  <th>{t(locale, 'com.kemitraan.kpi.advances')}</th>
                  <th>{t(locale, 'com.kemitraan.kpi.returns')}</th>
                  <th>{t(locale, 'com.kemitraan.netProfit')}</th>
                  <th>{t(locale, 'com.kemitraan.partnerShare')}</th>
                  <th>{t(locale, 'com.kemitraan.ownerShare')}</th>
                  <th>{t(locale, 'com.kemitraan.netEntitlement')}</th>
                  <th>{t(locale, 'com.kemitraan.offspringTotal')}</th>
                  <th>{t(locale, 'com.actions')}</th>
                </tr>
              </thead>
              <tbody>
                {settlements.map((s) => (
                  <tr key={s.id}>
                    <td>
                      <strong>{s.settlementCode}</strong>
                      {s.unpricedItemCount > 0 && (
                        <div className="mt-1">
                          <Badge tone="warn">
                            {t(locale, 'com.kemitraan.unpricedBadge', { count: s.unpricedItemCount })}
                          </Badge>
                        </div>
                      )}
                    </td>
                    <td>{fmtDate(s.periodStart, locale)}</td>
                    <td>{fmtDate(s.periodEnd, locale)}</td>
                    <td>{fmtMoney(s.totalAdvancesIdr, locale)}</td>
                    <td>{fmtMoney(s.totalGrossReturnsIdr, locale)}</td>
                    <td>{fmtMoney(s.netProfitIdr, locale)}</td>
                    <td>{fmtMoney(s.partnerShareIdr, locale)}</td>
                    <td>{fmtMoney(s.ownerShareIdr, locale)}</td>
                    <td><strong>{fmtMoney(s.netPartnerEntitlementIdr, locale)}</strong></td>
                    <td>
                      {s.offspringTotalHead > 0
                        ? `${s.offspringTotalHead} (${s.offspringPartnerHead} / ${s.offspringOwnerHead})`
                        : '—'}
                    </td>
                    <td>
                      <Button variant="secondary" onClick={() => onSupersedeSettlement?.(s)}>
                        {t(locale, 'com.kemitraan.supersede')}
                      </Button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </TableCard>
          )}
        </div>
      )}

      {subTab === 'assets' && (
        <div className="stack">
          <SectionHeader title={t(locale, 'com.kemitraan.assetsTitle')} />
          {assets.length === 0 ? (
            <EmptyState>{t(locale, 'com.kemitraan.empty')}</EmptyState>
          ) : (
            <TableCard>
              <thead>
                <tr>
                  <th>{t(locale, 'com.kemitraan.asset')}</th>
                  <th>{t(locale, 'com.code')}</th>
                  <th>{t(locale, 'com.name')}</th>
                  <th>{t(locale, 'com.kemitraan.scheme')}</th>
                  <th>{t(locale, 'com.kemitraan.partner')}</th>
                  {isManager && <th>{t(locale, 'com.actions')}</th>}
                </tr>
              </thead>
              <tbody>
                {assets.map((asset) => {
                  const key = `${asset.assetType}:${asset.assetId}`
                  const draft = assetDrafts[key] ?? {
                    mode: asset.ownershipMode,
                    partnerId: asset.partnerId ?? '',
                  }
                  return (
                    <tr key={key}>
                      <td>{t(locale, `com.kemitraan.assetType.${asset.assetType}`)}</td>
                      <td><strong>{asset.code}</strong></td>
                      <td>{asset.name}</td>
                      <td>
                        {isManager ? (
                          <select
                            aria-label={t(locale, 'com.kemitraan.scheme')}
                            value={draft.mode}
                            onChange={(e) => {
                              const mode = e.target.value as OwnershipMode
                              setAssetDrafts((prev) => ({
                                ...prev,
                                [key]: { mode, partnerId: mode === 'own' ? '' : draft.partnerId },
                              }))
                            }}
                          >
                            <option value="own">{t(locale, 'com.kemitraan.ownership.own')}</option>
                            <option value="inti_plasma">{t(locale, 'com.kemitraan.ownership.inti_plasma')}</option>
                            <option value="gaduhan">{t(locale, 'com.kemitraan.ownership.gaduhan')}</option>
                          </select>
                        ) : (
                          <Badge tone={asset.ownershipMode === 'own' ? 'neutral' : 'info'}>
                            {t(locale, `com.kemitraan.ownership.${asset.ownershipMode}`)}
                          </Badge>
                        )}
                      </td>
                      <td>
                        {isManager ? (
                          <select
                            aria-label={t(locale, 'com.kemitraan.partner')}
                            disabled={draft.mode === 'own'}
                            value={draft.partnerId}
                            onChange={(e) => setAssetDrafts((prev) => ({
                              ...prev,
                              [key]: { ...draft, partnerId: e.target.value },
                            }))}
                          >
                            <option value="">—</option>
                            {partnerOptions.map((cp) => (
                              <option key={cp.id} value={cp.id}>{cp.name}</option>
                            ))}
                          </select>
                        ) : (
                          asset.partnerName ?? '—'
                        )}
                      </td>
                      {isManager && (
                        <td>
                          <Button
                            variant="secondary"
                            disabled={draft.mode !== 'own' && !draft.partnerId}
                            onClick={() => onSaveAssetOwnership?.(
                              asset,
                              draft.mode,
                              draft.mode === 'own' ? null : draft.partnerId,
                            )}
                          >
                            {t(locale, 'com.kemitraan.assignOwnership')}
                          </Button>
                        </td>
                      )}
                    </tr>
                  )
                })}
              </tbody>
            </TableCard>
          )}
        </div>
      )}
    </div>
  )
}

export default function PartnershipTab({
  farm,
  locale,
  isManager,
  counterparties,
}: {
  farm: Farm
  locale: Locale
  isManager: boolean
  counterparties: Counterparty[]
}) {
  const toast = useToast()
  const today = farmTodayIso(farm.timezone)

  const [summary, setSummary] = useState<PartnershipSummary | null>(null)
  const [partnerships, setPartnerships] = useState<Partnership[]>([])
  const [assets, setAssets] = useState<PartnerAssetOption[]>([])
  const [selectedId, setSelectedId] = useState('')
  const [subTab, setSubTab] = useState<PartnershipSubTab>('advances')
  const [advances, setAdvances] = useState<PartnershipAdvance[]>([])
  const [returns, setReturns] = useState<PartnershipReturn[]>([])
  const [settlements, setSettlements] = useState<PartnershipSettlement[]>([])
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  // Agreement form
  const [agCode, setAgCode] = useState('')
  const [agScheme, setAgScheme] = useState<'inti_plasma' | 'gaduhan'>('inti_plasma')
  const [agPartnerId, setAgPartnerId] = useState('')
  const [agAssetKey, setAgAssetKey] = useState('')
  const [agCommodity, setAgCommodity] = useState('')
  const [agStart, setAgStart] = useState(today)
  const [agEnd, setAgEnd] = useState('')
  const [agBuybackPrice, setAgBuybackPrice] = useState('')
  const [agBuybackUom, setAgBuybackUom] = useState('kg')
  const [agProfitPct, setAgProfitPct] = useState('')
  const [agOffspringRule, setAgOffspringRule] = useState('')

  // Advance form
  const [advCode, setAdvCode] = useState('')
  const [advCat, setAdvCat] = useState<'saprodi' | 'doc_seedling' | 'feed' | 'vet_supply' | 'other'>('saprodi')
  const [advItem, setAdvItem] = useState('')
  const [advQty, setAdvQty] = useState('')
  const [advUom, setAdvUom] = useState('kg')
  const [advUnitVal, setAdvUnitVal] = useState('')
  const [advDate, setAdvDate] = useState(today)

  // Return form
  const [retCode, setRetCode] = useState('')
  const [retKind, setRetKind] = useState<'harvest_buyback' | 'offspring_split' | 'profit_split'>('harvest_buyback')
  const [retDate, setRetDate] = useState(today)
  const [retProduct, setRetProduct] = useState('')
  const [retQty, setRetQty] = useState('')
  const [retUom, setRetUom] = useState('kg')
  const [retUnitPrice, setRetUnitPrice] = useState('')
  const [retGross, setRetGross] = useState('')
  const [retOffTotal, setRetOffTotal] = useState('')
  const [retOffPartner, setRetOffPartner] = useState('')
  const [retOffOwner, setRetOffOwner] = useState('')

  // Settlement form
  const [stlCode, setStlCode] = useState('')
  const [stlStart, setStlStart] = useState(today.slice(0, 8) + '01')
  const [stlEnd, setStlEnd] = useState(today)
  const [stlSupersedes, setStlSupersedes] = useState<string | null>(null)
  const [stlNotes, setStlNotes] = useState('')

  const loadHeader = useCallback(async () => {
    try {
      setError(null)
      const [sum, list, assetList] = await Promise.all([
        api.commercePartnershipSummary(farm.id),
        api.commercePartnerships(farm.id),
        api.commercePartnershipAssets(farm.id),
      ])
      setSummary(sum)
      setPartnerships(list)
      setAssets(assetList)
      setSelectedId((prev) => (prev && list.some((p) => p.id === prev) ? prev : (list[0]?.id ?? '')))
    } catch (e) {
      setError(msgOf(e))
    }
  }, [farm.id])

  const loadDetail = useCallback(async (pid: string) => {
    if (!pid) {
      setAdvances([])
      setReturns([])
      setSettlements([])
      return
    }
    try {
      const [adv, ret, stl] = await Promise.all([
        api.commercePartnershipAdvances(farm.id, pid),
        api.commercePartnershipReturns(farm.id, pid),
        isManager ? api.commercePartnershipSettlements(farm.id, pid) : Promise.resolve([]),
      ])
      setAdvances(adv)
      setReturns(ret)
      setSettlements(stl)
    } catch (e) {
      setError(msgOf(e))
    }
  }, [farm.id, isManager])

  useEffect(() => {
    void loadHeader()
  }, [loadHeader])

  useEffect(() => {
    void loadDetail(selectedId)
  }, [selectedId, loadDetail])

  const partnerCounterparties = useMemo(
    () => counterparties.filter((cp) => cp.active),
    [counterparties],
  )

  const submitAgreement = async (e: FormEvent) => {
    e.preventDefault()
    if (!agAssetKey || !agPartnerId) return
    const [assetType, assetId] = agAssetKey.split(':')
    setBusy(true)
    setError(null)
    try {
      const created = await api.createCommercePartnership(
        farm.id,
        {
          agreementCode: agCode.trim(),
          scheme: agScheme,
          partnerId: agPartnerId,
          assetType,
          assetId,
          commodityCode: agCommodity.trim(),
          startDate: agStart,
          endDate: agEnd || null,
          buybackUnitPriceIdr: agBuybackPrice.trim() === '' ? null : Number(agBuybackPrice),
          buybackUomCode: agBuybackUom.trim() || null,
          partnerProfitSharePct: agProfitPct.trim() === '' ? null : Number(agProfitPct),
          offspringSplitRule: agOffspringRule || null,
          status: 'active',
        },
        makeIdempotencyKey(),
      )
      setAgCode('')
      setAgCommodity('')
      setAgBuybackPrice('')
      setAgProfitPct('')
      setSelectedId(created.id)
      toast.success(t(locale, 'com.kemitraan.saved'))
      await loadHeader()
    } catch (err) {
      setError(msgOf(err))
    } finally {
      setBusy(false)
    }
  }

  const submitAdvance = async (e: FormEvent) => {
    e.preventDefault()
    if (!selectedId) return
    setBusy(true)
    setError(null)
    try {
      await api.recordCommercePartnershipAdvance(
        farm.id,
        selectedId,
        {
          advanceCode: advCode.trim(),
          category: advCat,
          itemName: advItem.trim(),
          quantity: Number(advQty),
          uomCode: advUom.trim(),
          unitValueIdr: advUnitVal.trim() === '' ? null : Number(advUnitVal),
          issuedOn: advDate,
        },
        makeIdempotencyKey(),
      )
      setAdvCode('')
      setAdvItem('')
      setAdvQty('')
      setAdvUnitVal('')
      toast.success(t(locale, 'com.kemitraan.saved'))
      await Promise.all([loadHeader(), loadDetail(selectedId)])
    } catch (err) {
      setError(msgOf(err))
    } finally {
      setBusy(false)
    }
  }

  const submitReturn = async (e: FormEvent) => {
    e.preventDefault()
    if (!selectedId) return
    setBusy(true)
    setError(null)
    try {
      await api.recordCommercePartnershipReturn(
        farm.id,
        selectedId,
        {
          returnCode: retCode.trim(),
          returnKind: retKind,
          recordedOn: retDate,
          productCode: retProduct.trim() || null,
          quantity: retQty.trim() === '' ? null : Number(retQty),
          uomCode: retUom.trim() || null,
          unitPriceIdr: retUnitPrice.trim() === '' ? null : Number(retUnitPrice),
          grossValueIdr: retGross.trim() === '' ? null : Number(retGross),
          offspringTotalHead: retKind === 'offspring_split' && retOffTotal ? Number(retOffTotal) : null,
          offspringPartnerHead: retKind === 'offspring_split' && retOffPartner !== '' ? Number(retOffPartner) : null,
          offspringOwnerHead: retKind === 'offspring_split' && retOffOwner !== '' ? Number(retOffOwner) : null,
        },
        makeIdempotencyKey(),
      )
      setRetCode('')
      setRetProduct('')
      setRetQty('')
      setRetUnitPrice('')
      setRetGross('')
      setRetOffTotal('')
      setRetOffPartner('')
      setRetOffOwner('')
      toast.success(t(locale, 'com.kemitraan.saved'))
      await Promise.all([loadHeader(), loadDetail(selectedId)])
    } catch (err) {
      setError(msgOf(err))
    } finally {
      setBusy(false)
    }
  }

  const submitSettlement = async (e: FormEvent) => {
    e.preventDefault()
    if (!selectedId) return
    setBusy(true)
    setError(null)
    try {
      await api.createCommercePartnershipSettlement(
        farm.id,
        selectedId,
        {
          settlementCode: stlCode.trim(),
          periodStart: stlStart,
          periodEnd: stlEnd,
          supersedesSettlementId: stlSupersedes,
          notes: stlNotes.trim() || null,
        },
        makeIdempotencyKey(),
      )
      setStlCode('')
      setStlSupersedes(null)
      setStlNotes('')
      toast.success(t(locale, 'com.kemitraan.saved'))
      await Promise.all([loadHeader(), loadDetail(selectedId)])
    } catch (err) {
      setError(msgOf(err))
    } finally {
      setBusy(false)
    }
  }

  const agreementForm = isManager ? (
    <Card>
      <h4 className="m-0 mb-2 text-sm font-semibold">{t(locale, 'com.kemitraan.addAgreement')}</h4>
      {partnerCounterparties.length === 0 ? (
        <Notice tone="warn">{t(locale, 'com.kemitraan.noPartners')}</Notice>
      ) : (
        <form className="grid gap-2 md:grid-cols-4" onSubmit={(e) => void submitAgreement(e)}>
          <input aria-label={t(locale, 'com.kemitraan.agreementCode')} placeholder={t(locale, 'com.kemitraan.agreementCode')} value={agCode} onChange={(e) => setAgCode(e.target.value)} required />
          <select aria-label={t(locale, 'com.kemitraan.scheme')} value={agScheme} onChange={(e) => setAgScheme(e.target.value as 'inti_plasma' | 'gaduhan')}>
            <option value="inti_plasma">{t(locale, 'com.kemitraan.scheme.inti_plasma')}</option>
            <option value="gaduhan">{t(locale, 'com.kemitraan.scheme.gaduhan')}</option>
          </select>
          <select aria-label={t(locale, 'com.kemitraan.partner')} value={agPartnerId} onChange={(e) => setAgPartnerId(e.target.value)} required>
            <option value="">{t(locale, 'com.kemitraan.partner')}</option>
            {partnerCounterparties.map((cp) => (
              <option key={cp.id} value={cp.id}>{cp.name} ({cp.code})</option>
            ))}
          </select>
          <select aria-label={t(locale, 'com.kemitraan.asset')} value={agAssetKey} onChange={(e) => setAgAssetKey(e.target.value)} required>
            <option value="">{t(locale, 'com.kemitraan.asset')}</option>
            {assets.map((a) => (
              <option key={`${a.assetType}:${a.assetId}`} value={`${a.assetType}:${a.assetId}`}>
                {t(locale, `com.kemitraan.assetType.${a.assetType}`)} · {a.code} — {a.name}
              </option>
            ))}
          </select>
          <input aria-label={t(locale, 'com.kemitraan.commodity')} placeholder={t(locale, 'com.kemitraan.commodity')} value={agCommodity} onChange={(e) => setAgCommodity(e.target.value)} required />
          <input type="date" aria-label={t(locale, 'com.kemitraan.startDate')} value={agStart} onChange={(e) => setAgStart(e.target.value)} required />
          <input type="date" aria-label={t(locale, 'com.kemitraan.endDate')} value={agEnd} onChange={(e) => setAgEnd(e.target.value)} />
          {agScheme === 'inti_plasma' ? (
            <>
              <input type="number" step="0.01" min="0" aria-label={t(locale, 'com.kemitraan.buybackPrice')} placeholder={t(locale, 'com.kemitraan.buybackPrice')} value={agBuybackPrice} onChange={(e) => setAgBuybackPrice(e.target.value)} />
              <input aria-label={t(locale, 'com.kemitraan.buybackUom')} placeholder={t(locale, 'com.kemitraan.buybackUom')} value={agBuybackUom} onChange={(e) => setAgBuybackUom(e.target.value)} />
            </>
          ) : (
            <>
              <input type="number" step="0.01" min="0" max="100" aria-label={t(locale, 'com.kemitraan.profitSharePct')} placeholder={t(locale, 'com.kemitraan.profitSharePct')} value={agProfitPct} onChange={(e) => setAgProfitPct(e.target.value)} />
              <select aria-label={t(locale, 'com.kemitraan.splitRule')} value={agOffspringRule} onChange={(e) => setAgOffspringRule(e.target.value)}>
                <option value="">{t(locale, 'com.kemitraan.splitRule')}</option>
                <option value="maro_50_50">{t(locale, 'com.kemitraan.splitRule.maro_50_50')}</option>
                <option value="mertelu_1_3">{t(locale, 'com.kemitraan.splitRule.mertelu_1_3')}</option>
                <option value="custom_pct">{t(locale, 'com.kemitraan.splitRule.custom_pct')}</option>
                <option value="alternate_head">{t(locale, 'com.kemitraan.splitRule.alternate_head')}</option>
              </select>
            </>
          )}
          <Button type="submit" disabled={busy}>{t(locale, 'com.kemitraan.addAgreement')}</Button>
        </form>
      )}
    </Card>
  ) : null

  const advanceForm = isManager ? (
    <Card>
      <h4 className="m-0 mb-2 text-sm font-semibold">{t(locale, 'com.kemitraan.addAdvance')}</h4>
      <form className="grid gap-2 md:grid-cols-4" onSubmit={(e) => void submitAdvance(e)}>
        <input aria-label={t(locale, 'com.kemitraan.advanceCode')} placeholder={t(locale, 'com.kemitraan.advanceCode')} value={advCode} onChange={(e) => setAdvCode(e.target.value)} required />
        <select aria-label={t(locale, 'com.kemitraan.category')} value={advCat} onChange={(e) => setAdvCat(e.target.value as typeof advCat)}>
          <option value="saprodi">{t(locale, 'com.kemitraan.category.saprodi')}</option>
          <option value="doc_seedling">{t(locale, 'com.kemitraan.category.doc_seedling')}</option>
          <option value="feed">{t(locale, 'com.kemitraan.category.feed')}</option>
          <option value="vet_supply">{t(locale, 'com.kemitraan.category.vet_supply')}</option>
          <option value="other">{t(locale, 'com.kemitraan.category.other')}</option>
        </select>
        <input aria-label={t(locale, 'com.kemitraan.itemName')} placeholder={t(locale, 'com.kemitraan.itemName')} value={advItem} onChange={(e) => setAdvItem(e.target.value)} required />
        <input type="number" step="0.0001" min="0.0001" aria-label={t(locale, 'com.qty')} placeholder={t(locale, 'com.qty')} value={advQty} onChange={(e) => setAdvQty(e.target.value)} required />
        <input aria-label={t(locale, 'com.unit')} placeholder={t(locale, 'com.unit')} value={advUom} onChange={(e) => setAdvUom(e.target.value)} required />
        <input type="number" step="0.01" min="0" aria-label={t(locale, 'com.kemitraan.unitValueIdr')} placeholder={t(locale, 'com.kemitraan.unitValueIdr')} value={advUnitVal} onChange={(e) => setAdvUnitVal(e.target.value)} />
        <input type="date" aria-label={t(locale, 'com.kemitraan.issuedOn')} value={advDate} onChange={(e) => setAdvDate(e.target.value)} required />
        <Button type="submit" disabled={busy}>{t(locale, 'com.kemitraan.addAdvance')}</Button>
      </form>
    </Card>
  ) : null

  const returnForm = isManager ? (
    <Card>
      <h4 className="m-0 mb-2 text-sm font-semibold">{t(locale, 'com.kemitraan.addReturn')}</h4>
      <form className="grid gap-2 md:grid-cols-4" onSubmit={(e) => void submitReturn(e)}>
        <input aria-label={t(locale, 'com.kemitraan.returnCode')} placeholder={t(locale, 'com.kemitraan.returnCode')} value={retCode} onChange={(e) => setRetCode(e.target.value)} required />
        <select aria-label={t(locale, 'com.kemitraan.returnKind')} value={retKind} onChange={(e) => setRetKind(e.target.value as typeof retKind)}>
          <option value="harvest_buyback">{t(locale, 'com.kemitraan.returnKind.harvest_buyback')}</option>
          <option value="offspring_split">{t(locale, 'com.kemitraan.returnKind.offspring_split')}</option>
          <option value="profit_split">{t(locale, 'com.kemitraan.returnKind.profit_split')}</option>
        </select>
        <input type="date" aria-label={t(locale, 'com.kemitraan.recordedOn')} value={retDate} onChange={(e) => setRetDate(e.target.value)} required />
        <input aria-label={t(locale, 'com.product')} placeholder={t(locale, 'com.product')} value={retProduct} onChange={(e) => setRetProduct(e.target.value)} />
        {retKind === 'offspring_split' ? (
          <>
            <input type="number" min="1" aria-label={t(locale, 'com.kemitraan.offspringTotal')} placeholder={t(locale, 'com.kemitraan.offspringTotal')} value={retOffTotal} onChange={(e) => setRetOffTotal(e.target.value)} required />
            <input type="number" min="0" aria-label={t(locale, 'com.kemitraan.offspringPartner')} placeholder={t(locale, 'com.kemitraan.offspringPartner')} value={retOffPartner} onChange={(e) => setRetOffPartner(e.target.value)} required />
            <input type="number" min="0" aria-label={t(locale, 'com.kemitraan.offspringOwner')} placeholder={t(locale, 'com.kemitraan.offspringOwner')} value={retOffOwner} onChange={(e) => setRetOffOwner(e.target.value)} required />
          </>
        ) : (
          <>
            <input type="number" step="0.0001" min="0.0001" aria-label={t(locale, 'com.qty')} placeholder={t(locale, 'com.qty')} value={retQty} onChange={(e) => setRetQty(e.target.value)} required={retKind === 'harvest_buyback'} />
            <input aria-label={t(locale, 'com.unit')} placeholder={t(locale, 'com.unit')} value={retUom} onChange={(e) => setRetUom(e.target.value)} required={retKind === 'harvest_buyback'} />
            <input type="number" step="0.01" min="0" aria-label={t(locale, 'com.kemitraan.buybackPrice')} placeholder={t(locale, 'com.kemitraan.buybackPrice')} value={retUnitPrice} onChange={(e) => setRetUnitPrice(e.target.value)} />
            <input type="number" step="0.01" min="0" aria-label={t(locale, 'com.kemitraan.grossValueIdr')} placeholder={t(locale, 'com.kemitraan.grossValueIdr')} value={retGross} onChange={(e) => setRetGross(e.target.value)} />
          </>
        )}
        <Button type="submit" disabled={busy}>{t(locale, 'com.kemitraan.addReturn')}</Button>
      </form>
    </Card>
  ) : null

  const settlementForm = isManager ? (
    <Card>
      <h4 className="m-0 mb-2 text-sm font-semibold">{t(locale, 'com.kemitraan.createSettlement')}</h4>
      <form className="grid gap-2 md:grid-cols-4" onSubmit={(e) => void submitSettlement(e)}>
        <input aria-label={t(locale, 'com.kemitraan.settlementCode')} placeholder={t(locale, 'com.kemitraan.settlementCode')} value={stlCode} onChange={(e) => setStlCode(e.target.value)} required />
        <input type="date" aria-label={t(locale, 'com.kemitraan.periodStart')} value={stlStart} onChange={(e) => setStlStart(e.target.value)} required />
        <input type="date" aria-label={t(locale, 'com.kemitraan.periodEnd')} value={stlEnd} onChange={(e) => setStlEnd(e.target.value)} required />
        <input aria-label={t(locale, 'com.kemitraan.notes')} placeholder={t(locale, 'com.kemitraan.notes')} value={stlNotes} onChange={(e) => setStlNotes(e.target.value)} />
        <Button type="submit" disabled={busy}>{t(locale, 'com.kemitraan.createSettlement')}</Button>
      </form>
    </Card>
  ) : null

  return (
    <PartnershipTabView
      locale={locale}
      isManager={isManager}
      summary={summary}
      partnerships={partnerships}
      assets={assets}
      counterparties={counterparties}
      selectedId={selectedId}
      subTab={subTab}
      advances={advances}
      returns={returns}
      settlements={settlements}
      error={error}
      onSelectPartnership={setSelectedId}
      onSubTab={setSubTab}
      onUpdateStatus={(id, status) => void api.updateCommercePartnershipStatus(farm.id, id, status).then(loadHeader).catch((e) => setError(msgOf(e)))}
      onVoidAdvance={(adv) => void api.recordCommercePartnershipAdvance(
        farm.id,
        adv.partnershipId,
        {
          advanceCode: `${adv.advanceCode}-VOID`.slice(0, 40),
          category: adv.category,
          itemName: adv.itemName,
          quantity: adv.quantity,
          uomCode: adv.uomCode,
          unitValueIdr: adv.unitValueIdr,
          issuedOn: adv.issuedOn,
          voidsAdvanceId: adv.id,
        },
        makeIdempotencyKey(),
      ).then(() => Promise.all([loadHeader(), loadDetail(selectedId)])).catch((e) => setError(msgOf(e)))}
      onVoidReturn={(ret) => void api.recordCommercePartnershipReturn(
        farm.id,
        ret.partnershipId,
        {
          returnCode: `${ret.returnCode}-VOID`.slice(0, 40),
          returnKind: ret.returnKind,
          recordedOn: ret.recordedOn,
          productCode: ret.productCode,
          quantity: ret.quantity,
          uomCode: ret.uomCode,
          unitPriceIdr: ret.unitPriceIdr,
          grossValueIdr: ret.grossValueIdr,
          offspringTotalHead: ret.offspringTotalHead,
          offspringPartnerHead: ret.offspringPartnerHead,
          offspringOwnerHead: ret.offspringOwnerHead,
          voidsReturnId: ret.id,
        },
        makeIdempotencyKey(),
      ).then(() => Promise.all([loadHeader(), loadDetail(selectedId)])).catch((e) => setError(msgOf(e)))}
      onSupersedeSettlement={(s) => {
        setStlCode(`${s.settlementCode}-R2`.slice(0, 40))
        setStlStart(s.periodStart)
        setStlEnd(s.periodEnd)
        setStlSupersedes(s.id)
      }}
      onExportSettlements={(agreement) => downloadCsv(
        `kemitraan-${agreement.agreementCode}-settlements.csv`,
        settlementsToCsvRows(agreement, settlements),
      )}
      onSaveAssetOwnership={(asset, mode, partnerId) => void api.updateCommerceAssetOwnership(
        farm.id, asset.assetType, asset.assetId, { ownershipMode: mode, partnerId },
      ).then(loadHeader).catch((e) => setError(msgOf(e)))}
      agreementForm={agreementForm}
      advanceForm={advanceForm}
      returnForm={returnForm}
      settlementForm={settlementForm}
    />
  )
}
