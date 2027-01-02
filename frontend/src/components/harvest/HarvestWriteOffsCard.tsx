import { useCallback, useEffect, useState } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { fmtDate, fmtNum } from '../../lib/locale'
import type { HarvestWriteOff } from '../../types/api'
import { AddPhotoButton, LossPhotoImage, LossStatusBadge } from '../LossPhoto'
import { Badge, Card, EmptyState, Notice, SectionHeader, SkeletonLoader } from '../ui'

const MAX_PHOTOS = 5

export function HarvestWriteOffList({
  farmId,
  rows,
  locale,
  onChanged,
}: {
  farmId: string
  rows: HarvestWriteOff[]
  locale: Locale
  onChanged: () => void
}) {
  if (rows.length === 0) return <EmptyState>{t(locale, 'harvest.writeOffs.empty')}</EmptyState>
  return (
    <div className="space-y-3">
      {rows.map((w) => (
        <Card key={w.id} className="space-y-2">
          <div className="flex flex-wrap items-start justify-between gap-2">
            <SectionHeader
              title={`${w.zoneCode} · ${w.zoneName}`}
              description={`${fmtDate(w.createdAt.slice(0, 10), locale)} · ${fmtNum(w.bunches, locale, 0)} ${t(locale, 'loss.unit.harvest_writeoff')}`}
            />
            {w.lossStatus
              ? <LossStatusBadge status={w.lossStatus} locale={locale} />
              : <Badge tone="neutral">{t(locale, 'harvest.writeOffs.unflagged')}</Badge>}
          </div>
          <p className="text-sm">
            <strong>{t(locale, `harvest.reason.${w.reason}`)}</strong>
            {w.note ? ` · ${w.note}` : ''}
            {` · ${t(locale, 'loss.recordedBy', { name: w.recordedByName ?? '—' })}`}
          </p>
          <div className="flex flex-wrap items-center gap-2">
            {w.photos.length === 0 && <span className="muted text-sm">{t(locale, 'loss.noPhoto')}</span>}
            {w.photos.map((photo) => <LossPhotoImage key={photo.id} farmId={farmId} photo={photo} />)}
            {w.photos.length < MAX_PHOTOS && (
              <AddPhotoButton
                farmId={farmId}
                subjectType="harvest_write_off"
                recordId={w.id}
                locale={locale}
                onDone={onChanged}
              />
            )}
          </div>
        </Card>
      ))}
    </div>
  )
}

/** Lists all harvest write-offs on the farm (including unflagged ones) so photos can be added or viewed. */
export default function HarvestWriteOffsCard({ farmId, locale }: { farmId: string; locale: Locale }) {
  const [rows, setRows] = useState<HarvestWriteOff[] | null>(null)
  const [error, setError] = useState('')

  const load = useCallback(async () => {
    setError('')
    try {
      setRows(await api.harvestWriteOffs(farmId))
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
      setRows([])
    }
  }, [farmId])

  useEffect(() => { void load() }, [load])

  if (rows === null) {
    return (
      <Card>
        <SkeletonLoader rows={3} label={t(locale, 'ui.loading')} />
      </Card>
    )
  }

  return (
    <div className="space-y-3">
      {error && <Notice tone="error">{error}</Notice>}
      <HarvestWriteOffList farmId={farmId} rows={rows} locale={locale} onChanged={() => void load()} />
    </div>
  )
}
