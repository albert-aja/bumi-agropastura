import { useEffect, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { fmtDate, fmtNum } from '../lib/locale'
import { NUTRIENT, policyInitial, type NutrientAction } from '../lib/nutrients'
import { atLeast } from '../lib/roles'
import type { BlockBalance, FertPolicy, Farm, Npk, NpkFeedReconcileResult, NutrientEntry, PlanCoverage } from '../types/api'
import { Badge, Button, Card, EmptyState, Notice, SegmentedTabs, TableCard } from './ui'
import ApiForm from './ApiForm'
import { farmTodayIso } from '../lib/farmDate'

const message = (e: unknown) => (e instanceof Error ? e.message : String(e))
const npk = (v: Npk, locale: Locale) => [v.n, v.p, v.k].map((x) => fmtNum(x, locale)).join(' / ')

const Head = ({ keys, locale }: { keys: string[]; locale: Locale }) => (
  <thead><tr>{keys.map((k) => <th key={k}>{t(locale, `nutrient.col.${k}`)}</th>)}</tr></thead>
)

interface Rows<T> { rows: T[]; blockName: (id: string) => string; locale: Locale }

export function BalanceTable({ rows, blockName, locale }: Rows<BlockBalance>) {
  return (
    <TableCard className="bench-table">
      <Head locale={locale} keys={['block', 'baselineDate', 'homemade', 'nLost', 'purchased', 'removed', 'closing']} />
      <tbody>
        {rows.map((r) => (
          <tr key={r.blockId}>
            <td>{blockName(r.blockId)}</td>
            <td>{fmtDate(r.baselineDate, locale)}</td>
            <td>{npk(r.homemade, locale)}</td>
            <td>{fmtNum(r.nitrogenLostKg, locale)}</td>
            <td>{npk(r.purchased, locale)}</td>
            <td>{npk(r.removed, locale)}</td>
            <td>{r.closing ? npk(r.closing, locale) : t(locale, 'nutrient.noBaseline')}</td>
          </tr>
        ))}
      </tbody>
    </TableCard>
  )
}

export function PlanTable({ rows, blockName, locale, onCancel }: Rows<PlanCoverage> & { onCancel?: (id: string) => void }) {
  return (
    <TableCard className="bench-table">
      <Head locale={locale} keys={['block', 'season', 'planned', 'supplied', 'held', 'needed', 'state']} />
      <tbody>
        {rows.map((p) => {
          const active = p.status === 'active'
          return (
            <tr key={p.id}>
              <td>{blockName(p.blockId)}</td>
              <td>{p.season} · {fmtDate(p.startsOn, locale)} – {fmtDate(p.endsOn, locale)}</td>
              <td>{npk(p.planned, locale)}</td>
              <td>{active ? npk(p.supplied, locale) : '—'}</td>
              <td>{active ? npk(p.held, locale) : '—'}</td>
              <td>{active ? npk(p.shortfall, locale) : '—'}</td>
              <td>
                {t(locale, `nutrient.state.${active ? (p.covered ? 'covered' : 'short') : 'cancelled'}`)}
                {active && onCancel && <> <Button onClick={() => onCancel(p.id)}>{t(locale, 'nutrient.cancelPlan')}</Button></>}
              </td>
            </tr>
          )
        })}
      </tbody>
    </TableCard>
  )
}

export function PolicyNotice({ policy, locale }: { policy: FertPolicy; locale: Locale }) {
  return policy.reviewed ? null : <Notice tone="warn">{t(locale, 'nutrient.unreviewed')}</Notice>
}

export function EntryTable({ rows, blockName, zoneName, locale, canWrite, onConfirmUnit, onVoid }: Rows<NutrientEntry> & {
  zoneName?: (id: string) => string
  canWrite: boolean
  onConfirmUnit: (id: string, unit: 'element' | 'oxide') => void
  onVoid: (id: string) => void
}) {
  const hasPlaceholder = rows.some((e) => !e.voided && e.isPlaceholder)
  const sourceLabel = (sourceType?: string | null) => {
    const key = sourceType && ['inventory_issue', 'harvest_report', 'palm_harvest', 'manual'].includes(sourceType)
      ? sourceType
      : 'manual'
    return t(locale, `nutrient.source.${key}`)
  }
  const sourceTone = (sourceType?: string | null) =>
    sourceType === 'inventory_issue' ? 'INFO'
      : sourceType === 'harvest_report' || sourceType === 'palm_harvest' ? 'OK'
        : 'neutral'
  return (
    <>
      {hasPlaceholder && <Notice tone="warn">{t(locale, 'nutrient.placeholderDisclaimer')}</Notice>}
      <TableCard className="bench-table">
        <Head locale={locale} keys={['date', 'block', 'zone', 'kind', 'source', 'npk', 'note', 'state']} />
        <tbody>
          {rows.map((e) => (
            <tr key={e.id}>
              <td>{fmtDate(e.entryDate, locale)}</td>
              <td>{blockName(e.blockId)}</td>
              <td>{e.zoneId ? (zoneName ? zoneName(e.zoneId) : e.zoneId) : t(locale, 'nutrient.wholeBlock')}</td>
              <td>{t(locale, `opt.kind.${e.kind}`)}</td>
              <td>
                <div className="flex flex-wrap items-center gap-1">
                  <Badge tone={sourceTone(e.sourceType)}>{sourceLabel(e.sourceType)}</Badge>
                  {e.isPlaceholder && <Badge tone="WARNING">{t(locale, 'nutrient.placeholderBadge')}</Badge>}
                </div>
              </td>
              <td>{npk({ n: e.nKg, p: e.pKg, k: e.kKg }, locale)} · {t(locale, `opt.pkUnit.${e.pkUnit ?? 'unknown'}`)}</td>
              <td>{e.note ?? '—'}</td>
              <td>
                {e.voided ? t(locale, 'nutrient.voided')
                  : canWrite && (
                    <div className="flex flex-wrap gap-1">
                      {!e.pkUnit && (
                        <>
                          <Button onClick={() => onConfirmUnit(e.id, 'element')}>{t(locale, 'nutrient.confirmUnit.element')}</Button>
                          <Button onClick={() => onConfirmUnit(e.id, 'oxide')}>{t(locale, 'nutrient.confirmUnit.oxide')}</Button>
                        </>
                      )}
                      <Button onClick={() => onVoid(e.id)}>{t(locale, 'nutrient.void')}</Button>
                    </div>
                  )}
              </td>
            </tr>
          ))}
        </tbody>
      </TableCard>
    </>
  )
}

export default function NutrientPanel({ farm, blocks, zones = [], locale, reload }: {
  farm: Farm; blocks: [string, string][]; zones?: [string, string][]; locale: Locale; reload: number
}) {
  const [balances, setBalances] = useState<BlockBalance[]>([])
  const [plans, setPlans] = useState<PlanCoverage[]>([])
  const [entries, setEntries] = useState<NutrientEntry[]>([])
  const [policy, setPolicy] = useState<FertPolicy | null>(null)
  const [action, setAction] = useState<NutrientAction>('entry')
  const [block, setBlock] = useState('')
  const [canEditPolicy, setCanEditPolicy] = useState(false)
  const [saved, setSaved] = useState(0)
  const [err, setErr] = useState('')
  const [reconciling, setReconciling] = useState(false)
  const [reconcileResult, setReconcileResult] = useState<NpkFeedReconcileResult | null>(null)
  const id = farm.id
  const actions = (Object.keys(NUTRIENT) as NutrientAction[]).filter((a) => atLeast(farm.role, NUTRIENT[a].role) && (a !== 'policy' || canEditPolicy))
  const active = actions.includes(action) ? action : actions[0]
  const blockName = (b: string) => blocks.find(([x]) => x === b)?.[1] ?? b
  const zoneName = (z: string) => zones.find(([x]) => x === z)?.[1] ?? z
  const today = farmTodayIso(farm.timezone)

  useEffect(() => { setBalances([]); setPlans([]); setEntries([]); setPolicy(null); setCanEditPolicy(false); setBlock('') }, [id])
  useEffect(() => {
    let current = true
    setErr('')
    const load = <T,>(from: Promise<T>, set: (v: T) => void) =>
      from.then((v) => { if (current) set(v) }).catch((e) => { if (current) setErr(message(e)) })
    load(api.nutrientBalances(id), setBalances)
    load(api.nutrientPlans(id), setPlans)
    load(api.nutrientEntries(id), setEntries)
    load(api.fertPolicy(id), (o) => { setPolicy(o.current); setCanEditPolicy(o.canEdit) })
    return () => { current = false }
  }, [id, reload, saved])

  const run = async (work: Promise<unknown>) => {
    setErr('')
    try {
      await work
      setSaved((n) => n + 1)
    } catch (e) {
      setErr(message(e))
    }
  }

  const submit = async (body: Record<string, unknown>, key: string) => {
    if (active === 'entry') await api.nutrientAddEntry(id, body, key)
    if (active === 'plan') await api.nutrientCreatePlan(id, body)
    if (active === 'policy') await api.fertSetPolicy(id, body)
    setSaved((n) => n + 1)
  }

  const cancel = (plan: string) => {
    if (window.confirm(t(locale, 'nutrient.confirmCancel'))) void run(api.nutrientCancelPlan(id, plan))
  }
  const voidEntry = (entry: string) => {
    if (window.confirm(t(locale, 'nutrient.confirmVoid'))) void run(api.nutrientVoid(id, entry))
  }
  const confirmUnit = (entry: string, unit: 'element' | 'oxide') => {
    void run(api.nutrientConfirmEntryPkUnit(id, entry, unit))
  }
  const reconcile = async () => {
    setErr('')
    setReconcileResult(null)
    setReconciling(true)
    try {
      const res = await api.nutrientReconcileFeeds(id)
      setReconcileResult(res)
      setSaved((n) => n + 1)
    } catch (e) {
      setErr(message(e))
    } finally {
      setReconciling(false)
    }
  }

  const shown = entries.filter((e) => !block || e.blockId === block)
  const canWrite = atLeast(farm.role, 'supervisor')

  return (
    <>
      {err && <Notice tone="error">{err}</Notice>}
      {policy && <PolicyNotice policy={policy} locale={locale} />}

      <h3>{t(locale, 'nutrient.balance')}</h3>
      <p className="muted">{t(locale, 'nutrient.balanceNote')}</p>
      {balances.length === 0 ? <EmptyState>{t(locale, 'nutrient.noBlocks')}</EmptyState>
        : <BalanceTable rows={balances} blockName={blockName} locale={locale} />}

      <h3>{t(locale, 'nutrient.plans')}</h3>
      {plans.length === 0 ? <EmptyState>{t(locale, 'nutrient.noPlans')}</EmptyState>
        : <PlanTable rows={plans} blockName={blockName} locale={locale}
            onCancel={atLeast(farm.role, 'manager') ? cancel : undefined} />}

      {active && (
        <>
          <SegmentedTabs label={t(locale, 'nutrient.balance')} value={active} onChange={(a) => setAction(a)}
            tabs={actions.map((a) => ({ id: a, label: t(locale, `nutrient.action.${a}`) }))} />
          <p className="muted my-3">{t(locale, `nutrient.help.${active}`)}</p>
          <Card className="mb-4">
            <ApiForm
              key={`${id}:${active}:${active === 'policy' ? policy?.id ?? 'default' : ''}`}
              prefix="nutrient.field"
              fields={NUTRIENT[active].fields}
              choices={{ blockId: blocks, zoneId: zones }}
              initial={active === 'policy' && policy ? policyInitial(policy, today) : undefined}
              locale={locale}
              onSubmit={submit}
            />
          </Card>
        </>
      )}

      {entries.length > 0 && (
        <>
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h3>{t(locale, 'nutrient.entries')}</h3>
            {canWrite && (
              <Button disabled={reconciling} onClick={() => void reconcile()}>
                {reconciling ? t(locale, 'nutrient.reconciling') : t(locale, 'nutrient.reconcile')}
              </Button>
            )}
          </div>
          {reconcileResult && (
            <Card className="mb-3">
              <p className="m-0">
                {t(locale, 'nutrient.reconcileSummary')
                  .replace('{stock}', String(reconcileResult.postedStock))
                  .replace('{harvest}', String(reconcileResult.postedHarvest))
                  .replace('{linked}', String(reconcileResult.alreadyLinked))
                  .replace('{skipped}', String(
                    reconcileResult.skippedIncomplete
                    + reconcileResult.skippedMissingCoefficient
                    + reconcileResult.skippedNonMass
                    + reconcileResult.skippedNoBlock,
                  ))}
              </p>
            </Card>
          )}
          <label>{t(locale, 'nutrient.col.block')}
            <select value={block} onChange={(e) => setBlock(e.target.value)}>
              <option value="">{t(locale, 'common.none')}</option>
              {blocks.map(([value, text]) => <option key={value} value={value}>{text}</option>)}
            </select>
          </label>
          <EntryTable rows={shown} blockName={blockName} zoneName={zoneName} locale={locale} canWrite={canWrite}
            onConfirmUnit={confirmUnit} onVoid={voidEntry} />
        </>
      )}
    </>
  )
}
