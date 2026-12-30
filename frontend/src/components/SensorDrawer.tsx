import { fmtNum } from '../lib/locale'
import { useEffect, useState } from 'react'
import { Area, Bar, CartesianGrid, ComposedChart, Line, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import type { SensorHistory, SensorPlace } from '../types/api'
import { unitText } from './SensorsPage'
import { EmptyState, Notice, SegmentedTabs, SkeletonLoader, SlideOverDrawer } from './ui'

type Range = '24h' | '7d' | '30d'
const RANGES: Range[] = ['24h', '7d', '30d']

/** One row per period; a gap stays null so the chart breaks there instead of dropping to zero. */
export function chartData(h: SensorHistory) {
  return h.points.map((p) => ({
    time: p.start,
    value: h.kind === 'total' ? p.total : h.kind === 'flag' ? p.minutesOn : p.mean,
    band: p.min !== null && p.max !== null ? [p.min, p.max] : null,
  }))
}

/** Periods are cut by the farm's calendar, so they are labelled in its time zone, not the viewer's. */
export function periodLabel(iso: string, period: 'hour' | 'day', locale: Locale, timeZone?: string) {
  return new Date(iso).toLocaleString(locale === 'id' ? 'id-ID' : 'en-GB', period === 'day'
    ? { day: 'numeric', month: 'short', timeZone } : { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit', timeZone })
}

export function tooltipText(v: number | string | (number | string)[], locale: Locale = 'en') {
  return Array.isArray(v) ? v.map((x) => fmtNum(x, locale)).join(' – ') : fmtNum(v, locale)
}

/** A value with a gap on both sides has no line through it, so it needs its own dot. */
export function isLonePoint(data: { value: number | null }[], i: number) {
  return data[i].value !== null && (data[i - 1]?.value ?? null) === null && (data[i + 1]?.value ?? null) === null
}

export function SensorChart({ history, locale, timeZone }: { history: SensorHistory; locale: Locale; timeZone?: string }) {
  const data = chartData(history)
  if (data.every((d) => d.value === null)) return <EmptyState>{t(locale, 'sensors.noRange')}</EmptyState>
  const label = (iso: string) => periodLabel(iso, history.period, locale, timeZone)
  const unit = history.kind === 'flag' ? t(locale, 'sensors.minutesOn') : unitText(history.unit, locale)
  return (
    <ResponsiveContainer width="100%" height={180}>
      <ComposedChart data={data} margin={{ top: 8, right: 8, bottom: 0, left: -12 }}>
        <CartesianGrid stroke="var(--c-line)" vertical={false} />
        <XAxis dataKey="time" tickFormatter={label} minTickGap={32} tick={{ fontSize: '0.75rem', fill: 'var(--c-muted)' }} />
        <YAxis tickFormatter={(v) => fmtNum(v, locale)} tick={{ fontSize: '0.75rem', fill: 'var(--c-muted)' }} domain={history.kind === 'value' ? ['auto', 'auto'] : [0, 'auto']} />
        <Tooltip labelFormatter={(v) => label(String(v))} formatter={(v) => tooltipText(v as number | number[], locale)} />
        {history.kind === 'value' ? (
          <>
            <Area dataKey="band" name={t(locale, 'sensors.minMax')} stroke="none" fill="var(--c-water)" fillOpacity={0.15} isAnimationActive={false} />
            <Line dataKey="value" name={unit} stroke="var(--c-water)" strokeWidth={2} isAnimationActive={false}
              dot={({ key, index, cx, cy }) => isLonePoint(data, index) ? <circle key={key} cx={cx} cy={cy} r={3} fill="var(--c-water)" /> : <g key={key} />} />
          </>
        ) : <Bar dataKey="value" name={unit} fill="var(--c-water)" isAnimationActive={false} />}
      </ComposedChart>
    </ResponsiveContainer>
  )
}

function ChannelChart({ farmId, place, channel, range, locale, timeZone }: {
  farmId: string; place: SensorPlace; channel: string; range: Range; locale: Locale; timeZone?: string
}) {
  const [history, setHistory] = useState<SensorHistory | null>(null)
  const [failed, setFailed] = useState(false)
  const [attempt, setAttempt] = useState(0)

  useEffect(() => {
    let live = true
    setHistory(null); setFailed(false)
    api.sensorHistory(farmId, place.targetType, place.targetId, channel, range)
      .then((h) => { if (live) setHistory(h) })
      .catch(() => { if (live) setFailed(true) })
    return () => { live = false }
  }, [farmId, place.targetType, place.targetId, channel, range, attempt])

  return (
    <section className="mb-4">
      <h4 className="mb-1 mt-0">{t(locale, `sensors.channel.${channel}`)}</h4>
      {failed ? (
        <Notice tone="error">
          {t(locale, 'sensors.chartFailed')}{' '}
          <button type="button" className="link-btn" onClick={() => setAttempt((n) => n + 1)}>{t(locale, 'sensors.retry')}</button>
        </Notice>
      ) : history ? <SensorChart history={history} locale={locale} timeZone={timeZone} />
        : <SkeletonLoader rows={3} label={t(locale, 'ui.loading')} />}
    </section>
  )
}

export default function SensorDrawer({ farmId, place, timeZone, locale, onClose }: {
  farmId: string; place: SensorPlace; timeZone?: string; locale: Locale; onClose: () => void
}) {
  const [range, setRange] = useState<Range>('24h')
  return (
    <SlideOverDrawer title={place.name} closeLabel={t(locale, 'ui.cancel')} onClose={onClose}>
      <div className="mb-3">
        <SegmentedTabs label={t(locale, 'sensors.range')} value={range} onChange={setRange}
          tabs={RANGES.map((r) => ({ id: r, label: t(locale, `sensors.range.${r}`) }))} />
      </div>
      {place.readings.map((r) => (
        <ChannelChart key={r.channel} farmId={farmId} place={place} channel={r.channel} range={range} locale={locale} timeZone={timeZone} />
      ))}
    </SlideOverDrawer>
  )
}
