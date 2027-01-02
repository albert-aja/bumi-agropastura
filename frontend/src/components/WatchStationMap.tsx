import { useMemo, useState } from 'react'
import { MapPin, Navigation, Radio, X } from 'lucide-react'
import { t, type Locale } from '../i18n'
import { fmtFixed } from '../lib/locale'
import type { DeviceHealth, Fix, Tracker } from '../types/api'
import { relativeTime } from './DevicesPanel'
import { Badge, Button, Card, EmptyState } from './ui'

export interface WatchMapPin {
  tracker: Tracker & { latest: Fix }
  device: DeviceHealth | null
  simulated: boolean
  tone: 'bad' | 'warn' | 'ok'
}

function pinTone(tracker: Tracker, device: DeviceHealth | null): 'bad' | 'warn' | 'ok' {
  if (tracker.outside || device?.batteryServiceDue) return 'bad'
  if (tracker.stale || tracker.immobile || tracker.rainingOutsideCue || device?.stale) return 'warn'
  return 'ok'
}

function projectPins(pins: WatchMapPin[]): Map<string, { x: number; y: number }> {
  const result = new Map<string, { x: number; y: number }>()
  if (pins.length === 0) return result
  const lats = pins.map((p) => p.tracker.latest.lat)
  const lons = pins.map((p) => p.tracker.latest.lon)
  const minLat = Math.min(...lats)
  const maxLat = Math.max(...lats)
  const minLon = Math.min(...lons)
  const maxLon = Math.max(...lons)
  const latSpan = maxLat - minLat
  const lonSpan = maxLon - minLon
  for (const pin of pins) {
    const x = lonSpan > 0 ? 12 + ((pin.tracker.latest.lon - minLon) / lonSpan) * 76 : 50
    const y = latSpan > 0 ? 14 + ((maxLat - pin.tracker.latest.lat) / latSpan) * 72 : 50
    result.set(pin.tracker.deviceId, { x, y })
  }
  return result
}

const TONE_COLOR = {
  ok: 'var(--c-okDot)',
  warn: 'var(--c-warnDot)',
  bad: 'var(--c-badDot)',
} as const

export default function WatchStationMap({
  trackers,
  devicesById,
  now,
  locale,
  onInspectDevice,
  onOpenFullMap,
}: {
  trackers: Tracker[]
  devicesById: Map<string, DeviceHealth>
  now: Date
  locale: Locale
  onInspectDevice?: (device: DeviceHealth) => void
  onOpenFullMap?: () => void
}) {
  const [selectedId, setSelectedId] = useState<string | null>(null)

  const { pins, unmappedCount } = useMemo(() => {
    const mapped: WatchMapPin[] = []
    let unmapped = 0
    for (const tracker of trackers) {
      if (!tracker.latest) {
        unmapped += 1
        continue
      }
      const device = devicesById.get(tracker.deviceId) ?? null
      mapped.push({
        tracker: tracker as Tracker & { latest: Fix },
        device,
        simulated: tracker.source === 'simulated' || device?.simulated === true,
        tone: pinTone(tracker, device),
      })
    }
    return { pins: mapped, unmappedCount: unmapped }
  }, [trackers, devicesById])

  const positions = useMemo(() => projectPins(pins), [pins])
  const selected = pins.find((p) => p.tracker.deviceId === selectedId) ?? null

  const bounds = useMemo(() => {
    if (pins.length === 0) return null
    const lats = pins.map((p) => p.tracker.latest.lat)
    const lons = pins.map((p) => p.tracker.latest.lon)
    return {
      minLat: Math.min(...lats),
      maxLat: Math.max(...lats),
      minLon: Math.min(...lons),
      maxLon: Math.max(...lons),
    }
  }, [pins])

  return (
    <Card className="flex flex-col gap-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-2">
          <Radio size={18} aria-hidden />
          <h3 className="m-0 text-base font-semibold">{t(locale, 'watch.mapTitle')}</h3>
        </div>
        <div className="flex flex-wrap items-center gap-2 text-xs">
          <span className="inline-flex items-center gap-1 muted">
            <span className="inline-block h-2.5 w-2.5 rounded-full" style={{ background: TONE_COLOR.ok }} />
            {t(locale, 'watch.legendOk')}
          </span>
          <span className="inline-flex items-center gap-1 muted">
            <span className="inline-block h-2.5 w-2.5 rounded-full" style={{ background: TONE_COLOR.warn }} />
            {t(locale, 'watch.legendWarn')}
          </span>
          <span className="inline-flex items-center gap-1 muted">
            <span className="inline-block h-2.5 w-2.5 rounded-full" style={{ background: TONE_COLOR.bad }} />
            {t(locale, 'watch.legendBad')}
          </span>
          {onOpenFullMap && (
            <Button type="button" variant="secondary" icon={Navigation} onClick={onOpenFullMap}>
              {t(locale, 'watch.openFullMap')}
            </Button>
          )}
        </div>
      </div>

      {pins.length === 0 ? (
        <EmptyState icon={MapPin}>
          {t(locale, 'watch.mapEmpty')}
        </EmptyState>
      ) : (
        <div
          className="relative h-72 w-full overflow-hidden rounded-lg border"
          style={{
            borderColor: 'var(--c-line)',
            background: 'var(--c-subtle)',
          }}
          role="region"
          aria-label={t(locale, 'watch.mapAria')}
        >
          {/* Subtle coordinate grid */}
          <svg
            className="pointer-events-none absolute inset-0 h-full w-full"
            viewBox="0 0 100 100"
            preserveAspectRatio="none"
            aria-hidden
          >
            {[25, 50, 75].map((pct) => (
              <g key={pct}>
                <line x1={pct} y1={0} x2={pct} y2={100} stroke="var(--c-line)" strokeWidth="0.3" />
                <line x1={0} y1={pct} x2={100} y2={pct} stroke="var(--c-line)" strokeWidth="0.3" />
              </g>
            ))}
          </svg>

          {pins.map((pin) => {
            const pos = positions.get(pin.tracker.deviceId)
            if (!pos) return null
            const isSelected = pin.tracker.deviceId === selectedId
            const symbol = pin.tracker.kind === 'animal' ? 'A' : 'T'
            return (
              <button
                key={pin.tracker.deviceId}
                type="button"
                aria-label={`${pin.tracker.label} (${t(locale, `map.tracker.${pin.tracker.kind}`)})`}
                onClick={() => setSelectedId(pin.tracker.deviceId)}
                className="absolute -translate-x-1/2 -translate-y-1/2 flex h-8 w-8 items-center justify-center rounded-full text-xs font-bold shadow-sm transition-transform hover:scale-110 focus:outline-none focus:ring-2"
                style={{
                  left: `${pos.x}%`,
                  top: `${pos.y}%`,
                  background: TONE_COLOR[pin.tone],
                  color: 'var(--c-onBrand)',
                  border: pin.simulated
                    ? '2px dashed var(--c-ink)'
                    : isSelected
                      ? '2px solid var(--c-ink)'
                      : '2px solid var(--c-card)',
                }}
                title={pin.tracker.label}
              >
                {symbol}
              </button>
            )
          })}

          {bounds && (
            <div
              className="pointer-events-none absolute bottom-1.5 left-2 rounded px-1.5 py-0.5 text-[11px] tabular-nums muted"
              style={{ background: 'var(--c-card)', border: '1px solid var(--c-line)' }}
            >
              {fmtFixed(bounds.minLat, locale, 4)}, {fmtFixed(bounds.minLon, locale, 4)}
              {' – '}
              {fmtFixed(bounds.maxLat, locale, 4)}, {fmtFixed(bounds.maxLon, locale, 4)}
            </div>
          )}
        </div>
      )}

      <div className="flex flex-wrap items-center justify-between gap-2 text-xs muted">
        <span>{t(locale, 'watch.mapSummary', { mapped: pins.length, unmapped: unmappedCount })}</span>
        <span>{t(locale, 'watch.mapSymbolKey')}</span>
      </div>

      {selected && (
        <div
          className="flex flex-col gap-2 rounded-lg border p-3"
          style={{ borderColor: 'var(--c-line)', background: 'var(--c-card)' }}
          role="region"
          aria-label={t(locale, 'watch.selectedTrackerAria')}
        >
          <div className="flex items-start justify-between gap-2">
            <div>
              <div className="flex flex-wrap items-center gap-2">
                <strong className="text-sm">{selected.tracker.label}</strong>
                <Badge tone={selected.tone === 'bad' ? 'CRITICAL' : selected.tone === 'warn' ? 'WARNING' : 'OK'}>
                  {t(locale, `map.tracker.${selected.tracker.kind}`)}
                </Badge>
                {selected.simulated && <Badge>{t(locale, 'devices.simulated')}</Badge>}
                {selected.tracker.outside && <Badge tone="CRITICAL">{t(locale, 'watch.outsideBadge')}</Badge>}
                {selected.tracker.immobile && <Badge tone="WARNING">{t(locale, 'watch.immobileBadge')}</Badge>}
                {selected.tracker.rainingOutsideCue && <Badge tone="WARNING">{t(locale, 'watch.rainExposureBadge')}</Badge>}
                {selected.tracker.stale && <Badge tone="WARNING">{t(locale, 'devices.stale')}</Badge>}
              </div>
              <div className="muted mt-1 text-xs tabular-nums">
                {fmtFixed(selected.tracker.latest.lat, locale, 5)}, {fmtFixed(selected.tracker.latest.lon, locale, 5)}
                {' · '}
                {t(locale, 'devices.colLastSeen')}: {relativeTime(selected.tracker.latest.ts, now, locale)}
                {' · '}
                {t(locale, 'devices.colBattery')}:{' '}
                {selected.tracker.batteryV != null && Number.isFinite(selected.tracker.batteryV)
                  ? `${fmtFixed(selected.tracker.batteryV, locale, 2)} V`
                  : '—'}
                {selected.tracker.immobile && (
                  <>
                    {' · '}
                    {selected.tracker.stationaryMinutes != null
                      ? t(locale, 'watch.stationaryDuration', { min: selected.tracker.stationaryMinutes })
                      : t(locale, 'watch.stationaryNoDuration')}
                  </>
                )}
              </div>
              {selected.tracker.immobile && (
                <div className="muted mt-1 text-xs">{t(locale, 'watch.immobileHint')}</div>
              )}
              {selected.tracker.rainingOutsideCue && (
                <div className="muted mt-1 text-xs">
                  {t(locale, 'watch.rainExposureHint', {
                    mm: selected.tracker.rainMmWindow != null ? fmtFixed(selected.tracker.rainMmWindow, locale, 1) : '—',
                  })}
                </div>
              )}
            </div>
            <button
              type="button"
              aria-label={t(locale, 'ui.cancel')}
              className="rounded p-1 muted hover:opacity-80"
              onClick={() => setSelectedId(null)}
            >
              <X size={16} aria-hidden />
            </button>
          </div>
          {selected.device && onInspectDevice && (
            <div className="flex justify-end">
              <Button type="button" variant="secondary" onClick={() => onInspectDevice(selected.device!)}>
                {t(locale, 'watch.inspectDevice')}
              </Button>
            </div>
          )}
        </div>
      )}
    </Card>
  )
}
