import { fmtDate, fmtNum } from '../lib/locale'
import { CartesianGrid, Line, LineChart, ReferenceLine, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { t, type Locale } from '../i18n'
import { formatEnumLabel } from '../lib/format'
import { availableShare, waterTone } from '../lib/water'
import type { RunResult, Snapshot, ZoneSummary } from '../types/api'
import { Traceable } from './TraceDrawer'
import TraceViewer from './TraceViewer'
import { Badge, Card, DataTable, EmptyState, Notice, Progress, SectionHeader } from './ui'

export function ZoneHeader({ zone, history, locale }: { zone: ZoneSummary; history: Snapshot[]; locale: Locale }) {
  const latest = history[0]
  return (
    <Card className="zone-head">
      <div>
        <h2 className="m-0">{zone.code} · {zone.name}</h2>
        <div className="mt-1 flex flex-wrap gap-2">
          <span className="zone-pill">{zone.cropCode ? formatEnumLabel(zone.cropCode, locale) : t(locale, 'zones.noActiveBatch')}{zone.stage ? ` · ${formatEnumLabel(zone.stage, locale)}` : ''}</span>
          <span className="zone-pill">{formatEnumLabel(zone.soilCode, locale)}</span>
          {zone.activePhiUntilDate && <Badge tone="WARNING">{t(locale, 'phi.badge', { date: zone.activePhiUntilDate })}</Badge>}
          <span className="zone-pill">{fmtNum(zone.areaM2, locale)} m²</span>
        </div>
      </div>
      <div>
        <div className="kpi-label">{t(locale, 'zone.moisture')}</div>
        <Progress label={t(locale, 'zone.moisture')} tone={waterTone(zone.latestWaterStatus)}
          value={availableShare(zone.latestClosingMm, zone.wiltingPointMm, zone.fieldCapacityMm)} />
        <div className="muted">{zone.latestClosingMm == null ? t(locale, 'ui.noData')
          : <Traceable farmId={zone.farmId} runId={zone.latestRunId} locale={locale}>{`${fmtNum(zone.latestClosingMm, locale)} mm`}</Traceable>}</div>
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

export function Snapshots({ zone, history, selected, onSelect, lastRun, locale }: {
  zone: ZoneSummary
  history: Snapshot[]
  selected: Snapshot | null
  onSelect: (s: Snapshot) => void
  lastRun: RunResult | null
  locale: Locale
}) {
  // oldest first; an incomplete day keeps a null closing value, which leaves a gap in the line
  const series = [...history].reverse().map((s) => ({ date: s.snapshotDate, closing: s.closingMm }))
  return (
    <>
      {lastRun?.status === 'failed' && <Notice tone="error">{t(locale, 'workspace.runFailed', { detail: lastRun.errorDetail ?? '' })}</Notice>}
      {lastRun?.replayed && <div className="muted">{t(locale, 'workspace.runReplayed')}</div>}
      {history.length === 0 ? <EmptyState>{t(locale, 'workspace.noSnapshots')}</EmptyState> : (
        <>
          <Card className="mb-4">
            <SectionHeader title={t(locale, 'zone.trend')} />
            <ResponsiveContainer width="100%" height={220}>
              <LineChart data={series} margin={{ top: 22, right: 16, bottom: 0, left: -12 }}>
                <CartesianGrid stroke="var(--c-line)" vertical={false} />
                <XAxis dataKey="date" tickFormatter={(v) => fmtDate(String(v), locale)} tick={{ fontSize: 11, fill: 'var(--c-muted)' }} />
                <YAxis tickFormatter={(v) => fmtNum(v, locale)} tick={{ fontSize: 11, fill: 'var(--c-muted)' }} domain={[(min: number) => Math.floor(Math.min(min, zone.wiltingPointMm)), (max: number) => Math.ceil(Math.max(max, zone.fieldCapacityMm))]} />
                <Tooltip />
                <ReferenceLine y={zone.fieldCapacityMm} stroke="var(--c-okDot)" strokeDasharray="5 5" label={{ value: t(locale, 'zone.fc'), fontSize: 11, fill: 'var(--c-muted)', position: 'insideBottomRight' }} />
                <ReferenceLine y={zone.wiltingPointMm} stroke="var(--c-badDot)" strokeDasharray="5 5" label={{ value: t(locale, 'zone.wp'), fontSize: 11, fill: 'var(--c-muted)', position: 'insideTopRight' }} />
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
                {history.map((s) => (
                  <tr key={s.id} className={s.id === selected?.id ? 'sel' : ''}>
                    <td><button type="button" className="link-btn" aria-pressed={s.id === selected?.id} onClick={() => onSelect(s)}>{fmtDate(s.snapshotDate, locale)}</button></td>
                    <td><Badge tone={s.acceptanceStatus}>{formatEnumLabel(s.acceptanceStatus, locale)}</Badge></td>
                    <td>{fmtNum(s.closingMm, locale)}</td>
                  </tr>
                ))}
              </tbody>
            </DataTable>
            {selected && <TraceViewer snapshot={selected} locale={locale} />}
          </div>
        </>
      )}
    </>
  )
}
