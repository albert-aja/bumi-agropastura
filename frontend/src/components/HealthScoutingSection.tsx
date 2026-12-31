import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { downloadCsv } from '../lib/csv'
import { fmtDate, fmtNum } from '../lib/locale'
import { atLeast } from '../lib/roles'
import { makeIdempotencyKey } from '../lib/wizard'
import type { AuditEvidencePack, Farm, PestScoutingRecord, ZoneSummary } from '../types/api'
import { AlertTriangle, Bug, ClipboardCheck, ShieldAlert, Stethoscope } from 'lucide-react'
import { Badge, Button, Card, EmptyState, KpiCard, Notice, SectionHeader, TableCard, useConfirm } from './ui'
import { farmTodayIso } from '../lib/farmDate'

const CATEGORIES = ['pest', 'disease', 'weed', 'nutrient_sign', 'other'] as const
const SEVERITIES = ['low', 'medium', 'high', 'critical'] as const
const message = (e: unknown) => (e instanceof Error ? e.message : String(e))
const uid = () => crypto.randomUUID()
const defaultRange = (timeZone?: string) => {
  const to = farmTodayIso(timeZone)
  return { from: `${to.slice(0, 7)}-01`, to }
}

export function ScoutingAuditView({
  locale,
  records,
  pack,
  canVoid,
  onVoid,
  onExportPack,
}: {
  locale: Locale
  records: PestScoutingRecord[]
  pack: AuditEvidencePack | null
  canVoid: boolean
  onVoid?: (rec: PestScoutingRecord) => void
  onExportPack?: () => void
}) {
  return (
    <div className="space-y-4">
      <Notice tone="warn">{t(locale, 'health.advisoryDisclaimer')}</Notice>

      {records.length === 0 ? <EmptyState icon={Bug}>{t(locale, 'health.scoutingEmpty')}</EmptyState> : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'health.date')}</th>
              <th>{t(locale, 'crop.zone')}</th>
              <th>{t(locale, 'health.category')}</th>
              <th>{t(locale, 'health.agentName')}</th>
              <th>{t(locale, 'health.severity')}</th>
              <th>{t(locale, 'health.affectedPct')}</th>
              <th>{t(locale, 'health.advisoryAction')}</th>
              {canVoid && <th />}
            </tr>
          </thead>
          <tbody>
            {records.map((r) => (
              <tr key={r.id}>
                <td>{fmtDate(r.scoutedDate, locale)}</td>
                <td>{r.zoneCode ?? r.blockCode ?? '—'}</td>
                <td>{t(locale, `health.cat.${r.category}`)}</td>
                <td><strong>{r.agentName}</strong>{r.observedSigns && <div className="muted text-xs">{r.observedSigns}</div>}</td>
                <td><Badge tone={r.severity === 'critical' || r.severity === 'high' ? 'warn' : 'ok'}>{t(locale, `health.sev.${r.severity}`)}</Badge></td>
                <td>{r.affectedPct === null ? '—' : `${fmtNum(r.affectedPct, locale)}%`}</td>
                <td>{r.advisoryAction ?? '—'}</td>
                {canVoid && (
                  <td>
                    {onVoid && <Button onClick={() => onVoid(r)}>{t(locale, 'health.void')}</Button>}
                  </td>
                )}
              </tr>
            ))}
          </tbody>
        </TableCard>
      )}

      {pack && (
        <Card className="space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <SectionHeader title={t(locale, 'health.auditTitle')} />
            {onExportPack && <Button onClick={onExportPack}>{t(locale, 'health.exportAuditCsv')}</Button>}
          </div>
          {pack.vetCostIncomplete && (
            <Notice tone="warn">{t(locale, 'health.vetIncompleteWarn', { count: pack.unpricedVetVisitCount })}</Notice>
          )}
          <div className="kpi-grid">
            <KpiCard icon={Bug} label={t(locale, 'health.auditScouting')} value={pack.scoutingCount} />
            <KpiCard icon={ClipboardCheck} label={t(locale, 'health.auditTreatments')} value={pack.cropTreatmentCount + pack.livestockTreatmentCount} />
            <KpiCard icon={AlertTriangle} tone={pack.phiConflictCount > 0 ? 'warn' : 'ok'} label={t(locale, 'health.auditConflicts')} value={pack.phiConflictCount} />
            <KpiCard icon={Stethoscope} label={t(locale, 'health.auditVetVisits')} value={pack.vetVisitCount} />
            <KpiCard icon={ShieldAlert} tone={pack.quarantineCount > 0 ? 'warn' : 'ok'} label={t(locale, 'health.auditQuarantine')} value={pack.quarantineCount} />
          </div>
          {pack.treatments.length > 0 && (
            <TableCard>
              <thead>
                <tr>
                  <th>{t(locale, 'health.date')}</th>
                  <th>{t(locale, 'health.domain')}</th>
                  <th>{t(locale, 'health.target')}</th>
                  <th>{t(locale, 'health.product')}</th>
                  <th>{t(locale, 'health.stockLot')}</th>
                  <th>{t(locale, 'health.safeAfter')}</th>
                </tr>
              </thead>
              <tbody>
                {pack.treatments.map((tr) => (
                  <tr key={tr.id}>
                    <td>{fmtDate(tr.appliedDate, locale)}</td>
                    <td>{tr.domain}</td>
                    <td>{tr.targetCode}</td>
                    <td>{tr.productName}</td>
                    <td>{tr.invLotCode ?? '—'}</td>
                    <td>{tr.safeAfterDate ? fmtDate(tr.safeAfterDate, locale) : '—'}</td>
                  </tr>
                ))}
              </tbody>
            </TableCard>
          )}
        </Card>
      )}
    </div>
  )
}

export default function HealthScoutingSection({
  farm,
  zones,
  locale,
}: {
  farm: Farm
  zones: ZoneSummary[]
  locale: Locale
}) {
  const init = defaultRange(farm.timezone)
  const [from, setFrom] = useState(init.from)
  const [to, setTo] = useState(init.to)
  const [records, setRecords] = useState<PestScoutingRecord[]>([])
  const [pack, setPack] = useState<AuditEvidencePack | null>(null)
  const [zoneId, setZoneId] = useState(zones[0]?.id ?? '')
  const [category, setCategory] = useState<string>('pest')
  const [agentName, setAgentName] = useState('')
  const [severity, setSeverity] = useState<string>('low')
  const [affectedPct, setAffectedPct] = useState('')
  const [sampleCount, setSampleCount] = useState('')
  const [observedSigns, setObservedSigns] = useState('')
  const [advisoryAction, setAdvisoryAction] = useState('')
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState('')

  const canVoid = atLeast(farm.role, 'supervisor')
  const canAudit = atLeast(farm.role, 'manager')

  const load = useCallback(async () => {
    const list = await api.pestScouting(farm.id, { from, to })
    setRecords(list)
    if (canAudit && from && to) {
      setPack(await api.healthAuditPack(farm.id, from, to))
    } else {
      setPack(null)
    }
  }, [farm.id, from, to, canAudit])

  useEffect(() => {
    setErr('')
    load().catch((e) => setErr(message(e)))
  }, [load])

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    if (!zoneId || !agentName.trim()) return
    setBusy(true); setErr('')
    try {
      await api.recordPestScouting(farm.id, {
        id: uid(),
        zoneId,
        scoutedAt: new Date().toISOString(),
        category,
        agentName: agentName.trim(),
        severity,
        affectedPct: affectedPct.trim() ? Number(affectedPct) : null,
        sampleCount: sampleCount.trim() ? Number(sampleCount) : null,
        observedSigns: observedSigns.trim() || null,
        advisoryAction: advisoryAction.trim() || null,
      }, makeIdempotencyKey())
      setAgentName(''); setAffectedPct(''); setSampleCount(''); setObservedSigns(''); setAdvisoryAction('')
      await load()
    } catch (ex) {
      setErr(message(ex))
    } finally {
      setBusy(false)
    }
  }

  const [ask, confirmDialog] = useConfirm(locale)
  const voidRecord = async (rec: PestScoutingRecord) => {
    if (!(await ask(t(locale, 'health.confirmVoid')))) return
    setBusy(true); setErr('')
    try {
      await api.recordPestScouting(farm.id, {
        id: uid(),
        blockId: rec.blockId,
        zoneId: rec.zoneId,
        scoutedAt: rec.scoutedAt,
        category: rec.category,
        agentName: rec.agentName,
        severity: rec.severity,
        correctsId: rec.id,
        voided: true,
      }, makeIdempotencyKey())
      await load()
    } catch (ex) {
      setErr(message(ex))
    } finally {
      setBusy(false)
    }
  }

  const exportPack = () => {
    if (!pack) return
    downloadCsv(`audit-evidence-${from}-${to}.csv`, pack.treatments.map((tr) => ({
      date: tr.appliedDate,
      domain: tr.domain,
      target: tr.targetCode,
      product: tr.productName,
      stockLot: tr.invLotCode,
      quantityUsed: tr.quantityUsed,
      unit: tr.uomCode,
      intervalDays: tr.intervalDays,
      safeAfterDate: tr.safeAfterDate,
      notes: tr.notes,
    })))
  }

  return (
    <div className="space-y-4">
      <Card>
        <SectionHeader title={t(locale, 'health.newScouting')} />
        <form className="form-grid" onSubmit={(e) => void submit(e)}>
          <label>{t(locale, 'crop.zone')}
            <select required value={zoneId} onChange={(e) => setZoneId(e.target.value)}>
              {zones.map((z) => <option key={z.id} value={z.id}>{z.code} · {z.name}</option>)}
            </select>
          </label>
          <label>{t(locale, 'health.category')}
            <select value={category} onChange={(e) => setCategory(e.target.value)}>
              {CATEGORIES.map((c) => <option key={c} value={c}>{t(locale, `health.cat.${c}`)}</option>)}
            </select>
          </label>
          <label>{t(locale, 'health.agentName')}
            <input required maxLength={160} value={agentName} onChange={(e) => setAgentName(e.target.value)} />
          </label>
          <label>{t(locale, 'health.severity')}
            <select value={severity} onChange={(e) => setSeverity(e.target.value)}>
              {SEVERITIES.map((s) => <option key={s} value={s}>{t(locale, `health.sev.${s}`)}</option>)}
            </select>
          </label>
          <label>{t(locale, 'health.affectedPct')}
            <input type="number" min="0" max="100" step="any" value={affectedPct} onChange={(e) => setAffectedPct(e.target.value)} />
          </label>
          <label>{t(locale, 'health.sampleCount')}
            <input type="number" min="0" step="1" value={sampleCount} onChange={(e) => setSampleCount(e.target.value)} />
          </label>
          <label>{t(locale, 'health.observedSigns')}
            <input maxLength={2000} value={observedSigns} onChange={(e) => setObservedSigns(e.target.value)} />
          </label>
          <label>{t(locale, 'health.advisoryAction')}
            <input maxLength={1000} value={advisoryAction} onChange={(e) => setAdvisoryAction(e.target.value)} />
          </label>
          <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'ui.save')}</Button>
        </form>
      </Card>

      <div className="filter-row">
        <label>{t(locale, 'alerts.fromDate')}<input type="date" value={from} onChange={(e) => setFrom(e.target.value)} /></label>
        <label>{t(locale, 'alerts.toDate')}<input type="date" value={to} onChange={(e) => setTo(e.target.value)} /></label>
      </div>

      {err && <Notice tone="error">{err}</Notice>}
      <ScoutingAuditView locale={locale} records={records} pack={pack} canVoid={canVoid} onVoid={voidRecord} onExportPack={exportPack} />
      {confirmDialog}
    </div>
  )
}
