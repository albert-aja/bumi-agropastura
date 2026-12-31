import { useState, type FormEvent } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { fmtDate, fmtNum } from '../../lib/locale'
import { atLeast } from '../../lib/roles'
import type { AquaProfile, Farm } from '../../types/api'
import { Badge, Button, Card, EmptyState, Notice, SectionHeader, TableCard } from '../ui'
import { farmTodayIso } from '../../lib/farmDate'

const STOCKING_UNITS = ['head_per_m3', 'kg_per_m3', 'head_per_m2', 'kg_per_m2', 'kg_per_line_m'] as const
const LIMIT_FIELDS = [
  ['tempMinC', 'aqua.limit.tempMin'],
  ['tempMaxC', 'aqua.limit.tempMax'],
  ['doMinMgL', 'aqua.limit.doMin'],
  ['phMin', 'aqua.limit.phMin'],
  ['phMax', 'aqua.limit.phMax'],
  ['salinityMinPsu', 'aqua.limit.salinityMin'],
  ['salinityMaxPsu', 'aqua.limit.salinityMax'],
  ['nh3MaxMgL', 'aqua.limit.nh3Max'],
  ['maxStockingDensity', 'aqua.limit.maxDensity'],
  ['targetFcr', 'aqua.limit.targetFcr'],
  ['expectedMoistureLossPct', 'aqua.limit.moistureLoss'],
  ['targetHarvestWeightG', 'aqua.limit.targetHarvestWeightG'],
] as const

type LimitKey = (typeof LIMIT_FIELDS)[number][0]

/** Empty input is serialized as null, never coerced to 0. */
export function buildProfileVersionPayload(
  effectiveFrom: string,
  values: Record<string, string>,
  stockingUnit: string,
): Record<string, string | number | null> {
  const toNullableNum = (raw: string | undefined): number | null =>
    raw === undefined || raw.trim() === '' ? null : Number(raw)
  const payload: Record<string, string | number | null> = {
    effectiveFrom,
    stockingUnit: stockingUnit.trim() === '' ? null : stockingUnit,
  }
  for (const [key] of LIMIT_FIELDS) {
    payload[key] = toNullableNum(values[key])
  }
  return payload
}

const initialValues = (p: AquaProfile): Record<string, string> => {
  const out: Record<string, string> = {}
  for (const [key] of LIMIT_FIELDS) {
    const val = p[key]
    out[key] = val == null ? '' : String(val)
  }
  return out
}

const fmtVal = (v: number | null, locale: Locale) => (v == null ? '—' : fmtNum(v, locale))

export default function ProfileLimits({
  farm,
  locale,
  profiles,
  onChanged,
}: {
  farm: Farm
  locale: Locale
  profiles: AquaProfile[]
  onChanged: () => Promise<void>
}) {
  const isOwner = atLeast(farm.role, 'owner')
  const [editing, setEditing] = useState<AquaProfile | null>(null)
  const [effectiveFrom, setEffectiveFrom] = useState(farmTodayIso(farm.timezone))
  const [stockingUnit, setStockingUnit] = useState('')
  const [values, setValues] = useState<Record<string, string>>({})
  const [busyId, setBusyId] = useState<string | null>(null)
  const [err, setErr] = useState('')
  const [notice, setNotice] = useState('')

  const orgCodes = new Set(profiles.filter((p) => p.organizationId !== null).map((p) => p.code))

  const startEdit = (p: AquaProfile) => {
    setErr('')
    setNotice('')
    setEditing(p)
    setEffectiveFrom(farmTodayIso(farm.timezone))
    setStockingUnit(p.stockingUnit ?? '')
    setValues(initialValues(p))
  }

  const copyProfile = async (p: AquaProfile) => {
    setErr('')
    setNotice('')
    setBusyId(p.id)
    try {
      await api.copyAquaProfile(farm.id, p.id)
      await onChanged()
      setNotice(t(locale, 'aqua.profileCopied', { code: p.code }))
    } catch (e) {
      setErr(e instanceof Error ? e.message : String(e))
    } finally {
      setBusyId(null)
    }
  }

  const saveVersion = async (e: FormEvent) => {
    e.preventDefault()
    if (!editing) return
    setErr('')
    setNotice('')
    setBusyId(editing.id)
    try {
      const payload = buildProfileVersionPayload(effectiveFrom, values, stockingUnit)
      const created = await api.addAquaProfileVersion(farm.id, editing.id, payload)
      await onChanged()
      setEditing(null)
      setNotice(t(locale, 'aqua.versionSaved', { code: created.code, version: String(created.versionNo) }))
    } catch (ex) {
      setErr(ex instanceof Error ? ex.message : String(ex))
    } finally {
      setBusyId(null)
    }
  }

  return (
    <div className="space-y-4">
      <p className="muted text-sm">{t(locale, 'aqua.profileGlobalNote')}</p>
      {err && <Notice tone="error">{err}</Notice>}
      {notice && <p className="text-sm">{notice}</p>}

      <SectionHeader title={t(locale, 'aqua.tab.profiles')} />
      {profiles.length === 0 ? (
        <EmptyState>{t(locale, 'aqua.noProfiles')}</EmptyState>
      ) : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'aqua.code')}</th>
              <th>{t(locale, 'aqua.name')}</th>
              <th>{t(locale, 'aqua.scope')}</th>
              <th>{t(locale, 'aqua.version')}</th>
              <th>{t(locale, 'aqua.do')}</th>
              <th>{t(locale, 'aqua.ph')}</th>
              <th>{t(locale, 'aqua.temp')}</th>
              <th>{t(locale, 'aqua.nh3')}</th>
              <th>{t(locale, 'aqua.limit.maxDensity')}</th>
              <th />
            </tr>
          </thead>
          <tbody>
            {profiles.map((p) => {
              const isGlobal = p.organizationId === null
              const alreadyCopied = isGlobal && orgCodes.has(p.code)
              return (
                <tr key={p.id}>
                  <td>{p.code}</td>
                  <td>{p.name}</td>
                  <td>
                    <Badge tone={isGlobal ? 'neutral' : 'flag'}>
                      {t(locale, isGlobal ? 'aqua.scopeGlobal' : 'aqua.scopeOrg')}
                    </Badge>
                  </td>
                  <td>
                    v{p.versionNo} · {fmtDate(p.effectiveFrom, locale)}
                  </td>
                  <td>{p.doMinMgL == null ? '—' : `≥ ${fmtVal(p.doMinMgL, locale)}`}</td>
                  <td>
                    {p.phMin == null && p.phMax == null
                      ? '—'
                      : `${fmtVal(p.phMin, locale)}–${fmtVal(p.phMax, locale)}`}
                  </td>
                  <td>
                    {p.tempMinC == null && p.tempMaxC == null
                      ? '—'
                      : `${fmtVal(p.tempMinC, locale)}–${fmtVal(p.tempMaxC, locale)}`}
                  </td>
                  <td>{p.nh3MaxMgL == null ? '—' : `≤ ${fmtVal(p.nh3MaxMgL, locale)}`}</td>
                  <td>
                    {p.maxStockingDensity == null
                      ? '—'
                      : `${fmtVal(p.maxStockingDensity, locale)} ${p.stockingUnit ?? ''}`.trim()}
                  </td>
                  <td>
                    {isOwner && isGlobal && !alreadyCopied && (
                      <Button disabled={busyId === p.id} onClick={() => void copyProfile(p)}>
                        {t(locale, 'aqua.copyToOrg')}
                      </Button>
                    )}
                    {isOwner && !isGlobal && (
                      <Button disabled={busyId === p.id} onClick={() => startEdit(p)}>
                        {t(locale, 'aqua.newVersion')}
                      </Button>
                    )}
                  </td>
                </tr>
              )
            })}
          </tbody>
        </TableCard>
      )}

      {isOwner && editing && (
        <Card>
          <SectionHeader
            title={t(locale, 'aqua.newVersionTitle', { code: editing.code, next: String(editing.versionNo + 1) })}
          />
          <form className="form-grid" onSubmit={(e) => void saveVersion(e)}>
            <label>
              {t(locale, 'aqua.effectiveFrom')}
              <input
                type="date"
                required
                value={effectiveFrom}
                onChange={(e) => setEffectiveFrom(e.target.value)}
              />
            </label>
            <label>
              {t(locale, 'aqua.limit.stockingUnit')}
              <select value={stockingUnit} onChange={(e) => setStockingUnit(e.target.value)}>
                <option value="">{t(locale, 'aqua.notSet')}</option>
                {STOCKING_UNITS.map((u) => (
                  <option key={u} value={u}>
                    {u}
                  </option>
                ))}
              </select>
            </label>
            {LIMIT_FIELDS.map(([key, labelKey]: readonly [LimitKey, string]) => (
              <label key={key}>
                {t(locale, labelKey)}
                <input
                  type="number"
                  step="any"
                  value={values[key] ?? ''}
                  onChange={(e) => setValues({ ...values, [key]: e.target.value })}
                  placeholder="—"
                />
              </label>
            ))}
            <div className="row gap-2">
              <Button type="submit" variant="primary" disabled={busyId === editing.id}>
                {t(locale, 'aqua.save')}
              </Button>
              <Button type="button" onClick={() => setEditing(null)}>
                {t(locale, 'aqua.cancel')}
              </Button>
            </div>
          </form>
        </Card>
      )}
    </div>
  )
}
