import { useEffect, useState } from 'react'
import { Archive, Pencil, RotateCcw } from 'lucide-react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import type { AssetLifecycleDto } from '../types/api'
import { Badge, Button, Card, EmptyState, Notice, SegmentedTabs } from './ui'

type Kind = 'block' | 'zone' | 'water_line'

export default function AssetLifecycleCard({
  farmId,
  locale,
  canEdit,
  onChanged,
}: {
  farmId: string
  locale: Locale
  canEdit: boolean
  onChanged: () => void
}) {
  const [kind, setKind] = useState<Kind>('zone')
  const [rows, setRows] = useState<AssetLifecycleDto[]>([])
  const [showRetired, setShowRetired] = useState(false)
  const [loading, setLoading] = useState(false)
  const [err, setErr] = useState('')
  const [busyId, setBusyId] = useState<string | null>(null)

  const load = async (target: Kind) => {
    setLoading(true)
    setErr('')
    try {
      const next = target === 'block'
        ? await api.lifecycleBlocks(farmId)
        : target === 'zone'
        ? await api.lifecycleZones(farmId)
        : await api.lifecycleWaterLines(farmId)
      setRows(next)
    } catch (e: unknown) {
      setErr(e instanceof Error ? e.message : String(e))
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    void load(kind)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [farmId, kind])

  const mutate = async (row: AssetLifecycleDto, body: { name?: string; retired?: boolean }) => {
    setBusyId(row.id)
    setErr('')
    try {
      if (kind === 'block') await api.updateBlock(farmId, row.id, body)
      else if (kind === 'zone') await api.updateZone(farmId, row.id, body)
      else await api.updateWaterLine(farmId, row.id, body)
      await load(kind)
      onChanged()
    } catch (e: unknown) {
      setErr(e instanceof Error ? e.message : String(e))
    } finally {
      setBusyId(null)
    }
  }

  const rename = (row: AssetLifecycleDto) => {
    const next = window.prompt(t(locale, 'lifecycle.renamePrompt'), row.name)?.trim()
    if (!next || next === row.name) return
    void mutate(row, { name: next })
  }

  const toggleRetire = (row: AssetLifecycleDto) => {
    if (row.isActive && !window.confirm(t(locale, 'lifecycle.retireConfirm', { name: row.name }))) {
      return
    }
    void mutate(row, { retired: row.isActive })
  }

  const visible = showRetired ? rows : rows.filter((r) => r.isActive)

  return (
    <Card>
      <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
        <div>
          <h3 className="m-0">{t(locale, 'lifecycle.heading')}</h3>
          <p className="muted m-0">{t(locale, 'lifecycle.help')}</p>
        </div>
        <label className="flex items-center gap-2">
          <input type="checkbox" checked={showRetired} onChange={(e) => setShowRetired(e.target.checked)} />
          {t(locale, 'lifecycle.showRetired')}
        </label>
      </div>
      <div className="mb-3">
        <SegmentedTabs
          label={t(locale, 'lifecycle.heading')}
          value={kind}
          onChange={(v) => setKind(v as Kind)}
          tabs={[
            { id: 'block', label: t(locale, 'lifecycle.tab.block') },
            { id: 'zone', label: t(locale, 'lifecycle.tab.zone') },
            { id: 'water_line', label: t(locale, 'lifecycle.tab.water_line') },
          ]}
        />
      </div>
      {err && <Notice tone="error">{err}</Notice>}
      {loading ? (
        <p className="muted">{t(locale, 'common.loading')}</p>
      ) : visible.length === 0 ? (
        <EmptyState>{t(locale, 'lifecycle.empty')}</EmptyState>
      ) : (
        <ul className="m-0 list-none space-y-2 p-0">
          {visible.map((row) => (
            <li key={row.id} className="flex flex-wrap items-center justify-between gap-2 border-b pb-2">
              <div>
                <strong>{row.code} · {row.name}</strong>
                <div className="mt-1">
                  <Badge tone={row.isActive ? 'OK' : 'WARNING'}>
                    {row.isActive ? t(locale, 'lifecycle.active') : t(locale, 'lifecycle.retired')}
                  </Badge>
                </div>
              </div>
              {canEdit && (
                <div className="flex flex-wrap gap-2">
                  <Button type="button" variant="secondary" icon={Pencil} disabled={busyId === row.id} onClick={() => rename(row)}>
                    {t(locale, 'lifecycle.rename')}
                  </Button>
                  <Button
                    type="button"
                    variant="secondary"
                    icon={row.isActive ? Archive : RotateCcw}
                    disabled={busyId === row.id}
                    onClick={() => toggleRetire(row)}
                  >
                    {row.isActive ? t(locale, 'lifecycle.retire') : t(locale, 'lifecycle.restore')}
                  </Button>
                </div>
              )}
            </li>
          ))}
        </ul>
      )}
    </Card>
  )
}
