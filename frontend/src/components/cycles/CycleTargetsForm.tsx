import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { fmtDate, fmtNum } from '../../lib/locale'
import type { CycleTargets, CycleTargetsState, CycleType } from '../../types/api'
import { Button, Card, Notice, SectionHeader } from '../ui'

type Key = keyof CycleTargets

const FIELDS: { key: Key; label: string; input: Record<string, string | number> }[] = [
  { key: 'endOn', label: 'cycle.target.endOn', input: { type: 'date' } },
  { key: 'yieldKg', label: 'cycle.target.yieldKg', input: { type: 'number', step: 0.001, min: 0.001 } },
  { key: 'survivalPct', label: 'cycle.target.survivalPct', input: { type: 'number', step: 0.01, min: 0, max: 100 } },
  { key: 'fcr', label: 'cycle.metric.fcr', input: { type: 'number', step: 0.001, min: 0.001 } },
  { key: 'unitCostIdr', label: 'cycle.target.unitCost', input: { type: 'number', step: 0.01, min: 0.01 } },
]

/** Planned figures of one cycle. Profile figures are prefilled and count only once saved. */
export default function CycleTargetsForm({ farmId, type, subjectId, locale, canEdit, canSeeCost }: {
  farmId: string
  type: CycleType
  subjectId: string
  locale: Locale
  canEdit: boolean
  canSeeCost: boolean
}) {
  const [data, setData] = useState<CycleTargetsState | null>(null)
  const [values, setValues] = useState<Partial<Record<Key, string>>>({})
  const [error, setError] = useState('')
  const [saved, setSaved] = useState(false)
  const [busy, setBusy] = useState(false)

  const fields = FIELDS.filter((f) => (f.key !== 'unitCostIdr' || canSeeCost)
    && (type !== 'batch' || (f.key !== 'survivalPct' && f.key !== 'fcr')))

  const show = useCallback((d: CycleTargetsState) => {
    setData(d)
    setValues(Object.fromEntries(FIELDS.map(({ key }) => [key, String(d.current[key] ?? d.suggested[key] ?? '')])))
  }, [])

  useEffect(() => {
    let live = true
    setData(null)
    setError('')
    setSaved(false)
    api.cycleTargets(farmId, type, subjectId)
      .then((d) => { if (live) show(d) })
      .catch((e: Error) => { if (live) setError(e.message) })
    return () => { live = false }
  }, [farmId, type, subjectId, show])

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    setBusy(true)
    setError('')
    setSaved(false)
    const body = Object.fromEntries(fields.map(({ key }) => {
      const value = values[key] ?? ''
      return [key, value === '' ? null : key === 'endOn' ? value : Number(value)]
    })) as unknown as CycleTargets
    try {
      show(await api.saveCycleTargets(farmId, type, subjectId, body))
      setSaved(true)
    } catch (err) {
      setError((err as Error).message)
    } finally {
      setBusy(false)
    }
  }

  const readOnly = !data || data.locked || !canEdit
  const text = (key: Key) => {
    const value = data?.current[key]
    if (value == null) return t(locale, 'cycle.noTarget')
    if (key === 'endOn') return fmtDate(String(value), locale)
    return fmtNum(value, locale, 3)
  }

  return (
    <Card>
      <SectionHeader title={t(locale, 'cycle.targets.title')}
        description={data?.locked ? t(locale, 'cycle.targets.locked') : undefined} />
      {error && <Notice tone="error">{error}</Notice>}
      {data && readOnly && (
        <div className="form-grid">
          {fields.map(({ key, label }) => (
            <div key={key}>
              <div className="muted text-xs">{t(locale, label)}</div>
              <div className="font-medium">{text(key)}</div>
            </div>
          ))}
        </div>
      )}
      {data && !readOnly && (
        <form onSubmit={submit} className="stack gap-2">
          <div className="form-grid">
            {fields.map(({ key, label, input }) => (
              <label key={key}>
                {t(locale, label)}
                <input {...input} name={key} value={values[key] ?? ''}
                  onChange={(e) => { setSaved(false); setValues({ ...values, [key]: e.target.value }) }} />
                {data.current[key] == null && data.suggested[key] != null && (
                  <span className="text-xs muted">{t(locale, 'cycle.fromProfile')}</span>
                )}
              </label>
            ))}
          </div>
          <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'cycle.targets.save')}</Button>
          {saved && <span className="text-xs muted" role="status">{t(locale, 'cycle.targets.saved')}</span>}
        </form>
      )}
    </Card>
  )
}
