import { useEffect, useState } from 'react'
import qrcode from 'qrcode-generator'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { LABEL_TYPES, labelPayload, toLabels, type Label, type LabelType, type ListedLabelType } from '../lib/labels'
import type { Farm, PassportAssetType, ZoneSummary } from '../types/api'
import { Printer, Tag } from 'lucide-react'
import { PassportButton } from './AssetPassportDrawer'
import { Button, Card, EmptyState, Notice, PageHeader } from './ui'

function qrImage(text: string): string {
  const qr = qrcode(0, 'M')
  qr.addData(text)
  qr.make()
  return qr.createDataURL(6, 24)
}

function passportTypeForLabel(type: LabelType): PassportAssetType | null {
  if (type === 'zone') return 'zone'
  if (type === 'group') return 'herd'
  return null
}

export function LabelSheet({ type, labels, locale, farmId }: { type: LabelType; labels: Label[]; locale: Locale; farmId?: string }) {
  const passportType = passportTypeForLabel(type)
  return (
    <div className="label-sheet">
      {labels.map((l) => (
        <figure key={l.id} className="qr-label">
          <img src={qrImage(labelPayload(type, l.id))} alt={labelPayload(type, l.id)} />
          <figcaption>
            <strong>{l.title}</strong>
            {l.code && <span>{l.code}</span>}
            <small>{t(locale, `labels.type.${type}`)}</small>
            {passportType && farmId && (
              <div className="no-print mt-1">
                <PassportButton farmId={farmId} assetType={passportType} assetId={l.id} locale={locale} />
              </div>
            )}
          </figcaption>
        </figure>
      ))}
    </div>
  )
}

export default function LabelsPanel({ farms, zones, locale }: { farms: Farm[]; zones: ZoneSummary[]; locale: Locale }) {
  const [farmId, setFarmId] = useState('')
  const [type, setType] = useState<ListedLabelType>('zone')
  const [labels, setLabels] = useState<Label[]>([])
  const [skipped, setSkipped] = useState<Set<string>>(new Set())
  const [loading, setLoading] = useState(false)
  const [err, setErr] = useState('')
  const [query, setQuery] = useState('')
  const farm = farmId || farms[0]?.id || ''

  useEffect(() => {
    let current = true
    setSkipped(new Set())
    setErr('')
    setLabels([])
    if (!farm) return
    if (type === 'zone') {
      setLabels(toLabels(zones.filter((z) => z.farmId === farm)))
      return
    }
    setLoading(true)
    api.labelRows(farm, type)
      .then((rows) => { if (current) setLabels(toLabels(rows)) })
      .catch((e: unknown) => { if (current) setErr(e instanceof Error ? e.message : String(e)) })
      .finally(() => { if (current) setLoading(false) })
    return () => { current = false }
  }, [farm, type, zones])

  const needle = query.trim().toLowerCase()
  const visible = labels.filter((l) => !needle || `${l.code ?? ''} ${l.title}`.toLowerCase().includes(needle))
  const chosen = visible.filter((l) => !skipped.has(l.id))
  const toggle = (id: string) => setSkipped((s) => {
    const next = new Set(s)
    if (!next.delete(id)) next.add(id)
    return next
  })

  return (
    <section className="page">
      <div className="no-print">
        <PageHeader title={t(locale, 'labels.heading')} description={t(locale, 'labels.help')} />
        <Card>
        <div className="label-controls">
          {farms.length > 1 && <label>{t(locale, 'gis.farm')}
            <select value={farm} onChange={(e) => setFarmId(e.target.value)}>
              {farms.map((f) => <option key={f.id} value={f.id}>{f.name}</option>)}
            </select>
          </label>}
          <label>{t(locale, 'labels.kind')}
            <select value={type} onChange={(e) => setType(e.target.value as ListedLabelType)}>
              {LABEL_TYPES.map((k) => <option key={k} value={k}>{t(locale, `labels.type.${k}`)}</option>)}
            </select>
          </label>
          <input type="search" aria-label={t(locale, 'ui.search')} placeholder={t(locale, 'labels.searchHint')} value={query} onChange={(e) => setQuery(e.target.value)} />
          <Button variant="primary" icon={Printer} disabled={chosen.length === 0} onClick={() => {
            document.body.classList.add('printing-label')
            const cleanup = () => document.body.classList.remove('printing-label')
            window.addEventListener('afterprint', cleanup, { once: true })
            window.print()
            window.setTimeout(cleanup, 1000)
          }}>
            {t(locale, 'labels.print', { count: chosen.length })}
          </Button>
        </div>
        {err && <Notice tone="error">{err}</Notice>}
        {loading && <p>{t(locale, 'common.loading')}</p>}
        {!loading && !err && labels.length === 0 && <EmptyState icon={Tag}>{t(locale, 'labels.empty')}</EmptyState>}
        <div className="map-checkbox-row">
          {visible.map((l) => (
            <label key={l.id} className="map-inline-check">
              <input type="checkbox" checked={!skipped.has(l.id)} onChange={() => toggle(l.id)} />
              {l.code ? `${l.code} · ${l.title}` : l.title}
            </label>
          ))}
        </div>
        </Card>
      </div>
      <LabelSheet type={type} labels={chosen} locale={locale} farmId={farm} />
    </section>
  )
}
