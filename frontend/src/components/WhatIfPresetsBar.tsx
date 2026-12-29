import { useState, type FormEvent } from 'react'
import { Bookmark, Trash2 } from 'lucide-react'
import { t, type Locale } from '../i18n'
import type { WhatIfParams, WhatIfPreset } from '../types/api'
import { Button, Card, Notice } from './ui'

/** Pure presentational bar for applying, saving, and archiving what-if scenario presets. */
export function WhatIfPresetsBar({
  locale,
  presets,
  selectedId,
  busy = false,
  error,
  onSelect,
  onSave,
  onArchive,
}: {
  locale: Locale
  presets: WhatIfPreset[]
  selectedId: string
  busy?: boolean
  error?: string
  onSelect: (presetId: string) => void
  onSave: (name: string, notes: string) => void
  onArchive: (presetId: string) => void
}) {
  const [name, setName] = useState('')
  const [notes, setNotes] = useState('')

  const handleSave = (e: FormEvent) => {
    e.preventDefault()
    if (!name.trim()) return
    onSave(name.trim(), notes.trim())
    setName('')
    setNotes('')
  }

  return (
    <Card className="mb-4">
      <div className="section-title mb-2 flex items-center gap-2">
        <Bookmark size={16} aria-hidden="true" />
        <strong>{t(locale, 'h6.presets.title')}</strong>
      </div>
      {error && <Notice tone="error">{error}</Notice>}
      <div className="flex flex-wrap items-end gap-3 mb-3">
        <label>
          {t(locale, 'h6.presets.select')}
          <select
            value={selectedId}
            disabled={busy || presets.length === 0}
            onChange={(e) => onSelect(e.target.value)}
          >
            <option value="">{presets.length === 0 ? t(locale, 'h6.presets.empty') : t(locale, 'h6.presets.none')}</option>
            {presets.map((p) => (
              <option key={p.id} value={p.id}>{p.name}</option>
            ))}
          </select>
        </label>
        {selectedId && (
          <Button
            variant="secondary"
            icon={Trash2}
            disabled={busy}
            onClick={() => onArchive(selectedId)}
          >
            {t(locale, 'h6.presets.archive')}
          </Button>
        )}
      </div>
      <form className="flex flex-wrap items-end gap-3" onSubmit={handleSave}>
        <label>
          {t(locale, 'h6.presets.name')}
          <input
            type="text"
            maxLength={120}
            value={name}
            onChange={(e) => setName(e.target.value)}
            placeholder={t(locale, 'h6.presets.name')}
          />
        </label>
        <label>
          {t(locale, 'h6.presets.notes')}
          <input
            type="text"
            maxLength={1000}
            value={notes}
            onChange={(e) => setNotes(e.target.value)}
            placeholder={t(locale, 'h6.presets.notes')}
          />
        </label>
        <Button type="submit" variant="primary" disabled={busy || !name.trim()}>
          {t(locale, 'h6.presets.save')}
        </Button>
      </form>
    </Card>
  )
}

export function applyPresetParams(p: WhatIfParams) {
  return {
    waterPct: String(p.waterCostDeltaPct),
    feedPct: String(p.feedCostDeltaPct),
    pricePct: String(p.priceDeltaPct),
    yieldPct: String(p.yieldDeltaPct),
    includeOrg: p.includeOrgFarms,
  }
}
