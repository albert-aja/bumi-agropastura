import { useEffect, useMemo, useRef, useState, type FormEvent } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { newKey } from '../lib/idempotency'
import type { Body } from '../lib/forms'
import type { CropProtectionProduct, ZoneSummary } from '../types/api'
import { Button, Notice } from './ui'

export interface TreatmentPrefill {
  productVersionId: string
  productName: string
  phiDays: string
  reiHours: string
}

/**
 * Computes form field values when the user selects a catalog product (or resets to custom).
 * Selecting "Custom / not in catalog" clears productVersionId and leaves phiDays/reiHours blank (never 0).
 */
export function applyCatalogSelection(
  found: CropProtectionProduct | null,
  currentProductName: string,
): TreatmentPrefill {
  if (!found) {
    return { productVersionId: '', productName: currentProductName, phiDays: '', reiHours: '' }
  }
  return {
    productVersionId: found.versionId,
    productName: found.name,
    phiDays: String(found.phiDays),
    reiHours: found.reiHours === null ? '' : String(found.reiHours),
  }
}

export interface CropTreatmentFormViewProps {
  locale: Locale
  zones: ZoneSummary[]
  zoneId: string
  search: string
  catalog: CropProtectionProduct[]
  catalogErr: string
  selectedVersionId: string
  selectedProduct: CropProtectionProduct | null
  productName: string
  appliedAt: string
  phiDays: string
  reiHours: string
  notes: string
  busy: boolean
  err: string
  done: boolean
  canSubmit: boolean
  onZoneChange: (zoneId: string) => void
  onSearchChange: (q: string) => void
  onProductSelect: (versionId: string) => void
  onProductNameChange: (v: string) => void
  onAppliedAtChange: (v: string) => void
  onPhiDaysChange: (v: string) => void
  onReiHoursChange: (v: string) => void
  onNotesChange: (v: string) => void
  onSubmit: (e: FormEvent) => void
}

interface Props {
  farmId: string
  organizationId: string
  zones: ZoneSummary[]
  locale: Locale
  initialZoneId?: string
  onZoneChange?: (zoneId: string) => void
  onSaved: () => void
}

/**
 * Crop treatment entry form with optional crop-protection product catalog lookup.
 * Selecting a catalog product prefills productName, phiDays, and reiHours (when present)
 * while leaving every field editable. Choosing "Custom / not in catalog" clears
 * productVersionId and leaves phiDays blank (never coerced to 0).
 */
export default function CropTreatmentForm({
  farmId,
  organizationId,
  zones,
  locale,
  initialZoneId = '',
  onZoneChange,
  onSaved,
}: Props) {
  const [zoneId, setZoneId] = useState(initialZoneId)
  const [search, setSearch] = useState('')
  const [catalog, setCatalog] = useState<CropProtectionProduct[]>([])
  const [catalogErr, setCatalogErr] = useState('')
  const [selectedVersionId, setSelectedVersionId] = useState('')
  const [productName, setProductName] = useState('')
  const [appliedAt, setAppliedAt] = useState('')
  const [phiDays, setPhiDays] = useState('')
  const [reiHours, setReiHours] = useState('')
  const [notes, setNotes] = useState('')
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState('')
  const [done, setDone] = useState(false)
  const sent = useRef({ body: '', key: '' })

  const selectedZone = useMemo(
    () => zones.find((z) => z.id === zoneId),
    [zones, zoneId],
  )

  const selectedProduct = useMemo(
    () => catalog.find((p) => p.versionId === selectedVersionId) ?? null,
    [catalog, selectedVersionId],
  )

  useEffect(() => {
    let active = true
    if (!organizationId) {
      setCatalog([])
      return
    }
    setCatalogErr('')
    api
      .listCropProtectionProducts(organizationId, {
        q: search.trim() || undefined,
        cropCode: selectedZone?.cropCode ?? undefined,
      })
      .then((rows) => {
        if (active) setCatalog(rows)
      })
      .catch(() => {
        if (active) setCatalogErr(t(locale, 'cropProtection.loadError'))
      })
    return () => {
      active = false
    }
  }, [organizationId, search, selectedZone?.cropCode, locale])

  const handleProductSelect = (versionId: string) => {
    const found = versionId ? catalog.find((p) => p.versionId === versionId) ?? null : null
    const next = applyCatalogSelection(found, productName)
    setSelectedVersionId(next.productVersionId)
    setProductName(next.productName)
    setPhiDays(next.phiDays)
    setReiHours(next.reiHours)
    setDone(false)
  }

  const parsedPhi = phiDays.trim() === '' ? null : Number(phiDays)
  const phiValid = parsedPhi !== null && Number.isInteger(parsedPhi) && parsedPhi >= 0 && parsedPhi <= 3650
  const parsedRei = reiHours.trim() === '' ? null : Number(reiHours)
  const reiValid = parsedRei === null || (!Number.isNaN(parsedRei) && parsedRei >= 0 && parsedRei <= 8760)
  const canSubmit =
    Boolean(zoneId) &&
    productName.trim().length > 0 &&
    appliedAt.trim().length > 0 &&
    phiValid &&
    reiValid &&
    !busy

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault()
    if (!canSubmit || parsedPhi === null) return
    const isoAppliedAt = new Date(appliedAt).toISOString()
    const body: Body = {
      zoneId,
      productName: productName.trim(),
      appliedAt: isoAppliedAt,
      phiDays: parsedPhi,
    }
    if (selectedVersionId) body.productVersionId = selectedVersionId
    if (parsedRei !== null) body.reiHours = parsedRei
    if (notes.trim()) body.notes = notes.trim()

    const text = JSON.stringify(body)
    if (sent.current.body !== text) sent.current = { body: text, key: newKey() }

    setBusy(true)
    setErr('')
    setDone(false)
    try {
      await api.setup(farmId, 'treatment', body, sent.current.key)
      sent.current = { body: '', key: '' }
      setSelectedVersionId('')
      setProductName('')
      setAppliedAt('')
      setPhiDays('')
      setReiHours('')
      setNotes('')
      setDone(true)
      onSaved()
    } catch (x) {
      setErr(x instanceof Error ? x.message : String(x))
    } finally {
      setBusy(false)
    }
  }

  return (
    <CropTreatmentFormView
      locale={locale}
      zones={zones}
      zoneId={zoneId}
      search={search}
      catalog={catalog}
      catalogErr={catalogErr}
      selectedVersionId={selectedVersionId}
      selectedProduct={selectedProduct}
      productName={productName}
      appliedAt={appliedAt}
      phiDays={phiDays}
      reiHours={reiHours}
      notes={notes}
      busy={busy}
      err={err}
      done={done}
      canSubmit={canSubmit}
      onZoneChange={(z) => {
        setZoneId(z)
        setDone(false)
        onZoneChange?.(z)
      }}
      onSearchChange={setSearch}
      onProductSelect={handleProductSelect}
      onProductNameChange={(v) => { setProductName(v); setDone(false) }}
      onAppliedAtChange={(v) => { setAppliedAt(v); setDone(false) }}
      onPhiDaysChange={(v) => { setPhiDays(v); setDone(false) }}
      onReiHoursChange={(v) => { setReiHours(v); setDone(false) }}
      onNotesChange={(v) => { setNotes(v); setDone(false) }}
      onSubmit={handleSubmit}
    />
  )
}

export function CropTreatmentFormView({
  locale,
  zones,
  zoneId,
  search,
  catalog,
  catalogErr,
  selectedVersionId,
  selectedProduct,
  productName,
  appliedAt,
  phiDays,
  reiHours,
  notes,
  busy,
  err,
  done,
  canSubmit,
  onZoneChange,
  onSearchChange,
  onProductSelect,
  onProductNameChange,
  onAppliedAtChange,
  onPhiDaysChange,
  onReiHoursChange,
  onNotesChange,
  onSubmit,
}: CropTreatmentFormViewProps) {
  return (
    <form className="api-form" onSubmit={onSubmit}>
      <label>
        <span>{t(locale, 'setup.field.zoneId')}</span>
        <select value={zoneId} onChange={(e) => onZoneChange(e.target.value)}>
          <option value="">{t(locale, 'form.choose')}</option>
          {zones.map((z) => (
            <option key={z.id} value={z.id}>
              {z.code} · {z.name}
            </option>
          ))}
        </select>
      </label>

      <div className="space-y-2">
        <label>
          <span>{t(locale, 'cropProtection.catalogLabel')}</span>
          <input
            type="search"
            value={search}
            placeholder={t(locale, 'cropProtection.searchPlaceholder')}
            onChange={(e) => onSearchChange(e.target.value)}
          />
        </label>
        <select
          aria-label={t(locale, 'cropProtection.catalogLabel')}
          value={selectedVersionId}
          onChange={(e) => onProductSelect(e.target.value)}
        >
          <option value="">{t(locale, 'cropProtection.customOption')}</option>
          {catalog.map((p) => (
            <option key={p.versionId} value={p.versionId}>
              {p.name} ({p.activeIngredient}) — PHI {p.phiDays}d
              {p.matchedCropOverride ? ` · ${t(locale, 'cropProtection.cropOverrideBadge')}` : ''}
            </option>
          ))}
        </select>
        {catalogErr && <Notice tone="error">{catalogErr}</Notice>}
        {selectedProduct?.isPlaceholder && (
          <Notice tone="warn">{t(locale, 'cropProtection.placeholderNotice')}</Notice>
        )}
      </div>

      <label>
        <span>{t(locale, 'setup.field.productName')}</span>
        <input type="text" value={productName} onChange={(e) => onProductNameChange(e.target.value)} />
      </label>

      <label>
        <span>{t(locale, 'setup.field.appliedAt')}</span>
        <input type="datetime-local" value={appliedAt} onChange={(e) => onAppliedAtChange(e.target.value)} />
      </label>

      <label>
        <span>{t(locale, 'setup.field.phiDays')}</span>
        <input type="number" min={0} max={3650} step={1} value={phiDays} onChange={(e) => onPhiDaysChange(e.target.value)} />
      </label>

      <label>
        <span>{t(locale, 'cropProtection.reiHoursLabel')}</span>
        <input type="number" min={0} max={8760} step="any" value={reiHours} onChange={(e) => onReiHoursChange(e.target.value)} />
      </label>

      <label>
        <span>{t(locale, 'setup.field.notes')}</span>
        <input type="text" value={notes} onChange={(e) => onNotesChange(e.target.value)} />
      </label>

      {err && <Notice tone="error">{err}</Notice>}
      {done && <p className="muted" role="status">{t(locale, 'form.saved')}</p>}

      <Button type="submit" disabled={!canSubmit}>
        {busy ? t(locale, 'form.saving') : t(locale, 'form.save')}
      </Button>
    </form>
  )
}
