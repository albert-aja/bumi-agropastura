import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { farmTodayIso } from '../lib/farmDate'
import type { Body, FieldSpec } from '../lib/forms'
import { fmtDate, fmtNum } from '../lib/locale'
import { atLeast } from '../lib/roles'
import { makeIdempotencyKey } from '../lib/wizard'
import type { AnimalGroup, Farm, ForageBudget, ForageMeasurement, PaddockRest } from '../types/api'
import ApiForm from './ApiForm'
import { Button, Card, Notice, useConfirm } from './ui'

const NEED: FieldSpec[] = [
  { key: 'groupId', kind: 'select' },
  { key: 'effectiveFrom', kind: 'date' },
  { key: 'kgDmHeadDay', kind: 'number', min: 0.001 },
  { key: 'sourceNote', kind: 'text', maxLength: 500 },
]

/** The three figures the grazing days are worked out from. A supervisor measures/corrects; a manager sets or clears need and minimum. */
export function ForageForms({ farm, paddocks, budgets = [], groups, locale, onSaved }: {
  farm: Farm
  paddocks: PaddockRest[]
  budgets?: ForageBudget[]
  groups: AnimalGroup[]
  locale: Locale
  onSaved: () => void
}) {
  const isSupervisor = atLeast(farm.role, 'supervisor')
  const isManager = atLeast(farm.role, 'manager')
  const today = farmTodayIso(farm.timezone)
  const blockChoices = paddocks.map((p): [string, string] => [p.blockId, `${p.blockCode} · ${p.blockName}`])
  const groupId = groups.filter((g) => !g.closedOn).map((g): [string, string] => [g.id, `${g.code} · ${g.name}`])

  const [mBlock, setMBlock] = useState(paddocks[0]?.blockId ?? '')
  const [mDate, setMDate] = useState(today)
  const [mVal, setMVal] = useState('')
  const [mMethod, setMMethod] = useState<ForageMeasurement['method']>('cut_and_weigh')
  const [mNote, setMNote] = useState('')
  const [correctsId, setCorrectsId] = useState<string | null>(null)
  const [mKey, setMKey] = useState(() => makeIdempotencyKey())
  const [mBusy, setMBusy] = useState(false)
  const [mErr, setMErr] = useState('')
  const [mMsg, setMMsg] = useState('')

  const [measurements, setMeasurements] = useState<ForageMeasurement[]>([])

  const [minBlock, setMinBlock] = useState(paddocks[0]?.blockId ?? '')
  const [minVal, setMinVal] = useState('')
  const [minBusy, setMinBusy] = useState(false)
  const [minErr, setMinErr] = useState('')
  const [minMsg, setMinMsg] = useState('')
  const [ask, dialog] = useConfirm(locale)

  const selectedBlockId = paddocks.some((p) => p.blockId === mBlock) ? mBlock : (paddocks[0]?.blockId ?? '')
  const selectedMinBlockId = paddocks.some((p) => p.blockId === minBlock) ? minBlock : (paddocks[0]?.blockId ?? '')
  const selectedBudget = budgets.find((b) => b.blockId === selectedMinBlockId)

  const loadMeasurements = useCallback(async () => {
    if (!isSupervisor || !farm.id) return
    try {
      setMeasurements(await api.forageMeasurements(farm.id, selectedBlockId || undefined))
    } catch {
      setMeasurements([])
    }
  }, [farm.id, isSupervisor, selectedBlockId])

  useEffect(() => { void loadMeasurements() }, [loadMeasurements])

  if (!isSupervisor) return null

  const saving = (send: (body: Body, key: string) => Promise<unknown>) => (body: Body, key: string) =>
    send(body, key).then(onSaved)

  const startCorrection = (m: ForageMeasurement) => {
    setMBlock(m.blockId)
    setMDate(m.measuredOn)
    setMVal(String(m.forageKgDmHa))
    setMMethod(m.method)
    setMNote(m.note ?? '')
    setCorrectsId(m.id)
    setMKey(makeIdempotencyKey())
    setMErr('')
    setMMsg('')
  }

  const cancelCorrection = () => {
    setCorrectsId(null)
    setMDate(today)
    setMVal('')
    setMNote('')
    setMKey(makeIdempotencyKey())
  }

  const submitMeasurement = async (e: FormEvent) => {
    e.preventDefault()
    const num = Number(mVal.replace(',', '.'))
    if (!selectedBlockId || !Number.isFinite(num) || num < 0) return
    setMBusy(true); setMErr(''); setMMsg('')
    try {
      await api.recordForage(farm.id, {
        blockId: selectedBlockId,
        measuredOn: mDate,
        forageKgDmHa: num,
        method: mMethod,
        correctsId,
        note: mNote.trim() || null,
      }, mKey)
      setCorrectsId(null)
      setMVal('')
      setMNote('')
      setMKey(makeIdempotencyKey())
      setMMsg(t(locale, 'form.saved'))
      await loadMeasurements()
      onSaved()
    } catch (ex) {
      setMErr(ex instanceof Error ? ex.message : String(ex))
    } finally {
      setMBusy(false)
    }
  }

  const submitMinimum = async (e: FormEvent) => {
    e.preventDefault()
    const num = Number(minVal.replace(',', '.'))
    if (!selectedMinBlockId || !Number.isFinite(num) || num < 0) return
    setMinBusy(true); setMinErr(''); setMinMsg('')
    try {
      await api.setMinResidual(farm.id, selectedMinBlockId, { minResidualKgDmHa: num }, makeIdempotencyKey())
      setMinVal('')
      setMinMsg(t(locale, 'form.saved'))
      onSaved()
    } catch (ex) {
      setMinErr(ex instanceof Error ? ex.message : String(ex))
    } finally {
      setMinBusy(false)
    }
  }

  const clearMinimum = async () => {
    if (!selectedMinBlockId) return
    if (!(await ask(t(locale, 'forage.clearMinConfirm')))) return
    setMinBusy(true); setMinErr(''); setMinMsg('')
    try {
      await api.setMinResidual(farm.id, selectedMinBlockId, { minResidualKgDmHa: null }, makeIdempotencyKey())
      setMinVal('')
      setMinMsg(t(locale, 'forage.minCleared'))
      onSaved()
    } catch (ex) {
      setMinErr(ex instanceof Error ? ex.message : String(ex))
    } finally {
      setMinBusy(false)
    }
  }

  return (
    <>
      {dialog}
      <Card className="mt-4 space-y-3">
        <h3>{t(locale, correctsId ? 'forage.correctTitle' : 'forage.measureTitle')}</h3>
        <p className="muted mb-2">{t(locale, 'forage.measureHelp')}</p>
        {correctsId && (
          <Notice tone="warn">{t(locale, 'forage.correctingNotice')}</Notice>
        )}
        <form className="form-grid" onSubmit={(e) => void submitMeasurement(e)}>
          <label>{t(locale, 'forage.field.blockId')}
            <select value={selectedBlockId} disabled={correctsId !== null} onChange={(e) => setMBlock(e.target.value)}>
              {blockChoices.map(([id, label]) => <option key={id} value={id}>{label}</option>)}
            </select>
          </label>
          <label>{t(locale, 'forage.field.measuredOn')}
            <input type="date" required value={mDate} onChange={(e) => setMDate(e.target.value)} />
          </label>
          <label>{t(locale, 'forage.field.forageKgDmHa')}
            <input type="number" step="0.01" min="0" required value={mVal} onChange={(e) => setMVal(e.target.value)} />
          </label>
          <label>{t(locale, 'forage.field.method')}
            <select value={mMethod} onChange={(e) => setMMethod(e.target.value as ForageMeasurement['method'])}>
              <option value="cut_and_weigh">{t(locale, 'opt.method.cut_and_weigh')}</option>
              <option value="plate_meter">{t(locale, 'opt.method.plate_meter')}</option>
              <option value="visual">{t(locale, 'opt.method.visual')}</option>
            </select>
          </label>
          <label>{t(locale, 'forage.field.note')}
            <input type="text" maxLength={500} value={mNote} onChange={(e) => setMNote(e.target.value)} />
          </label>
          <div className="flex flex-wrap items-end gap-2">
            <Button type="submit" variant="primary" disabled={mBusy || !selectedBlockId || mVal.trim() === ''}>
              {mBusy ? t(locale, 'common.saving') : t(locale, correctsId ? 'forage.saveCorrection' : 'ui.save')}
            </Button>
            {correctsId && (
              <Button disabled={mBusy} onClick={cancelCorrection}>{t(locale, 'common.cancel')}</Button>
            )}
          </div>
        </form>
        {mErr && <Notice tone="error">{mErr}</Notice>}
        {mMsg && <p className="text-ok text-sm" role="status">{mMsg}</p>}

        {measurements.length > 0 && (
          <div className="space-y-2 border-t pt-3">
            <h4 className="text-sm font-semibold">{t(locale, 'forage.recentMeasurements')}</h4>
            <ul className="space-y-1 text-sm">
              {measurements.slice(0, 5).map((m) => (
                <li key={m.id} className="flex flex-wrap items-center justify-between gap-2">
                  <span>
                    {fmtDate(m.measuredOn, locale)} · <strong>{fmtNum(m.forageKgDmHa, locale, 0)} kg DM/ha</strong>
                    {' · '}{t(locale, `opt.method.${m.method}`)}
                    {m.note ? ` · ${m.note}` : ''}
                  </span>
                  <Button disabled={mBusy} onClick={() => startCorrection(m)}>{t(locale, 'forage.correctBtn')}</Button>
                </li>
              ))}
            </ul>
          </div>
        )}
      </Card>

      {isManager && (
        <>
          <Card className="mt-4">
            <h3>{t(locale, 'forage.needTitle')}</h3>
            <p className="muted mb-3">{t(locale, 'forage.needHelp')}</p>
            <ApiForm prefix="forage.field" fields={NEED} choices={{ groupId }} initial={{ effectiveFrom: today }} locale={locale}
              onSubmit={saving((body, key) => api.setForageNeed(farm.id, body, key))} />
          </Card>
          <Card className="mt-4 space-y-3">
            <h3>{t(locale, 'forage.minimumTitle')}</h3>
            <div className="grid gap-2 text-sm sm:grid-cols-2">
              <p>
                <span className="muted">{t(locale, 'forage.currentMinLabel')}: </span>
                <strong>
                  {selectedBudget?.minResidualKgDmHa != null
                    ? `${fmtNum(selectedBudget.minResidualKgDmHa, locale, 0)} kg DM/ha`
                    : '—'}
                </strong>
              </p>
              <p>
                <span className="muted">{t(locale, 'forage.currentDailyNeedLabel')}: </span>
                <strong>
                  {selectedBudget?.dailyNeedKgDm != null
                    ? `${fmtNum(selectedBudget.dailyNeedKgDm, locale, 1)} kg DM/d`
                    : '—'}
                </strong>
              </p>
            </div>
            <form className="form-grid" onSubmit={(e) => void submitMinimum(e)}>
              <label>{t(locale, 'forage.field.blockId')}
                <select value={selectedMinBlockId} onChange={(e) => setMinBlock(e.target.value)}>
                  {blockChoices.map(([id, label]) => <option key={id} value={id}>{label}</option>)}
                </select>
              </label>
              <label>{t(locale, 'forage.field.minResidualKgDmHa')}
                <input type="number" step="0.01" min="0" required value={minVal} onChange={(e) => setMinVal(e.target.value)} />
              </label>
              <div className="flex flex-wrap items-end gap-2">
                <Button type="submit" variant="primary" disabled={minBusy || !selectedMinBlockId || minVal.trim() === ''}>
                  {minBusy ? t(locale, 'common.saving') : t(locale, 'ui.save')}
                </Button>
                <Button disabled={minBusy || selectedBudget?.minResidualKgDmHa == null} onClick={() => void clearMinimum()}>
                  {t(locale, 'forage.clearMinBtn')}
                </Button>
              </div>
            </form>
            {minErr && <Notice tone="error">{minErr}</Notice>}
            {minMsg && <p className="text-ok text-sm" role="status">{minMsg}</p>}
          </Card>
        </>
      )}
    </>
  )
}
