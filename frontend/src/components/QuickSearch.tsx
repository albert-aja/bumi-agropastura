import { useEffect, useMemo, useRef, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { formatEnumLabel } from '../lib/format'
import type { MenuItemSpec } from '../lib/menuRegistry'
import type { DeviceHealth, Farm, InvItem, SpatialSearchResult, ZoneSummary } from '../types/api'
import { Button, FocusTrap, Notice } from './ui'

export type SearchHit = {
  kind: 'view' | 'farm' | 'zone' | 'device' | 'item' | 'place'
  farmId: string
  id: string
  label: string
  detail: string
  center?: [number, number]
}

function contains(value: string | null | undefined, query: string) {
  return (value ?? '').toLocaleLowerCase().includes(query)
}

export default function QuickSearch({ open, farms, zones, modulesByFarm, navItems = [], locale, onClose, onPick }: {
  open: boolean; farms: Farm[]; zones: ZoneSummary[]; modulesByFarm?: Record<string, Record<string, boolean>>; navItems?: readonly MenuItemSpec[]; locale: Locale
  onClose: () => void; onPick: (hit: SearchHit) => void
}) {
  const [query, setQuery] = useState('')
  const [remote, setRemote] = useState<SearchHit[]>([])
  const [errors, setErrors] = useState<string[]>([])
  const [loading, setLoading] = useState(false)
  const inputRef = useRef<HTMLInputElement>(null)
  const normalized = query.trim().toLocaleLowerCase()
  const local = useMemo(() => {
    if (!normalized) return []
    const viewHits = navItems
      .filter((item) => contains(`${t(locale, item.labelKey)} ${item.id}`, normalized))
      .map((item): SearchHit => ({
        kind: 'view',
        farmId: '',
        id: item.id,
        label: t(locale, item.labelKey),
        detail: t(locale, `nav.group.${item.group}`),
      }))
    const farmHits = farms.filter((farm) => contains(`${farm.code} ${farm.name}`, normalized))
      .map((farm): SearchHit => ({ kind: 'farm', farmId: farm.id, id: farm.id, label: farm.name, detail: farm.code }))
    const zoneHits = zones.filter((zone) => contains(`${zone.code} ${zone.name} ${zone.cropCode}`, normalized))
      .map((zone): SearchHit => ({ kind: 'zone', farmId: zone.farmId, id: zone.id, label: `${zone.code} · ${zone.name}`, detail: zone.farmName }))
    return [...viewHits, ...zoneHits, ...farmHits]
  }, [farms, locale, navItems, normalized, zones])

  useEffect(() => {
    if (!open) return
    setQuery('')
    setRemote([])
    setErrors([])
    requestAnimationFrame(() => inputRef.current?.focus())
  }, [open])

  useEffect(() => {
    if (!open || normalized.length < 2) { setRemote([]); setErrors([]); setLoading(false); return }
    let current = true
    const timer = window.setTimeout(() => {
      setLoading(true); setErrors([])
      void Promise.all(farms.map(async (farm) => {
        const waterIotOn = modulesByFarm?.[farm.id]?.water_iot !== false
        const domains = await Promise.allSettled([
          waterIotOn ? api.deviceHealth(farm.id) : Promise.resolve([] as DeviceHealth[]),
          api.invItems(farm.id),
          api.gisSearch(farm.id, { q: query.trim(), limit: 10 }),
        ])
        const hits: SearchHit[] = []
        const domainNames = ['devices', 'inventory', 'places']
        domains.forEach((result, index) => {
          if (result.status === 'rejected') {
            if (current) setErrors((old) => [...old, `${farm.name} · ${t(locale, `quickSearch.domain.${domainNames[index]}`)}: ${result.reason instanceof Error ? result.reason.message : String(result.reason)}`])
            return
          }
          if (index === 0) {
            for (const device of result.value as DeviceHealth[]) {
              if (contains(`${device.serial} ${device.typeCode} ${device.attachment?.targetName}`, normalized)) {
                hits.push({ kind: 'device', farmId: farm.id, id: device.id, label: device.serial, detail: device.attachment?.targetName ?? formatEnumLabel(device.typeCode, locale) })
              }
            }
          } else if (index === 1) {
            for (const item of result.value as InvItem[]) {
              if (contains(`${item.code} ${item.name} ${item.category}`, normalized)) {
                hits.push({ kind: 'item', farmId: farm.id, id: item.id, label: `${item.code} · ${item.name}`, detail: formatEnumLabel(item.category, locale) })
              }
            }
          } else {
            for (const place of result.value as SpatialSearchResult[]) {
              if (place.centroidLon != null && place.centroidLat != null) {
                hits.push({
                  kind: 'place', farmId: farm.id, id: place.subjectId,
                  label: `${place.code ?? place.name ?? place.subjectId}`, detail: formatEnumLabel(place.category ?? place.subjectType, locale),
                  center: [place.centroidLon, place.centroidLat],
                })
              }
            }
          }
        })
        return hits
      })).then((results) => {
        if (current) setRemote(results.flat())
      }).finally(() => { if (current) setLoading(false) })
    }, 250)
    return () => { current = false; window.clearTimeout(timer) }
  }, [farms, locale, normalized, open, query])

  if (!open) return null
  const hits = [...local, ...remote].slice(0, 40)
  return (
    <div className="quick-search-backdrop" onMouseDown={(event) => { if (event.target === event.currentTarget) onClose() }}>
      <FocusTrap onClose={onClose} className="quick-search-dialog" role="dialog" aria-modal="true" aria-labelledby="quick-search-title">
        <div className="quick-search-head">
          <h2 id="quick-search-title">{t(locale, 'quickSearch.heading')}</h2>
          <Button onClick={onClose}>{t(locale, 'common.close')}</Button>
        </div>
        <input ref={inputRef} type="search" value={query} autoComplete="off"
          placeholder={t(locale, 'quickSearch.placeholder')} aria-label={t(locale, 'quickSearch.heading')}
          onChange={(event) => setQuery(event.target.value)} />
        {loading && <p role="status">{t(locale, 'common.loading')}</p>}
        {errors.length > 0 && <Notice tone="error">{errors.join(' · ')}</Notice>}
        {normalized && hits.length === 0 && !loading && <p>{t(locale, 'quickSearch.empty')}</p>}
        <ul className="quick-search-results">
          {hits.map((hit) => <li key={`${hit.kind}:${hit.farmId}:${hit.id}`}>
            <button type="button" onClick={() => onPick(hit)}>
              <span><strong>{hit.label}</strong><small>{hit.detail}</small></span>
              <span className="muted">{t(locale, `quickSearch.type.${hit.kind}`)}</span>
            </button>
          </li>)}
        </ul>
        <p className="muted">{t(locale, 'quickSearch.hint')}</p>
      </FocusTrap>
    </div>
  )
}
