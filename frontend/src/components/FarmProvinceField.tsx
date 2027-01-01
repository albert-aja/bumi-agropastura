import { useEffect, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { filterProvinces, provinceName } from '../lib/provinces'
import type { Farm } from '../types/api'
import { Button, Card, Notice, SectionHeader } from './ui'

export function FarmProvinceView({
  farmId,
  initialProvinceCode,
  locale,
  onSave,
}: {
  farmId: string
  initialProvinceCode: string | null
  locale: Locale
  onSave: (farmId: string, provinceCode: string | null) => Promise<void>
}) {
  const [search, setSearch] = useState('')
  const [selected, setSelected] = useState(initialProvinceCode ?? '')
  const [saving, setSaving] = useState(false)
  const [saved, setSaved] = useState(false)
  const [err, setErr] = useState('')

  useEffect(() => {
    setSelected(initialProvinceCode ?? '')
    setSearch('')
    setSaved(false)
    setErr('')
  }, [farmId, initialProvinceCode])

  const filtered = filterProvinces(search)
  const currentLabel = provinceName(initialProvinceCode) ?? t(locale, 'setup.province.unset')
  const dirty = (selected || null) !== (initialProvinceCode ?? null)

  async function save(next: string | null) {
    setSaving(true)
    setSaved(false)
    setErr('')
    try {
      await onSave(farmId, next)
      setSelected(next ?? '')
      setSaved(true)
    } catch (e: unknown) {
      setErr(e instanceof Error ? e.message : String(e))
    } finally {
      setSaving(false)
    }
  }

  return (
    <Card className="mb-4">
      <SectionHeader
        title={t(locale, 'setup.province.heading')}
        description={t(locale, 'setup.province.help')}
      />
      <p className="muted text-sm mb-3">
        {t(locale, 'setup.province.label')}: <strong>{currentLabel}</strong>
      </p>
      <div className="flex flex-wrap items-end gap-3">
        <label>
          {t(locale, 'setup.province.label')}
          <input
            type="search"
            value={search}
            placeholder={t(locale, 'setup.province.searchPlaceholder')}
            onChange={(e) => setSearch(e.target.value)}
          />
        </label>
        <label>
          <span className="sr-only">{t(locale, 'setup.province.label')}</span>
          <select
            value={selected}
            aria-label={t(locale, 'setup.province.label')}
            onChange={(e) => { setSelected(e.target.value); setSaved(false) }}
          >
            <option value="">{t(locale, 'setup.province.unset')}</option>
            {filtered.map((p) => (
              <option key={p.code} value={p.code}>{p.name} ({p.code})</option>
            ))}
          </select>
        </label>
        <Button type="button" disabled={saving || !dirty} onClick={() => save(selected || null)}>
          {t(locale, 'setup.province.save')}
        </Button>
        <Button
          type="button"
          variant="secondary"
          disabled={saving || (initialProvinceCode == null && selected === '')}
          onClick={() => save(null)}
        >
          {t(locale, 'setup.province.clear')}
        </Button>
      </div>
      {saved && <p className="muted text-sm mt-3">{t(locale, 'setup.province.saved')}</p>}
      {err && <div className="mt-3"><Notice tone="error">{err}</Notice></div>}
    </Card>
  )
}

export default function FarmProvinceField({
  farm,
  locale,
  onSaved,
}: {
  farm: Farm
  locale: Locale
  onSaved: () => void
}) {
  return (
    <FarmProvinceView
      farmId={farm.id}
      initialProvinceCode={farm.provinceCode ?? null}
      locale={locale}
      onSave={async (farmId, provinceCode) => {
        await api.updateFarmSettings(farmId, { provinceCode })
        onSaved()
      }}
    />
  )
}
