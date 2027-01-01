import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react'
import { DoorOpen } from 'lucide-react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { downloadCsv, type CsvRow } from '../lib/csv'
import { localeTag } from '../lib/locale'
import { makeIdempotencyKey } from '../lib/wizard'
import type { Farm, GateLog, GateRisk, GateVisitorCategory } from '../types/api'
import { Badge, Button, Card, EmptyState, Notice, SectionHeader, TableCard } from './ui'

export const GATE_CATEGORIES: GateVisitorCategory[] = ['feed_truck', 'buyer', 'contractor', 'vet', 'visitor', 'other']
export const GATE_RISKS: GateRisk[] = ['PMK', 'ASF', 'WSSV', 'GENERAL']
const PAGE = 50
const EXPORT_PAGE = 200
const EXPORT_MAX = 5000

const message = (e: unknown) => (e instanceof Error ? e.message : String(e))

export function fmtGateTime(value: string, locale: Locale, timeZone?: string): string {
  return new Intl.DateTimeFormat(localeTag(locale), { dateStyle: 'medium', timeStyle: 'short', timeZone })
    .format(new Date(value))
}

export interface GateForm {
  visitorCategory: GateVisitorCategory
  visitorName: string
  organizationName: string
  vehiclePlate: string
  gateCode: string
  gateName: string
  wheelDipVerified: boolean
  disinfectionMethod: string
  priorFarmVisited: string
  riskFocus: GateRisk[]
  notes: string
}

export const EMPTY_GATE_FORM: GateForm = {
  visitorCategory: 'visitor', visitorName: '', organizationName: '', vehiclePlate: '', gateCode: '', gateName: '',
  wheelDipVerified: false, disinfectionMethod: '', priorFarmVisited: '', riskFocus: [], notes: '',
}

/** Blank fields are sent as null, so a missing value is stored as missing. */
export function gateCheckInBody(id: string, form: GateForm) {
  const text = (s: string) => s.trim() || null
  return {
    id,
    visitorCategory: form.visitorCategory,
    visitorName: text(form.visitorName),
    organizationName: text(form.organizationName),
    vehiclePlate: text(form.vehiclePlate),
    gateCode: text(form.gateCode),
    gateName: text(form.gateName),
    wheelDipVerified: form.wheelDipVerified,
    disinfectionMethod: text(form.disinfectionMethod),
    priorFarmVisited: text(form.priorFarmVisited),
    riskFocus: form.riskFocus.length > 0 ? form.riskFocus : null,
    notes: text(form.notes),
    sourceClient: 'web' as const,
  }
}

export function gateCsvRows(rows: GateLog[]): CsvRow[] {
  return rows.map((r) => ({
    checkedInAt: r.checkedInAt,
    checkedOutAt: r.checkedOutAt,
    category: r.visitorCategory,
    visitorName: r.visitorName,
    organizationName: r.organizationName,
    vehiclePlate: r.vehiclePlate,
    gateCode: r.gateCode,
    gateName: r.gateName,
    wheelDipVerified: r.wheelDipVerified ? 'yes' : 'no',
    disinfectionMethod: r.disinfectionMethod,
    priorFarmVisited: r.priorFarmVisited,
    riskFocus: r.riskFocus?.join(' ') ?? null,
    notes: r.notes,
    checkOutNotes: r.checkOutNotes,
    source: r.sourceClient,
  }))
}

export function GateLogTable({ rows, locale, timeZone, busy, onCheckOut }: {
  rows: GateLog[]
  locale: Locale
  timeZone?: string
  busy?: boolean
  onCheckOut?: (row: GateLog) => void
}) {
  if (rows.length === 0) return <EmptyState icon={DoorOpen}>{t(locale, 'gate.empty')}</EmptyState>
  return (
    <TableCard>
      <thead>
        <tr>
          <th>{t(locale, 'gate.checkedIn')}</th>
          <th>{t(locale, 'gate.category')}</th>
          <th>{t(locale, 'gate.visitor')}</th>
          <th>{t(locale, 'gate.plate')}</th>
          <th>{t(locale, 'gate.gate')}</th>
          <th>{t(locale, 'gate.wheelDip')}</th>
          <th>{t(locale, 'gate.priorFarm')}</th>
          <th>{t(locale, 'gate.risk')}</th>
          <th>{t(locale, 'gate.checkedOut')}</th>
        </tr>
      </thead>
      <tbody>
        {rows.map((r) => (
          <tr key={r.id}>
            <td>{fmtGateTime(r.checkedInAt, locale, timeZone)}</td>
            <td>{t(locale, `gate.category.${r.visitorCategory}`)}</td>
            <td>
              <strong>{r.visitorName ?? '—'}</strong>
              {r.organizationName && <div className="muted text-xs">{r.organizationName}</div>}
              {r.notes && <div className="muted text-xs">{r.notes}</div>}
            </td>
            <td>{r.vehiclePlate ?? '—'}</td>
            <td>{[r.gateCode, r.gateName].filter(Boolean).join(' · ') || '—'}</td>
            <td>
              <Badge tone={r.wheelDipVerified ? 'good' : 'warn'}>
                {t(locale, r.wheelDipVerified ? 'gate.verified' : 'gate.notVerified')}
              </Badge>
              {r.disinfectionMethod && <div className="muted text-xs">{r.disinfectionMethod}</div>}
            </td>
            <td>{r.priorFarmVisited ?? '—'}</td>
            <td>{r.riskFocus?.map((risk) => t(locale, `gate.risk.${risk}`)).join(', ') ?? '—'}</td>
            <td>
              {r.checkedOutAt
                ? fmtGateTime(r.checkedOutAt, locale, timeZone)
                : onCheckOut
                  ? <Button disabled={busy} onClick={() => onCheckOut(r)}>{t(locale, 'gate.checkOut')}</Button>
                  : '—'}
            </td>
          </tr>
        ))}
      </tbody>
    </TableCard>
  )
}

export default function GateLogPanel({ farm, locale }: { farm: Farm; locale: Locale }) {
  const [form, setForm] = useState<GateForm>(EMPTY_GATE_FORM)
  const [category, setCategory] = useState('')
  const [plate, setPlate] = useState('')
  const [from, setFrom] = useState('')
  const [to, setTo] = useState('')
  const [offset, setOffset] = useState(0)
  const [rows, setRows] = useState<GateLog[]>([])
  const [total, setTotal] = useState(0)
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState('')
  // kept until the save succeeds, so a retry after a lost reply is the same record
  const entryId = useRef<string>(crypto.randomUUID())
  const latest = useRef(0)

  const filters = { category, vehiclePlate: plate.trim(), from, to }

  const load = useCallback(async () => {
    const turn = ++latest.current
    const page = await api.gateLogs(farm.id, { category, vehiclePlate: plate.trim(), from, to, limit: PAGE, offset })
    if (turn !== latest.current) return
    setRows(page.items)
    setTotal(page.totalCount)
  }, [farm.id, category, plate, from, to, offset])

  useEffect(() => {
    setErr('')
    load().catch((e) => setErr(message(e)))
  }, [load])

  const run = async (action: () => Promise<void>) => {
    setBusy(true); setErr('')
    try {
      await action()
    } catch (ex) {
      setErr(message(ex))
    } finally {
      setBusy(false)
    }
  }

  const submit = (e: FormEvent) => {
    e.preventDefault()
    if (!form.visitorName.trim() && !form.vehiclePlate.trim()) {
      setErr(t(locale, 'gate.needNameOrPlate'))
      return
    }
    void run(async () => {
      await api.gateCheckIn(farm.id, gateCheckInBody(entryId.current, form), makeIdempotencyKey())
      entryId.current = crypto.randomUUID()
      // the gate stays the same from one visitor to the next
      setForm({ ...EMPTY_GATE_FORM, gateCode: form.gateCode, gateName: form.gateName })
      await load()
    })
  }

  const checkOut = (row: GateLog) => void run(async () => {
    await api.gateCheckOut(farm.id, row.id, { sourceClient: 'web' }, makeIdempotencyKey())
    await load()
  })

  const exportCsv = () => void run(async () => {
    const all: GateLog[] = []
    for (let at = 0; at < EXPORT_MAX; at += EXPORT_PAGE) {
      const page = await api.gateLogs(farm.id, { ...filters, limit: EXPORT_PAGE, offset: at })
      all.push(...page.items)
      if (!page.hasMore) break
    }
    downloadCsv(`gate-log-${farm.id}.csv`, gateCsvRows(all))
  })

  const set = <K extends keyof GateForm>(key: K, value: GateForm[K]) => setForm((f) => ({ ...f, [key]: value }))
  const filter = (apply: () => void) => { setOffset(0); apply() }
  const textField = (key: 'visitorName' | 'organizationName' | 'vehiclePlate' | 'gateCode' | 'gateName'
    | 'disinfectionMethod' | 'priorFarmVisited' | 'notes', label: string, maxLength: number) => (
    <label>{t(locale, label)}
      <input maxLength={maxLength} value={form[key]} onChange={(e) => set(key, e.target.value)} />
    </label>
  )

  return (
    <div className="space-y-4">
      <Notice tone="warn">{t(locale, 'gate.advisory')}</Notice>
      <Card>
        <SectionHeader title={t(locale, 'gate.newCheckIn')} />
        <form className="form-grid" onSubmit={submit}>
          <label>{t(locale, 'gate.category')}
            <select value={form.visitorCategory} onChange={(e) => set('visitorCategory', e.target.value as GateVisitorCategory)}>
              {GATE_CATEGORIES.map((c) => <option key={c} value={c}>{t(locale, `gate.category.${c}`)}</option>)}
            </select>
          </label>
          {textField('visitorName', 'gate.visitor', 120)}
          {textField('organizationName', 'gate.organization', 160)}
          {textField('vehiclePlate', 'gate.plate', 20)}
          {textField('gateCode', 'gate.gateCode', 60)}
          {textField('gateName', 'gate.gateName', 120)}
          {textField('priorFarmVisited', 'gate.priorFarm', 160)}
          {textField('disinfectionMethod', 'gate.disinfection', 120)}
          {textField('notes', 'gate.notes', 1000)}
          <label className="flex items-center gap-2">
            <input type="checkbox" checked={form.wheelDipVerified} onChange={(e) => set('wheelDipVerified', e.target.checked)} />
            {t(locale, 'gate.wheelDipVerified')}
          </label>
          <fieldset className="flex flex-wrap items-center gap-3">
            <legend>{t(locale, 'gate.risk')}</legend>
            {GATE_RISKS.map((risk) => (
              <label key={risk} className="flex items-center gap-1">
                <input
                  type="checkbox"
                  checked={form.riskFocus.includes(risk)}
                  onChange={(e) => set('riskFocus', e.target.checked
                    ? [...form.riskFocus, risk]
                    : form.riskFocus.filter((r) => r !== risk))}
                />
                {t(locale, `gate.risk.${risk}`)}
              </label>
            ))}
          </fieldset>
          <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'gate.checkIn')}</Button>
        </form>
      </Card>
      <div className="filter-row">
        <label>{t(locale, 'gate.category')}
          <select value={category} onChange={(e) => filter(() => setCategory(e.target.value))}>
            <option value="">{t(locale, 'gate.allCategories')}</option>
            {GATE_CATEGORIES.map((c) => <option key={c} value={c}>{t(locale, `gate.category.${c}`)}</option>)}
          </select>
        </label>
        <label>{t(locale, 'gate.plate')}
          <input maxLength={20} value={plate} onChange={(e) => filter(() => setPlate(e.target.value))} />
        </label>
        <label>{t(locale, 'alerts.fromDate')}<input type="date" value={from} onChange={(e) => filter(() => setFrom(e.target.value))} /></label>
        <label>{t(locale, 'alerts.toDate')}<input type="date" value={to} onChange={(e) => filter(() => setTo(e.target.value))} /></label>
        <Button disabled={busy || total === 0} onClick={exportCsv}>{t(locale, 'gate.exportCsv')}</Button>
      </div>
      {err && <Notice tone="error">{err}</Notice>}
      <GateLogTable rows={rows} locale={locale} timeZone={farm.timezone} busy={busy} onCheckOut={checkOut} />
      {total > PAGE && (
        <div className="flex items-center gap-2">
          <Button disabled={offset === 0} onClick={() => setOffset(Math.max(0, offset - PAGE))}>{t(locale, 'ui.previous')}</Button>
          <span className="muted text-xs">{offset + 1}–{Math.min(offset + PAGE, total)} / {total}</span>
          <Button disabled={offset + PAGE >= total} onClick={() => setOffset(offset + PAGE)}>{t(locale, 'ui.next')}</Button>
        </div>
      )}
    </div>
  )
}
