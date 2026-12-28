import { t, type Locale } from '../../i18n'
import { fmtNum } from '../../lib/locale'
import { ui } from '../../theme/colors'
import type { WaterReading } from '../../types/api'
import { Card, SectionHeader } from '../ui'

export type WaterMetricKey = 'tempC' | 'doMgL' | 'ph' | 'salinityPsu' | 'nh3MgL'

const METRICS: ReadonlyArray<{ key: WaterMetricKey; label: string; unit: string }> = [
  { key: 'tempC', label: 'aqua.temp', unit: '°C' },
  { key: 'doMgL', label: 'aqua.do', unit: 'mg/L' },
  { key: 'ph', label: 'aqua.ph', unit: 'pH' },
  { key: 'salinityPsu', label: 'aqua.salinity', unit: 'psu' },
  { key: 'nh3MgL', label: 'aqua.nh3', unit: 'mg/L' },
]

export interface MetricBand {
  min: number | null
  max: number | null
}

/**
 * Splits a time-ordered series into contiguous polyline segments so null/missing
 * readings remain visible gaps rather than being bridged across or coerced to 0.
 */
export function buildLineSegments(
  points: ReadonlyArray<{ x: number; y: number | null }>,
): Array<Array<{ x: number; y: number }>> {
  const segments: Array<Array<{ x: number; y: number }>> = []
  let current: Array<{ x: number; y: number }> = []
  for (const pt of points) {
    if (pt.y === null || Number.isNaN(pt.y)) {
      if (current.length > 0) {
        segments.push(current)
        current = []
      }
    } else {
      current.push({ x: pt.x, y: pt.y })
    }
  }
  if (current.length > 0) segments.push(current)
  return segments
}

export default function WaterUnitChart({
  readings,
  band,
  locale,
}: {
  readings: WaterReading[]
  band: Partial<Record<WaterMetricKey, MetricBand>>
  locale: Locale
}) {
  if (readings.length === 0) return null
  const ordered = [...readings]
    .filter((r) => r.source !== 'simulated')
    .sort((a, b) => new Date(a.readingAt).getTime() - new Date(b.readingAt).getTime())
  if (ordered.length === 0) return null

  const width = 520
  const height = 100
  const padX = 12
  const padY = 10

  return (
    <Card>
      <SectionHeader title={t(locale, 'aqua.chart.title')} />
      <div className="stack gap-4">
        {METRICS.map(({ key, label, unit }) => {
          const vals = ordered.map((r) => r[key]).filter((v): v is number => v !== null)
          if (vals.length === 0) return null
          const b = band[key]
          const allBounds = [
            ...vals,
            ...(b?.min != null ? [b.min] : []),
            ...(b?.max != null ? [b.max] : []),
          ]
          const rawMin = Math.min(...allBounds)
          const rawMax = Math.max(...allBounds)
          const span = rawMax - rawMin || 1
          const lo = rawMin - span * 0.1
          const hi = rawMax + span * 0.1
          const yOf = (v: number) => padY + ((hi - v) / (hi - lo)) * (height - padY * 2)
          const xOf = (i: number) =>
            ordered.length === 1 ? width / 2 : padX + (i / (ordered.length - 1)) * (width - padX * 2)

          const segments = buildLineSegments(ordered.map((r, i) => ({ x: xOf(i), y: r[key] })))
          const bandTop = b?.max != null ? yOf(b.max) : padY
          const bandBottom = b?.min != null ? yOf(b.min) : height - padY

          return (
            <div key={key} className="stack gap-1">
              <div className="row gap-2 text-xs">
                <strong>{t(locale, label)}</strong>
                <span className="muted">
                  ({unit}
                  {b?.min != null ? ` · min ${fmtNum(b.min, locale)}` : ''}
                  {b?.max != null ? ` · max ${fmtNum(b.max, locale)}` : ''})
                </span>
              </div>
              <svg
                viewBox={`0 0 ${width} ${height}`}
                className="w-full"
                role="img"
                aria-label={t(locale, label)}
              >
                {(b?.min != null || b?.max != null) && (
                  <rect
                    x={padX}
                    y={Math.min(bandTop, bandBottom)}
                    width={width - padX * 2}
                    height={Math.max(2, Math.abs(bandBottom - bandTop))}
                    fill={ui.okSoft}
                    opacity={0.45}
                  />
                )}
                {segments.map((seg, sIdx) =>
                  seg.length === 1 ? (
                    <circle
                      key={sIdx}
                      cx={seg[0].x}
                      cy={yOf(seg[0].y)}
                      r={3}
                      fill={ui.water}
                    />
                  ) : (
                    <polyline
                      key={sIdx}
                      fill="none"
                      stroke={ui.water}
                      strokeWidth={2}
                      points={seg.map((pt) => `${pt.x},${yOf(pt.y)}`).join(' ')}
                    />
                  ),
                )}
              </svg>
            </div>
          )
        })}
      </div>
    </Card>
  )
}
