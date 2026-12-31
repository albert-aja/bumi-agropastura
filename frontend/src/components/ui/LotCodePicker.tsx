import { useMemo, useState } from 'react'
import { t, type Locale } from '../../i18n'
import type { ProductionLot } from '../../types/api'

interface LotCodePickerProps {
  lots: ProductionLot[]
  value: string
  onChange: (lotId: string) => void
  label: string
  locale: Locale
  required?: boolean
  idPrefix?: string
}

/** Searchable lot-code selector that displays human-readable lot codes and emits the lot UUID. */
export function LotCodePicker({
  lots,
  value,
  onChange,
  label,
  locale,
  required = false,
  idPrefix = 'lot-picker',
}: LotCodePickerProps) {
  const [query, setQuery] = useState('')
  const needle = query.trim().toLowerCase()
  const filtered = useMemo(() => {
    if (!needle) return lots
    return lots.filter((l) =>
      `${l.lotCode} ${l.lotKind} ${l.status} ${l.sourceBlockCode ?? ''} ${l.sourceZoneCode ?? ''}`
        .toLowerCase()
        .includes(needle),
    )
  }, [lots, needle])

  const selectedMissing = value && !filtered.some((l) => l.id === value)
    ? lots.find((l) => l.id === value)
    : undefined
  const options = selectedMissing ? [selectedMissing, ...filtered] : filtered
  const searchId = `${idPrefix}-search`
  const selectId = `${idPrefix}-select`

  return (
    <div className="flex flex-col gap-1">
      <label htmlFor={selectId}>{label}</label>
      <input
        id={searchId}
        type="search"
        aria-label={`${label} — ${t(locale, 'ui.search')}`}
        placeholder={t(locale, 'pp.lotSearchPlaceholder')}
        value={query}
        onChange={(e) => setQuery(e.target.value)}
      />
      <select
        id={selectId}
        required={required}
        value={value}
        onChange={(e) => onChange(e.target.value)}
      >
        <option value="">{t(locale, 'form.choose')}</option>
        {options.map((lot) => (
          <option key={lot.id} value={lot.id}>
            {lot.lotCode} · {lot.lotKind} · {lot.status}
          </option>
        ))}
      </select>
    </div>
  )
}
