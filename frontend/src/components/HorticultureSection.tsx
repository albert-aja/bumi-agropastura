import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { downloadCsv } from '../lib/csv'
import { fmtDate, fmtNum } from '../lib/locale'
import { atLeast } from '../lib/roles'
import { makeIdempotencyKey } from '../lib/wizard'
import type { Farm, GrowingMedium, HortCycle, HortSummary, NutrientReading, ZoneSummary } from '../types/api'
import { AlertTriangle, Droplets, FlaskConical, Leaf, Sprout } from 'lucide-react'
import { Badge, Button, Card, EmptyState, KpiCard, Notice, SectionHeader, SegmentedTabs, TableCard, useConfirm } from './ui'
import { farmTodayIso } from '../lib/farmDate'

export type HortTab = 'cycles' | 'readings' | 'media'
const SYSTEM_KINDS = ['open_bed', 'raised_bed', 'greenhouse_soil', 'nft', 'dwc', 'drip_substrate', 'aeroponic', 'other'] as const
const MEDIUM_KINDS = ['nft_solution', 'dwc_solution', 'aeroponic_mist', 'coco_coir', 'rockwool', 'perlite_mix', 'peat_mix', 'sand_gravel', 'other'] as const
const RESERVOIR_ACTIONS = ['reading', 'top_up', 'nutrient_dose', 'ph_adjust', 'full_change'] as const

const message = (e: unknown) => (e instanceof Error ? e.message : String(e))

/** Pure presentational view exported for SSR tests. */
export function HorticultureView({
  locale,
  subTab,
  summary,
  cycles,
  readings,
  media,
  onVoidReading,
  onCompleteCycle,
  onExport,
}: {
  locale: Locale
  subTab: HortTab
  summary: HortSummary
  cycles: HortCycle[]
  readings: NutrientReading[]
  media: GrowingMedium[]
  onVoidReading?: (reading: NutrientReading) => void
  onCompleteCycle?: (cycle: HortCycle) => void
  onExport?: () => void
}) {
  return (
    <div className="space-y-4">
      <div className="kpi-grid">
        <KpiCard icon={Sprout} label={t(locale, 'hort.kpiActiveCycles')} value={summary.activeCycles} />
        <KpiCard icon={Leaf} label={t(locale, 'hort.kpiActivePlants')} value={fmtNum(summary.activePlants, locale, 0)} />
        <KpiCard icon={Droplets} label={t(locale, 'hort.kpiReadings30d')} value={summary.readingsLast30d} />
        <KpiCard
          icon={AlertTriangle}
          tone={summary.outOfRangeLast30d > 0 ? 'warn' : 'ok'}
          label={t(locale, 'hort.kpiOutOfRange')}
          value={summary.outOfRangeLast30d}
        />
      </div>

      <Notice tone="warn">{t(locale, 'hort.advisoryNote')}</Notice>

      {onExport && (
        <div className="flex justify-end">
          <Button onClick={onExport}>{t(locale, 'hort.exportCsv')}</Button>
        </div>
      )}

      {subTab === 'cycles' && (cycles.length === 0 ? (
        <EmptyState icon={Sprout}>{t(locale, 'hort.cyclesEmpty')}</EmptyState>
      ) : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'hort.cycleCode')}</th>
              <th>{t(locale, 'hort.cropName')}</th>
              <th>{t(locale, 'hort.zone')}</th>
              <th>{t(locale, 'hort.system')}</th>
              <th>{t(locale, 'hort.sownOn')}</th>
              <th>{t(locale, 'hort.targetRange')}</th>
              <th>{t(locale, 'hort.latestReading')}</th>
              <th>{t(locale, 'hort.status')}</th>
              {onCompleteCycle && <th>{t(locale, 'hort.actions')}</th>}
            </tr>
          </thead>
          <tbody>
            {cycles.map((c) => (
              <tr key={c.id}>
                <td><strong>{c.cycleCode}</strong>{c.cycleDays != null && <div className="muted text-xs">{c.cycleDays}d</div>}</td>
                <td>{c.cropName}{c.variety && <div className="muted text-xs">{c.variety}</div>}</td>
                <td>{c.zoneCode}</td>
                <td>
                  {t(locale, `hort.system.${c.systemKind}`)}
                  {(c.mediumName || c.mediumLabel) && <div className="muted text-xs">{c.mediumName ?? c.mediumLabel}</div>}
                </td>
                <td>{fmtDate(c.sownOn, locale)}</td>
                <td>
                  EC {c.targetEcMin ?? '—'}–{c.targetEcMax ?? '—'}
                  <div className="muted text-xs">pH {c.targetPhMin ?? '—'}–{c.targetPhMax ?? '—'}</div>
                </td>
                <td>
                  {c.latestEcMsCm == null && c.latestPh == null ? '—' : (
                    <span>
                      EC {c.latestEcMsCm ?? '—'} / pH {c.latestPh ?? '—'}{' '}
                      {c.outOfRange && <Badge tone="warn">{t(locale, 'hort.outOfRange')}</Badge>}
                    </span>
                  )}
                </td>
                <td>
                  <Badge tone={c.status === 'completed' ? 'ok' : c.status === 'cancelled' ? 'muted' : 'info'}>
                    {t(locale, `hort.status.${c.status}`)}
                  </Badge>
                  {c.yieldKg != null && <div className="muted text-xs">{fmtNum(c.yieldKg, locale)} kg</div>}
                </td>
                {onCompleteCycle && (
                  <td>
                    {(c.status === 'active' || c.status === 'harvesting') && (
                      <Button onClick={() => onCompleteCycle(c)}>{t(locale, 'hort.markCompleted')}</Button>
                    )}
                  </td>
                )}
              </tr>
            ))}
          </tbody>
        </TableCard>
      ))}

      {subTab === 'readings' && (readings.length === 0 ? (
        <EmptyState icon={Droplets}>{t(locale, 'hort.readingsEmpty')}</EmptyState>
      ) : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'ui.date')}</th>
              <th>{t(locale, 'hort.zone')}</th>
              <th>{t(locale, 'hort.cycleCode')}</th>
              <th>{t(locale, 'hort.action')}</th>
              <th>{t(locale, 'crop.ec')}</th>
              <th>{t(locale, 'crop.ph')}</th>
              <th>{t(locale, 'hort.temp')}</th>
              <th>{t(locale, 'hort.volume')}</th>
              {onVoidReading && <th>{t(locale, 'hort.actions')}</th>}
            </tr>
          </thead>
          <tbody>
            {readings.map((r) => (
              <tr key={r.id}>
                <td>{new Date(r.observedAt).toLocaleString(locale === 'id' ? 'id-ID' : 'en-GB')}</td>
                <td>{r.zoneCode}</td>
                <td>{r.cycleCode ?? '—'}</td>
                <td>{t(locale, `hort.action.${r.reservoirAction}`)}</td>
                <td>
                  {r.ecMsCm == null ? '—' : fmtNum(r.ecMsCm, locale)}{' '}
                  {r.ecOutOfRange && <Badge tone="warn">{t(locale, 'hort.outOfRange')}</Badge>}
                </td>
                <td>
                  {r.ph == null ? '—' : fmtNum(r.ph, locale)}{' '}
                  {r.phOutOfRange && <Badge tone="warn">{t(locale, 'hort.outOfRange')}</Badge>}
                </td>
                <td>{r.waterTempC == null ? '—' : `${fmtNum(r.waterTempC, locale)} °C`}</td>
                <td>{r.solutionVolumeL == null ? '—' : `${fmtNum(r.solutionVolumeL, locale)} L`}</td>
                {onVoidReading && (
                  <td>
                    <Button onClick={() => onVoidReading(r)}>{t(locale, 'hort.void')}</Button>
                  </td>
                )}
              </tr>
            ))}
          </tbody>
        </TableCard>
      ))}

      {subTab === 'media' && (media.length === 0 ? (
        <EmptyState icon={FlaskConical}>{t(locale, 'hort.mediaEmpty')}</EmptyState>
      ) : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'hort.mediumCode')}</th>
              <th>{t(locale, 'hort.mediumName')}</th>
              <th>{t(locale, 'hort.mediumKind')}</th>
              <th>{t(locale, 'hort.targetEc')}</th>
              <th>{t(locale, 'hort.targetPh')}</th>
              <th>{t(locale, 'hort.scope')}</th>
            </tr>
          </thead>
          <tbody>
            {media.map((m) => (
              <tr key={m.versionId}>
                <td><strong>{m.code}</strong></td>
                <td>{m.name}</td>
                <td>{t(locale, `hort.mediumKind.${m.mediumKind}`)}</td>
                <td>{m.targetEcMin ?? '—'}–{m.targetEcMax ?? '—'}</td>
                <td>{m.targetPhMin ?? '—'}–{m.targetPhMax ?? '—'}</td>
                <td><Badge tone={m.organizationId ? 'info' : 'muted'}>{t(locale, m.organizationId ? 'hort.scopeOrg' : 'hort.scopeGlobal')}</Badge></td>
              </tr>
            ))}
          </tbody>
        </TableCard>
      ))}
    </div>
  )
}

export default function HorticultureSection({ farm, zones, locale }: {
  farm: Farm
  zones: ZoneSummary[]
  locale: Locale
}) {
  const [subTab, setSubTab] = useState<HortTab>('cycles')
  const [media, setMedia] = useState<GrowingMedium[]>([])
  const [cycles, setCycles] = useState<HortCycle[]>([])
  const [readings, setReadings] = useState<NutrientReading[]>([])
  const [summary, setSummary] = useState<HortSummary>({
    activeCycles: 0, completedCycles: 0, activePlants: 0, readingsLast30d: 0, outOfRangeLast30d: 0, totalYieldKg: 0,
  })
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const [cycleForm, setCycleForm] = useState({
    zoneId: zones[0]?.id ?? '', cycleCode: '', cropName: '', variety: '', systemKind: 'nft',
    growingMediumVersionId: '', sownOn: farmTodayIso(farm.timezone), expectedHarvestOn: '', plantCount: '',
  })
  const [readingForm, setReadingForm] = useState({
    zoneId: zones[0]?.id ?? '', cycleId: '', ecMsCm: '', ph: '', waterTempC: '', doMgL: '',
    reservoirAction: 'reading', solutionVolumeL: '', note: '',
  })
  const [mediumForm, setMediumForm] = useState({
    code: '', name: '', mediumKind: 'nft_solution', targetEcMin: '', targetEcMax: '', targetPhMin: '', targetPhMax: '',
  })

  const canManageCycles = atLeast(farm.role, 'supervisor')
  const canManageMedia = atLeast(farm.role, 'manager')

  const load = useCallback(async () => {
    setError('')
    try {
      const [m, c, r, s] = await Promise.all([
        api.hortMedia(farm.id),
        api.hortCycles(farm.id),
        api.hortReadings(farm.id),
        api.hortSummary(farm.id),
      ])
      setMedia(m); setCycles(c); setReadings(r); setSummary(s)
    } catch (e) {
      setError(message(e))
    }
  }, [farm.id])

  useEffect(() => { void load() }, [load])

  const submitCycle = async (e: FormEvent) => {
    e.preventDefault()
    setBusy(true); setError('')
    try {
      await api.createHortCycle(farm.id, {
        zoneId: cycleForm.zoneId || zones[0]?.id,
        cycleCode: cycleForm.cycleCode.trim(),
        cropName: cycleForm.cropName.trim(),
        variety: cycleForm.variety.trim() || null,
        systemKind: cycleForm.systemKind,
        growingMediumVersionId: cycleForm.growingMediumVersionId || null,
        sownOn: cycleForm.sownOn,
        expectedHarvestOn: cycleForm.expectedHarvestOn || null,
        plantCount: cycleForm.plantCount ? Number(cycleForm.plantCount) : null,
      }, makeIdempotencyKey())
      setCycleForm((cur) => ({ ...cur, cycleCode: '', cropName: '', variety: '', plantCount: '', expectedHarvestOn: '' }))
      await load()
    } catch (e2) { setError(message(e2)) } finally { setBusy(false) }
  }

  const completeCycle = async (cycle: HortCycle) => {
    const raw = window.prompt(t(locale, 'hort.yieldPrompt'), cycle.yieldKg == null ? '' : String(cycle.yieldKg))
    if (raw === null) return
    const yieldKg = raw.trim() === '' ? null : Number(raw)
    if (yieldKg !== null && (!Number.isFinite(yieldKg) || yieldKg < 0)) return
    setBusy(true); setError('')
    try {
      await api.updateHortCycle(farm.id, cycle.id, { status: 'completed', harvestedOn: farmTodayIso(farm.timezone), yieldKg })
      await load()
    } catch (e) { setError(message(e)) } finally { setBusy(false) }
  }

  const submitReading = async (e: FormEvent) => {
    e.preventDefault()
    setBusy(true); setError('')
    try {
      await api.createHortReading(farm.id, {
        zoneId: readingForm.zoneId || zones[0]?.id,
        cycleId: readingForm.cycleId || null,
        observedAt: new Date().toISOString(),
        ecMsCm: readingForm.ecMsCm ? Number(readingForm.ecMsCm) : null,
        ph: readingForm.ph ? Number(readingForm.ph) : null,
        waterTempC: readingForm.waterTempC ? Number(readingForm.waterTempC) : null,
        doMgL: readingForm.doMgL ? Number(readingForm.doMgL) : null,
        reservoirAction: readingForm.reservoirAction,
        solutionVolumeL: readingForm.solutionVolumeL ? Number(readingForm.solutionVolumeL) : null,
        note: readingForm.note.trim() || null,
      }, makeIdempotencyKey())
      setReadingForm((cur) => ({ ...cur, ecMsCm: '', ph: '', waterTempC: '', doMgL: '', solutionVolumeL: '', note: '' }))
      await load()
    } catch (e2) { setError(message(e2)) } finally { setBusy(false) }
  }

  const [ask, confirmDialog] = useConfirm(locale)
  const voidReading = async (r: NutrientReading) => {
    if (!(await ask(t(locale, 'hort.confirmVoid')))) return
    setBusy(true); setError('')
    try {
      await api.createHortReading(farm.id, {
        zoneId: r.zoneId,
        cycleId: r.cycleId,
        observedAt: r.observedAt,
        correctsId: r.id,
        voided: true,
        reservoirAction: r.reservoirAction,
      }, makeIdempotencyKey())
      await load()
    } catch (e) { setError(message(e)) } finally { setBusy(false) }
  }

  const submitMedium = async (e: FormEvent) => {
    e.preventDefault()
    setBusy(true); setError('')
    try {
      await api.createHortMedium(farm.id, {
        code: mediumForm.code.trim(),
        name: mediumForm.name.trim(),
        mediumKind: mediumForm.mediumKind,
        targetEcMin: mediumForm.targetEcMin ? Number(mediumForm.targetEcMin) : null,
        targetEcMax: mediumForm.targetEcMax ? Number(mediumForm.targetEcMax) : null,
        targetPhMin: mediumForm.targetPhMin ? Number(mediumForm.targetPhMin) : null,
        targetPhMax: mediumForm.targetPhMax ? Number(mediumForm.targetPhMax) : null,
      }, makeIdempotencyKey())
      setMediumForm({ code: '', name: '', mediumKind: 'nft_solution', targetEcMin: '', targetEcMax: '', targetPhMin: '', targetPhMax: '' })
      await load()
    } catch (e2) { setError(message(e2)) } finally { setBusy(false) }
  }

  const exportCsv = () => {
    if (subTab === 'cycles') {
      downloadCsv(`hort-cycles-${farm.code}.csv`, cycles.map((c) => ({
        cycleCode: c.cycleCode,
        cropName: c.cropName,
        zone: c.zoneCode,
        systemKind: c.systemKind,
        medium: c.mediumName ?? c.mediumLabel ?? null,
        sownOn: c.sownOn,
        status: c.status,
        plantCount: c.plantCount,
        yieldKg: c.yieldKg,
        outOfRange: c.outOfRange ? 'yes' : 'no',
      })))
    } else if (subTab === 'readings') {
      downloadCsv(`hort-readings-${farm.code}.csv`, readings.map((r) => ({
        observedAt: r.observedAt,
        zone: r.zoneCode,
        cycleCode: r.cycleCode,
        reservoirAction: r.reservoirAction,
        ecMsCm: r.ecMsCm,
        ph: r.ph,
        waterTempC: r.waterTempC,
        doMgL: r.doMgL,
        solutionVolumeL: r.solutionVolumeL,
        ecOutOfRange: r.ecOutOfRange ? 'yes' : 'no',
        phOutOfRange: r.phOutOfRange ? 'yes' : 'no',
      })))
    } else {
      downloadCsv(`growing-media-${farm.code}.csv`, media.map((m) => ({
        code: m.code,
        name: m.name,
        mediumKind: m.mediumKind,
        targetEcMin: m.targetEcMin,
        targetEcMax: m.targetEcMax,
        targetPhMin: m.targetPhMin,
        targetPhMax: m.targetPhMax,
        scope: m.organizationId ? 'org' : 'global',
      })))
    }
  }

  return (
    <div className="space-y-4">
      {error && <Notice tone="error">{error}</Notice>}
      <SegmentedTabs<HortTab> label={t(locale, 'hort.heading')} value={subTab} onChange={setSubTab} tabs={[
        { id: 'cycles', label: t(locale, 'hort.tabCycles') },
        { id: 'readings', label: t(locale, 'hort.tabReadings') },
        { id: 'media', label: t(locale, 'hort.tabMedia') },
      ]} />

      <HorticultureView
        locale={locale}
        subTab={subTab}
        summary={summary}
        cycles={cycles}
        readings={readings}
        media={media}
        onVoidReading={(r) => void voidReading(r)}
        onCompleteCycle={canManageCycles ? (c) => void completeCycle(c) : undefined}
        onExport={exportCsv}
      />
      {confirmDialog}

      {subTab === 'cycles' && canManageCycles && (
        <Card>
          <SectionHeader title={t(locale, 'hort.addCycle')} />
          <form className="form-grid" onSubmit={(e) => void submitCycle(e)}>
            <label>{t(locale, 'hort.zone')}<select required value={cycleForm.zoneId} onChange={(e) => setCycleForm((v) => ({ ...v, zoneId: e.target.value }))}>
              {zones.map((z) => <option key={z.id} value={z.id}>{z.code} · {z.name}</option>)}
            </select></label>
            <label>{t(locale, 'hort.cycleCode')}<input required maxLength={40} value={cycleForm.cycleCode} onChange={(e) => setCycleForm((v) => ({ ...v, cycleCode: e.target.value }))} /></label>
            <label>{t(locale, 'hort.cropName')}<input required maxLength={120} value={cycleForm.cropName} onChange={(e) => setCycleForm((v) => ({ ...v, cropName: e.target.value }))} /></label>
            <label>{t(locale, 'hort.variety')}<input maxLength={120} value={cycleForm.variety} onChange={(e) => setCycleForm((v) => ({ ...v, variety: e.target.value }))} /></label>
            <label>{t(locale, 'hort.system')}<select value={cycleForm.systemKind} onChange={(e) => setCycleForm((v) => ({ ...v, systemKind: e.target.value }))}>
              {SYSTEM_KINDS.map((k) => <option key={k} value={k}>{t(locale, `hort.system.${k}`)}</option>)}
            </select></label>
            <label>{t(locale, 'hort.mediumName')}<select value={cycleForm.growingMediumVersionId} onChange={(e) => setCycleForm((v) => ({ ...v, growingMediumVersionId: e.target.value }))}>
              <option value="">{t(locale, 'common.none')}</option>
              {media.map((m) => <option key={m.versionId} value={m.versionId}>{m.name}</option>)}
            </select></label>
            <label>{t(locale, 'hort.sownOn')}<input type="date" required value={cycleForm.sownOn} onChange={(e) => setCycleForm((v) => ({ ...v, sownOn: e.target.value }))} /></label>
            <label>{t(locale, 'hort.expectedHarvest')}<input type="date" value={cycleForm.expectedHarvestOn} onChange={(e) => setCycleForm((v) => ({ ...v, expectedHarvestOn: e.target.value }))} /></label>
            <label>{t(locale, 'hort.plantCount')}<input type="number" min="0" value={cycleForm.plantCount} onChange={(e) => setCycleForm((v) => ({ ...v, plantCount: e.target.value }))} /></label>
            <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'ui.save')}</Button>
          </form>
        </Card>
      )}

      {subTab === 'readings' && (
        <Card>
          <SectionHeader title={t(locale, 'hort.addReading')} />
          <form className="form-grid" onSubmit={(e) => void submitReading(e)}>
            <label>{t(locale, 'hort.zone')}<select required value={readingForm.zoneId} onChange={(e) => setReadingForm((v) => ({ ...v, zoneId: e.target.value }))}>
              {zones.map((z) => <option key={z.id} value={z.id}>{z.code} · {z.name}</option>)}
            </select></label>
            <label>{t(locale, 'hort.cycleCode')}<select value={readingForm.cycleId} onChange={(e) => setReadingForm((v) => ({ ...v, cycleId: e.target.value }))}>
              <option value="">{t(locale, 'common.none')}</option>
              {cycles.map((c) => <option key={c.id} value={c.id}>{c.cycleCode} · {c.cropName}</option>)}
            </select></label>
            <label>{t(locale, 'hort.action')}<select value={readingForm.reservoirAction} onChange={(e) => setReadingForm((v) => ({ ...v, reservoirAction: e.target.value }))}>
              {RESERVOIR_ACTIONS.map((a) => <option key={a} value={a}>{t(locale, `hort.action.${a}`)}</option>)}
            </select></label>
            <label>{t(locale, 'crop.ec')}<input type="number" step="any" min="0" value={readingForm.ecMsCm} onChange={(e) => setReadingForm((v) => ({ ...v, ecMsCm: e.target.value }))} /></label>
            <label>{t(locale, 'crop.ph')}<input type="number" step="any" min="0" max="14" value={readingForm.ph} onChange={(e) => setReadingForm((v) => ({ ...v, ph: e.target.value }))} /></label>
            <label>{t(locale, 'hort.temp')}<input type="number" step="any" value={readingForm.waterTempC} onChange={(e) => setReadingForm((v) => ({ ...v, waterTempC: e.target.value }))} /></label>
            <label>{t(locale, 'hort.volume')}<input type="number" step="any" min="0" value={readingForm.solutionVolumeL} onChange={(e) => setReadingForm((v) => ({ ...v, solutionVolumeL: e.target.value }))} /></label>
            <label>{t(locale, 'crop.note')}<input maxLength={1000} value={readingForm.note} onChange={(e) => setReadingForm((v) => ({ ...v, note: e.target.value }))} /></label>
            <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'ui.save')}</Button>
          </form>
        </Card>
      )}

      {subTab === 'media' && canManageMedia && (
        <Card>
          <SectionHeader title={t(locale, 'hort.addMedium')} />
          <form className="form-grid" onSubmit={(e) => void submitMedium(e)}>
            <label>{t(locale, 'hort.mediumCode')}<input required maxLength={40} value={mediumForm.code} onChange={(e) => setMediumForm((v) => ({ ...v, code: e.target.value }))} /></label>
            <label>{t(locale, 'hort.mediumName')}<input required maxLength={120} value={mediumForm.name} onChange={(e) => setMediumForm((v) => ({ ...v, name: e.target.value }))} /></label>
            <label>{t(locale, 'hort.mediumKind')}<select value={mediumForm.mediumKind} onChange={(e) => setMediumForm((v) => ({ ...v, mediumKind: e.target.value }))}>
              {MEDIUM_KINDS.map((k) => <option key={k} value={k}>{t(locale, `hort.mediumKind.${k}`)}</option>)}
            </select></label>
            <label>{t(locale, 'hort.ecMin')}<input type="number" step="any" min="0" value={mediumForm.targetEcMin} onChange={(e) => setMediumForm((v) => ({ ...v, targetEcMin: e.target.value }))} /></label>
            <label>{t(locale, 'hort.ecMax')}<input type="number" step="any" min="0" value={mediumForm.targetEcMax} onChange={(e) => setMediumForm((v) => ({ ...v, targetEcMax: e.target.value }))} /></label>
            <label>{t(locale, 'hort.phMin')}<input type="number" step="any" min="0" max="14" value={mediumForm.targetPhMin} onChange={(e) => setMediumForm((v) => ({ ...v, targetPhMin: e.target.value }))} /></label>
            <label>{t(locale, 'hort.phMax')}<input type="number" step="any" min="0" max="14" value={mediumForm.targetPhMax} onChange={(e) => setMediumForm((v) => ({ ...v, targetPhMax: e.target.value }))} /></label>
            <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'ui.save')}</Button>
          </form>
        </Card>
      )}
    </div>
  )
}
