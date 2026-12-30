import { useEffect, useMemo, useState } from 'react'
import { fmtDate, fmtNum } from '../lib/locale'
import { CartesianGrid, Line, LineChart, ReferenceArea, ReferenceLine, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { t, type Locale } from '../i18n'
import { formatEnumLabel } from '../lib/format'
import { isStale } from '../lib/staleness'
import { availableShare, waterTone } from '../lib/water'
import type { RunResult, Snapshot, ZoneSummary } from '../types/api'
import { Traceable } from './TraceDrawer'
import UnconfirmedNotice from './UnconfirmedNotice'
import TraceViewer from './TraceViewer'
import { Badge, Button, Card, DataTable, EmptyState, Notice, Pagination, Progress, SectionHeader } from './ui'

export function ZoneHeader({ zone, history, locale, staleFrom = null }: {
  zone: ZoneSummary; history: Snapshot[]; locale: Locale; staleFrom?: string | null
}) {
  const latest = history[0]
  return (
    <Card className="zone-head">
      <div>
        <h2 className="m-0">{zone.code} · {zone.name}</h2>
        <div className="mt-1 flex flex-wrap gap-2">
          <span className="zone-pill">{zone.cropCode ? formatEnumLabel(zone.cropCode, locale) : t(locale, 'zones.noActiveBatch')}{zone.stage ? ` · ${formatEnumLabel(zone.stage, locale)}` : ''}</span>
          <span className="zone-pill">{zone.soilCode ? formatEnumLabel(zone.soilCode, locale) : t(locale, 'zones.soilless')}</span>
          {zone.activePhiUntilDate && <Badge tone="WARNING">{t(locale, 'phi.badge', { date: zone.activePhiUntilDate })}</Badge>}
          <span className="zone-pill">{fmtNum(zone.areaM2, locale)} m²</span>
        </div>
      </div>
      <div>
        <div className="kpi-label">{t(locale, 'zone.moisture')}</div>
        <Progress label={t(locale, 'zone.moisture')} tone={waterTone(zone.latestWaterStatus)}
          value={availableShare(zone.latestClosingMm, zone.wiltingPointMm, zone.fieldCapacityMm)} />
        <div className="muted flex flex-wrap items-center gap-2">
          <span>{zone.latestClosingMm == null ? t(locale, 'ui.noData')
            : <Traceable farmId={zone.farmId} runId={zone.latestRunId} locale={locale}>{`${fmtNum(zone.latestClosingMm, locale)} mm`}</Traceable>}</span>
          {isStale(zone.latestSnapshotDate, staleFrom) && <Badge tone="WARNING">{t(locale, 'workspace.staleDay')}</Badge>}
        </div>
      </div>
      <div>
        <div className="kpi-label">{t(locale, 'zone.lastRun')}</div>
        {latest
          ? <><Badge tone={latest.acceptanceStatus}>{formatEnumLabel(latest.acceptanceStatus, locale)}</Badge><div className="muted">{fmtDate(latest.snapshotDate, locale)}</div></>
          : <div className="muted">{t(locale, 'ui.noData')}</div>}
      </div>
    </Card>
  )
}

export function Snapshots({ zone, history, selected, onSelect, lastRun, locale, staleFrom = null, hasOlder = false, onLoadOlder }: {
  zone: ZoneSummary
  history: Snapshot[]
  selected: Snapshot | null
  onSelect: (s: Snapshot) => void
  lastRun: RunResult | null
  locale: Locale
  staleFrom?: string | null
  hasOlder?: boolean
  onLoadOlder?: () => void
}) {
  const [fromDate, setFromDate] = useState('')
  const [toDate, setToDate] = useState('')
  const [status, setStatus] = useState('')
  const [page, setPage] = useState(1)
  const filteredHistory = useMemo(() => history.filter((snapshot) =>
    (!fromDate || snapshot.snapshotDate >= fromDate) && (!toDate || snapshot.snapshotDate <= toDate)
      && (!status || snapshot.acceptanceStatus === status),
  ), [history, fromDate, toDate, status])
  const pages = Math.max(1, Math.ceil(filteredHistory.length / 15))
  const visibleHistory = filteredHistory.slice((page - 1) * 15, page * 15)
  useEffect(() => { setPage(1) }, [zone.id, fromDate, toDate, status])
  useEffect(() => { setPage((current) => Math.min(current, pages)) }, [pages])
  // Oldest first; incomplete days keep null closing values, leaving visible gaps in chart.
  const series = [...filteredHistory].reverse().map((s) => ({ date: s.snapshotDate, closing: s.closingMm }))
  const firstStale = series.find((p) => isStale(p.date, staleFrom))?.date ?? null
  const lastVisible = series.length > 0 ? series[series.length - 1].date : null
  return (
    <>
      <UnconfirmedNotice farmIds={[zone.farmId]} prefixes={['water_balance', 'flora.']} locale={locale} />
      {lastRun?.status === 'failed' && <Notice tone="error">{t(locale, 'workspace.runFailed', { detail: lastRun.errorDetail ?? '' })}</Notice>}
      {lastRun?.replayed && <div className="muted">{t(locale, 'workspace.runReplayed')}</div>}
      {staleFrom && <Notice tone="warn">{t(locale, 'workspace.staleFrom', { date: fmtDate(staleFrom, locale) })}</Notice>}
      {history.length === 0 ? <EmptyState>{t(locale, 'workspace.noSnapshots')}</EmptyState> : (
        <>
          <div className="filter-row mb-3">
            <label>{t(locale, 'workspace.fromDate')}<input type="date" value={fromDate} onChange={(event) => setFromDate(event.target.value)} /></label>
            <label>{t(locale, 'workspace.toDate')}<input type="date" value={toDate} onChange={(event) => setToDate(event.target.value)} /></label>
            <label>{t(locale, 'workspace.colStatus')}<select value={status} onChange={(event) => setStatus(event.target.value)}>
              <option value="">{t(locale, 'alerts.allStatuses')}</option>
              <option value="accepted">{formatEnumLabel('accepted', locale)}</option>
              <option value="incomplete">{formatEnumLabel('incomplete', locale)}</option>
            </select></label>
          </div>
          {filteredHistory.length === 0 && <EmptyState>{t(locale, 'workspace.noSnapshots')}</EmptyState>}
          <Card className="mb-4">
            <SectionHeader title={t(locale, 'zone.trend')} />
            <ResponsiveContainer width="100%" height={220}>
              <LineChart data={series} margin={{ top: 22, right: 16, bottom: 0, left: -12 }}>
                <CartesianGrid stroke="var(--c-line)" vertical={false} />
                <XAxis dataKey="date" tickFormatter={(v) => fmtDate(String(v), locale)} tick={{ fontSize: '0.75rem', fill: 'var(--c-muted)' }} />
                <YAxis tickFormatter={(v) => fmtNum(v, locale)} tick={{ fontSize: '0.75rem', fill: 'var(--c-muted)' }} domain={zone.wiltingPointMm != null && zone.fieldCapacityMm != null ? [(min: number) => Math.floor(Math.min(min, zone.wiltingPointMm!)), (max: number) => Math.ceil(Math.max(max, zone.fieldCapacityMm!))] : ['auto', 'auto']} />
                <Tooltip />
                {zone.fieldCapacityMm != null && <ReferenceLine y={zone.fieldCapacityMm} stroke="var(--c-okDot)" strokeDasharray="5 5" label={{ value: t(locale, 'zone.fc'), fontSize: '0.75rem', fill: 'var(--c-muted)', position: 'insideBottomRight' }} />}
                {zone.wiltingPointMm != null && <ReferenceLine y={zone.wiltingPointMm} stroke="var(--c-badDot)" strokeDasharray="5 5" label={{ value: t(locale, 'zone.wp'), fontSize: '0.75rem', fill: 'var(--c-muted)', position: 'insideTopRight' }} />}
                {firstStale && lastVisible && (
                  <ReferenceArea
                    x1={firstStale}
                    x2={lastVisible}
                    fill="var(--c-warnSoft)"
                    fillOpacity={0.6}
                    label={{ value: t(locale, 'workspace.staleDay'), fontSize: '0.75rem', fill: 'var(--c-warn)', position: 'insideTopLeft' }}
                  />
                )}
                <Line dataKey="closing" name="mm" stroke="var(--c-water)" strokeWidth={2.5} dot={{ r: 3 }} isAnimationActive={false} />
              </LineChart>
            </ResponsiveContainer>
          </Card>
          <div className="snapshot-grid">
            <DataTable>
              <thead>
                <tr><th>{t(locale, 'workspace.colDate')}</th><th>{t(locale, 'workspace.colStatus')}</th><th>{t(locale, 'workspace.colClosing')}</th></tr>
              </thead>
              <tbody>
                {visibleHistory.map((s) => (
                  <tr key={s.id} className={s.id === selected?.id ? 'sel' : ''}>
                    <td><button type="button" className="link-btn" aria-pressed={s.id === selected?.id} onClick={() => onSelect(s)}>{fmtDate(s.snapshotDate, locale)}</button></td>
                    <td><Badge tone={s.acceptanceStatus}>{formatEnumLabel(s.acceptanceStatus, locale)}</Badge>
                      {isStale(s.snapshotDate, staleFrom) && <span className="stale-day">{t(locale, 'workspace.staleDay')}</span>}</td>
                    <td>{fmtNum(s.closingMm, locale)}</td>
                  </tr>
                ))}
              </tbody>
            </DataTable>
            {selected && <TraceViewer snapshot={selected} locale={locale} />}
          </div>
          <div className="mt-3 flex flex-wrap items-center justify-between gap-2">
            <Pagination page={page} pages={pages} onChange={setPage} locale={locale} />
            {hasOlder && onLoadOlder && (
              <Button onClick={onLoadOlder}>{t(locale, 'workspace.loadOlder')}</Button>
            )}
          </div>
        </>
      )}
    </>
  )
}
